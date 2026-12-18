// Package tsnetmobile embeds a Tailscale node (tsnet) in the Frecency
// launcher process and proxies TLS connections from the tailnet to the
// launcher's existing loopback control listeners.
//
// The node is a userspace netstack: it does not use VpnService, does not
// take Android's VPN slot, and coexists with the official Tailscale app,
// which remains a separate node with its own identity. Inbound only:
// this package never dials tailnet peers, and the tailnet ACL is expected
// to grant this node's tag no outbound access at all.
//
// gomobile binds only plain types, so the surface is strings, int64s and
// error; structured status crosses as JSON.
package tsnetmobile

import (
	"context"
	"crypto/tls"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"os"
	"path/filepath"
	"runtime/debug"
	"strings"
	"sync"
	"time"

	"tailscale.com/tsnet"

	// Android denies app UIDs NETLINK_ROUTE, so net.Interfaces fails and
	// netmon cannot start (tailscale/tailscale#17311). androidbin
	// registers a synthetic-interface fallback for exactly this case;
	// tsnet does not link it by default, embedders opt in. Merged
	// 2026-11-22 (PR #22581), first usable in v1.106.x.
	_ "tailscale.com/feature/androidbin"
)

const (
	// Tailnet ports. 443 carries MCP/HTTP commands (the connector
	// endpoint), 8443 carries the WebSocket plane as wss://.
	mcpTLSPort = 443
	wsTLSPort  = 8443

	maxConcurrentConns = 32
	dialTimeout        = 5 * time.Second
	upTimeout          = 120 * time.Second
)

type node struct {
	srv       *tsnet.Server
	listeners []net.Listener
	sem       chan struct{}
	done      chan struct{}
	// gen is the cert-state generation this node owns; results
	// recorded after a Stop/Start reset carry a stale gen and are
	// ignored instead of resurrecting the previous run's state.
	gen int64
}

// mu guards only the fields below and is never held across Up or
// ListenTLS: Status is called from the Android UI thread and must not
// block behind a start that can take upTimeout.
var (
	mu       sync.Mutex
	current  *node
	starting bool
	lastErr  string
	authURL  string
	hostname string

	// Cert/handshake diagnostics. Previously every TLS failure was
	// silent: srv.Logf was discarded, prewarmCert swallowed its
	// error, and ListenTLS's GetCertificate error only reached the
	// client as TLSV1_ALERT_INTERNAL_ERROR. These fields are the
	// record Status exposes so the phone can say why.
	certReady          bool
	certError          string
	certErrorAt        int64 // unix millis
	certAttempts       int64
	prewarmState       string // "", "running", "ok", "failed", "no_domains"
	handshakeErrors    int64
	lastHandshakeError string
	lastHandshakeAt    int64 // unix millis
	// Backend (loopback dial/copy) diagnostics: previously a failed
	// dial to 127.0.0.1:<port> returned silently and the client saw
	// only an empty reply, indistinguishable from a dead listener,
	// a frozen process, or a copy failure.
	backendErrors    int64
	lastBackendError string
	lastBackendAt    int64 // unix millis
	proxiedConns     int64
	certGeneration     int64
	logRing            []string
	// certLog pins cert/prewarm/handshake lines so a chatty node
	// cannot evict the exact lines that explain a TLS failure from
	// the bounded ring before anyone reads Status.
	certLog []string
)

const maxCertLogLines = 20

// appendCertLog records a cert/handshake line in both rings. It
// goes through the same sanitize/truncate as appendLog: previously
// the pinned copy stored the raw message, so an auth URL or an
// unbounded error string survived in certLog even though the main
// ring had stripped it.
func appendCertLog(msg string) {
	line := sanitizeLogLine(msg)
	mu.Lock()
	logRing = append(logRing, line)
	if len(logRing) > maxLogLines {
		logRing = append([]string(nil), logRing[len(logRing)-maxLogLines:]...)
	}
	certLog = append(certLog, line)
	if len(certLog) > maxCertLogLines {
		certLog = append([]string(nil), certLog[len(certLog)-maxCertLogLines:]...)
	}
	mu.Unlock()
}

const (
	maxLogLines   = 200
	maxLogLineLen = 512
)

// appendLog records one tsnet log line in the bounded ring. The
// interactive login URL is stripped here, in Go, so no consumer of
// Status (diagnostics bundle, UI, copy/share) can leak it even if a
// redactor downstream misses it.
// sanitizeLogLine strips the interactive login URL, trims and
// truncates one log line, and prefixes the UTC time.
func sanitizeLogLine(msg string) string {
	if i := strings.Index(msg, "https://login.tailscale.com/"); i >= 0 {
		rest := msg[i:]
		if j := strings.IndexAny(rest, " \t\n"); j >= 0 {
			msg = msg[:i] + "[auth-url]" + rest[j:]
		} else {
			msg = msg[:i] + "[auth-url]"
		}
	}
	msg = strings.TrimRight(msg, "\n")
	if len(msg) > maxLogLineLen {
		msg = msg[:maxLogLineLen]
	}
	return time.Now().UTC().Format("15:04:05") + " " + msg
}

func appendLog(msg string) {
	line := sanitizeLogLine(msg)
	mu.Lock()
	logRing = append(logRing, line)
	if len(logRing) > maxLogLines {
		logRing = append([]string(nil), logRing[len(logRing)-maxLogLines:]...)
	}
	mu.Unlock()
}

// pinnedLogsLocked returns the log ring with cert lines pinned at
// the end. Caller holds mu.
func pinnedLogsLocked() []string {
	if len(certLog) == 0 {
		return append([]string(nil), logRing...)
	}
	keep := maxLogLines - len(certLog)
	ring := logRing
	if len(ring) > keep {
		ring = ring[len(ring)-keep:]
	}
	out := append([]string(nil), ring...)
	return append(out, certLog...)
}

// resetCertStateLocked clears every cert/handshake diagnostic and
// starts a new generation. Caller holds mu. Start and Stop both
// reset: certReady from a previous run must never make a fresh or
// stopped node look healthy.
func resetCertStateLocked() int64 {
	certGeneration++
	certReady = false
	certError = ""
	certErrorAt = 0
	certAttempts = 0
	prewarmState = ""
	handshakeErrors = 0
	lastHandshakeError = ""
	lastHandshakeAt = 0
	backendErrors = 0
	lastBackendError = ""
	lastBackendAt = 0
	proxiedConns = 0
	return certGeneration
}

func recordCertResult(err error, gen int64) {
	mu.Lock()
	defer mu.Unlock()
	if gen != certGeneration {
		return // stale node (stopped/restarted since)
	}
	certAttempts++
	if err == nil {
		certReady = true
		certError = ""
		certErrorAt = 0
	} else {
		// A failure after an earlier success means the cert is
		// not currently fetchable; ready must not stay true.
		certReady = false
		certError = err.Error()
		certErrorAt = time.Now().UnixMilli()
	}
}

func recordHandshakeError(err error, gen int64) {
	mu.Lock()
	defer mu.Unlock()
	if gen != certGeneration {
		return
	}
	handshakeErrors++
	lastHandshakeError = err.Error()
	lastHandshakeAt = time.Now().UnixMilli()
}

func recordBackendError(err error, gen int64) {
	mu.Lock()
	defer mu.Unlock()
	if gen != certGeneration {
		return
	}
	backendErrors++
	lastBackendError = err.Error()
	lastBackendAt = time.Now().UnixMilli()
}

func setPrewarmState(gen int64, state string) {
	mu.Lock()
	defer mu.Unlock()
	if gen == certGeneration {
		prewarmState = state
	}
}

func setLastErr(err error) {
	mu.Lock()
	defer mu.Unlock()
	if err == nil {
		lastErr = ""
	} else {
		lastErr = err.Error()
	}
}

// validateStartArgs is defense in depth behind the Kotlin caller,
// which already validates hostname/tags and reads ports from its own
// strict record: an untagged node would join as a user identity with
// key expiry, and a bad port would proxy to the wrong loopback service.
func validateStartArgs(stateDir, host, tagsCSV string, mcpPort, wsPort int64) ([]string, error) {
	if stateDir == "" || host == "" {
		return nil, errors.New("tsnetmobile: stateDir and hostname are required")
	}
	if mcpPort < 1 || mcpPort > 65535 || wsPort < 1 || wsPort > 65535 || mcpPort == wsPort {
		return nil, errors.New("tsnetmobile: invalid loopback ports")
	}
	var tags []string
	for _, t := range strings.Split(tagsCSV, ",") {
		if t = strings.TrimSpace(t); t != "" {
			if !strings.HasPrefix(t, "tag:") || len(t) == len("tag:") {
				return nil, errors.New("tsnetmobile: tags must be tag:<name>")
			}
			tags = append(tags, t)
		}
	}
	if len(tags) == 0 {
		return nil, errors.New("tsnetmobile: at least one tag is required")
	}
	return tags, nil
}

// sniMatchesDomains reports whether an SNI name belongs to this
// node: an exact cert domain, or the bare first label of one (which
// LocalClient.GetCertificate expands to the full MagicDNS name).
func sniMatchesDomains(name string, domains []string) bool {
	for _, domain := range domains {
		// DNS names are case-insensitive; SNI preserves the
		// client's casing.
		if strings.EqualFold(name, domain) {
			return true
		}
		if label, _, found := strings.Cut(domain, "."); found && strings.EqualFold(name, label) {
			return true
		}
	}
	return false
}

// Start brings the embedded node up and begins proxying. It blocks until
// the node is running and both TLS listeners are bound, or upTimeout
// passes. stateDir must be app-private storage; it holds the node key.
// authKey is used only for first enrollment and is never persisted by
// this package: once state exists tsnet ignores it, and the caller must
// drop its copy after a successful Start. tagsCSV is e.g. "tag:frecency";
// the auth key must carry the same tags. mcpPort/wsPort are the loopback
// ports of the existing Kotlin listeners.
func Start(stateDir, host, authKey, tagsCSV string, mcpPort, wsPort int64) error {
	tags, err := validateStartArgs(stateDir, host, tagsCSV, mcpPort, wsPort)
	if err != nil {
		return err
	}
	mu.Lock()
	if current != nil {
		mu.Unlock()
		return errors.New("tsnetmobile: already running")
	}
	if starting {
		mu.Unlock()
		return errors.New("tsnetmobile: start already in progress")
	}
	starting = true
	hostname = host
	gen := resetCertStateLocked()
	mu.Unlock()
	defer func() {
		mu.Lock()
		starting = false
		mu.Unlock()
	}()
	if err := os.MkdirAll(stateDir, 0o700); err != nil {
		err = fmt.Errorf("tsnetmobile: state dir: %w", err)
		setLastErr(err)
		return err
	}
	// Go and parts of tsnet consult HOME/TMPDIR, which Android apps
	// do not get reliably. Point both at private storage before
	// constructing Server. (Certificates themselves are stored by
	// tsnet under Dir/certs, i.e. filesDir/tsnet/certs, which is
	// app-private and writable; no cache-dir env is involved.)
	_ = os.Setenv("HOME", stateDir)
	tmp := filepath.Join(stateDir, "tmp")
	_ = os.MkdirAll(tmp, 0o700)
	_ = os.Setenv("TMPDIR", tmp)
	// Go's x509 root loading on Android needs the platform CA
	// stores named explicitly; ACME (Let's Encrypt) and control
	// fetches fail verification without them in some app contexts.
	if os.Getenv("SSL_CERT_DIR") == "" {
		_ = os.Setenv("SSL_CERT_DIR", "/apex/com.android.conscrypt/cacerts:/system/etc/security/cacerts")
	}
	srv := &tsnet.Server{
		Dir:           stateDir,
		Hostname:      host,
		AuthKey:       authKey,
		AdvertiseTags: tags,
		Ephemeral:     false, // persistent node: stable hostname/IP, tagged => no key expiry
		// Logf was previously discarded, which hid every cert-fetch
		// and handshake failure. Capture into the bounded ring;
		// appendLog strips the login URL before storing.
		Logf: func(format string, args ...any) {
			appendLog(fmt.Sprintf(format, args...))
		},
		UserLogf: func(format string, args ...any) {
			// Surface the interactive login URL as a diagnostic only;
			// enrollment is by auth key entered on the phone.
			msg := fmt.Sprintf(format, args...)
			if i := strings.Index(msg, "https://login.tailscale.com/"); i >= 0 {
				mu.Lock()
				authURL = strings.Fields(msg[i:])[0]
				mu.Unlock()
			}
			appendLog(msg)
		},
	}
	ctx, cancel := context.WithTimeout(context.Background(), upTimeout)
	defer cancel()
	_, upErr := srv.Up(ctx)
	// Drop our copy of the auth key as soon as enrollment has been
	// attempted. (Upstream's control client retains its own copy in
	// memory for re-login; a one-off key is consumed/expired by then,
	// which is why enrollment must never use a reusable key.)
	srv.AuthKey = ""
	if upErr != nil {
		_ = srv.Close()
		err := fmt.Errorf("tsnetmobile: up: %w", upErr)
		setLastErr(err)
		return err
	}
	n := &node{srv: srv, sem: make(chan struct{}, maxConcurrentConns), done: make(chan struct{}), gen: gen}
	// Own TLS listener instead of srv.ListenTLS: identical wire
	// behaviour (LocalClient.CertPair per handshake), but the
	// GetCertificate error is recorded for Status instead of only
	// surfacing to the client as TLSV1_ALERT_INTERNAL_ERROR.
	if len(srv.CertDomains()) == 0 {
		_ = srv.Close()
		err := errors.New("tsnetmobile: no cert domains: enable MagicDNS and HTTPS certificates in the Tailscale admin console")
		setLastErr(err)
		mu.Lock()
		prewarmState = "no_domains"
		mu.Unlock()
		return err
	}
	lc, err := srv.LocalClient()
	if err != nil {
		_ = srv.Close()
		err = fmt.Errorf("tsnetmobile: local client: %w", err)
		setLastErr(err)
		return err
	}
	tlsConfig := &tls.Config{
		MinVersion: tls.VersionTLS12,
		GetCertificate: func(hello *tls.ClientHelloInfo) (*tls.Certificate, error) {
			domains := srv.CertDomains()
			name := hello.ServerName
			if name == "" {
				// SNI-less client (dialled the IP): serve the
				// node's own cert rather than failing the
				// handshake outright; a verifying client still
				// rejects the name mismatch on its side.
				if len(domains) == 0 {
					err := errors.New("tsnetmobile: no cert domains")
					recordCertResult(err, n.gen)
					return nil, err
				}
				copyHello := *hello
				copyHello.ServerName = domains[0]
				hello = &copyHello
				appendCertLog("tls handshake without SNI; serving " + domains[0])
			} else if !sniMatchesDomains(name, domains) {
				// Wrong-SNI probes must not pollute certError,
				// which is reserved for this node's own cert
				// fetch health.
				err := fmt.Errorf("tsnetmobile: SNI %q is not a cert domain", name)
				appendCertLog("tls handshake rejected: " + err.Error())
				return nil, err
			}
			// Delegate to LocalClient.GetCertificate: it expands
			// bare-label SNI (ExpandSNIName) and fetches via
			// CertPair. Record the outcome exactly once here.
			cert, err := lc.GetCertificate(hello)
			recordCertResult(err, n.gen)
			if err != nil {
				appendCertLog("cert fetch for " + hello.ServerName + " failed: " + err.Error())
			}
			return cert, err
		},
	}
	for _, p := range []struct{ tlsPort, loopbackPort int64 }{
		{mcpTLSPort, mcpPort},
		{wsTLSPort, wsPort},
	} {
		raw, err := srv.Listen("tcp", fmt.Sprintf(":%d", p.tlsPort))
		if err != nil {
			_ = n.close()
			err = fmt.Errorf("tsnetmobile: listen tls :%d: %w", p.tlsPort, err)
			setLastErr(err)
			return err
		}
		ln := tls.NewListener(raw, tlsConfig)
		n.listeners = append(n.listeners, ln)
		go n.acceptLoop(ln, int(p.loopbackPort))
	}
	mu.Lock()
	current = n
	lastErr = ""
	authURL = ""
	mu.Unlock()
	go n.prewarmCert()
	return nil
}

// Stop closes the listeners and the node. State stays on disk, so a later
// Start re-enrolls as the same node without an auth key. The Kotlin
// caller serializes stop behind any in-flight start; a stop that still
// races a start fails instead of reporting success while the node is
// about to come up.
func Stop() error {
	mu.Lock()
	if starting {
		mu.Unlock()
		return errors.New("tsnetmobile: start in progress")
	}
	n := current
	current = nil
	// Reset even when nothing was running, and before close, so
	// in-flight prewarm/handshake results from this node carry a
	// stale generation and cannot resurrect certReady.
	resetCertStateLocked()
	mu.Unlock()
	if n == nil {
		return nil
	}
	return n.close()
}

func (n *node) close() error {
	close(n.done)
	for _, ln := range n.listeners {
		_ = ln.Close()
	}
	return n.srv.Close()
}

func (n *node) acceptLoop(ln net.Listener, loopbackPort int) {
	for {
		conn, err := ln.Accept()
		if err != nil {
			select {
			case <-n.done:
				return
			default:
				time.Sleep(200 * time.Millisecond)
				continue
			}
		}
		select {
		case n.sem <- struct{}{}:
			go func() {
				defer func() { <-n.sem }()
				n.proxy(conn, loopbackPort)
			}()
		default:
			_ = conn.Close() // at capacity: refuse rather than queue unbounded
		}
	}
}

// proxy splices a tailnet TLS connection (already decrypted by
// ListenTLS) to the Kotlin listener on loopback. Bearer-token auth stays
// in Kotlin, unchanged; plaintext exists only on 127.0.0.1.
func (n *node) proxy(client net.Conn, loopbackPort int) {
	defer client.Close()
	// Drive the TLS handshake explicitly so its failure (cert fetch,
	// SNI, client abort) is recorded instead of vanishing into the
	// first io.Copy.
	if tc, ok := client.(*tls.Conn); ok {
		_ = tc.SetDeadline(time.Now().Add(75 * time.Second)) // >= cert-fetch budget inside GetCertificate
		if err := tc.HandshakeContext(context.Background()); err != nil {
			recordHandshakeError(err, n.gen)
			appendCertLog("tls handshake failed: " + err.Error())
			return
		}
		_ = tc.SetDeadline(time.Time{})
	}
	upstream, err := net.DialTimeout("tcp", fmt.Sprintf("127.0.0.1:%d", loopbackPort), dialTimeout)
	if err != nil {
		err = fmt.Errorf("backend dial 127.0.0.1:%d: %w", loopbackPort, err)
		recordBackendError(err, n.gen)
		appendCertLog(err.Error())
		return
	}
	defer upstream.Close()
	mu.Lock()
	if n.gen == certGeneration {
		proxiedConns++
	}
	mu.Unlock()
	done := make(chan struct{}, 2)
	copyDir := func(dst, src net.Conn, dir string) {
		if _, err := io.Copy(dst, src); err != nil {
			err = fmt.Errorf("backend copy %s (127.0.0.1:%d): %w", dir, loopbackPort, err)
			recordBackendError(err, n.gen)
			appendCertLog(err.Error())
		}
		halfClose(dst)
		done <- struct{}{}
	}
	go copyDir(upstream, client, "client->backend")
	go copyDir(client, upstream, "backend->client")
	<-done
	// One direction finished (e.g. MCP session DELETE, WS close). Give
	// the other a brief chance to flush, then tear down via defers.
	select {
	case <-done:
	case <-time.After(2 * time.Second):
	case <-n.done:
	}
}

func halfClose(c net.Conn) {
	if tc, ok := c.(interface{ CloseWrite() error }); ok {
		_ = tc.CloseWrite()
	}
}

// isRateLimited recognises ACME/control-plane rate limiting in a
// CertPair error. The typed error does not reliably survive the
// localapi boundary, so this matches the stable substrings.
func isRateLimited(err error) bool {
	if err == nil {
		return false
	}
	msg := strings.ToLower(err.Error())
	return strings.Contains(msg, "429") ||
		strings.Contains(msg, "rate limit") ||
		strings.Contains(msg, "ratelimit") ||
		strings.Contains(msg, "too many requests") ||
		strings.Contains(msg, "retry-after") ||
		strings.Contains(msg, "retryafter")
}

// prewarmCert fetches the MagicDNS certificate at startup so the
// first connector call does not pay Let's Encrypt DNS-01 latency
// inside its TLS handshake. Issuance can take minutes, so it retries
// with backoff; every result is recorded for Status (previously the
// error was swallowed, so a node whose cert could never be fetched
// looked healthy until a client handshook). Failure stays non-fatal:
// GetCertificate retries per handshake.
func (n *node) prewarmCert() {
	domains := n.srv.CertDomains()
	if len(domains) == 0 {
		setPrewarmState(n.gen, "no_domains")
		appendCertLog("prewarm: no cert domains")
		return
	}
	setPrewarmState(n.gen, "running")
	lc, err := n.srv.LocalClient()
	if err != nil {
		recordCertResult(err, n.gen)
		setPrewarmState(n.gen, "failed")
		appendCertLog("prewarm: local client: " + err.Error())
		return
	}
	delays := []time.Duration{0, 30 * time.Second, 60 * time.Second, 120 * time.Second, 300 * time.Second}
	for attempt := 0; attempt < len(delays); attempt++ {
		delay := delays[attempt]
		if delay > 0 {
			select {
			case <-n.done:
				return
			case <-time.After(delay):
			}
		}
		ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
		_, _, err := lc.CertPair(ctx, domains[0])
		cancel()
		recordCertResult(err, n.gen)
		if err == nil {
			setPrewarmState(n.gen, "ok")
			appendCertLog("prewarm: certificate ready for " + domains[0])
			return
		}
		appendCertLog(fmt.Sprintf("prewarm attempt %d for %s failed: %v", attempt+1, domains[0], err))
		if isRateLimited(err) {
			// Let's Encrypt / control-plane rate limiting: back
			// off hard instead of burning the remaining attempts
			// (and the issuance quota) in two minutes.
			appendCertLog("prewarm: rate limited; backing off")
			if attempt+1 < len(delays) {
				delays[attempt+1] = 15 * time.Minute
			}
		}
	}
	setPrewarmState(n.gen, "failed")
}

type status struct {
	Running     bool     `json:"running"`
	Starting    bool     `json:"starting,omitempty"`
	Hostname    string   `json:"hostname,omitempty"`
	FQDN        string   `json:"fqdn,omitempty"`
	IPv4        string   `json:"ipv4,omitempty"`
	IPv6        string   `json:"ipv6,omitempty"`
	CertDomains []string `json:"certDomains,omitempty"`
	AuthURL     string   `json:"authURL,omitempty"`
	LastError   string   `json:"lastError,omitempty"`
	Tailscale   string   `json:"tailscaleVersion,omitempty"`
	// Cert/handshake diagnostics: certReady is true only when the
	// most recent CertPair (prewarm or handshake) of the current
	// run succeeded; it resets on Start/Stop and clears on any
	// failure. certError is the most recent failure verbatim from
	// the control client.
	CertReady          bool     `json:"certReady"`
	CertError          string   `json:"certError,omitempty"`
	CertErrorAt        int64    `json:"certErrorAt,omitempty"`
	CertAttempts       int64    `json:"certAttempts,omitempty"`
	PrewarmState       string   `json:"prewarmState,omitempty"`
	HandshakeErrors    int64    `json:"handshakeErrors,omitempty"`
	LastHandshakeError string   `json:"lastHandshakeError,omitempty"`
	LastHandshakeAt    int64    `json:"lastHandshakeAt,omitempty"`
	BackendErrors      int64    `json:"backendErrors,omitempty"`
	LastBackendError   string   `json:"lastBackendError,omitempty"`
	LastBackendAt      int64    `json:"lastBackendAt,omitempty"`
	ProxiedConns       int64    `json:"proxiedConns,omitempty"`
	Logs               []string `json:"logs,omitempty"`
}

// Status returns a JSON snapshot for the settings screen and diagnostics.
// It never includes the auth key or node key, and never blocks behind an
// in-flight Start: shared fields are copied under mu, then the server is
// queried unlocked.
func Status() string {
	mu.Lock()
	st := status{
		Starting:           starting,
		Hostname:           hostname,
		AuthURL:            authURL,
		LastError:          lastErr,
		CertReady:          certReady,
		CertError:          certError,
		CertErrorAt:        certErrorAt,
		CertAttempts:       certAttempts,
		PrewarmState:       prewarmState,
		HandshakeErrors:    handshakeErrors,
		LastHandshakeError: lastHandshakeError,
		LastHandshakeAt:    lastHandshakeAt,
		BackendErrors:      backendErrors,
		LastBackendError:   lastBackendError,
		LastBackendAt:      lastBackendAt,
		ProxiedConns:       proxiedConns,
		Logs:               pinnedLogsLocked(),
	}
	n := current
	mu.Unlock()
	if info, ok := debug.ReadBuildInfo(); ok {
		for _, dep := range info.Deps {
			if dep.Path == "tailscale.com" {
				st.Tailscale = dep.Version
			}
		}
	}
	if n != nil {
		st.Running = true
		st.CertDomains = n.srv.CertDomains()
		if len(st.CertDomains) > 0 {
			st.FQDN = st.CertDomains[0]
		}
		ip4, ip6 := n.srv.TailscaleIPs()
		if ip4.IsValid() {
			st.IPv4 = ip4.String()
		}
		if ip6.IsValid() {
			st.IPv6 = ip6.String()
		}
	}
	b, _ := json.Marshal(st)
	return string(b)
}

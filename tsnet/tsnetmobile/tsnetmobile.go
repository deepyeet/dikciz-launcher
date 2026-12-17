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
)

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
	// Go and parts of tsnet consult HOME/TMPDIR, which Android apps do
	// not get. Point both at private storage before constructing Server.
	if os.Getenv("HOME") == "" {
		_ = os.Setenv("HOME", stateDir)
	}
	if os.Getenv("TMPDIR") == "" {
		tmp := filepath.Join(stateDir, "tmp")
		_ = os.MkdirAll(tmp, 0o700)
		_ = os.Setenv("TMPDIR", tmp)
	}
	srv := &tsnet.Server{
		Dir:           stateDir,
		Hostname:      host,
		AuthKey:       authKey,
		AdvertiseTags: tags,
		Ephemeral:     false, // persistent node: stable hostname/IP, tagged => no key expiry
		Logf:          func(string, ...any) {},
		UserLogf: func(format string, args ...any) {
			// Surface the interactive login URL as a diagnostic only;
			// enrollment is by auth key entered on the phone.
			msg := fmt.Sprintf(format, args...)
			if i := strings.Index(msg, "https://login.tailscale.com/"); i >= 0 {
				mu.Lock()
				authURL = strings.Fields(msg[i:])[0]
				mu.Unlock()
			}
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
	n := &node{srv: srv, sem: make(chan struct{}, maxConcurrentConns), done: make(chan struct{})}
	for _, p := range []struct{ tlsPort, loopbackPort int64 }{
		{mcpTLSPort, mcpPort},
		{wsTLSPort, wsPort},
	} {
		ln, err := srv.ListenTLS("tcp", fmt.Sprintf(":%d", p.tlsPort))
		if err != nil {
			// ListenTLS fails fast when MagicDNS or HTTPS certs are not
			// enabled in the admin console; say so instead of proxying
			// plaintext as a fallback. There is no plaintext fallback.
			_ = n.close()
			err = fmt.Errorf("tsnetmobile: listen tls :%d: %w", p.tlsPort, err)
			setLastErr(err)
			return err
		}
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
	upstream, err := net.DialTimeout("tcp", fmt.Sprintf("127.0.0.1:%d", loopbackPort), dialTimeout)
	if err != nil {
		return
	}
	defer upstream.Close()
	done := make(chan struct{}, 2)
	go func() { _, _ = io.Copy(upstream, client); halfClose(upstream); done <- struct{}{} }()
	go func() { _, _ = io.Copy(client, upstream); halfClose(client); done <- struct{}{} }()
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

// prewarmCert fetches the MagicDNS certificate once at startup so the
// first connector call does not pay Let's Encrypt DNS-01 latency inside
// its TLS handshake. Failure is non-fatal: ListenTLS retries per
// handshake, and Status reports certDomains either way.
func (n *node) prewarmCert() {
	domains := n.srv.CertDomains()
	if len(domains) == 0 {
		return
	}
	lc, err := n.srv.LocalClient()
	if err != nil {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	_, _, _ = lc.CertPair(ctx, domains[0])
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
}

// Status returns a JSON snapshot for the settings screen and diagnostics.
// It never includes the auth key or node key, and never blocks behind an
// in-flight Start: shared fields are copied under mu, then the server is
// queried unlocked.
func Status() string {
	mu.Lock()
	st := status{
		Starting:  starting,
		Hostname:  hostname,
		AuthURL:   authURL,
		LastError: lastErr,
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

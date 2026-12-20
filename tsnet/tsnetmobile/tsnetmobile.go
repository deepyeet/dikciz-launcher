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
	"net/netip"
	"os"
	"path/filepath"
	"regexp"
	"runtime/debug"
	"strings"
	"sync"
	"time"
	"unicode/utf8"

	"tailscale.com/client/local"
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
	// Established proxy connections (client and upstream sides),
	// tracked so close() tears down splices too, not only the
	// listeners: an idle WebSocket splice must not survive Stop,
	// and a connection accepted on listener 1 during a
	// partial-bind failure must not splice after close (T2-2
	// review N-5). connsMu also guards closed; track() after
	// close fails and the caller closes the connection itself.
	connsMu   sync.Mutex
	conns     map[net.Conn]struct{}
	closed    bool
	closeOnce sync.Once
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
	certGeneration   int64
	// Honest startup stages (PLAN-REMAINDER.md v4 T2-2, B9): only
	// transitions this package can observe. There is no "derp"
	// stage: srv.Up is one blocking call and DERP connection is
	// not observable from here, so claiming it would fabricate
	// diagnostics. "netmap" is entered only when Logf observes
	// the IPN netmap/running transition during Up.
	startupStage   string
	failedStage    string
	stageStartedAt int64 // unix millis the current stage was entered
	// stageElapsedMs is the elapsed time in startupStage: live
	// while starting (computed in Status), frozen when starting
	// exits (failure: failed stage's duration; success: final
	// proxy_bind duration, with startupStage="running").
	stageElapsedMs int64
	// startAttempts is a monotonic process-lifetime counter of
	// real start attempts (past validation and the
	// already-running checks). It is never reset by Start/Stop:
	// resetting it would destroy supervisor retry history and
	// read ~always 1.
	startAttempts int64
	logRing       []string
	logRingBytes  int
	// logsTruncated records that the ring evicted lines since
	// the last Start/Stop reset, so a reader knows the tail is
	// not the whole story.
	logsTruncated bool
	// certLog pins cert/prewarm/handshake lines so a chatty node
	// cannot evict the exact lines that explain a TLS failure from
	// the bounded ring before anyone reads Status. Its byte
	// accounting is separate from logRing's: a cert line lives in
	// both rings and must not be double-counted against either
	// cap.
	certLog      []string
	certLogBytes int
)

const (
	maxLogLines     = 200
	maxLogLineLen   = 512
	maxLogRingBytes = 65_536
	maxCertLogLines = 20
	maxCertLogBytes = 10_240
)

// Secret shapes redacted from every stored log line, all
// occurrences per line (a line can carry two tokens; stripping
// only the first was the B10 leak).
//
// Credential keys are compound-aware: a credential core may carry
// any prefix (access_token, refreshToken, client_secret,
// X-Api-Key, authKey, private_key, set-cookie, X-Amz-Signature)
// and a separator/camelCase suffix (token_value, passwordHash),
// because "_" is a word character and a plain \b(token|...) can
// never match inside access_token. auth/key/sig/oauth match only
// as whole keys (plus separator compounds like x-auth), so
// innocent keys (monkey, author, keyboard, tokenizer, sort_key)
// survive. Keys and values may be single- or double-quoted; a
// quoted value is consumed whole, spaces included
// ({"password": "correct horse"} must not leak "horse"), and an
// unclosed quote consumes to end of line rather than leaking the
// tail. The lead capture anchors the key at a non-key character
// so a match cannot start mid-key.
const (
	credentialKey = `[A-Za-z0-9_-]*(?:token|secret|password|passwd|passphrase|` +
		`credential|authorization|cookie|signature|api[_-]?key|` +
		`pwd|otp|csrf|session|verification[_-]?code|` +
		`auth[_-]?(?:key|code)|private[_-]?key|` +
		`(?:access|encryption|signing|master|session)[_-]?key)s?` +
		`(?:[._-][A-Za-z0-9]+|(?-i:[A-Z])[A-Za-z0-9]*|[0-9]+)*` +
		`|(?:[A-Za-z0-9]+[_-])+auth|auth|key|sig|oauth[0-9]*`
	// Quoted (closed, else unclosed-to-EOL) before unquoted, so a
	// spaced quoted secret is consumed whole.
	quotedValue = `"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|` +
		`"(?:\\.|[^"\\])*|'(?:\\.|[^'\\])*`
	credentialValue = quotedValue + `|\[[^\]]*\]|[^\s,"'&;}\]\[]+`
	credentialSep   = `\s*(?::=|=>|[:=])\s*`
)

var (
	authURLPattern = regexp.MustCompile(`https://login\.tailscale\.com/\S+`)
	// URL userinfo password (scheme://user:pass@host).
	userinfoPattern = regexp.MustCompile(`(://[^/\s:@]+:)[^/\s@]+@`)
	tskeyPattern    = regexp.MustCompile(`tskey-[A-Za-z0-9-]+`)
	// Bearer with a space, colon, or equals separator
	// ("Bearer <tok>", "Bearer: <tok>", "bearer=<tok>").
	bearerPattern = regexp.MustCompile(
		`(?i)\bbearer(?:\s*[:=]\s*|\s+)(?:` + credentialValue + `|\S+)`)
	jwtPattern = regexp.MustCompile(
		`eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+`)
	// URL query/fragment secrets, compound keys included
	// (?access_token=..., #auth_token=...).
	querySecretPattern = regexp.MustCompile(
		`(?i)([?&#;](?:` + credentialKey + `)=)[^&\s"';]+`)
	keyValuePattern = regexp.MustCompile(
		`(?i)(^|[^A-Za-z0-9_])(` + credentialKey + `)(?:\[[0-9]+\])?["']?` +
			credentialSep + `(?:` + credentialValue + `)`)
	// Authorization carries a scheme word before the credential
	// ("Authorization: Basic <base64>"), and Digest carries
	// comma/space-separated auth params after it
	// (username=..., response=<hash>); the generic key/value
	// pattern would redact only the scheme and leak the rest.
	// Consume the scheme plus every following key=value param.
	authorizationPattern = regexp.MustCompile(
		`(?i)(^|[^A-Za-z0-9_])([A-Za-z0-9_-]*authorization` +
			`(?:[._-][A-Za-z0-9]+|(?-i:[A-Z])[A-Za-z0-9]*)*)["']?` +
			credentialSep + `(?:` + quotedValue +
			`|(?:[A-Za-z][A-Za-z0-9_-]*)\b(?:[ \t]+[^\s,;]+)?` +
			`(?:(?:[ \t]*,[ \t]*|[ \t]+)[A-Za-z0-9_-]+[ \t]*=[ \t]*` +
			`(?:"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|[^,\s;]+))*` +
			`|[^\s,;]+)`)
	// A Cookie/Set-Cookie value is a semicolon-separated list of
	// cookie pairs; redacting only the first pair would leak a
	// session cookie in second position.
	cookiePattern = regexp.MustCompile(
		`(?i)(^|[^A-Za-z0-9_])([A-Za-z0-9_-]*cookie` +
			`(?:[._-][A-Za-z0-9]+|(?-i:[A-Z])[A-Za-z0-9]*)*)["']?` +
			credentialSep + `(?:` + quotedValue +
			`|[^\s;]+(?:[ \t]*;[ \t]*[^\s;]+)*)`)
)

// sanitizeLogLine redacts every secret occurrence, prefixes the
// UTC time, and only then truncates, on a UTF-8 rune boundary,
// so the stored line is strictly <= maxLogLineLen bytes. This
// runs in Go before storage, so no consumer of Status/Logs
// (diagnostics bundle, UI, copy/share) can leak a secret even if
// a redactor downstream misses it. Note the raw Status authURL
// field is a separate, intentional phone-UI-only surface;
// Logs() and the Kotlin tsnetStatus projection never carry it.
func sanitizeLogLine(msg string) string {
	msg = authURLPattern.ReplaceAllString(msg, "[auth-url]")
	msg = userinfoPattern.ReplaceAllString(msg, "${1}[redacted]@")
	msg = tskeyPattern.ReplaceAllString(msg, "[tskey-redacted]")
	msg = bearerPattern.ReplaceAllString(msg, "Bearer [redacted]")
	msg = jwtPattern.ReplaceAllString(msg, "[jwt-redacted]")
	msg = querySecretPattern.ReplaceAllString(msg, "${1}[redacted]")
	// Multi-token values first: Authorization (scheme + Digest
	// params) and Cookie (semicolon pair list) before the
	// generic single-value key/value pattern.
	msg = authorizationPattern.ReplaceAllString(msg, "${1}${2}=[redacted]")
	msg = cookiePattern.ReplaceAllString(msg, "${1}${2}=[redacted]")
	msg = keyValuePattern.ReplaceAllString(msg, "${1}${2}=[redacted]")
	msg = strings.TrimRight(msg, "\r\n")
	line := time.Now().UTC().Format("15:04:05") + " " + msg
	if len(line) > maxLogLineLen {
		line = line[:maxLogLineLen]
		for !utf8.ValidString(line) {
			line = line[:len(line)-1]
		}
	}
	return line
}

// appendLogRingLocked appends one sanitized line to logRing and
// evicts oldest lines until both the line and byte caps hold.
// Caller holds mu.
func appendLogRingLocked(line string) {
	logRing = append(logRing, line)
	logRingBytes += len(line)
	for len(logRing) > maxLogLines || logRingBytes > maxLogRingBytes {
		logRingBytes -= len(logRing[0])
		logRing = logRing[1:]
		logsTruncated = true
	}
}

// appendLog records one tsnet log line in the bounded ring.
func appendLog(msg string) {
	line := sanitizeLogLine(msg)
	mu.Lock()
	appendLogRingLocked(line)
	mu.Unlock()
}

// appendCertLog records a cert/handshake line in both rings,
// through the same sanitize/truncate as appendLog (the pinned
// copy previously stored the raw message, so an auth URL or an
// unbounded error string survived in certLog even though the
// main ring had stripped it). certLog accounting is separate:
// its lines/bytes cap independently of logRing's.
func appendCertLog(msg string) {
	line := sanitizeLogLine(msg)
	mu.Lock()
	appendLogRingLocked(line)
	certLog = append(certLog, line)
	certLogBytes += len(line)
	for len(certLog) > maxCertLogLines || certLogBytes > maxCertLogBytes {
		certLogBytes -= len(certLog[0])
		certLog = certLog[1:]
		logsTruncated = true
	}
	mu.Unlock()
}

// observeLogLine is the single stage-observation mechanism
// besides explicit Start checkpoints: srv.Logf lines reporting
// the IPN netmap/running transition move control_plane ->
// netmap. It never regresses a later stage and is
// generation-guarded, so a stale node's logs cannot move a
// fresh attempt's stage.
func observeLogLine(gen int64, msg string) {
	appendLog(msg)
	if !strings.Contains(msg, "Switching ipn state") &&
		!strings.Contains(msg, "netmap") {
		return
	}
	mu.Lock()
	if gen == certGeneration && startupStage == "control_plane" {
		startupStage = "netmap"
		stageStartedAt = time.Now().UnixMilli()
		stageElapsedMs = 0
	}
	mu.Unlock()
}

type logsResult struct {
	Lines      []string `json:"lines"`
	Truncated  bool     `json:"truncated"`
	TotalBytes int      `json:"totalBytes"`
}

// Logs returns the chronological tail of the pre-redacted log
// ring as JSON: {"lines":[...],"truncated":bool,
// "totalBytes":int}. maxLines clamps to 1..200 (default 50 when
// <= 0). truncated is true when the ring evicted lines since
// the last Start/Stop or when the requested tail is a subset of
// the ring. totalBytes is the whole ring's stored byte count,
// not just the returned tail's. Lines are redacted at storage
// time; this never returns the auth URL.
func Logs(maxLines int64) string {
	if maxLines <= 0 {
		maxLines = 50
	}
	if maxLines > maxLogLines {
		maxLines = maxLogLines
	}
	mu.Lock()
	lines := logRing
	if int64(len(lines)) > maxLines {
		lines = lines[len(lines)-int(maxLines):]
	}
	out := logsResult{
		Lines:      append([]string{}, lines...),
		Truncated:  logsTruncated || len(lines) < len(logRing),
		TotalBytes: logRingBytes,
	}
	mu.Unlock()
	b, _ := json.Marshal(out)
	return string(b)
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
	// logsTruncated resets on Start and Stop (both call this);
	// startAttempts deliberately does not: it is monotonic for
	// the process lifetime. Stage fields are managed by the
	// Start/Stop paths themselves so a failure's stage survives
	// Stop for post-mortem reads.
	logsTruncated = false
	return certGeneration
}

// setStage enters a startup stage, generation-guarded so a
// stale attempt cannot move a fresh attempt's stage.
func setStage(gen int64, stage string) {
	mu.Lock()
	defer mu.Unlock()
	if gen != certGeneration {
		return
	}
	startupStage = stage
	stageStartedAt = time.Now().UnixMilli()
	stageElapsedMs = 0
}

// currentStage returns the stage a generation is in ("" when
// stale), for attributing an srv.Up failure to control_plane vs
// netmap depending on what Logf observed.
func currentStage(gen int64) string {
	mu.Lock()
	defer mu.Unlock()
	if gen != certGeneration {
		return ""
	}
	return startupStage
}

// recordStageFailure freezes the failed stage's elapsed time
// and records the error. Generation-guarded.
func recordStageFailure(gen int64, stage string, err error) {
	mu.Lock()
	defer mu.Unlock()
	if gen != certGeneration {
		return
	}
	startupStage = stage
	failedStage = stage
	if stageStartedAt > 0 {
		stageElapsedMs = time.Now().UnixMilli() - stageStartedAt
		if stageElapsedMs < 0 {
			stageElapsedMs = 0
		}
	}
	if err != nil {
		lastErr = err.Error()
	}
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

// Server operation seams. Production values call the real
// tsnet.Server; unit tests substitute them to drive every
// Start() exit (Up failure, no cert domains, LocalClient
// failure, partial listener bind) without a tailnet. They are
// not a configuration surface: nothing outside tests assigns
// them, and each default is the direct upstream call.
var (
	serverUp = func(ctx context.Context, srv *tsnet.Server) error {
		_, err := srv.Up(ctx)
		return err
	}
	serverCertDomains = func(srv *tsnet.Server) []string {
		return srv.CertDomains()
	}
	serverLocalClient = func(srv *tsnet.Server) (*local.Client, error) {
		return srv.LocalClient()
	}
	serverListen = func(srv *tsnet.Server, addr string) (net.Listener, error) {
		return srv.Listen("tcp", addr)
	}
	serverClose = func(srv *tsnet.Server) error {
		return srv.Close()
	}
	serverTailscaleIPs = func(srv *tsnet.Server) (netip.Addr, netip.Addr) {
		return srv.TailscaleIPs()
	}
)

// recordAuthURL captures the interactive login URL from a
// UserLogf line for the phone-UI dialog. Generation-guarded: a
// stale server logging after Stop/restart must not repopulate a
// dead login URL as current.
func recordAuthURL(gen int64, msg string) {
	i := strings.Index(msg, "https://login.tailscale.com/")
	if i < 0 {
		return
	}
	mu.Lock()
	if gen == certGeneration {
		authURL = strings.Fields(msg[i:])[0]
	}
	mu.Unlock()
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
	// Past validation and the already-running checks: this is a
	// real attempt. Monotonic, never reset (see startAttempts).
	startAttempts++
	failedStage = ""
	// A fresh attempt must not present the previous attempt's
	// login URL or error as current while it is starting.
	authURL = ""
	lastErr = ""
	// Enter state_dir inside this lock: unlocking first would
	// let Status observe starting=true with the previous
	// attempt's stage and a live elapsed computed from its
	// stageStartedAt.
	startupStage = "state_dir"
	stageStartedAt = time.Now().UnixMilli()
	stageElapsedMs = 0
	mu.Unlock()
	defer func() {
		mu.Lock()
		starting = false
		mu.Unlock()
	}()
	if err := os.MkdirAll(stateDir, 0o700); err != nil {
		err = fmt.Errorf("tsnetmobile: state dir: %w", err)
		recordStageFailure(gen, "state_dir", err)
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
			observeLogLine(gen, fmt.Sprintf(format, args...))
		},
		UserLogf: func(format string, args ...any) {
			// Surface the interactive login URL as a diagnostic only;
			// enrollment is by auth key entered on the phone.
			msg := fmt.Sprintf(format, args...)
			recordAuthURL(gen, msg)
			appendLog(msg)
		},
	}
	setStage(gen, "control_plane")
	ctx, cancel := context.WithTimeout(context.Background(), upTimeout)
	defer cancel()
	upErr := serverUp(ctx, srv)
	// Drop our copy of the auth key as soon as enrollment has been
	// attempted. (Upstream's control client retains its own copy in
	// memory for re-login; a one-off key is consumed/expired by then,
	// which is why enrollment must never use a reusable key.)
	srv.AuthKey = ""
	if upErr != nil {
		_ = serverClose(srv)
		err := fmt.Errorf("tsnetmobile: up: %w", upErr)
		// Attribute to netmap if Logf observed the transition
		// before Up failed, else control_plane.
		stage := currentStage(gen)
		if stage == "" {
			stage = "control_plane"
		}
		recordStageFailure(gen, stage, err)
		return err
	}
	n := &node{srv: srv, sem: make(chan struct{}, maxConcurrentConns), done: make(chan struct{}), gen: gen}
	// Own TLS listener instead of srv.ListenTLS: identical wire
	// behaviour (LocalClient.CertPair per handshake), but the
	// GetCertificate error is recorded for Status instead of only
	// surfacing to the client as TLSV1_ALERT_INTERNAL_ERROR.
	setStage(gen, "cert_tls")
	if len(serverCertDomains(srv)) == 0 {
		_ = serverClose(srv)
		err := errors.New("tsnetmobile: no cert domains: enable MagicDNS and HTTPS certificates in the Tailscale admin console")
		recordStageFailure(gen, "cert_tls", err)
		setPrewarmState(gen, "no_domains")
		return err
	}
	lc, err := serverLocalClient(srv)
	if err != nil {
		_ = serverClose(srv)
		err = fmt.Errorf("tsnetmobile: local client: %w", err)
		recordStageFailure(gen, "cert_tls", err)
		return err
	}
	tlsConfig := &tls.Config{
		MinVersion: tls.VersionTLS12,
		GetCertificate: func(hello *tls.ClientHelloInfo) (*tls.Certificate, error) {
			domains := serverCertDomains(srv)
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
	setStage(gen, "proxy_bind")
	for _, p := range []struct{ tlsPort, loopbackPort int64 }{
		{mcpTLSPort, mcpPort},
		{wsTLSPort, wsPort},
	} {
		raw, err := serverListen(srv, fmt.Sprintf(":%d", p.tlsPort))
		if err != nil {
			// Partial bind: close every listener already bound
			// (and the server) so a failed start leaves nothing
			// accepting on the tailnet.
			_ = n.close()
			err = fmt.Errorf("tsnetmobile: listen tls :%d: %w", p.tlsPort, err)
			recordStageFailure(gen, "proxy_bind", err)
			return err
		}
		ln := tls.NewListener(raw, tlsConfig)
		n.listeners = append(n.listeners, ln)
		go n.acceptLoop(ln, int(p.loopbackPort), p.tlsPort == mcpTLSPort)
	}
	mu.Lock()
	current = n
	lastErr = ""
	authURL = ""
	if gen == certGeneration {
		// Freeze the final stage's duration, then enter
		// "running" (stageStartedAt moves to now; the frozen
		// elapsed is what Status reports until the next
		// attempt, per the stageElapsedMs contract).
		if stageStartedAt > 0 {
			stageElapsedMs = time.Now().UnixMilli() - stageStartedAt
			if stageElapsedMs < 0 {
				stageElapsedMs = 0
			}
		}
		startupStage = "running"
		stageStartedAt = time.Now().UnixMilli()
		failedStage = ""
	}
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
	// The login URL dies with the node; presenting it after Stop
	// would offer a dead enrollment link as current. lastErr is
	// retained with failedStage for post-mortem reads and cleared
	// when the next attempt starts.
	authURL = ""
	if startupStage == "running" {
		// A stopped node is not in the running stage; a failed
		// stage is retained for post-mortem reads. startAttempts
		// is monotonic and never reset here.
		startupStage = ""
	}
	mu.Unlock()
	if n == nil {
		return nil
	}
	return n.close()
}

// track registers an established connection for teardown.
// It returns false when the node is already closing; the
// caller must then close the connection and stop.
func (n *node) track(conn net.Conn) bool {
	n.connsMu.Lock()
	defer n.connsMu.Unlock()
	if n.closed {
		return false
	}
	if n.conns == nil {
		n.conns = make(map[net.Conn]struct{})
	}
	n.conns[conn] = struct{}{}
	return true
}

func (n *node) untrack(conn net.Conn) {
	n.connsMu.Lock()
	delete(n.conns, conn)
	n.connsMu.Unlock()
}

// close is idempotent: partial-bind failure and Stop can both
// reach it, and a second close(done) would panic.
func (n *node) close() error {
	var err error
	n.closeOnce.Do(func() {
		n.connsMu.Lock()
		n.closed = true
		conns := make([]net.Conn, 0, len(n.conns))
		for conn := range n.conns {
			conns = append(conns, conn)
		}
		n.conns = nil
		n.connsMu.Unlock()
		close(n.done)
		for _, ln := range n.listeners {
			_ = ln.Close()
		}
		for _, conn := range conns {
			_ = conn.Close()
		}
		err = serverClose(n.srv)
	})
	return err
}

func (n *node) acceptLoop(ln net.Listener, loopbackPort int, isHttpPort bool) {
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
		if !n.track(conn) {
			_ = conn.Close() // node closing: never splice
			continue
		}
		select {
		case n.sem <- struct{}{}:
			go func() {
				defer func() { <-n.sem }()
				defer n.untrack(conn)
				n.proxy(conn, loopbackPort, isHttpPort)
			}()
		default:
			n.untrack(conn)
			_ = conn.Close() // at capacity: refuse rather than queue unbounded
		}
	}
}

// proxy splices a tailnet TLS connection (already decrypted by
// ListenTLS) to the Kotlin listener on loopback. Bearer-token auth stays
// in Kotlin, unchanged; plaintext exists only on 127.0.0.1.
func (n *node) proxy(client net.Conn, loopbackPort int, isHttpPort bool) {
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
		if isHttpPort {
			// MCP/HTTP port only: answer with a parseable 503
			// JSON body so the connector can classify this as
			// pre-dispatch (nothing reached the backend; safe
			// to retry) instead of an ambiguous empty reply.
			// The WebSocket port (8443) never gets HTTP JSON:
			// a wss client cannot parse it, raw close is the
			// honest signal there.
			writeBackendUnavailable(client)
		}
		return
	}
	defer upstream.Close()
	if !n.track(upstream) {
		return // node stopped mid-dial; defers close both sides
	}
	defer n.untrack(upstream)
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

const backendUnavailableBody = `{"error":"mcp_backend_unreachable","stage":"proxy_dial"}`

// writeBackendUnavailable best-effort drains whatever request
// bytes already arrived (bounded, short deadline, so a client
// that has not sent yet cannot stall a connection slot), then
// writes the 503 JSON response and half-closes. The caller
// closes the connection.
//
// Residual risk (spec-pinned bound, T2-2 review N-4): a client
// that already sent a request body larger than the 4 KiB drain
// leaves unread bytes in the socket; the caller's deferred
// Close after half-close can then RST and destroy the 503 in
// flight, so a large MCP POST may still see an ambiguous reset
// instead of the pre-dispatch classification. Raising the drain
// bound is a T2-5 decision.
func writeBackendUnavailable(client net.Conn) {
	_ = client.SetReadDeadline(time.Now().Add(100 * time.Millisecond))
	_, _ = io.Copy(io.Discard, io.LimitReader(client, 4096))
	_ = client.SetReadDeadline(time.Time{})
	_ = client.SetWriteDeadline(time.Now().Add(2 * time.Second))
	_, _ = fmt.Fprintf(client,
		"HTTP/1.1 503 Service Unavailable\r\n"+
			"Content-Type: application/json; charset=utf-8\r\n"+
			"Content-Length: %d\r\n"+
			"Connection: close\r\n"+
			"Retry-After: 1\r\n"+
			"Cache-Control: no-store\r\n"+
			"\r\n%s",
		len(backendUnavailableBody), backendUnavailableBody)
	halfClose(client)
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
	domains := serverCertDomains(n.srv)
	if len(domains) == 0 {
		setPrewarmState(n.gen, "no_domains")
		appendCertLog("prewarm: no cert domains")
		return
	}
	setPrewarmState(n.gen, "running")
	lc, err := serverLocalClient(n.srv)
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
	CertReady          bool   `json:"certReady"`
	CertError          string `json:"certError,omitempty"`
	CertErrorAt        int64  `json:"certErrorAt,omitempty"`
	CertAttempts       int64  `json:"certAttempts,omitempty"`
	PrewarmState       string `json:"prewarmState,omitempty"`
	HandshakeErrors    int64  `json:"handshakeErrors,omitempty"`
	LastHandshakeError string `json:"lastHandshakeError,omitempty"`
	LastHandshakeAt    int64  `json:"lastHandshakeAt,omitempty"`
	BackendErrors      int64  `json:"backendErrors,omitempty"`
	LastBackendError   string `json:"lastBackendError,omitempty"`
	LastBackendAt      int64  `json:"lastBackendAt,omitempty"`
	ProxiedConns       int64  `json:"proxiedConns,omitempty"`
	// Startup stage diagnostics (B9): startupStage is the
	// current/last stage, failedStage the stage the last failed
	// attempt died in, stageElapsedMs live while starting and
	// frozen on exit, startAttempts monotonic per process.
	StartupStage   string   `json:"startupStage,omitempty"`
	FailedStage    string   `json:"failedStage,omitempty"`
	StageElapsedMs int64    `json:"stageElapsedMs,omitempty"`
	StartAttempts  int64    `json:"startAttempts,omitempty"`
	LogsTruncated  bool     `json:"logsTruncated,omitempty"`
	Logs           []string `json:"logs,omitempty"`
}

// Status returns a JSON snapshot for the settings screen and diagnostics.
// It never includes the auth key or node key, and never blocks behind an
// in-flight Start: shared fields are copied under mu, then the server is
// queried unlocked.
func Status() string {
	mu.Lock()
	if starting && stageStartedAt > 0 {
		// Live elapsed in the current stage; frozen value is
		// used once starting exits.
		if elapsed := time.Now().UnixMilli() - stageStartedAt; elapsed > stageElapsedMs {
			stageElapsedMs = elapsed
		}
	}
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
		StartupStage:       startupStage,
		FailedStage:        failedStage,
		StageElapsedMs:     stageElapsedMs,
		StartAttempts:      startAttempts,
		LogsTruncated:      logsTruncated,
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
		st.CertDomains = serverCertDomains(n.srv)
		if len(st.CertDomains) > 0 {
			st.FQDN = st.CertDomains[0]
		}
		ip4, ip6 := serverTailscaleIPs(n.srv)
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

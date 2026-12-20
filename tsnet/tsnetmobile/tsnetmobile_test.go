package tsnetmobile

import (
	"bufio"
	"context"
	"crypto/rand"
	"crypto/rsa"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/json"
	"io"
	"math/big"
	"net"
	"net/http"
	"net/netip"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"
	"unicode/utf8"

	"tailscale.com/client/local"
	"tailscale.com/tsnet"
)

func TestValidateStartArgs(t *testing.T) {
	tags, err := validateStartArgs("/state", "frecency", "tag:frecency, tag:phone", 19002, 19001)
	if err != nil || len(tags) != 2 {
		t.Fatalf("valid args rejected: tags=%v err=%v", tags, err)
	}
	for _, tc := range []struct {
		name                 string
		stateDir, host, tags string
		mcpPort, wsPort      int64
	}{
		{"no state dir", "", "frecency", "tag:frecency", 19002, 19001},
		{"no hostname", "/state", "", "tag:frecency", 19002, 19001},
		{"untagged", "/state", "frecency", "", 19002, 19001},
		{"bare tag", "/state", "frecency", "frecency", 19002, 19001},
		{"empty tag name", "/state", "frecency", "tag:", 19002, 19001},
		{"port zero", "/state", "frecency", "tag:frecency", 0, 19001},
		{"port too large", "/state", "frecency", "tag:frecency", 19002, 65536},
		{"ports equal", "/state", "frecency", "tag:frecency", 19001, 19001},
	} {
		if _, err := validateStartArgs(tc.stateDir, tc.host, tc.tags, tc.mcpPort, tc.wsPort); err == nil {
			t.Errorf("%s: accepted, want error", tc.name)
		}
	}
}

// Status is called from the Android UI thread; it must return while a
// start is in flight instead of blocking behind Up.
func TestStatusDoesNotBlockWhileStarting(t *testing.T) {
	mu.Lock()
	starting = true
	hostname = "frecency"
	mu.Unlock()
	defer func() {
		mu.Lock()
		starting = false
		hostname = ""
		mu.Unlock()
	}()
	done := make(chan string, 1)
	go func() { done <- Status() }()
	select {
	case raw := <-done:
		var st status
		if err := json.Unmarshal([]byte(raw), &st); err != nil {
			t.Fatalf("status JSON: %v", err)
		}
		if !st.Starting || st.Running || st.Hostname != "frecency" {
			t.Fatalf("unexpected status: %+v", st)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("Status blocked while starting")
	}
	if err := Stop(); err == nil || !strings.Contains(err.Error(), "start in progress") {
		t.Fatalf("Stop during start = %v, want start-in-progress error", err)
	}
}

func TestAppendLogStripsAuthURLAndBoundsRing(t *testing.T) {
	resetStateForTest()
	appendLog("login at https://login.tailscale.com/a/secret-token now")
	appendLog("plain line")
	mu.Lock()
	joined := strings.Join(logRing, "\n")
	mu.Unlock()
	if strings.Contains(joined, "secret-token") || strings.Contains(joined, "login.tailscale.com") {
		t.Fatalf("auth URL leaked into log ring: %q", joined)
	}
	if !strings.Contains(joined, "[auth-url]") {
		t.Fatalf("auth URL marker missing: %q", joined)
	}
	for i := 0; i < maxLogLines+50; i++ {
		appendLog("line")
	}
	mu.Lock()
	defer mu.Unlock()
	if len(logRing) != maxLogLines {
		t.Fatalf("ring len = %d, want %d", len(logRing), maxLogLines)
	}
}

func TestRecordCertResult(t *testing.T) {
	mu.Lock()
	gen := resetCertStateLocked()
	mu.Unlock()
	recordCertResult(errString("cert fetch denied"), gen)
	mu.Lock()
	if certReady || certError != "cert fetch denied" || certAttempts != 1 || certErrorAt == 0 {
		t.Fatalf("after failure: ready=%v err=%q attempts=%d at=%d", certReady, certError, certAttempts, certErrorAt)
	}
	mu.Unlock()
	recordCertResult(nil, gen)
	mu.Lock()
	if !certReady || certError != "" || certAttempts != 2 {
		t.Fatalf("after success: ready=%v err=%q attempts=%d", certReady, certError, certAttempts)
	}
	mu.Unlock()
	// A later failure clears certReady: healthy must not lie.
	recordCertResult(errString("cert expired"), gen)
	mu.Lock()
	if certReady || certError != "cert expired" || certAttempts != 3 {
		t.Fatalf("after second failure: ready=%v err=%q attempts=%d", certReady, certError, certAttempts)
	}
	mu.Unlock()
	// Reset (Start/Stop) clears everything and stale-generation
	// results from the previous run are ignored.
	recordCertResult(nil, gen)
	mu.Lock()
	gen2 := resetCertStateLocked()
	if certReady || certError != "" || certAttempts != 0 || prewarmState != "" || handshakeErrors != 0 {
		t.Fatalf("after reset: ready=%v err=%q attempts=%d prewarm=%q handshake=%d",
			certReady, certError, certAttempts, prewarmState, handshakeErrors)
	}
	mu.Unlock()
	recordCertResult(nil, gen) // stale
	recordHandshakeError(errString("stale"), gen)
	setPrewarmState(gen, "ok")
	mu.Lock()
	defer mu.Unlock()
	if certReady || certAttempts != 0 || handshakeErrors != 0 || prewarmState != "" {
		t.Fatalf("stale generation recorded: ready=%v attempts=%d handshake=%d prewarm=%q",
			certReady, certAttempts, handshakeErrors, prewarmState)
	}
	_ = gen2
}

type errString string

func (e errString) Error() string { return string(e) }

func TestSNIMatchesDomains(t *testing.T) {
	domains := []string{"frecency.tail1234.ts.net"}
	for name, want := range map[string]bool{
		"frecency.tail1234.ts.net": true,
		"frecency":                 true, // bare label, expanded upstream
		"FRECENCY.TAIL1234.TS.NET": true, // SNI case is preserved by clients
		"FrEcEnCy":                 true,
		"other.tail1234.ts.net":    false,
		"evil.example.com":         false,
		"":                         false,
	} {
		if got := sniMatchesDomains(name, domains); got != want {
			t.Errorf("sniMatchesDomains(%q) = %v, want %v", name, got, want)
		}
	}
}

func TestIsRateLimited(t *testing.T) {
	if isRateLimited(nil) || isRateLimited(errString("connection refused")) {
		t.Fatal("non-rate-limit error classified as rate limited")
	}
	for _, msg := range []string{
		"429 Too Many Requests", "rate limit exceeded",
		"acme: too many requests", "RetryAfter: 3600",
	} {
		if !isRateLimited(errString(msg)) {
			t.Errorf("%q not classified rate limited", msg)
		}
	}
}

func TestCertLogPinned(t *testing.T) {
	resetStateForTest()
	appendCertLog("cert fetch failed: boom")
	for i := 0; i < maxLogLines+50; i++ {
		appendLog("chatty")
	}
	mu.Lock()
	logs := pinnedLogsLocked()
	mu.Unlock()
	found := false
	for _, line := range logs {
		if strings.Contains(line, "cert fetch failed: boom") {
			found = true
		}
	}
	if !found {
		t.Fatal("cert line evicted from pinned logs")
	}
	if len(logs) > maxLogLines {
		t.Fatalf("pinned logs len %d > %d", len(logs), maxLogLines)
	}
}

func TestAppendCertLogStripsAndTruncatesLikeAppendLog(t *testing.T) {
	resetStateForTest()
	appendCertLog("cert failed https://login.tailscale.com/a/secret-token now " + strings.Repeat("x", 2000))
	mu.Lock()
	defer mu.Unlock()
	if len(certLog) != 1 || len(logRing) != 1 {
		t.Fatalf("ring sizes cert=%d log=%d", len(certLog), len(logRing))
	}
	for _, line := range []string{certLog[0], logRing[0]} {
		if strings.Contains(line, "secret-token") || strings.Contains(line, "login.tailscale.com") {
			t.Fatalf("auth URL leaked: %q", line)
		}
		if !strings.Contains(line, "[auth-url]") {
			t.Fatalf("auth URL marker missing: %q", line)
		}
		// Timestamp prefix is inside the cap: stored line is
		// strictly <= maxLogLineLen bytes.
		if len(line) > maxLogLineLen {
			t.Fatalf("line not truncated: %d chars", len(line))
		}
	}
	if certLog[0] != logRing[0] {
		t.Fatalf("pinned line differs from ring line: %q vs %q", certLog[0], logRing[0])
	}
}

func TestProxySplicesToLoopbackBackend(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	go func() {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		defer c.Close()
		buf := make([]byte, 4)
		if _, err := io.ReadFull(c, buf); err == nil {
			_, _ = c.Write(append([]byte("echo:"), buf...))
		}
	}()
	mu.Lock()
	gen := resetCertStateLocked()
	mu.Unlock()
	n := &node{done: make(chan struct{}), gen: gen}
	client, server := net.Pipe()
	go n.proxy(server, ln.Addr().(*net.TCPAddr).Port, true)
	_ = client.SetDeadline(time.Now().Add(5 * time.Second))
	if _, err := client.Write([]byte("ping")); err != nil {
		t.Fatal(err)
	}
	buf := make([]byte, 9)
	if _, err := io.ReadFull(client, buf); err != nil {
		t.Fatalf("read echo: %v", err)
	}
	if string(buf) != "echo:ping" {
		t.Fatalf("echo = %q", buf)
	}
	_ = client.Close()
	mu.Lock()
	defer mu.Unlock()
	if proxiedConns != 1 {
		t.Fatalf("proxiedConns = %d, want 1", proxiedConns)
	}
}

func TestProxyBackendDialFailureRecorded(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	port := ln.Addr().(*net.TCPAddr).Port
	_ = ln.Close() // nothing listening: dial refused
	mu.Lock()
	gen := resetCertStateLocked()
	mu.Unlock()
	n := &node{done: make(chan struct{}), gen: gen}
	client, server := net.Pipe()
	defer client.Close()
	n.proxy(server, port, false)
	mu.Lock()
	defer mu.Unlock()
	if backendErrors != 1 || !strings.Contains(lastBackendError, "backend dial") {
		t.Fatalf("backendErrors=%d last=%q", backendErrors, lastBackendError)
	}
}

// resetStateForTest isolates the package-global diagnostic state
// between tests. Production code never resets startAttempts;
// tests do, to assert exact counts.
func resetStateForTest() {
	mu.Lock()
	defer mu.Unlock()
	current = nil
	starting = false
	lastErr = ""
	authURL = ""
	hostname = ""
	startupStage = ""
	failedStage = ""
	stageStartedAt = 0
	stageElapsedMs = 0
	startAttempts = 0
	logRing = nil
	logRingBytes = 0
	logsTruncated = false
	certLog = nil
	certLogBytes = 0
	resetCertStateLocked()
}

func stageSnapshot() (startup, failed string, attempts, elapsed int64) {
	mu.Lock()
	defer mu.Unlock()
	return startupStage, failedStage, startAttempts, stageElapsedMs
}

// stubServerSeams replaces the tsnet.Server operation seams for
// one test and restores them (and the env Start mutates) after.
func stubServerSeams(t *testing.T) {
	t.Helper()
	origUp, origDomains := serverUp, serverCertDomains
	origLocal, origListen, origClose := serverLocalClient, serverListen, serverClose
	origIPs := serverTailscaleIPs
	home, tmpdir := os.Getenv("HOME"), os.Getenv("TMPDIR")
	t.Cleanup(func() {
		serverUp, serverCertDomains = origUp, origDomains
		serverLocalClient, serverListen, serverClose = origLocal, origListen, origClose
		serverTailscaleIPs = origIPs
		_ = os.Setenv("HOME", home)
		_ = os.Setenv("TMPDIR", tmpdir)
	})
	serverClose = func(*tsnet.Server) error { return nil }
	serverTailscaleIPs = func(*tsnet.Server) (netip.Addr, netip.Addr) {
		return netip.Addr{}, netip.Addr{}
	}
}

func startArgs(dir string) (string, string, string, string, int64, int64) {
	return dir, "frecency", "", "tag:frecency", 19002, 19001
}

func TestStartValidationAndAlreadyRunningDoNotCountAttempts(t *testing.T) {
	resetStateForTest()
	if err := Start("", "frecency", "", "tag:frecency", 19002, 19001); err == nil {
		t.Fatal("invalid args accepted")
	}
	mu.Lock()
	current = &node{done: make(chan struct{})}
	mu.Unlock()
	if err := Start(startArgs(t.TempDir())); err == nil ||
		!strings.Contains(err.Error(), "already running") {
		t.Fatalf("already running: %v", err)
	}
	mu.Lock()
	current = nil
	starting = true
	mu.Unlock()
	if err := Start(startArgs(t.TempDir())); err == nil ||
		!strings.Contains(err.Error(), "already in progress") {
		t.Fatalf("already starting: %v", err)
	}
	mu.Lock()
	starting = false
	mu.Unlock()
	if _, _, attempts, _ := stageSnapshot(); attempts != 0 {
		t.Fatalf("startAttempts = %d, want 0 (no real attempt made)", attempts)
	}
}

func TestStartStateDirFailureRecordsStage(t *testing.T) {
	resetStateForTest()
	stubServerSeams(t)
	file := filepath.Join(t.TempDir(), "file")
	if err := os.WriteFile(file, []byte("x"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := Start(startArgs(filepath.Join(file, "sub"))); err == nil {
		t.Fatal("state dir under a file accepted")
	}
	startup, failed, attempts, _ := stageSnapshot()
	if startup != "state_dir" || failed != "state_dir" || attempts != 1 {
		t.Fatalf("stage=%q failed=%q attempts=%d", startup, failed, attempts)
	}
}

func TestStartUpFailureStages(t *testing.T) {
	for _, tc := range []struct {
		name      string
		observe   bool
		wantStage string
	}{
		{"control plane", false, "control_plane"},
		{"netmap observed", true, "netmap"},
	} {
		t.Run(tc.name, func(t *testing.T) {
			resetStateForTest()
			stubServerSeams(t)
			serverUp = func(context.Context, *tsnet.Server) error {
				if tc.observe {
					mu.Lock()
					gen := certGeneration
					mu.Unlock()
					observeLogLine(gen, "Switching ipn state Starting -> Running")
				}
				return errString("control unreachable")
			}
			if err := Start(startArgs(t.TempDir())); err == nil {
				t.Fatal("up failure accepted")
			}
			_, failed, attempts, _ := stageSnapshot()
			if failed != tc.wantStage || attempts != 1 {
				t.Fatalf("failed=%q attempts=%d, want %q/1", failed, attempts, tc.wantStage)
			}
		})
	}
}

func TestStartCertTLSFailures(t *testing.T) {
	resetStateForTest()
	stubServerSeams(t)
	serverUp = func(context.Context, *tsnet.Server) error { return nil }
	serverCertDomains = func(*tsnet.Server) []string { return nil }
	if err := Start(startArgs(t.TempDir())); err == nil ||
		!strings.Contains(err.Error(), "no cert domains") {
		t.Fatalf("no domains: %v", err)
	}
	if _, failed, _, _ := stageSnapshot(); failed != "cert_tls" {
		t.Fatalf("failed=%q, want cert_tls", failed)
	}
	mu.Lock()
	prewarm := prewarmState
	mu.Unlock()
	if prewarm != "no_domains" {
		t.Fatalf("prewarmState=%q, want no_domains", prewarm)
	}

	resetStateForTest()
	serverCertDomains = func(*tsnet.Server) []string {
		return []string{"frecency.tail1234.ts.net"}
	}
	serverLocalClient = func(*tsnet.Server) (*local.Client, error) {
		return nil, errString("localapi down")
	}
	if err := Start(startArgs(t.TempDir())); err == nil {
		t.Fatal("local client failure accepted")
	}
	if _, failed, attempts, _ := stageSnapshot(); failed != "cert_tls" || attempts != 1 {
		t.Fatalf("failed=%q attempts=%d", failed, attempts)
	}
}

func TestStartProxyBindPartialFailureClosesBoundListener(t *testing.T) {
	resetStateForTest()
	stubServerSeams(t)
	serverUp = func(context.Context, *tsnet.Server) error { return nil }
	serverCertDomains = func(*tsnet.Server) []string {
		return []string{"frecency.tail1234.ts.net"}
	}
	serverLocalClient = func(*tsnet.Server) (*local.Client, error) {
		return &local.Client{}, nil
	}
	var first net.Listener
	calls := 0
	serverListen = func(_ *tsnet.Server, _ string) (net.Listener, error) {
		calls++
		if calls == 2 {
			return nil, errString("address in use")
		}
		ln, err := net.Listen("tcp", "127.0.0.1:0")
		first = ln
		return ln, err
	}
	if err := Start(startArgs(t.TempDir())); err == nil {
		t.Fatal("second listen failure accepted")
	}
	if _, failed, _, _ := stageSnapshot(); failed != "proxy_bind" {
		t.Fatalf("failed=%q, want proxy_bind", failed)
	}
	mu.Lock()
	running := current != nil
	mu.Unlock()
	if running {
		t.Fatal("current set after partial bind failure")
	}
	// The first listener must be closed, not left accepting.
	_ = first.(*net.TCPListener).SetDeadline(time.Now().Add(time.Second))
	if _, err := first.Accept(); err == nil {
		t.Fatal("first listener still accepting after partial bind failure")
	}
}

func TestStartSuccessRunningStageAndMonotonicAttempts(t *testing.T) {
	resetStateForTest()
	stubServerSeams(t)
	serverUp = func(context.Context, *tsnet.Server) error { return nil }
	serverCertDomains = func(*tsnet.Server) []string {
		return []string{"frecency.tail1234.ts.net"}
	}
	var localCalls atomic.Int64
	serverLocalClient = func(*tsnet.Server) (*local.Client, error) {
		if localCalls.Add(1) > 1 {
			// prewarmCert's call: fail cleanly instead of
			// CertPair on an empty client.
			return nil, errString("prewarm stub")
		}
		return &local.Client{}, nil
	}
	serverListen = func(_ *tsnet.Server, _ string) (net.Listener, error) {
		return net.Listen("tcp", "127.0.0.1:0")
	}
	dir := t.TempDir()
	if err := Start(startArgs(dir)); err != nil {
		t.Fatalf("start: %v", err)
	}
	startup, failed, attempts, _ := stageSnapshot()
	if startup != "running" || failed != "" || attempts != 1 {
		t.Fatalf("stage=%q failed=%q attempts=%d", startup, failed, attempts)
	}
	var st status
	if err := json.Unmarshal([]byte(Status()), &st); err != nil {
		t.Fatal(err)
	}
	if st.StartupStage != "running" || st.StartAttempts != 1 {
		t.Fatalf("status stage=%q attempts=%d", st.StartupStage, st.StartAttempts)
	}
	// Let the prewarm goroutine finish before Stop/next attempt
	// resets state under it (Stop clears prewarmState).
	waitPrewarmDone(t)
	if err := Stop(); err != nil {
		t.Fatalf("stop: %v", err)
	}
	startup, _, attempts, _ = stageSnapshot()
	if startup != "" || attempts != 1 {
		t.Fatalf("after stop stage=%q attempts=%d (attempts must not reset)", startup, attempts)
	}
	localCalls.Store(0)
	if err := Start(startArgs(dir)); err != nil {
		t.Fatalf("restart: %v", err)
	}
	if _, _, attempts, _ := stageSnapshot(); attempts != 2 {
		t.Fatalf("attempts=%d, want monotonic 2", attempts)
	}
	waitPrewarmDone(t)
	if err := Stop(); err != nil {
		t.Fatalf("stop 2: %v", err)
	}
}

func waitPrewarmDone(t *testing.T) {
	t.Helper()
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		mu.Lock()
		state := prewarmState
		mu.Unlock()
		if state == "failed" || state == "ok" || state == "no_domains" {
			return
		}
		time.Sleep(5 * time.Millisecond)
	}
	t.Fatal("prewarm goroutine did not finish")
}

func TestObserveLogLineOnlyAdvancesFromControlPlane(t *testing.T) {
	resetStateForTest()
	mu.Lock()
	gen := resetCertStateLocked()
	mu.Unlock()
	setStage(gen, "cert_tls")
	observeLogLine(gen, "netmap: got new netmap")
	if stage := currentStage(gen); stage != "cert_tls" {
		t.Fatalf("stage regressed to %q", stage)
	}
	observeLogLine(gen+1, "Switching ipn state Starting -> Running")
	if stage := currentStage(gen); stage != "cert_tls" {
		t.Fatalf("stale generation moved stage to %q", stage)
	}
	setStage(gen, "control_plane")
	observeLogLine(gen, "netmap: got new netmap")
	if stage := currentStage(gen); stage != "netmap" {
		t.Fatalf("stage=%q, want netmap", stage)
	}
}

// N-2: a stale server's UserLogf must not repopulate authURL
// after Stop/restart; only the current generation may set it.
func TestRecordAuthURLGenerationGuard(t *testing.T) {
	resetStateForTest()
	mu.Lock()
	gen := resetCertStateLocked()
	mu.Unlock()
	recordAuthURL(gen, "login at https://login.tailscale.com/a/current now")
	mu.Lock()
	got := authURL
	mu.Unlock()
	if got != "https://login.tailscale.com/a/current" {
		t.Fatalf("authURL = %q, want current generation URL", got)
	}
	// Stop clears the (now dead) login URL but retains lastErr
	// with failedStage for post-mortem reads.
	mu.Lock()
	lastErr = "previous failure"
	failedStage = "control_plane"
	mu.Unlock()
	if err := Stop(); err != nil {
		t.Fatalf("stop: %v", err)
	}
	mu.Lock()
	if authURL != "" || lastErr != "previous failure" || failedStage != "control_plane" {
		t.Fatalf("after stop authURL=%q lastErr=%q failed=%q", authURL, lastErr, failedStage)
	}
	mu.Unlock()
	// The stopped generation is stale now: its late log line
	// must not resurrect the URL.
	recordAuthURL(gen, "login at https://login.tailscale.com/a/stale now")
	mu.Lock()
	defer mu.Unlock()
	if authURL != "" {
		t.Fatalf("stale generation repopulated authURL: %q", authURL)
	}
}

// N-1/N-2: a fresh attempt enters state_dir and clears the
// previous attempt's authURL/lastErr atomically with starting,
// so Status during the attempt never shows the old stage/error.
func TestStartClearsStaleAuthURLAndError(t *testing.T) {
	resetStateForTest()
	stubServerSeams(t)
	mu.Lock()
	authURL = "https://login.tailscale.com/a/previous"
	lastErr = "previous failure"
	startupStage = "running"
	stageStartedAt = time.Now().Add(-time.Hour).UnixMilli()
	mu.Unlock()
	var seenStage, seenAuthURL, seenLastErr string
	var seenElapsed int64
	serverUp = func(context.Context, *tsnet.Server) error {
		var st status
		if err := json.Unmarshal([]byte(Status()), &st); err != nil {
			return err
		}
		seenStage, seenAuthURL, seenLastErr = st.StartupStage, st.AuthURL, st.LastError
		seenElapsed = st.StageElapsedMs
		return errString("control unreachable")
	}
	if err := Start(startArgs(t.TempDir())); err == nil {
		t.Fatal("up failure accepted")
	}
	if seenStage != "control_plane" || seenAuthURL != "" || seenLastErr != "" {
		t.Fatalf("during start stage=%q authURL=%q lastErr=%q", seenStage, seenAuthURL, seenLastErr)
	}
	if seenElapsed < 0 || seenElapsed > 60_000 {
		t.Fatalf("stageElapsedMs during start = %d, want fresh-stage elapsed", seenElapsed)
	}
}

func TestSanitizeLogLineRedactsAllOccurrences(t *testing.T) {
	line := sanitizeLogLine(
		"a https://login.tailscale.com/a/one b https://login.tailscale.com/a/two " +
			"tskey-auth-aaa tskey-api-bbb Bearer tok123 Bearer tok456")
	for _, secret := range []string{"one", "two", "tskey-auth", "tskey-api", "tok123", "tok456"} {
		if strings.Contains(line, secret) {
			t.Fatalf("secret %q survived: %q", secret, line)
		}
	}
	if strings.Count(line, "[auth-url]") != 2 ||
		strings.Count(line, "[tskey-redacted]") != 2 ||
		strings.Count(line, "Bearer [redacted]") != 2 {
		t.Fatalf("not all occurrences redacted: %q", line)
	}
}

func TestSanitizeLogLineRedactionShapes(t *testing.T) {
	jwt := "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.signaturepart"
	// Every probe from the T2-2 review (B-2): compound keys,
	// single quotes, Bearer colon, Digest params, and the tail
	// of a quoted spaced password all leaked through the old
	// \b(token|...) pattern into the stored ring.
	for name, tc := range map[string]struct {
		in      string
		secrets []string
	}{
		"quoted json":    {`{"token": "jsonsecret", "ok": true}`, []string{"jsonsecret"}},
		"query token":    {"GET /x?token=querysecret&y=1 HTTP/1.1", []string{"querysecret"}},
		"query secret":   {"GET /x?a=1&secret=querysecret2 HTTP/1.1", []string{"querysecret2"}},
		"jwt":            {"auth " + jwt + " end", []string{jwt}},
		"key=value":      {"password=hunter2secret api_key: keysecret", []string{"hunter2secret", "keysecret"}},
		"authorization":  {"Authorization: Basic basicsecret", []string{"basicsecret"}},
		"access_token":   {"access_token=atsecret1 refresh_token=rtsecret2", []string{"atsecret1", "rtsecret2"}},
		"client_secret":  {"client_secret=cssecret3", []string{"cssecret3"}},
		"authKey":        {"authKey=aksecret4 apiKey: apisecret5", []string{"aksecret4", "apisecret5"}},
		"camel compound": {"accessToken=atsecret6 clientSecret=cssecret7", []string{"atsecret6", "cssecret7"}},
		"query compound": {"GET /cb?access_token=qsecret8&y=1", []string{"qsecret8"}},
		"query auth_tok": {"GET /cb?auth_token=qsecret9&y=1", []string{"qsecret9"}},
		"fragment":       {"https://x/cb#access_token=fsecret10&expires_in=3600", []string{"fsecret10"}},
		"auth whole":     {"auth=authsecret11 key=keysecret12", []string{"authsecret11", "keysecret12"}},
		"x-auth":         {"X-Auth: xauthsecret13", []string{"xauthsecret13"}},
		"private_key":    {"private_key=pksecret14", []string{"pksecret14"}},
		"cookie":         {"cookie=cksecret15", []string{"cksecret15"}},
		"cookie list":    {"Cookie: theme=dark; session=cksecret16", []string{"cksecret16"}},
		"set-cookie":     {"Set-Cookie: session=cksecret17; Path=/; HttpOnly", []string{"cksecret17"}},
		"single quotes":  {`{'token': 'sqsecret18'}`, []string{"sqsecret18"}},
		"bearer colon":   {"Bearer: bearersecret19", []string{"bearersecret19"}},
		"bearer equals":  {"bearer=bearersecret20", []string{"bearersecret20"}},
		"digest": {
			`Authorization: Digest username="u", realm="r", nonce="nsecret21", response="respsecret22"`,
			[]string{"nsecret21", "respsecret22"},
		},
		"spaced password": {
			`{"password": "correct horse"}`,
			[]string{"correct", "horse"},
		},
		"spaced single": {
			"password='correct horse battery'",
			[]string{"correct", "horse", "battery"},
		},
		"unclosed quote": {
			`{"password": "correct horse`,
			[]string{"correct", "horse"},
		},
		"presigned": {
			"https://x/y?X-Amz-Signature=sigsecret23&X-Amz-Credential=credsecret24&ok=1",
			[]string{"sigsecret23", "credsecret24"},
		},
		"proxy auth": {"Proxy-Authorization: Basic proxysecret28", []string{"proxysecret28"}},
		"digest spaces": {
			`Authorization: Digest username="u" response="respsecret29"`,
			[]string{"respsecret29"},
		},
		"env secrets": {
			"AWS_SECRET_ACCESS_KEY=awssecret30 GITHUB_TOKEN=ghsecret31",
			[]string{"awssecret30", "ghsecret31"},
		},
		"header keys": {
			"X-Api-Key: hdrsecret32 csrf_token=csrfsecret33 apikey=apisecret34",
			[]string{"hdrsecret32", "csrfsecret33", "apisecret34"},
		},
		"url userinfo": {"fetch https://user:uipasssecret27@example.com/x", []string{"uipasssecret27"}},
		"suffix keys": {
			"token_value=tvsecret25 passwordHash=phsecret26",
			[]string{"tvsecret25", "phsecret26"},
		},
		// T2-5 residuals from the T2-2 re-review probe.
		"digit suffix": {
			"token2=tok2secret secret1=sec1secret apiKey2=ak2secret oauth2=oauthsecret",
			[]string{"tok2secret", "sec1secret", "ak2secret", "oauthsecret"},
		},
		"array value": {
			`{"tokens": ["arrsecret1", "arrsecret2"]}`,
			[]string{"arrsecret1", "arrsecret2"},
		},
		"bracket key": {
			"token[0]=bracketsecret",
			[]string{"bracketsecret"},
		},
		"unknown auth scheme": {
			"Authorization: Negotiate negsecret",
			[]string{"negsecret"},
		},
		"vocab gaps": {
			"pwd=pwdsecret session=sesssecret session_id=sidsecret otp=otpsecret csrf=csrfsecret verification_code=vcsecret",
			[]string{"pwdsecret", "sesssecret", "sidsecret", "otpsecret", "csrfsecret", "vcsecret"},
		},
	} {
		line := sanitizeLogLine(tc.in)
		for _, secret := range tc.secrets {
			if strings.Contains(line, secret) {
				t.Errorf("%s: secret %q survived: %q", name, secret, line)
			}
		}
	}
	if line := sanitizeLogLine("GET /x?key=querysecret&y=1"); strings.Contains(line, "]]") {
		t.Fatalf("doubled bracket after query redaction: %q", line)
	}
	if line := sanitizeLogLine("GET /x?token=abc&y=1"); !strings.Contains(line, "y=1") {
		t.Fatalf("non-secret query param eaten: %q", line)
	}
	// Innocent keys that merely contain a credential substring
	// must survive: whole-key auth/key and the suffix rule exist
	// for exactly this.
	innocent := "monkey=banana author=alice keyboard=us tokenizer=fast " +
		"secretary=carol sort_key=name authentic=true keynote=speaker"
	if line := sanitizeLogLine(innocent); !strings.Contains(line, innocent) {
		t.Fatalf("innocent keys redacted: %q", line)
	}
}

func TestSanitizeLogLineUTF8SafeTruncation(t *testing.T) {
	line := sanitizeLogLine(strings.Repeat("é", 400))
	if len(line) > maxLogLineLen {
		t.Fatalf("line %d bytes > %d", len(line), maxLogLineLen)
	}
	if !utf8.ValidString(line) {
		t.Fatalf("truncation split UTF-8: %q", line)
	}
	// Timestamp prefix is inside the cap.
	if len(line) < 9 || line[8] != ' ' {
		t.Fatalf("timestamp prefix missing: %q", line[:min(16, len(line))])
	}
}

func TestLogRingByteCapAndCertLogSeparation(t *testing.T) {
	resetStateForTest()
	for i := 0; i < 300; i++ {
		appendLog(strings.Repeat("x", 600))
	}
	mu.Lock()
	if logRingBytes > maxLogRingBytes {
		t.Fatalf("logRingBytes=%d > %d", logRingBytes, maxLogRingBytes)
	}
	if len(logRing) > maxLogLines {
		t.Fatalf("logRing len=%d > %d", len(logRing), maxLogLines)
	}
	if !logsTruncated {
		t.Fatal("logsTruncated not set on eviction")
	}
	ringBytes := logRingBytes
	mu.Unlock()

	resetStateForTest()
	for i := 0; i < 40; i++ {
		appendCertLog(strings.Repeat("y", 600))
	}
	mu.Lock()
	defer mu.Unlock()
	if len(certLog) > maxCertLogLines || certLogBytes > maxCertLogBytes {
		t.Fatalf("certLog len=%d bytes=%d over caps", len(certLog), certLogBytes)
	}
	// Separate accounting: certLogBytes counts only certLog,
	// logRingBytes only logRing (which also holds the cert
	// lines, capped independently).
	sum := 0
	for _, l := range certLog {
		sum += len(l)
	}
	if sum != certLogBytes {
		t.Fatalf("certLogBytes=%d, actual %d", certLogBytes, sum)
	}
	sum = 0
	for _, l := range logRing {
		sum += len(l)
	}
	if sum != logRingBytes || logRingBytes > maxLogRingBytes {
		t.Fatalf("logRingBytes=%d actual=%d", logRingBytes, sum)
	}
	_ = ringBytes
}

func TestLogsClampTailAndTruncatedReset(t *testing.T) {
	resetStateForTest()
	for i := 0; i < 60; i++ {
		appendLog("line")
	}
	var out logsResult
	if err := json.Unmarshal([]byte(Logs(0)), &out); err != nil {
		t.Fatal(err)
	}
	if len(out.Lines) != 50 || !out.Truncated {
		t.Fatalf("default tail lines=%d truncated=%v", len(out.Lines), out.Truncated)
	}
	if err := json.Unmarshal([]byte(Logs(10_000)), &out); err != nil {
		t.Fatal(err)
	}
	if len(out.Lines) != 60 || out.Truncated {
		t.Fatalf("clamped tail lines=%d truncated=%v", len(out.Lines), out.Truncated)
	}
	mu.Lock()
	wantBytes := logRingBytes
	mu.Unlock()
	if out.TotalBytes != wantBytes {
		t.Fatalf("totalBytes=%d, want whole-ring %d", out.TotalBytes, wantBytes)
	}
	// Eviction sets truncated; Stop resets it.
	for i := 0; i < 300; i++ {
		appendLog(strings.Repeat("z", 600))
	}
	if err := json.Unmarshal([]byte(Logs(200)), &out); err != nil {
		t.Fatal(err)
	}
	if !out.Truncated {
		t.Fatal("truncated not reported after eviction")
	}
	if err := Stop(); err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal([]byte(Logs(200)), &out); err != nil {
		t.Fatal(err)
	}
	if out.Truncated {
		t.Fatal("logsTruncated not reset on Stop")
	}
	// Empty ring marshals lines as [], never null, and Logs
	// never carries the auth URL Status keeps for the phone UI.
	resetStateForTest()
	mu.Lock()
	authURL = "https://login.tailscale.com/a/phonesecret"
	mu.Unlock()
	if raw := Logs(50); strings.Contains(raw, "phonesecret") ||
		!strings.Contains(raw, `"lines":[]`) {
		t.Fatalf("Logs leaked authURL or null lines: %s", raw)
	}
	if raw := Status(); !strings.Contains(raw, "phonesecret") {
		t.Fatalf("Status lost phone-UI authURL: %s", raw)
	}
}

// testTLSListener builds a real TLS listener with a self-signed
// cert so the 503 test exercises an actual TLS client parse.
func testTLSListener(t *testing.T) net.Listener {
	t.Helper()
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatal(err)
	}
	tmpl := &x509.Certificate{
		SerialNumber: big.NewInt(1),
		Subject:      pkix.Name{CommonName: "frecency.test"},
		NotBefore:    time.Now().Add(-time.Hour),
		NotAfter:     time.Now().Add(time.Hour),
		DNSNames:     []string{"frecency.test"},
	}
	der, err := x509.CreateCertificate(rand.Reader, tmpl, tmpl, &key.PublicKey, key)
	if err != nil {
		t.Fatal(err)
	}
	ln, err := tls.Listen("tcp", "127.0.0.1:0", &tls.Config{
		Certificates: []tls.Certificate{{Certificate: [][]byte{der}, PrivateKey: key}},
		MinVersion:   tls.VersionTLS12,
	})
	if err != nil {
		t.Fatal(err)
	}
	return ln
}

func closedLoopbackPort(t *testing.T) int {
	t.Helper()
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	port := ln.Addr().(*net.TCPAddr).Port
	_ = ln.Close()
	return port
}

func TestProxyBackend503OnHTTPPortRealTLSClient(t *testing.T) {
	resetStateForTest()
	ln := testTLSListener(t)
	defer ln.Close()
	n := &node{sem: make(chan struct{}, maxConcurrentConns), done: make(chan struct{})}
	mu.Lock()
	n.gen = resetCertStateLocked()
	mu.Unlock()
	defer close(n.done)
	go n.acceptLoop(ln, closedLoopbackPort(t), true)

	conn, err := tls.Dial("tcp", ln.Addr().String(), &tls.Config{
		InsecureSkipVerify: true, // self-signed test cert
		ServerName:         "frecency.test",
		MinVersion:         tls.VersionTLS12,
	})
	if err != nil {
		t.Fatalf("tls dial: %v", err)
	}
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(5 * time.Second))
	if _, err := io.WriteString(conn,
		"POST /mcp HTTP/1.1\r\nHost: frecency.test\r\nContent-Length: 2\r\n\r\n{}"); err != nil {
		t.Fatal(err)
	}
	resp, err := http.ReadResponse(bufio.NewReader(conn), nil)
	if err != nil {
		t.Fatalf("parse 503 response: %v", err)
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusServiceUnavailable {
		t.Fatalf("status=%d body=%s", resp.StatusCode, body)
	}
	if string(body) != backendUnavailableBody {
		t.Fatalf("body=%s, want %s", body, backendUnavailableBody)
	}
	if !resp.Close ||
		resp.Header.Get("Retry-After") != "1" ||
		!strings.Contains(resp.Header.Get("Content-Type"), "application/json") {
		t.Fatalf("headers=%v", resp.Header)
	}
}

func TestProxyBackendFailureOnWSPortIsRawClose(t *testing.T) {
	resetStateForTest()
	ln := testTLSListener(t)
	defer ln.Close()
	n := &node{sem: make(chan struct{}, maxConcurrentConns), done: make(chan struct{})}
	mu.Lock()
	n.gen = resetCertStateLocked()
	mu.Unlock()
	defer close(n.done)
	go n.acceptLoop(ln, closedLoopbackPort(t), false)

	conn, err := tls.Dial("tcp", ln.Addr().String(), &tls.Config{
		InsecureSkipVerify: true, // self-signed test cert
		ServerName:         "frecency.test",
		MinVersion:         tls.VersionTLS12,
	})
	if err != nil {
		t.Fatalf("tls dial: %v", err)
	}
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(5 * time.Second))
	_, _ = io.WriteString(conn, "GET / HTTP/1.1\r\nHost: frecency.test\r\n\r\n")
	buf := make([]byte, 256)
	read, err := conn.Read(buf)
	if read != 0 {
		t.Fatalf("ws port got %d bytes of HTTP JSON: %q", read, buf[:read])
	}
	if err == nil {
		t.Fatal("ws port connection left open after backend failure")
	}
}

// T2-2 review N-5: close() must tear down established proxy
// splices, not only listeners, and must be idempotent.
func TestNodeCloseTearsDownEstablishedSplice(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	backend := make(chan net.Conn, 1)
	go func() {
		c, err := ln.Accept()
		if err == nil {
			backend <- c
		}
	}()
	stubServerSeams(t)
	mu.Lock()
	gen := resetCertStateLocked()
	mu.Unlock()
	n := &node{done: make(chan struct{}), gen: gen, sem: make(chan struct{}, 4)}
	client, server := net.Pipe()
	defer client.Close()
	if !n.track(server) {
		t.Fatal("track refused before close")
	}
	proxyDone := make(chan struct{})
	go func() {
		defer close(proxyDone)
		defer n.untrack(server)
		n.proxy(server, ln.Addr().(*net.TCPAddr).Port, false)
	}()
	var upstream net.Conn
	select {
	case upstream = <-backend:
	case <-time.After(5 * time.Second):
		t.Fatal("backend never accepted the splice")
	}
	defer upstream.Close()
	if err := n.close(); err != nil {
		t.Fatal(err)
	}
	select {
	case <-proxyDone:
	case <-time.After(5 * time.Second):
		t.Fatal("proxy splice survived node close")
	}
	_ = upstream.SetReadDeadline(time.Now().Add(5 * time.Second))
	if _, err := upstream.Read(make([]byte, 1)); err == nil {
		t.Fatal("upstream side still open after node close")
	}
	if err := n.close(); err != nil {
		t.Fatalf("second close: %v", err)
	}
	late, latePeer := net.Pipe()
	defer late.Close()
	defer latePeer.Close()
	if n.track(late) {
		t.Fatal("track accepted after close")
	}
}

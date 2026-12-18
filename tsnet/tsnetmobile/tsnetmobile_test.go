package tsnetmobile

import (
	"encoding/json"
	"strings"
	"testing"
	"time"
)

func TestValidateStartArgs(t *testing.T) {
	tags, err := validateStartArgs("/state", "frecency", "tag:frecency, tag:phone", 19002, 19001)
	if err != nil || len(tags) != 2 {
		t.Fatalf("valid args rejected: tags=%v err=%v", tags, err)
	}
	for _, tc := range []struct {
		name                  string
		stateDir, host, tags  string
		mcpPort, wsPort       int64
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
	mu.Lock()
	logRing = nil
	mu.Unlock()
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
	mu.Lock()
	logRing, certLog = nil, nil
	mu.Unlock()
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
	mu.Lock()
	logRing, certLog = nil, nil
	mu.Unlock()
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
		// Timestamp prefix + space + at most maxLogLineLen.
		if len(line) > len("15:04:05 ")+maxLogLineLen {
			t.Fatalf("line not truncated: %d chars", len(line))
		}
	}
	if certLog[0] != logRing[0] {
		t.Fatalf("pinned line differs from ring line: %q vs %q", certLog[0], logRing[0])
	}
}

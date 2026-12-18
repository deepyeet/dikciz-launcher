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
	certReady, certError, certAttempts = false, "", 0
	mu.Unlock()
	recordCertResult(errString("cert fetch denied"))
	mu.Lock()
	if certReady || certError != "cert fetch denied" || certAttempts != 1 || certErrorAt == 0 {
		t.Fatalf("after failure: ready=%v err=%q attempts=%d at=%d", certReady, certError, certAttempts, certErrorAt)
	}
	mu.Unlock()
	recordCertResult(nil)
	mu.Lock()
	defer mu.Unlock()
	if !certReady || certError != "" || certAttempts != 2 {
		t.Fatalf("after success: ready=%v err=%q attempts=%d", certReady, certError, certAttempts)
	}
}

type errString string

func (e errString) Error() string { return string(e) }

func TestSNIMatchesDomains(t *testing.T) {
	domains := []string{"frecency.tail1234.ts.net"}
	for name, want := range map[string]bool{
		"frecency.tail1234.ts.net": true,
		"frecency":                 true, // bare label, expanded upstream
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

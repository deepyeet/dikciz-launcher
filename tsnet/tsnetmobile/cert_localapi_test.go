package tsnetmobile

import (
	"net/http"
	"net/http/httptest"
	"testing"

	"tailscale.com/ipn/ipnlocal"
	"tailscale.com/ipn/localapi"
)

func TestServeCertDeniedWithoutPermit(t *testing.T) {
	h := &localapi.Handler{}
	for _, tc := range []struct {
		name string
		fn   func(*localapi.Handler, http.ResponseWriter, *http.Request)
		path string
	}{
		{"cert", serveCert, "/localapi/v0/cert/example.tailnet.ts.net"},
		{"cert-status", serveCertStatus, "/localapi/v0/cert-status/example.tailnet.ts.net"},
	} {
		rec := httptest.NewRecorder()
		tc.fn(h, rec, httptest.NewRequest(http.MethodPost, tc.path, nil))
		if rec.Code != http.StatusForbidden {
			t.Errorf("%s: got %d, want 403", tc.name, rec.Code)
		}
	}
}

func TestServeCertBadRequests(t *testing.T) {
	h := &localapi.Handler{PermitWrite: true, PermitRead: true}
	for _, tc := range []struct {
		name string
		fn   func(*localapi.Handler, http.ResponseWriter, *http.Request)
		path string
		want int
	}{
		{"bad min_validity", serveCert, "/localapi/v0/cert/example.tailnet.ts.net?min_validity=bogus", http.StatusBadRequest},
		{"wrong prefix", serveCert, "/localapi/v0/other/example.tailnet.ts.net", http.StatusInternalServerError},
		{"status wrong prefix", serveCertStatus, "/localapi/v0/other/example.tailnet.ts.net", http.StatusInternalServerError},
	} {
		rec := httptest.NewRecorder()
		tc.fn(h, rec, httptest.NewRequest(http.MethodPost, tc.path, nil))
		if rec.Code != tc.want {
			t.Errorf("%s: got %d, want %d", tc.name, rec.Code, tc.want)
		}
	}
}

func TestServeKeyPairTypes(t *testing.T) {
	pair := &ipnlocal.TLSCertKeyPair{CertPEM: []byte("CERT"), KeyPEM: []byte("KEY")}
	for typ, want := range map[string]string{
		"": "CERT", "crt": "CERT", "cert": "CERT", "key": "KEY", "pair": "KEYCERT",
	} {
		rec := httptest.NewRecorder()
		serveKeyPair(rec, httptest.NewRequest(http.MethodGet, "/?type="+typ, nil), pair)
		if rec.Code != http.StatusOK || rec.Body.String() != want {
			t.Errorf("type=%q: got %d %q, want 200 %q", typ, rec.Code, rec.Body.String(), want)
		}
	}
	rec := httptest.NewRecorder()
	serveKeyPair(rec, httptest.NewRequest(http.MethodGet, "/?type=bogus", nil), pair)
	if rec.Code != http.StatusBadRequest {
		t.Errorf("bogus type: got %d, want 400", rec.Code)
	}
}

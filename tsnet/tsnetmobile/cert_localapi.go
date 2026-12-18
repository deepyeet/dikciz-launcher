package tsnetmobile

import (
	"encoding/json"
	"errors"
	"fmt"
	"maps"
	"net/http"
	"strings"
	"time"

	"tailscale.com/ipn/ipnlocal"
	"tailscale.com/ipn/localapi"
	"tailscale.com/tsweb"
)

// Upstream tailscale excludes ipn/localapi/cert.go on GOOS=android
// (//go:build !ios && !android && !js && !ts_omit_acme), so the
// cert/ and cert-status/ localapi routes are never registered in an
// Android tsnet build and LocalClient.CertPair fails with
// "404 Not Found: 404 page not found" (tailscale/tailscale#18245).
// The ACME feature itself (feature/acme, linked by tsnet) is present
// on Android; only the localapi route registration is missing.
// registerCertLocalAPI re-registers the same handlers upstream
// cert.go registers on other platforms, backed by the exported
// Handler.LocalBackend(). It is called only from the android-tagged
// init in cert_localapi_android.go so non-Android builds keep using
// upstream's registration and never double-register.
func registerCertLocalAPI() {
	// Register panics on duplicates and has no lookup API. If
	// upstream fixes #18245 and registers these routes on Android
	// itself, its init runs first and ours must yield, not crash
	// the library at load.
	for _, route := range []struct {
		name string
		fn   localapi.LocalAPIHandler
	}{
		{"cert/", serveCert},
		{"cert-status/", serveCertStatus},
	} {
		func() {
			defer func() { _ = recover() }()
			localapi.Register(route.name, route.fn)
		}()
	}
}

func serveCertStatus(h *localapi.Handler, w http.ResponseWriter, r *http.Request) {
	if !h.PermitRead {
		http.Error(w, "cert status access denied", http.StatusForbidden)
		return
	}
	domain, ok := strings.CutPrefix(r.URL.Path, "/localapi/v0/cert-status/")
	if !ok {
		http.Error(w, "internal handler config wired wrong", http.StatusInternalServerError)
		return
	}
	info, err := h.LocalBackend().CertStatus(domain)
	if err != nil {
		http.Error(w, err.Error(), http.StatusInternalServerError)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	_ = json.NewEncoder(w).Encode(info)
}

func serveCert(h *localapi.Handler, w http.ResponseWriter, r *http.Request) {
	if !h.PermitWrite && !h.PermitCert {
		http.Error(w, "cert access denied", http.StatusForbidden)
		return
	}
	domain, ok := strings.CutPrefix(r.URL.Path, "/localapi/v0/cert/")
	if !ok {
		http.Error(w, "internal handler config wired wrong", http.StatusInternalServerError)
		return
	}
	var minValidity time.Duration
	if s := r.URL.Query().Get("min_validity"); s != "" {
		var err error
		minValidity, err = time.ParseDuration(s)
		if err != nil {
			http.Error(w, fmt.Sprintf("invalid validity parameter: %v", err), http.StatusBadRequest)
			return
		}
	}
	pair, err := h.LocalBackend().GetCertPEMWithValidity(r.Context(), domain, minValidity)
	if err != nil {
		if hs, ok := errors.AsType[tsweb.HTTPStatuser](err); ok {
			resp := hs.HTTPStatus()
			maps.Copy(w.Header(), resp.Header)
			http.Error(w, resp.Msg, resp.Code)
			return
		}
		http.Error(w, fmt.Sprint(err), http.StatusInternalServerError)
		return
	}
	serveKeyPair(w, r, pair)
}

func serveKeyPair(w http.ResponseWriter, r *http.Request, p *ipnlocal.TLSCertKeyPair) {
	w.Header().Set("Content-Type", "text/plain")
	switch r.URL.Query().Get("type") {
	case "", "crt", "cert":
		_, _ = w.Write(p.CertPEM)
	case "key":
		_, _ = w.Write(p.KeyPEM)
	case "pair":
		_, _ = w.Write(p.KeyPEM)
		_, _ = w.Write(p.CertPEM)
	default:
		http.Error(w, `invalid type; want "cert" (default), "key", or "pair"`, http.StatusBadRequest)
	}
}

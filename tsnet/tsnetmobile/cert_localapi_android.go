//go:build android

package tsnetmobile

// On Android upstream never registers the cert localapi routes
// (see cert_localapi.go); do it here, before any tsnet.Server is
// constructed, so LocalClient.CertPair can reach the ACME feature.
func init() {
	registerCertLocalAPI()
}

// The complete Shizuku user-service surface (design §8.1, R8).
// Exactly these methods exist: no generic shell, no generic
// binder, no argv escape. Every method re-validates its arguments
// against the closed allowlists server-side and returns a bounded
// JSON string: {"ok":true,...} or {"ok":false,"error":...}.
package org.fossify.home.dikciz;

interface IDikcizPrivilegedService {
    int version() = 1;
    String appState(String packageName, String action) = 2;
    String permission(String packageName, String permission, String action) = 3;
    String appops(String packageName, String op, String mode) = 4;
    String role(String role, String packageName) = 5;
    String setting(String settingId, String storedValue) = 6;
    String readState(String kind, String packageName, String subTarget) = 7;
    void destroy() = 16777114;
}

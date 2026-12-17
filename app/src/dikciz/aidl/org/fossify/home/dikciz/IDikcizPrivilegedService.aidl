// The complete Shizuku user-service surface (design §8.1, R8).
// Exactly these methods exist: no generic shell, no generic
// binder, no argv escape. Every method re-validates its arguments
// against the closed allowlists server-side and returns a bounded
// JSON string: {"ok":true,...} or {"ok":false,"error":...}.
package org.fossify.home.dikciz;

interface IDikcizPrivilegedService {
    int version();
    String appState(String packageName, String action);
    String permission(String packageName, String permission, String action);
    String appops(String packageName, String op, String mode);
    String role(String role, String packageName);
    String setting(String settingId, String storedValue);
    String readState(String kind, String packageName, String subTarget);
    void destroy() = 16777114;
}

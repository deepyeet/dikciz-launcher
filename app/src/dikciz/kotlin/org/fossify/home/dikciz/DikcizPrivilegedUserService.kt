package org.fossify.home.dikciz

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Shizuku user service (design §8.1, R8): a stateless
 * shell-uid (or, only with the owner's separate phone opt-in,
 * root) process exposing exactly the [IDikcizPrivilegedService]
 * allowlist. There is no generic shell, no generic binder and no
 * argv surface here; hidden system services are reached by
 * reflection inside this process only, never from the app
 * process, and every argument is re-validated server-side
 * against the same closed allowlists the client checks
 * ([DikcizPrivilegedAllowlist]), so a compromised or buggy
 * client cannot widen the facade.
 *
 * The calling UID must be Frecency's own app UID (learned from
 * the Context Shizuku constructs this service with); any other
 * caller is refused. The process holds no state between calls,
 * is started on bridge enable and killed on disable/revoke by
 * the client, and exits on the AIDL destroy transaction.
 *
 * Enrolment, caps, confirmations and dormant-grant suspension
 * live client-side in private state; this service enforces the
 * allowlist floor (critical/own-package refusals included) even
 * if the client were bypassed.
 */
public class DikcizPrivilegedUserService : IDikcizPrivilegedService.Stub {
    private val context: Context?
    private val appUid: Int
    private val appPackage: String

    public constructor() {
        context = null
        appUid = -1
        appPackage = ""
    }

    public constructor(context: Context) {
        this.context = context
        appUid = context.applicationInfo.uid
        appPackage = context.packageName
    }

    override fun version(): Int = SERVICE_VERSION

    override fun destroy() {
        Process.killProcess(Process.myPid())
    }

    private fun guard(): String? {
        val uid = Process.myUid()
        if (uid != SHELL_UID && uid != ROOT_UID) {
            return "user service is not running as shell or root"
        }
        if (appUid <= 0 || context == null) {
            return "user service has no app context"
        }
        if (Binder.getCallingUid() != appUid) {
            return "calling uid is not the Frecency app uid"
        }
        return null
    }

    private fun failure(error: String, message: String): String =
        JSONObject().put("ok", false).put("error", error)
            .put("message", message.take(300)).toString()

    private fun guarded(block: () -> JSONObject): String {
        guard()?.let { return failure("privileged_server_refused", it) }
        return try {
            block().put("ok", true).toString()
        } catch (exception: PrivilegedFailure) {
            failure(exception.code, exception.message ?: exception.code)
        } catch (exception: Exception) {
            // Bounded, honest, no stack traces across the binder.
            val cause = generateSequence<Throwable>(exception) { it.cause }
                .last()
            failure(
                "privileged_server_error",
                cause.javaClass.simpleName + ": " +
                    (cause.message ?: "operation failed"),
            )
        }
    }

    private class PrivilegedFailure(
        val code: String,
        message: String,
    ) : Exception(message)

    private fun invalid(message: String): Nothing =
        throw PrivilegedFailure("privileged_invalid_argument", message)

    private fun requirePackage(packageName: String) {
        if (!DikcizBridges.isPackageName(packageName)) {
            invalid("packageName is invalid")
        }
        if (DikcizPrivilegedAllowlist.isOwnPackage(packageName) ||
            packageName == appPackage
        ) {
            // Confused-deputy / self-escalation floor: privileged
            // operations on Frecency itself are phone-only full
            // stop and never cross this facade.
            throw PrivilegedFailure(
                DikcizPrivileged.ERROR_SELF,
                "privileged operations on Frecency itself are refused",
            )
        }
    }

    private fun requireNotCritical(packageName: String, what: String) {
        if (DikcizPrivilegedAllowlist.isCriticalPackage(packageName)) {
            throw PrivilegedFailure(
                DikcizPrivileged.ERROR_CRITICAL,
                "$packageName is a critical package; $what is refused",
            )
        }
    }

    private val userId: Int get() = appUid / 100_000

    override fun appState(packageName: String, action: String): String =
        guarded {
            requirePackage(packageName)
            if (action !in DikcizPrivilegedAllowlist.APP_STATE_ACTIONS) {
                invalid("action must be one of " +
                    DikcizPrivilegedAllowlist.APP_STATE_ACTIONS.sorted())
            }
            if (action != "enable") {
                requireNotCritical(packageName, action)
            }
            when (action) {
                "disable", "enable" -> {
                    val state = if (action == "disable") {
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    } else {
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    }
                    invokeSystem(
                        "package", "android.content.pm.IPackageManager",
                        "setApplicationEnabledSetting",
                        arrayOf(
                            String::class.java,
                            Int::class.javaPrimitiveType!!,
                            Int::class.javaPrimitiveType!!,
                            Int::class.javaPrimitiveType!!,
                            String::class.java,
                        ),
                        arrayOf(packageName, state, 0, userId, appPackage),
                    )
                }
                "forceStop" -> invokeSystem(
                    "activity", "android.app.IActivityManager",
                    "forceStopPackage",
                    arrayOf(
                        String::class.java,
                        Int::class.javaPrimitiveType!!,
                    ),
                    arrayOf(packageName, userId),
                )
                "clearData" -> clearData(packageName)
            }
            packageStateJson(packageName).put("action", action)
        }

    private fun clearData(packageName: String) {
        val observerClass = Class.forName(
            "android.content.pm.IPackageDataObserver",
        )
        val latch = CountDownLatch(1)
        var succeeded = false
        // The system marshals the observer by asBinder() and
        // transacts back on it; a null binder would lose the
        // completion callback, so hand it a real Binder that
        // parses onRemoveCompleted(String, boolean).
        val observerBinder = CallbackBinder(
            "android.content.pm.IPackageDataObserver",
        ) { _, data ->
            runCatching {
                data.enforceInterface(
                    "android.content.pm.IPackageDataObserver",
                )
                data.readString()
                succeeded = data.readInt() != 0
            }
            latch.countDown()
            true
        }
        val observer = Proxy.newProxyInstance(
            observerClass.classLoader,
            arrayOf(observerClass, IBinder::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "onRemoveCompleted" -> {
                    succeeded = arguments?.getOrNull(1) == true
                    latch.countDown()
                    null
                }
                "asBinder" -> observerBinder
                else -> defaultReturn(method)
            }
        }
        val attempts = listOf(
            Triple(
                "package", "android.content.pm.IPackageManager",
                "clearApplicationUserData",
            ),
            Triple(
                "activity", "android.app.IActivityManager",
                "clearApplicationUserData",
            ),
        )
        var lastFailure: Exception? = null
        for ((service, interfaceName, methodName) in attempts) {
            try {
                invokeSystem(
                    service, interfaceName, methodName,
                    arrayOf(
                        String::class.java, observerClass,
                        Int::class.javaPrimitiveType!!,
                    ),
                    arrayOf(packageName, observer, userId),
                )
                lastFailure = null
                break
            } catch (exception: Exception) {
                lastFailure = exception
            }
        }
        lastFailure?.let { throw it }
        if (!latch.await(20, TimeUnit.SECONDS)) {
            throw PrivilegedFailure(
                "privileged_server_error",
                "clearData did not complete within 20 seconds",
            )
        }
        if (!succeeded) {
            throw PrivilegedFailure(
                "privileged_server_error",
                "clearData was refused by the system",
            )
        }
    }

    override fun permission(
        packageName: String,
        permission: String,
        action: String,
    ): String = guarded {
        requirePackage(packageName)
        requireNotCritical(packageName, "permission $action")
        if (action !in DikcizPrivilegedAllowlist.PERMISSION_ACTIONS) {
            invalid("action must be grant or revoke")
        }
        if (!DikcizPrivileged.isPermissionName(permission)) {
            invalid("permission is invalid")
        }
        requireRuntimePermissionDeclared(packageName, permission)
        val method = if (action == "grant") {
            "grantRuntimePermission"
        } else {
            "revokeRuntimePermission"
        }
        invokeSystem(
            "package", "android.content.pm.IPackageManager", method,
            arrayOf(
                String::class.java, String::class.java,
                Int::class.javaPrimitiveType!!,
            ),
            arrayOf(packageName, permission, userId),
        )
        permissionStateJson(packageName, permission).put("action", action)
    }

    private fun requireRuntimePermissionDeclared(
        packageName: String,
        permission: String,
    ) {
        val manager = context!!.packageManager
        val info = try {
            manager.getPackageInfo(
                packageName, PackageManager.GET_PERMISSIONS,
            )
        } catch (exception: PackageManager.NameNotFoundException) {
            invalid("package is not installed: $packageName")
        }
        if (permission !in (info.requestedPermissions?.toList()
                ?: emptyList())
        ) {
            invalid("$packageName does not declare $permission")
        }
        val permissionInfo = try {
            manager.getPermissionInfo(permission, 0)
        } catch (exception: PackageManager.NameNotFoundException) {
            invalid("unknown permission: $permission")
        }
        @Suppress("DEPRECATION")
        val protection = permissionInfo.protectionLevel and
            android.content.pm.PermissionInfo.PROTECTION_MASK_BASE
        if (protection !=
            android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
        ) {
            invalid("$permission is not a runtime permission")
        }
    }

    override fun appops(
        packageName: String,
        op: String,
        mode: String,
    ): String = guarded {
        requirePackage(packageName)
        requireNotCritical(packageName, "appops")
        val opString = DikcizPrivilegedAllowlist.APPOPS[op]
            ?: invalid("op must be one of " +
                DikcizPrivilegedAllowlist.APPOPS.keys.sorted())
        val modeValue = DikcizPrivilegedAllowlist.APPOP_MODES[mode]
            ?: invalid("mode must be one of " +
                DikcizPrivilegedAllowlist.APPOP_MODES.keys.sorted())
        val uid = packageUid(packageName)
        val code = opCode(opString)
        invokeSystem(
            "appops", "com.android.internal.app.IAppOpsService",
            "setMode",
            arrayOf(
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                String::class.java,
                Int::class.javaPrimitiveType!!,
            ),
            arrayOf(code, uid, packageName, modeValue),
        )
        appopsStateJson(packageName, op).put("action", "setMode")
    }

    override fun role(role: String, packageName: String): String =
        guarded {
            requirePackage(packageName)
            requireNotCritical(packageName, "role assignment")
            val roleName = DikcizPrivilegedAllowlist.ROLES[role]
                ?: invalid("role must be one of " +
                    DikcizPrivilegedAllowlist.ROLES.keys.sorted())
            addRoleHolder(roleName, packageName)
            roleStateJson(role)
        }

    private fun addRoleHolder(roleName: String, packageName: String) {
        val service = systemService(
            "role", "android.app.role.IRoleManager",
        )
        val candidates = service.javaClass.methods.filter {
            it.name == "addRoleHolderAsUser"
        }
        if (candidates.isEmpty()) {
            throw PrivilegedFailure(
                "privileged_server_error",
                "role service has no addRoleHolderAsUser on this " +
                    "Android version",
            )
        }
        var lastFailure: Exception? = null
        for (method in candidates) {
            val latch = CountDownLatch(1)
            var callbackFailed: String? = null
            var hasCallback = false
            val arguments = arrayOfNulls<Any>(method.parameterTypes.size)
            var strings = 0
            var buildable = true
            for ((index, type) in method.parameterTypes.withIndex()) {
                arguments[index] = when {
                    type == String::class.java -> when (strings++) {
                        0 -> roleName
                        1 -> packageName
                        else -> appPackage
                    }
                    type == Int::class.javaPrimitiveType -> 0
                    type == UserHandle::class.java ->
                        userHandle(userId)
                    type.isInterface -> {
                        hasCallback = true
                        // IRoleManagerCallback: onSuccess() /
                        // onFailure(String). Distinguish by payload
                        // presence, not assumed transaction order.
                        val callbackBinder = CallbackBinder(type.name) {
                                _, data ->
                            runCatching {
                                data.enforceInterface(type.name)
                                if (data.dataAvail() > 0) {
                                    callbackFailed = data.readString()
                                }
                            }
                            latch.countDown()
                            true
                        }
                        Proxy.newProxyInstance(
                            type.classLoader, arrayOf(type, IBinder::class.java),
                        ) { _, callbackMethod, callbackArguments ->
                            when (callbackMethod.name) {
                                "onSuccess" -> latch.countDown()
                                "onFailure" -> {
                                    callbackFailed =
                                        callbackArguments?.firstOrNull()
                                            ?.toString()
                                    latch.countDown()
                                }
                            }
                            if (callbackMethod.name == "asBinder") {
                                callbackBinder
                            } else {
                                defaultReturn(callbackMethod)
                            }
                        }
                    }
                    else -> {
                        buildable = false
                        null
                    }
                }
            }
            if (!buildable) continue
            try {
                method.invoke(service, *arguments)
                if (hasCallback &&
                    !latch.await(10, TimeUnit.SECONDS)
                ) {
                    throw PrivilegedFailure(
                        "privileged_server_error",
                        "role assignment did not complete",
                    )
                }
                callbackFailed?.let {
                    throw PrivilegedFailure(
                        "privileged_server_error",
                        "role assignment failed: $it",
                    )
                }
                return
            } catch (exception: Exception) {
                lastFailure = exception
            }
        }
        throw lastFailure ?: PrivilegedFailure(
            "privileged_server_error", "role assignment failed",
        )
    }

    override fun setting(settingId: String, storedValue: String): String =
        guarded {
            val spec = DikcizPrivilegedAllowlist.SETTINGS[settingId]
                ?: invalid("settingId must be one of " +
                    DikcizPrivilegedAllowlist.SETTINGS.keys.sorted())
            // Re-validate the typed value server-side: the stored
            // string must be the canonical form of a valid value.
            val typed = DikcizPrivilegedAllowlist
                .settingValueFromStored(settingId, storedValue)
            val error = DikcizPrivilegedAllowlist
                .validateSettingValue(settingId, typed)
            if (error != null ||
                DikcizPrivilegedAllowlist
                    .settingStoredValue(settingId, typed) != storedValue
            ) {
                invalid(error ?: "value is not canonical for $settingId")
            }
            val resolver = context!!.contentResolver
            val written = when (spec.namespace) {
                "global" -> Settings.Global.putString(
                    resolver, spec.key, storedValue,
                )
                else -> Settings.Secure.putString(
                    resolver, spec.key, storedValue,
                )
            }
            if (!written) {
                throw PrivilegedFailure(
                    "privileged_server_error",
                    "settings provider refused $settingId",
                )
            }
            settingStateJson(settingId)
        }

    override fun readState(
        kind: String,
        packageName: String,
        subTarget: String,
    ): String = guarded {
        when (kind) {
            "package" -> {
                requirePackage(packageName)
                packageStateJson(packageName)
            }
            "permission" -> {
                requirePackage(packageName)
                if (!DikcizPrivileged.isPermissionName(subTarget)) {
                    invalid("permission is invalid")
                }
                permissionStateJson(packageName, subTarget)
            }
            "appops" -> {
                requirePackage(packageName)
                if (subTarget !in DikcizPrivilegedAllowlist.APPOPS) {
                    invalid("op is not allowlisted")
                }
                appopsStateJson(packageName, subTarget)
            }
            "role" -> {
                if (subTarget !in DikcizPrivilegedAllowlist.ROLES) {
                    invalid("role is not allowlisted")
                }
                roleStateJson(subTarget)
            }
            "setting" -> {
                if (subTarget !in DikcizPrivilegedAllowlist.SETTINGS) {
                    invalid("settingId is not allowlisted")
                }
                settingStateJson(subTarget)
            }
            else -> invalid("kind must be package, permission, " +
                "appops, role or setting")
        }
    }

    private fun packageStateJson(packageName: String): JSONObject {
        val manager = context!!.packageManager
        val info = try {
            manager.getApplicationInfo(packageName, 0)
        } catch (exception: PackageManager.NameNotFoundException) {
            invalid("package is not installed: $packageName")
        }
        return JSONObject()
            .put("packageName", packageName)
            .put("enabled", info.enabled)
            .put(
                "enabledSetting",
                manager.getApplicationEnabledSetting(packageName),
            )
            .put("uid", info.uid)
    }

    private fun permissionStateJson(
        packageName: String,
        permission: String,
    ): JSONObject = JSONObject()
        .put("packageName", packageName)
        .put("permission", permission)
        .put(
            "granted",
            context!!.packageManager.checkPermission(
                permission, packageName,
            ) == PackageManager.PERMISSION_GRANTED,
        )

    private fun appopsStateJson(
        packageName: String,
        op: String,
    ): JSONObject {
        val opString = DikcizPrivilegedAllowlist.APPOPS.getValue(op)
        val uid = packageUid(packageName)
        val code = opCode(opString)
        val mode = invokeSystem(
            "appops", "com.android.internal.app.IAppOpsService",
            "checkOperation",
            arrayOf(
                Int::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,
                String::class.java,
            ),
            arrayOf(code, uid, packageName),
        ) as? Int
        val modeName = DikcizPrivilegedAllowlist.APPOP_MODES.entries
            .firstOrNull { it.value == mode }?.key ?: "unknown"
        return JSONObject()
            .put("packageName", packageName)
            .put("op", op)
            .put("mode", modeName)
            .put("modeValue", mode ?: JSONObject.NULL)
    }

    private fun roleStateJson(role: String): JSONObject {
        val roleName = DikcizPrivilegedAllowlist.ROLES.getValue(role)
        val holders = roleHolders(roleName)
        return JSONObject()
            .put("role", role)
            .put("holders", JSONArray(holders))
    }

    /** UserHandle.of is @SystemApi; reflect, else current user. */
    private fun userHandle(userId: Int): UserHandle = try {
        UserHandle::class.java
            .getMethod("of", Int::class.javaPrimitiveType)
            .invoke(null, userId) as UserHandle
    } catch (exception: Exception) {
        android.os.Process.myUserHandle()
    }

    private fun roleHolders(roleName: String): List<String> {
        // Public RoleManager first; the shell uid may read holders
        // even where an app uid could not.
        try {
            if (android.os.Build.VERSION.SDK_INT < 29) {
                throw IllegalStateException("roles need API 29+")
            }
            val manager = context!!.getSystemService(
                android.app.role.RoleManager::class.java,
            )
            if (manager != null) {
                // getRoleHolders is @SystemApi; reflect in the
                // shell-identity process, fall through on failure.
                val result = manager.javaClass
                    .getMethod("getRoleHolders", String::class.java)
                    .invoke(manager, roleName)
                return (result as? List<*>)
                    ?.mapNotNull { it as? String } ?: emptyList()
            }
        } catch (exception: Exception) {
            // Fall through to the hidden service.
        }
        val result = invokeSystem(
            "role", "android.app.role.IRoleManager",
            "getRoleHoldersAsUser",
            arrayOf(String::class.java, UserHandle::class.java),
            arrayOf(roleName, userHandle(userId)),
        )
        return (result as? List<*>)?.mapNotNull { it as? String }
            ?: emptyList()
    }

    private fun settingStateJson(settingId: String): JSONObject {
        val spec = DikcizPrivilegedAllowlist.SETTINGS.getValue(settingId)
        val resolver = context!!.contentResolver
        val stored = when (spec.namespace) {
            "global" -> Settings.Global.getString(resolver, spec.key)
            else -> Settings.Secure.getString(resolver, spec.key)
        }
        return JSONObject()
            .put("settingId", settingId)
            .put("storedValue", stored ?: JSONObject.NULL)
            .put(
                "value",
                DikcizPrivilegedAllowlist
                    .settingValueFromStored(settingId, stored)
                    ?: JSONObject.NULL,
            )
    }

    private fun packageUid(packageName: String): Int = try {
        context!!.packageManager.getPackageUid(packageName, 0)
    } catch (exception: PackageManager.NameNotFoundException) {
        invalid("package is not installed: $packageName")
    }

    private fun opCode(opString: String): Int {
        // Op integers are not API-stable; resolve by name on the
        // device instead of hardcoding codes.
        val method = Class.forName("android.app.AppOpsManager")
            .getMethod("strOpToOp", String::class.java)
        val code = method.invoke(null, opString) as? Int
        if (code == null || code < 0) {
            throw PrivilegedFailure(
                "privileged_server_error",
                "app-op $opString is unknown on this Android version",
            )
        }
        return code
    }

    private fun systemService(name: String, interfaceName: String): Any {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, name) as? IBinder
            ?: throw PrivilegedFailure(
                "privileged_server_error",
                "system service $name is unavailable",
            )
        val stub = Class.forName("$interfaceName\$Stub")
        return stub.getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)
            ?: throw PrivilegedFailure(
                "privileged_server_error",
                "system service $name has no interface",
            )
    }

    private fun invokeSystem(
        service: String,
        interfaceName: String,
        methodName: String,
        parameterTypes: Array<Class<*>>,
        arguments: Array<Any?>,
    ): Any? {
        val target = systemService(service, interfaceName)
        val method = try {
            target.javaClass.getMethod(methodName, *parameterTypes)
        } catch (exception: NoSuchMethodException) {
            // Some OEM/Android variants add parameters; match by
            // name and arity as a bounded fallback.
            target.javaClass.methods.firstOrNull {
                it.name == methodName &&
                    it.parameterTypes.size == parameterTypes.size
            } ?: throw PrivilegedFailure(
                "privileged_server_error",
                "$methodName is unavailable on this Android version",
            )
        }
        return method.invoke(target, *arguments)
    }

    private fun defaultReturn(method: Method): Any? =
        when (method.returnType) {
            Boolean::class.javaPrimitiveType -> false
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            else -> null
        }

    /** A Binder that parses one hidden-interface callback. */
    private class CallbackBinder(
        private val descriptor: String,
        private val handler: (Int, Parcel) -> Boolean,
    ) : Binder() {
        override fun getInterfaceDescriptor(): String = descriptor

        override fun onTransact(
            code: Int,
            data: Parcel,
            reply: Parcel?,
            flags: Int,
        ): Boolean {
            if (code in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) {
                return handler(code, data)
            }
            return super.onTransact(code, data, reply, flags)
        }
    }

    companion object {
        const val SERVICE_VERSION = 1
        const val SHELL_UID = 2000
        const val ROOT_UID = 0
    }
}

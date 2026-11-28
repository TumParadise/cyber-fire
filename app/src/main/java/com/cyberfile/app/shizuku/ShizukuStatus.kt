package com.cyberfile.app.shizuku

enum class ShizukuStatus {
    NOT_RUNNING,
    UNSUPPORTED_VERSION,
    PERMISSION_REQUIRED,
    /** The user chose "deny and don't ask again". */
    PERMISSION_DENIED,
    READY
}

/**
 * Pure Kotlin so it can be tested on the JVM. The lambdas keep the order of calls:
 * nothing else is asked while the binder is not alive, and permission is not
 * checked on pre-v11 servers.
 */
fun resolveShizukuStatus(
    isBinderAlive: () -> Boolean,
    isPreV11: () -> Boolean,
    isPermissionGranted: () -> Boolean,
    isPermanentlyDenied: () -> Boolean
): ShizukuStatus = when {
    !isBinderAlive() -> ShizukuStatus.NOT_RUNNING
    isPreV11() -> ShizukuStatus.UNSUPPORTED_VERSION
    isPermissionGranted() -> ShizukuStatus.READY
    isPermanentlyDenied() -> ShizukuStatus.PERMISSION_DENIED
    else -> ShizukuStatus.PERMISSION_REQUIRED
}

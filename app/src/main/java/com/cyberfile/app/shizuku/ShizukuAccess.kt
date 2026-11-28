package com.cyberfile.app.shizuku

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Thin wrapper around the Shizuku API. */
object ShizukuAccess {

    private const val REQUEST_CODE = 4101

    /** The service can die between any two calls, which makes the API throw. */
    fun status(): ShizukuStatus = try {
        resolveShizukuStatus(
            isBinderAlive = { Shizuku.pingBinder() },
            isPreV11 = { Shizuku.isPreV11() },
            isPermissionGranted = {
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            },
            isPermanentlyDenied = { Shizuku.shouldShowRequestPermissionRationale() }
        )
    } catch (e: RuntimeException) {
        ShizukuStatus.NOT_RUNNING
    }

    fun requestPermission() {
        if (status() != ShizukuStatus.PERMISSION_REQUIRED) return
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (e: RuntimeException) {
            // Service died after the check; the binder-dead listener updates the UI.
        }
    }

    /**
     * Calls [onChange] now and whenever the service or permission changes.
     * Returns a function that removes the listeners.
     */
    fun observe(onChange: (ShizukuStatus) -> Unit): () -> Unit {
        val received = Shizuku.OnBinderReceivedListener { onChange(status()) }
        val dead = Shizuku.OnBinderDeadListener { onChange(ShizukuStatus.NOT_RUNNING) }
        val result = Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
            if (requestCode == REQUEST_CODE) onChange(status())
        }
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(result)
        onChange(status())
        return {
            Shizuku.removeBinderReceivedListener(received)
            Shizuku.removeBinderDeadListener(dead)
            Shizuku.removeRequestPermissionResultListener(result)
        }
    }
}

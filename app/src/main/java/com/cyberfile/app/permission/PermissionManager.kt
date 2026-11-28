package com.cyberfile.app.permission

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings

/**
 * "All files access" (MANAGE_EXTERNAL_STORAGE): lets the app browse everything on
 * shared storage except Android/data and Android/obb. Requires Android 11+.
 */
object PermissionManager {

    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    /** Opens the system screen where the user flips the "Allow all files access" switch. */
    fun requestAllFilesAccess(context: Context) {
        val appIntent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        val fallbackIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        if (context !is Activity) {
            appIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(appIntent)
        } catch (e: ActivityNotFoundException) {
            context.startActivity(fallbackIntent)
        }
    }
}

package com.cyberfile.app.shizuku

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException

/**
 * Lets another app (a video player, an image viewer) read one file from Android/data or
 * Android/obb without copying it first. The file descriptor comes from the Shizuku user
 * service, so it is a real file: players can seek in it.
 *
 * Not exported. Access is only through a temporary read grant on the Intent that opens the file.
 */
class ShizukuFileProvider : ContentProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun shizukuServiceClient(): ShizukuServiceClient
    }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("Read-only")
        val path = pathOf(uri) ?: throw FileNotFoundException("Path is not allowed")
        // Binding waits for the main thread, so this must never run on it.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw FileNotFoundException("Cannot open on the main thread")
        }
        if (ShizukuAccess.status() != ShizukuStatus.READY) {
            throw FileNotFoundException("Shizuku is not ready")
        }
        val client = EntryPointAccessors.fromApplication(
            requireContext().applicationContext, Dependencies::class.java
        ).shizukuServiceClient()
        return try {
            runBlocking { client.get() }.openRead(path)
        } catch (e: Exception) {
            throw FileNotFoundException(e.message ?: "Cannot open file")
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val path = pathOf(uri) ?: throw FileNotFoundException("Path is not allowed")
        val size = uri.getQueryParameter(PARAM_SIZE)?.toLongOrNull()
        val columns = (projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
            .filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
            .toTypedArray()
        return MatrixCursor(columns, 1).apply {
            addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) path.substringAfterLast('/') else size })
        }
    }

    override fun getType(uri: Uri): String = mimeTypeOf(uri.lastPathSegment.orEmpty())

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException()

    companion object {
        private const val PARAM_SIZE = "size"

        fun authority(context: Context) = "${context.packageName}.shizukufiles"

        /** content://<app>.shizukufiles/storage/emulated/0/Android/data/.../name.mp4?size=123 */
        fun uriFor(context: Context, path: String, sizeBytes: Long): Uri {
            val builder = Uri.Builder().scheme("content").authority(authority(context))
            path.split('/').filter { it.isNotEmpty() }.forEach { builder.appendPath(it) }
            return builder.appendQueryParameter(PARAM_SIZE, sizeBytes.toString()).build()
        }

        fun mimeTypeOf(name: String): String =
            MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"

        /** The service checks the real (canonical) path again; this only rejects obvious misuse early. */
        private fun pathOf(uri: Uri): String? {
            val segments = uri.pathSegments
            if (segments.any { it == "." || it == ".." }) return null
            val path = "/" + segments.joinToString("/")
            return path.takeIf { isAllowedShizukuPath(it) }
        }
    }
}

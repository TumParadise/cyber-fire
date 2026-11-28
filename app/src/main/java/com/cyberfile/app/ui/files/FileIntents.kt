package com.cyberfile.app.ui.files

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import com.cyberfile.app.R
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.shizuku.ShizukuAccess
import com.cyberfile.app.shizuku.ShizukuFileProvider
import com.cyberfile.app.shizuku.ShizukuStatus
import java.io.File

private const val MAX_SHARE_ITEMS = 100

private fun mimeType(name: String): String =
    MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
        ?: "*/*"

private fun contentUri(context: Context, item: FileItem): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(item.path))

private fun Context.toast(messageRes: Int) =
    Toast.makeText(this, messageRes, Toast.LENGTH_LONG).show()

/** Hands the file to another app with temporary, read-only access. */
fun openFile(context: Context, item: FileItem) {
    // Installing needs REQUEST_INSTALL_PACKAGES, which is planned together with the APK features.
    if (item.name.endsWith(".apk", ignoreCase = true)) {
        context.toast(R.string.open_apk_unsupported)
        return
    }
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(contentUri(context, item), mimeType(item.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
    }.onFailure { context.toast(R.string.open_failed) }
}

/** Opens a file from Android/data or Android/obb through Shizuku, without copying it first. */
fun openShizukuFile(context: Context, item: FileItem) {
    if (item.name.endsWith(".apk", ignoreCase = true)) {
        context.toast(R.string.open_apk_unsupported)
        return
    }
    if (ShizukuAccess.status() != ShizukuStatus.READY) {
        context.toast(R.string.shizuku_open_not_ready)
        return
    }
    runCatching {
        val uri = ShizukuFileProvider.uriFor(context, item.location.value, item.sizeBytes)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeType(item.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
    }.onFailure { context.toast(R.string.open_failed) }
}

/** Shares files (not folders) through the system share sheet. */
fun shareFiles(context: Context, items: List<FileItem>) {
    val files = items.filterNot { it.isDirectory }
    if (files.isEmpty()) return
    if (files.size > MAX_SHARE_ITEMS) {
        context.toast(R.string.share_too_many)
        return
    }
    runCatching {
        val uris = ArrayList(files.map { contentUri(context, it) })
        val types = files.map { mimeType(it.name) }.distinct()
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.type = types.singleOrNull() ?: "*/*"
        // ClipData is what carries the read grant for every URI through the chooser.
        val clip = ClipData.newRawUri(null, uris.first())
        uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
        send.clipData = clip
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null))
    }.onFailure { context.toast(R.string.share_failed) }
}

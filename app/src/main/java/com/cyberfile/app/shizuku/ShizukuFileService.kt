package com.cyberfile.app.shizuku

import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Runs in a separate process started by Shizuku with the shell (adb) identity.
 * Read-only on purpose. Shizuku creates it through the no-argument constructor.
 */
class ShizukuFileService : IShizukuFileService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun list(path: String): ParcelFileDescriptor {
        val pipe = ParcelFileDescriptor.createPipe()
        val writeEnd = pipe[1]
        thread(name = "cyberfile-list") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { output ->
                    writeDirectory(path, output)
                }
            } catch (e: Exception) {
                // The app closed the pipe, or listing failed halfway. Without the end
                // marker the app reports an error; the service process stays alive.
            }
        }
        return pipe[0]
    }

    private fun writeDirectory(path: String, output: java.io.OutputStream) {
        val children: Array<File>
        try {
            val directory = File(path).canonicalFile
            if (!isAllowedShizukuPath(directory.path)) {
                DirectoryListingCodec.writeError(output, "Path is not allowed")
                return
            }
            // null means unreadable or not a folder. It must never look like an empty folder.
            children = directory.listFiles() ?: run {
                DirectoryListingCodec.writeError(output, "Cannot read folder")
                return
            }
        } catch (e: Exception) {
            DirectoryListingCodec.writeError(output, e.toString())
            return
        }
        DirectoryListingCodec.writeListing(
            output,
            children.asSequence().map { file ->
                val isDirectory = file.isDirectory
                RemoteEntry(
                    name = file.name,
                    isDirectory = isDirectory,
                    sizeBytes = if (isDirectory) 0L else file.length(),
                    lastModified = file.lastModified()
                )
            }
        )
    }
}

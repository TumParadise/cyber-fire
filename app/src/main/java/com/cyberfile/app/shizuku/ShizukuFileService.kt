package com.cyberfile.app.shizuku

import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Runs in a separate process started by Shizuku with the shell (adb) identity.
 * Read-only on purpose: it lists folders and opens files for reading, nothing else. Shizuku creates it through the no-argument constructor.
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

    /**
     * Only exception types that Binder sends back to the caller are thrown here
     * (SecurityException, IllegalStateException), so the app gets a clear error.
     */
    override fun openRead(path: String): ParcelFileDescriptor {
        val file = try {
            File(path).canonicalFile
        } catch (e: Exception) {
            throw IllegalStateException("Cannot resolve path")
        }
        if (!isAllowedShizukuPath(file.path)) throw SecurityException("Path is not allowed")
        if (!file.isFile) throw IllegalStateException("Not a readable file")
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: Exception) {
            throw IllegalStateException("Cannot open file: ${e.message}")
        }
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

package com.cyberfile.app.data.fileops

import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileOpException
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.shizuku.RemoteEntry
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Read access to a tree that java.io cannot open, such as Android/data through Shizuku. */
interface RemoteFileSource {
    /** Children of [path]. Must throw when the folder cannot be read, never return an empty list instead. */
    @Throws(IOException::class)
    fun list(path: String): List<RemoteEntry>

    @Throws(IOException::class)
    fun openRead(path: String): InputStream
}

/** One top-level entry the user picked to copy out. */
data class RemoteItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val lastModified: Long
)

/**
 * Copies files and folders from a [RemoteFileSource] into normal storage. Never writes to the source.
 *
 * Same safety rules as [FileOperations]: nothing is overwritten, each item is built under a hidden
 * temporary name and renamed only when complete, and an unfinished copy is removed on failure or cancel.
 * [checkCancelled] must throw to abort; that exception is passed through unchanged.
 */
class CopyOutOperations(
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) }
) {

    fun findConflicts(names: List<String>, destinationDir: String): List<String> {
        val destination = File(destinationDir)
        return names.filter { File(destination, it).exists() }
    }

    fun copy(
        sources: List<RemoteItem>,
        destinationDir: String,
        policy: ConflictPolicy,
        source: RemoteFileSource,
        checkCancelled: () -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): OperationResult {
        var succeeded = 0
        var skipped = 0
        val failures = mutableListOf<FileFailure>()
        for (item in sources) {
            checkCancelled()
            onProgress(item.name)
            try {
                if (copyOne(item, File(destinationDir), policy, source, checkCancelled)) succeeded++
                else skipped++
            } catch (e: FileOpException) {
                failures += FileFailure(item.name, e.reason)
            } catch (e: IOException) {
                failures += FileFailure(item.name, FileErrorReason.IO)
            } catch (e: SecurityException) {
                failures += FileFailure(item.name, FileErrorReason.IO)
            }
        }
        return OperationResult(succeeded, skipped, failures)
    }

    /** @return false when the item was skipped. */
    private fun copyOne(
        item: RemoteItem,
        destination: File,
        policy: ConflictPolicy,
        source: RemoteFileSource,
        checkCancelled: () -> Unit
    ): Boolean {
        if (!isSafeName(item.name)) throw FileOpException(FileErrorReason.UNSUPPORTED, item.name)
        if (!destination.isDirectory) throw FileOpException(FileErrorReason.DESTINATION_MISSING, item.name)

        var target = File(destination, item.name)
        if (target.exists()) {
            if (policy == ConflictPolicy.SKIP) return false
            target = freeName(destination, item.name, item.isDirectory)
        }

        val temp = temporaryFile(destination)
        try {
            copyTree(item.path, item.isDirectory, item.lastModified, temp, source, checkCancelled, depth = 0)
            checkCancelled()
            // Re-check right before the final rename: rename can silently replace a file.
            if (target.exists()) {
                if (policy == ConflictPolicy.SKIP) return false
                target = freeName(destination, item.name, item.isDirectory)
            }
            if (!rename(temp, target)) throw FileOpException(FileErrorReason.IO, item.name)
        } finally {
            // Only ever removes our own unfinished copy; after a successful rename it no longer exists.
            if (temp.exists()) temp.deleteRecursively()
        }
        return true
    }

    private fun copyTree(
        path: String,
        isDirectory: Boolean,
        lastModified: Long,
        target: File,
        source: RemoteFileSource,
        checkCancelled: () -> Unit,
        depth: Int
    ) {
        checkCancelled()
        // A link loop inside the source would otherwise recurse forever.
        if (depth > MAX_DEPTH) throw FileOpException(FileErrorReason.UNSUPPORTED, target.name)
        if (isDirectory) {
            val children = source.list(path)
            if (!target.mkdir()) throw IOException("Cannot create ${target.path}")
            for (child in children) {
                if (!isSafeName(child.name)) throw FileOpException(FileErrorReason.UNSUPPORTED, child.name)
                copyTree(
                    path.trimEnd('/') + "/" + child.name,
                    child.isDirectory,
                    child.lastModified,
                    File(target, child.name),
                    source,
                    checkCancelled,
                    depth + 1
                )
            }
        } else {
            source.openRead(path).use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        checkCancelled()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
            }
        }
        if (lastModified > 0) target.setLastModified(lastModified)
    }

    private fun isSafeName(name: String) =
        name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name

    private companion object {
        const val BUFFER_SIZE = 256 * 1024
        const val MAX_DEPTH = 64
    }
}

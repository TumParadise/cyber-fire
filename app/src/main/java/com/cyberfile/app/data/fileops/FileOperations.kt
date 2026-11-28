package com.cyberfile.app.data.fileops

import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileOpException
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.TransferMode
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID

/**
 * Blocking java.io file operations with no Android dependency, so they can be unit tested on the JVM.
 *
 * Safety rules:
 *  - an existing entry is never overwritten or merged into;
 *  - a copy is built under a temporary name and renamed only when complete;
 *  - a move deletes the source only after the whole copy has succeeded.
 *
 * [checkCancelled] must throw to abort. [rename] is replaceable so tests can force the
 * copy-then-delete path that is used when a plain rename is not possible.
 */
class FileOperations(
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) }
) {

    /** Names of sources that would collide with something already in [destinationDir]. */
    fun findConflicts(sources: List<String>, destinationDir: String, mode: TransferMode): List<String> {
        val destination = File(destinationDir)
        return sources.map(::File)
            .filterNot { mode == TransferMode.MOVE && isSameDirectory(it.parentFile, destination) }
            .filter { File(destination, it.name).exists() }
            .map { it.name }
    }

    fun transfer(
        sources: List<String>,
        destinationDir: String,
        mode: TransferMode,
        policy: ConflictPolicy,
        checkCancelled: () -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): OperationResult {
        var succeeded = 0
        var skipped = 0
        val failures = mutableListOf<FileFailure>()
        for (path in sources) {
            checkCancelled()
            val source = File(path)
            onProgress(source.name)
            try {
                if (transferOne(source, File(destinationDir), mode, policy, checkCancelled)) succeeded++
                else skipped++
            } catch (e: FileOpException) {
                failures += FileFailure(source.name, e.reason)
            } catch (e: IOException) {
                failures += FileFailure(source.name, FileErrorReason.IO)
            } catch (e: SecurityException) {
                failures += FileFailure(source.name, FileErrorReason.IO)
            }
        }
        return OperationResult(succeeded, skipped, failures)
    }

    fun delete(
        paths: List<String>,
        checkCancelled: () -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): OperationResult {
        var succeeded = 0
        val failures = mutableListOf<FileFailure>()
        for (path in paths) {
            checkCancelled()
            val file = File(path)
            onProgress(file.name)
            val deleted = try {
                file.exists() && file.deleteRecursively()
            } catch (e: SecurityException) {
                false
            }
            if (deleted) succeeded++
            else failures += FileFailure(
                file.name,
                if (file.exists()) FileErrorReason.IO else FileErrorReason.SOURCE_MISSING
            )
        }
        return OperationResult(succeeded = succeeded, failures = failures)
    }

    fun renameEntry(path: String, newName: String) {
        val source = File(path)
        val name = validName(newName)
        if (!source.exists()) throw FileOpException(FileErrorReason.SOURCE_MISSING, source.name)
        if (name == source.name) return
        val target = File(source.parentFile, name)
        if (name.equals(source.name, ignoreCase = true)) {
            // Case-only change: on case-insensitive storage "target" appears to exist already,
            // so step through a temporary name before checking.
            val temp = temporaryFile(source.parentFile!!)
            if (!rename(source, temp)) throw FileOpException(FileErrorReason.IO, source.name)
            val taken = target.exists()
            if (taken || !rename(temp, target)) {
                rename(temp, source)
                throw FileOpException(
                    if (taken) FileErrorReason.ALREADY_EXISTS else FileErrorReason.IO, name
                )
            }
            return
        }
        if (target.exists()) throw FileOpException(FileErrorReason.ALREADY_EXISTS, name)
        if (!rename(source, target)) throw FileOpException(FileErrorReason.IO, source.name)
    }

    fun createFolder(parentPath: String, name: String) {
        val folderName = validName(name)
        val folder = File(parentPath, folderName)
        if (folder.exists()) throw FileOpException(FileErrorReason.ALREADY_EXISTS, folderName)
        if (!folder.mkdir()) throw FileOpException(FileErrorReason.IO, folderName)
    }

    /** @return false when the item was skipped. */
    private fun transferOne(
        source: File,
        destination: File,
        mode: TransferMode,
        policy: ConflictPolicy,
        checkCancelled: () -> Unit
    ): Boolean {
        if (!source.exists()) fail(FileErrorReason.SOURCE_MISSING, source)
        if (!destination.isDirectory) fail(FileErrorReason.DESTINATION_MISSING, source)
        if (source.isDirectory && isInside(destination, source)) fail(FileErrorReason.INTO_ITSELF, source)
        if (mode == TransferMode.MOVE && isSameDirectory(source.parentFile, destination)) return false

        var target = File(destination, source.name)
        if (target.exists()) {
            if (policy == ConflictPolicy.SKIP) return false
            target = freeName(destination, source.name, source.isDirectory)
        }

        if (mode == TransferMode.MOVE && !target.exists() && rename(source, target)) return true

        val temp = temporaryFile(destination)
        try {
            copyTree(source, temp, checkCancelled)
            checkCancelled()
            // Re-check right before the final rename: rename can silently replace a file.
            if (target.exists()) {
                if (policy == ConflictPolicy.SKIP) return false
                target = freeName(destination, source.name, source.isDirectory)
            }
            if (!rename(temp, target)) fail(FileErrorReason.IO, source)
        } finally {
            // Only ever removes our own unfinished copy; after a successful rename it no longer exists.
            if (temp.exists()) temp.deleteRecursively()
        }

        if (mode == TransferMode.MOVE && !source.deleteRecursively()) {
            fail(FileErrorReason.SOURCE_NOT_REMOVED, source)
        }
        return true
    }

    private fun copyTree(source: File, target: File, checkCancelled: () -> Unit) {
        checkCancelled()
        if (Files.isSymbolicLink(source.toPath())) fail(FileErrorReason.UNSUPPORTED, source)
        if (source.isDirectory) {
            // An unreadable folder must fail the copy; treating it as empty would lose data on move.
            val children = source.listFiles() ?: fail(FileErrorReason.IO, source)
            if (!target.mkdir()) fail(FileErrorReason.IO, source)
            children.forEach { copyTree(it, File(target, it.name), checkCancelled) }
        } else {
            source.inputStream().use { input ->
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
        target.setLastModified(source.lastModified())
    }

    /** "a.txt" -> "a (1).txt"; folders and dot-files keep the whole name as the stem. */
    private fun freeName(directory: File, name: String, isDirectory: Boolean): File {
        val dot = name.lastIndexOf('.')
        val split = !isDirectory && dot > 0
        val stem = if (split) name.substring(0, dot) else name
        val extension = if (split) name.substring(dot) else ""
        var number = 1
        while (true) {
            val candidate = File(directory, "$stem ($number)$extension")
            if (!candidate.exists()) return candidate
            number++
        }
    }

    private fun validName(raw: String): String {
        val name = raw.trim()
        if (name.isEmpty() || '/' in name || name == "." || name == "..") {
            throw FileOpException(FileErrorReason.INVALID_NAME, raw)
        }
        return name
    }

    private fun temporaryFile(directory: File) =
        File(directory, ".cyberfile-partial-${UUID.randomUUID()}")

    private fun isSameDirectory(a: File?, b: File) = a != null && a.canonicalFile == b.canonicalFile

    /** True when [child] is [parent] or lies below it. Case-insensitive, like Android shared storage. */
    private fun isInside(child: File, parent: File): Boolean {
        val childPath = child.canonicalPath + File.separator
        val parentPath = parent.canonicalPath + File.separator
        return childPath.startsWith(parentPath, ignoreCase = true)
    }

    private fun fail(reason: FileErrorReason, source: File): Nothing =
        throw FileOpException(reason, source.name)

    private companion object {
        const val BUFFER_SIZE = 256 * 1024
    }
}

package com.cyberfile.app.data.fileops

import com.cyberfile.app.domain.model.ExtractResult
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileOpException
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Blocking ZIP extraction with no Android dependency, so it can be unit tested on the JVM.
 *
 * Safety rules:
 *  - everything goes into a NEW folder next to the archive (never merged into an existing one);
 *  - it is built under a temporary name and renamed only when complete, so a cancel or a failure
 *    leaves nothing behind;
 *  - entry paths that are absolute, contain ".." or would leave the folder (Zip Slip) reject the
 *    whole archive before anything is written;
 *  - free space is checked up front and while writing, keeping [reserveBytes] free, so a
 *    "zip bomb" cannot fill the phone;
 *  - the same path listed twice in the archive: the first one wins, the rest are skipped.
 *
 * [checkCancelled] must throw to abort. Everything else is reported in the returned [ExtractResult].
 */
class ZipExtractor(
    private val usableSpace: (File) -> Long = { it.usableSpace },
    private val reserveBytes: Long = DEFAULT_RESERVE_BYTES,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) }
) {

    fun extract(
        zipPath: String,
        checkCancelled: () -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): ExtractResult {
        val archive = File(zipPath)
        val parent = archive.absoluteFile.parentFile
        var temp: File? = null
        try {
            if (!archive.isFile) throw FileOpException(FileErrorReason.SOURCE_MISSING, archive.name)
            if (parent == null || !parent.isDirectory) {
                throw FileOpException(FileErrorReason.DESTINATION_MISSING, archive.name)
            }
            return openZip(archive).use { zip ->
                val entries = zip.entries().toList()
                validate(archive, parent, entries)

                val partial = File(parent, ".cyberfile-partial-${UUID.randomUUID()}")
                temp = partial
                if (!partial.mkdir()) throw FileOpException(FileErrorReason.IO, archive.name)

                val available = usableSpace(parent)
                var written = 0L
                var files = 0
                var skipped = 0
                val buffer = ByteArray(BUFFER_SIZE)
                for (entry in entries) {
                    checkCancelled()
                    onProgress(entry.name)
                    val target = targetOf(partial, entry, archive)
                    if (entry.isDirectory) {
                        if (!target.isDirectory && !target.mkdirs()) {
                            throw FileOpException(FileErrorReason.IO, archive.name)
                        }
                        continue
                    }
                    if (target.exists()) {
                        skipped++
                        continue
                    }
                    val folder = target.parentFile!!
                    if (!folder.isDirectory && !folder.mkdirs()) {
                        throw FileOpException(FileErrorReason.IO, archive.name)
                    }
                    var copied = 0L
                    zip.getInputStream(entry).use { input ->
                        target.outputStream().use { output ->
                            while (true) {
                                checkCancelled()
                                val read = input.read(buffer)
                                if (read < 0) break
                                copied += read
                                if (written + copied + reserveBytes > available) {
                                    throw FileOpException(FileErrorReason.NOT_ENOUGH_SPACE, archive.name)
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    if (entry.size >= 0 && copied != entry.size) {
                        throw FileOpException(FileErrorReason.CORRUPT_ARCHIVE, archive.name)
                    }
                    written += copied
                    files++
                    if (entry.time > 0) target.setLastModified(entry.time)
                }

                checkCancelled()
                // Chosen only now: another folder may have appeared while extracting, and a rename
                // onto an existing empty folder would silently replace it.
                val destination = freeFolder(parent, folderStem(archive.name))
                if (!rename(partial, destination)) throw FileOpException(FileErrorReason.IO, archive.name)
                ExtractResult(folderPath = destination.path, files = files, skipped = skipped)
            }
        } catch (e: FileOpException) {
            return failed(archive, e.reason)
        } catch (e: ZipException) {
            return failed(archive, FileErrorReason.CORRUPT_ARCHIVE)
        } catch (e: IOException) {
            val full = e.message?.contains("No space left", ignoreCase = true) == true ||
                e.message?.contains("ENOSPC", ignoreCase = true) == true
            return failed(archive, if (full) FileErrorReason.NOT_ENOUGH_SPACE else FileErrorReason.IO)
        } catch (e: SecurityException) {
            return failed(archive, FileErrorReason.IO)
        } finally {
            // Only our own unfinished folder; after a successful rename it no longer exists.
            temp?.let { if (it.exists()) it.deleteRecursively() }
        }
    }

    private fun failed(archive: File, reason: FileErrorReason) =
        ExtractResult(failure = FileFailure(archive.name, reason))

    /**
     * Tries UTF-8 first (what modern tools write), then the Thai Windows code page and Latin-1
     * for old archives. Listing the entries forces the names to be decoded, so a wrong guess fails here.
     */
    private fun openZip(archive: File): ZipFile {
        var last: Exception? = null
        for (charset in charsets) {
            try {
                val zip = ZipFile(archive, charset)
                try {
                    zip.entries().toList()
                    return zip
                } catch (e: Exception) {
                    zip.close()
                    throw e
                }
            } catch (e: IllegalArgumentException) {
                last = e
            } catch (e: ZipException) {
                last = e
            }
        }
        throw ZipException(last?.message ?: "not a zip")
    }

    private fun validate(archive: File, parent: File, entries: List<ZipEntry>) {
        if (entries.size > maxEntries) throw FileOpException(FileErrorReason.UNSAFE_ARCHIVE, archive.name)
        var declared = 0L
        for (entry in entries) {
            if (!isSafeName(entry.name)) throw FileOpException(FileErrorReason.UNSAFE_ARCHIVE, archive.name)
            if (!entry.isDirectory && entry.size > 0) declared += entry.size
        }
        if (declared + reserveBytes > usableSpace(parent)) {
            throw FileOpException(FileErrorReason.NOT_ENOUGH_SPACE, archive.name)
        }
    }

    /** Relative, no ".." and no drive letter. Backslashes count as separators. */
    private fun isSafeName(rawName: String): Boolean {
        val name = rawName.replace('\\', '/')
        if (name.isEmpty() || name.startsWith("/") || '\u0000' in name) return false
        if (name.length >= 2 && name[1] == ':') return false
        return name.split('/').none { it == ".." }
    }

    /** The file an entry is written to; refuses anything that would land outside [root]. */
    private fun targetOf(root: File, entry: ZipEntry, archive: File): File {
        val target = File(root, entry.name.replace('\\', '/'))
        val rootPath = root.canonicalPath + File.separator
        if (!(target.canonicalPath + File.separator).startsWith(rootPath)) {
            throw FileOpException(FileErrorReason.UNSAFE_ARCHIVE, archive.name)
        }
        return target
    }

    /** "photos.zip" -> "photos"; a name without a usable extension is kept whole. */
    private fun folderStem(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else name
    }

    /** "photos" -> "photos", or "photos (1)", "photos (2)"... when taken. */
    private fun freeFolder(parent: File, stem: String): File {
        var candidate = File(parent, stem)
        var number = 1
        while (candidate.exists()) {
            candidate = File(parent, "$stem ($number)")
            number++
        }
        return candidate
    }

    private companion object {
        const val BUFFER_SIZE = 256 * 1024
        const val DEFAULT_RESERVE_BYTES = 100L * 1024 * 1024
        const val DEFAULT_MAX_ENTRIES = 200_000

        val charsets: List<Charset> = buildList {
            add(Charsets.UTF_8)
            // Not guaranteed on every runtime, so ask by name and skip it when missing.
            runCatching { Charset.forName("windows-874") }.getOrNull()?.let { add(it) }
            add(Charsets.ISO_8859_1)
        }
    }
}

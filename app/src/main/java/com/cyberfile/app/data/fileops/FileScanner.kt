package com.cyberfile.app.data.fileops

import com.cyberfile.app.domain.model.CategoryStat
import com.cyberfile.app.domain.model.DuplicateGroup
import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.SearchOutcome
import com.cyberfile.app.domain.model.SearchQuery
import com.cyberfile.app.domain.model.StorageAnalysis
import com.cyberfile.app.domain.model.categoryOf
import com.cyberfile.app.domain.model.isSystemRestrictedPath
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.PriorityQueue

/** Files smaller than this are not compared for duplicates (mostly tiny config/cache noise). */
const val DUPLICATE_MIN_BYTES = 128L * 1024

private const val PROGRESS_EVERY = 500
private const val QUICK_HASH_BYTES = 64 * 1024
private const val READ_BUFFER = 64 * 1024

/**
 * Blocking recursive scans with no Android dependency, so they can be unit tested on the JVM.
 *
 * - Never follows symlinks (no loops, no leaving the storage area).
 * - Skips Android/data and Android/obb of [rootPath]: Android blocks them anyway.
 * - Folders that cannot be read are skipped and counted, never treated as empty silently.
 * - Reads only; nothing is modified.
 *
 * [checkCancelled] must throw to abort (checked per folder, per entry batch and per hashed chunk).
 */
class FileScanner(private val rootPath: String) {

    /**
     * Visits every entry under [start] (not [start] itself). [visit] returns false to stop early.
     * Returns the number of folders that could not be read.
     */
    private fun walk(
        start: File,
        checkCancelled: () -> Unit,
        onProgress: (Int) -> Unit,
        visit: (FileItem) -> Boolean
    ): Int {
        var skipped = 0
        var seen = 0
        val pending = ArrayDeque<File>()
        pending.addLast(start)
        while (pending.isNotEmpty()) {
            checkCancelled()
            val dir = pending.removeLast()
            if (isSystemRestrictedPath(dir.absolutePath, rootPath)) continue
            val children = dir.listFiles()
            if (children == null) {
                skipped++
                continue
            }
            for (child in children) {
                if (++seen % PROGRESS_EVERY == 0) {
                    checkCancelled()
                    onProgress(seen)
                }
                if (isSymlink(child)) continue
                val isDir = child.isDirectory
                // Not listed at all: opening it would only show the "blocked by Android" message.
                if (isDir && isSystemRestrictedPath(child.absolutePath, rootPath)) continue
                val item = FileItem(
                    name = child.name,
                    path = child.absolutePath,
                    isDirectory = isDir,
                    sizeBytes = if (isDir) 0 else child.length(),
                    lastModified = child.lastModified()
                )
                if (!visit(item)) return skipped
                if (isDir) pending.addLast(child)
            }
        }
        onProgress(seen)
        return skipped
    }

    private fun isSymlink(file: File): Boolean =
        try {
            Files.isSymbolicLink(file.toPath())
        } catch (e: Exception) {
            true // when in doubt, do not follow
        }

    /**
     * Finds entries under [startPath] that match [query].
     *
     * Without [newestFirst] the scan stops at the first [limit] matches. With it the whole tree is
     * scanned and only the [limit] most recently modified matches are kept, newest first.
     */
    fun search(
        startPath: String,
        query: SearchQuery,
        limit: Int,
        newestFirst: Boolean,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit = {}
    ): SearchOutcome {
        require(limit > 0)
        val start = File(startPath)
        var truncated = false
        val newest = PriorityQueue<FileItem>(
            limit + 1, compareBy<FileItem> { it.lastModified }.thenByDescending { it.path }
        )
        val first = ArrayList<FileItem>()
        val skipped = walk(start, checkCancelled, onProgress) { item ->
            if (!query.matches(item)) return@walk true
            if (newestFirst) {
                newest.add(item)
                if (newest.size > limit) {
                    newest.poll()
                    truncated = true
                }
                true
            } else if (first.size >= limit) {
                truncated = true
                false
            } else {
                first.add(item)
                true
            }
        }
        val items = if (newestFirst) {
            newest.toList().sortedWith(
                compareByDescending<FileItem> { it.lastModified }.thenBy { it.path }
            )
        } else first
        return SearchOutcome(items, truncated, skipped)
    }

    /** One pass over [startPath]: totals per category, the [topN] biggest files, duplicate candidates. */
    fun analyze(
        startPath: String,
        topN: Int,
        duplicateMinBytes: Long = DUPLICATE_MIN_BYTES,
        checkCancelled: () -> Unit = {},
        onProgress: (Int) -> Unit = {}
    ): StorageAnalysis {
        require(topN > 0)
        var files = 0
        var bytes = 0L
        val counts = LongArray(FileCategory.entries.size)
        val sizes = LongArray(FileCategory.entries.size)
        val biggest = PriorityQueue<FileItem>(
            topN + 1, compareBy<FileItem> { it.sizeBytes }.thenByDescending { it.path }
        )
        val candidates = ArrayList<FileItem>()
        val skipped = walk(File(startPath), checkCancelled, onProgress) { item ->
            if (item.isDirectory) return@walk true
            files++
            bytes += item.sizeBytes
            val category = categoryOf(item.name).ordinal
            counts[category]++
            sizes[category] += item.sizeBytes
            biggest.add(item)
            if (biggest.size > topN) biggest.poll()
            if (item.sizeBytes >= duplicateMinBytes) candidates.add(item)
            true
        }
        val categories = FileCategory.entries
            .map { CategoryStat(it, counts[it.ordinal].toInt(), sizes[it.ordinal]) }
            .filter { it.count > 0 }
            .sortedByDescending { it.bytes }
        val largest = biggest.toList().sortedWith(
            compareByDescending<FileItem> { it.sizeBytes }.thenBy { it.path }
        )
        return StorageAnalysis(files, bytes, categories, largest, candidates, skipped)
    }

    /**
     * Groups [candidates] that have the same size AND the same content.
     * Size first (free), then a hash of the first 64 KB, then a SHA-256 of the whole file, so most
     * files are never read in full. Files that cannot be read are left out of the result.
     */
    fun findDuplicates(
        candidates: List<FileItem>,
        checkCancelled: () -> Unit = {},
        onProgress: (String) -> Unit = {}
    ): List<DuplicateGroup> {
        val result = ArrayList<DuplicateGroup>()
        val bySize = candidates.filter { !it.isDirectory && it.sizeBytes > 0 }.groupBy { it.sizeBytes }
        for ((size, sameSize) in bySize) {
            if (sameSize.size < 2) continue
            val byQuick = hashGroups(sameSize, QUICK_HASH_BYTES.toLong(), checkCancelled, onProgress)
            for (quickGroup in byQuick) {
                // Files no bigger than the quick-hash window were already read in full.
                val byFull = if (size <= QUICK_HASH_BYTES) listOf(quickGroup)
                else hashGroups(quickGroup, Long.MAX_VALUE, checkCancelled, onProgress)
                for (group in byFull) {
                    result += DuplicateGroup(size, group.sortedBy { it.path })
                }
            }
        }
        return result.sortedWith(
            compareByDescending<DuplicateGroup> { it.wastedBytes }.thenBy { it.files.first().path }
        )
    }

    /** Splits [files] by digest of their first [maxBytes] bytes; keeps only groups with 2+ files. */
    private fun hashGroups(
        files: List<FileItem>,
        maxBytes: Long,
        checkCancelled: () -> Unit,
        onProgress: (String) -> Unit
    ): List<List<FileItem>> {
        val groups = LinkedHashMap<String, MutableList<FileItem>>()
        for (file in files) {
            checkCancelled()
            onProgress(file.name)
            val digest = try {
                digestOf(File(file.path), maxBytes, checkCancelled)
            } catch (e: IOException) {
                continue
            } catch (e: SecurityException) {
                continue
            }
            groups.getOrPut(digest) { ArrayList() }.add(file)
        }
        return groups.values.filter { it.size >= 2 }
    }

    private fun digestOf(file: File, maxBytes: Long, checkCancelled: () -> Unit): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(READ_BUFFER)
        var remaining = maxBytes
        file.inputStream().use { input ->
            while (remaining > 0) {
                checkCancelled()
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                md.update(buffer, 0, read)
                remaining -= read
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

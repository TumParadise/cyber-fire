package com.cyberfile.app

import com.cyberfile.app.data.fileops.FileScanner
import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.domain.model.SearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CancellationException

class FileScannerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scanner get() = FileScanner(tmp.root.absolutePath)

    private fun file(path: String, bytes: Int = 10, modified: Long? = null, fill: Byte = 1): File =
        File(tmp.root, path).apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(bytes) { fill })
            modified?.let { setLastModified(it) }
        }
    private fun names(items: List<com.cyberfile.app.domain.model.FileItem>) = items.map { it.name }.sorted()
    private fun search(q: SearchQuery, limit: Int = 100, newest: Boolean = false) =
        scanner.search(tmp.root.absolutePath, q, limit, newest)

    @Test fun searchFindsMatchesInNestedFolders() {
        file("a/b/c/holiday.jpg"); file("a/holiday.txt"); file("other.txt")
        val out = search(SearchQuery(text = "holiday"))
        assertEquals(listOf("holiday.jpg", "holiday.txt"), names(out.items))
        assertFalse(out.truncated)
        assertEquals(0, out.skippedFolders)
    }

    @Test fun searchMatchesFoldersByName() {
        File(tmp.root, "Holiday pics/inner").mkdirs()
        val out = search(SearchQuery(text = "holiday"))
        assertEquals(listOf("Holiday pics"), names(out.items))
        assertTrue(out.items.single().isDirectory)
    }

    @Test fun searchStartsInTheGivenFolderOnly() {
        file("in/a.txt"); file("out/a.txt")
        val out = scanner.search(File(tmp.root, "in").path, SearchQuery(text = "a.txt"), 10, false)
        assertEquals(1, out.items.size)
        assertTrue(out.items.single().path.contains("/in/"))
    }

    @Test fun limitStopsEarlyAndFlagsTruncated() {
        repeat(5) { file("f$it.txt") }
        val out = search(SearchQuery(), limit = 3)
        assertEquals(3, out.items.size)
        assertTrue(out.truncated)
        val exact = search(SearchQuery(), limit = 5)
        assertEquals(5, exact.items.size)
        assertFalse(exact.truncated)
    }

    @Test fun newestFirstKeepsTheMostRecentOnes() {
        file("old.txt", modified = 1_000_000_000_000)
        file("mid.txt", modified = 1_100_000_000_000)
        file("new.txt", modified = 1_200_000_000_000)
        file("sub/newest.txt", modified = 1_300_000_000_000)
        val files = SearchQuery(filesOnly = true)
        val out = search(files, limit = 2, newest = true)
        assertEquals(listOf("newest.txt", "new.txt"), out.items.map { it.name })
        assertTrue(out.truncated)
        val all = search(files, limit = 10, newest = true)
        assertEquals(listOf("newest.txt", "new.txt", "mid.txt", "old.txt"), all.items.map { it.name })
        assertFalse(all.truncated)
    }

    @Test fun categoryAndSizeFiltersWorkInScan() {
        file("pic.jpg", bytes = 500); file("small.jpg", bytes = 5); file("doc.pdf", bytes = 500)
        val out = search(SearchQuery(category = FileCategory.IMAGES, minSizeBytes = 100))
        assertEquals(listOf("pic.jpg"), names(out.items))
    }

    @Test fun symlinksAreNotFollowed() {
        file("real/inside.txt")
        val link = File(tmp.root, "link").toPath()
        try {
            Files.createSymbolicLink(link, File(tmp.root, "real").toPath())
            Files.createSymbolicLink(File(tmp.root, "real/loop").toPath(), tmp.root.toPath())
        } catch (e: Exception) {
            return // file system without symlinks
        }
        val out = search(SearchQuery(text = "inside"))
        assertEquals(1, out.items.size)
    }

    @Test fun androidDataAndObbAreSkipped() {
        file("Android/data/org.app/secret.txt"); file("Android/obb/org.app/big.obb")
        file("Android/media/org.app/ok.txt"); file("Download/ok.txt")
        val out = search(SearchQuery(text = "txt"))
        assertEquals(listOf("ok.txt", "ok.txt"), names(out.items))
        assertTrue(out.items.none { it.path.contains("/Android/data/") })
        assertTrue(search(SearchQuery(text = "obb")).items.isEmpty())
    }

    @Test fun unreadableFolderIsCountedNotSilentlyIgnored() {
        file("ok/a.txt")
        val locked = File(tmp.root, "locked").apply { mkdirs() }
        file("locked/hidden.txt")
        locked.setReadable(false); locked.setExecutable(false)
        try {
            assumeFalse("running as a user that ignores permissions", locked.listFiles() != null)
            val out = search(SearchQuery(text = "txt"))
            assertEquals(listOf("a.txt"), names(out.items))
            assertEquals(1, out.skippedFolders)
        } finally {
            locked.setReadable(true); locked.setExecutable(true)
        }
    }

    @Test fun cancellationAbortsTheScan() {
        repeat(20) { file("d$it/f.txt") }
        var calls = 0
        assertThrows(CancellationException::class.java) {
            scanner.search(tmp.root.absolutePath, SearchQuery(), 100, false, checkCancelled = {
                if (++calls > 3) throw CancellationException()
            })
        }
        calls = 0
        assertThrows(CancellationException::class.java) {
            scanner.analyze(tmp.root.absolutePath, 5, checkCancelled = {
                if (++calls > 3) throw CancellationException()
            })
        }
    }

    @Test fun missingStartFolderIsReportedAsSkipped() {
        val out = scanner.search(File(tmp.root, "nope").path, SearchQuery(), 10, false)
        assertTrue(out.items.isEmpty())
        assertEquals(1, out.skippedFolders)
    }

    @Test fun analyzeTotalsCategoriesAndLargest() {
        file("a.jpg", 100); file("b.jpg", 300); file("c/d.mp4", 1000); file("e.xyz", 50)
        File(tmp.root, "emptyDir").mkdirs()
        val a = scanner.analyze(tmp.root.absolutePath, topN = 2, duplicateMinBytes = 200)
        assertEquals(4, a.totalFiles)
        assertEquals(1450L, a.totalBytes)
        assertEquals(
            listOf(FileCategory.VIDEOS, FileCategory.IMAGES, FileCategory.OTHER),
            a.categories.map { it.category }
        )
        val images = a.categories.first { it.category == FileCategory.IMAGES }
        assertEquals(2, images.count); assertEquals(400L, images.bytes)
        assertEquals(listOf("d.mp4", "b.jpg"), a.largest.map { it.name })
        assertEquals(setOf("d.mp4", "b.jpg"), a.duplicateCandidates.map { it.name }.toSet())
        assertEquals(0, a.skippedFolders)
    }

    @Test fun duplicatesRequireSameSizeAndSameContent() {
        val dup1 = file("x/one.bin", 1000, fill = 7)
        val dup2 = file("y/two.bin", 1000, fill = 7)
        val dup3 = file("z/three.bin", 1000, fill = 7)
        file("diff.bin", 1000, fill = 8)       // same size, different content
        file("other.bin", 999, fill = 7)       // different size
        val a = scanner.analyze(tmp.root.absolutePath, 10, duplicateMinBytes = 100)
        val groups = scanner.findDuplicates(a.duplicateCandidates)
        assertEquals(1, groups.size)
        assertEquals(setOf(dup1.path, dup2.path, dup3.path), groups.single().files.map { it.path }.toSet())
        assertEquals(1000L, groups.single().sizeBytes)
        assertEquals(2000L, groups.single().wastedBytes)
    }

    @Test fun duplicatesDetectDifferenceAfterTheQuickHashWindow() {
        val size = 200 * 1024
        val a = file("a.bin", size, fill = 3)
        val b = file("b.bin", size, fill = 3)
        // Same first 64 KB, different last byte.
        val c = file("c.bin", size, fill = 3).also {
            it.writeBytes(ByteArray(size) { i -> if (i == size - 1) 9 else 3 })
        }
        val analysis = scanner.analyze(tmp.root.absolutePath, 10, duplicateMinBytes = 1)
        val groups = scanner.findDuplicates(analysis.duplicateCandidates)
        assertEquals(1, groups.size)
        assertEquals(setOf(a.path, b.path), groups.single().files.map { it.path }.toSet())
        assertFalse(groups.single().files.any { it.path == c.path })
    }

    @Test fun duplicatesSkipEmptyFilesAndFilesBelowMinimum() {
        file("e1.bin", 0); file("e2.bin", 0); file("s1.bin", 50); file("s2.bin", 50)
        val a = scanner.analyze(tmp.root.absolutePath, 10)   // default minimum is 128 KB
        assertTrue(a.duplicateCandidates.isEmpty())
        assertTrue(scanner.findDuplicates(a.duplicateCandidates).isEmpty())
        val forced = scanner.analyze(tmp.root.absolutePath, 10, duplicateMinBytes = 0)
        assertEquals(1, scanner.findDuplicates(forced.duplicateCandidates).size) // only the 50-byte pair
    }

    @Test fun duplicatesSortedByWastedSpaceAndNeverModifyFiles() {
        file("s1.bin", 100, fill = 1); file("s2.bin", 100, fill = 1)
        file("b1.bin", 5000, fill = 2); file("b2.bin", 5000, fill = 2)
        val before = tmp.root.walk().filter { it.isFile }.associate { it.path to it.length() }
        val a = scanner.analyze(tmp.root.absolutePath, 10, duplicateMinBytes = 1)
        val groups = scanner.findDuplicates(a.duplicateCandidates)
        assertEquals(listOf(5000L, 100L), groups.map { it.sizeBytes })
        val after = tmp.root.walk().filter { it.isFile }.associate { it.path to it.length() }
        assertEquals(before, after)
    }

    @Test fun duplicateHashingCanBeCancelled() {
        file("a.bin", 5000); file("b.bin", 5000)
        val a = scanner.analyze(tmp.root.absolutePath, 10, duplicateMinBytes = 1)
        assertThrows(CancellationException::class.java) {
            scanner.findDuplicates(a.duplicateCandidates, checkCancelled = { throw CancellationException() })
        }
    }

    @Test fun unreadableCandidateIsLeftOutNotCrashing() {
        val f1 = file("a.bin", 5000); val f2 = file("b.bin", 5000)
        val a = scanner.analyze(tmp.root.absolutePath, 10, duplicateMinBytes = 1)
        f2.delete() // vanishes between the scan and the hash
        val groups = scanner.findDuplicates(a.duplicateCandidates)
        assertTrue(groups.isEmpty())
        assertTrue(f1.exists())
    }
}

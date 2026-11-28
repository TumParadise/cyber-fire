package com.cyberfile.app

import com.cyberfile.app.data.fileops.CopyOutOperations
import com.cyberfile.app.data.fileops.RemoteFileSource
import com.cyberfile.app.data.fileops.RemoteItem
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.shizuku.RemoteEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

class CopyOutOperationsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ops = CopyOutOperations()

    /** Stands in for the Shizuku service: serves a real folder, and can fail on chosen paths. */
    private inner class FakeSource(
        val unreadableFolders: Set<String> = emptySet(),
        val failReadAfterBytes: Map<String, Int> = emptyMap(),
        val extraEntries: Map<String, List<RemoteEntry>> = emptyMap()
    ) : RemoteFileSource {
        val opened = mutableListOf<String>()

        override fun list(path: String): List<RemoteEntry> {
            if (path in unreadableFolders) throw IOException("Cannot read folder")
            val children = File(path).listFiles() ?: throw IOException("Cannot read folder")
            return children.map { RemoteEntry(it.name, it.isDirectory, it.length(), it.lastModified()) } +
                extraEntries[path].orEmpty()
        }

        override fun openRead(path: String): InputStream {
            opened += path
            val input = File(path).inputStream()
            val limit = failReadAfterBytes[path] ?: return input
            return object : FilterInputStream(input) {
                var count = 0
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (count >= limit) throw IOException("Service died")
                    val n = super.read(b, off, minOf(len, limit - count))
                    if (n > 0) count += n
                    return n
                }
            }
        }
    }

    private fun dir(path: String) = File(tmp.root, path).apply { mkdirs() }
    private fun file(path: String, text: String) =
        File(tmp.root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun item(f: File) = RemoteItem(f.name, f.path, f.isDirectory, f.lastModified())
    private fun noPartials() =
        assertFalse(tmp.root.walk().any { it.name.startsWith(".cyberfile-partial-") })

    @Test fun copiesFileAndKeepsSource() {
        val s = file("data/game/save.dat", "ข้อมูลเกม")
        val dest = dir("Download")
        val r = ops.copy(listOf(item(s)), dest.path, ConflictPolicy.SKIP, FakeSource())
        assertEquals(1, r.succeeded)
        assertEquals("ข้อมูลเกม", File(dest, "save.dat").readText())
        assertEquals("ข้อมูลเกม", s.readText())
        noPartials()
    }

    @Test fun copiesFolderRecursivelyWithEmptySubfolder() {
        file("data/game/files/a.txt", "A"); file("data/game/files/deep/b.txt", "B"); dir("data/game/empty")
        val dest = dir("Download")
        val r = ops.copy(listOf(item(File(tmp.root, "data/game"))), dest.path, ConflictPolicy.SKIP, FakeSource())
        assertEquals(1, r.succeeded)
        assertEquals("A", File(dest, "game/files/a.txt").readText())
        assertEquals("B", File(dest, "game/files/deep/b.txt").readText())
        assertTrue(File(dest, "game/empty").isDirectory)
        noPartials()
    }

    @Test fun keepsModifiedTime() {
        val s = file("data/a.txt", "x").apply { setLastModified(1_600_000_000_000) }
        val dest = dir("out")
        ops.copy(listOf(item(s)), dest.path, ConflictPolicy.SKIP, FakeSource())
        assertEquals(1_600_000_000_000, File(dest, "a.txt").lastModified())
    }

    @Test fun skipNeverOverwrites() {
        val s = file("data/a.txt", "new"); val old = file("out/a.txt", "old")
        val r = ops.copy(listOf(item(s)), old.parentFile!!.path, ConflictPolicy.SKIP, FakeSource())
        assertEquals(1, r.skipped)
        assertEquals("old", old.readText())
    }

    @Test fun keepBothNumbersNames() {
        val s = file("data/a.txt", "new"); val old = file("out/a.txt", "old"); file("out/a (1).txt", "one")
        ops.copy(listOf(item(s)), old.parentFile!!.path, ConflictPolicy.KEEP_BOTH, FakeSource())
        assertEquals("old", old.readText())
        assertEquals("one", File(tmp.root, "out/a (1).txt").readText())
        assertEquals("new", File(tmp.root, "out/a (2).txt").readText())
    }

    @Test fun unreadableSubfolder_failsWholeItemAndLeavesNothing() {
        file("data/game/ok.txt", "ok"); dir("data/game/locked")
        val dest = dir("out")
        val source = FakeSource(unreadableFolders = setOf(File(tmp.root, "data/game/locked").path))
        val r = ops.copy(listOf(item(File(tmp.root, "data/game"))), dest.path, ConflictPolicy.SKIP, source)
        assertEquals(0, r.succeeded)
        assertEquals(FileErrorReason.IO, r.failures.single().reason)
        assertEquals(0, dest.listFiles()!!.size)
        noPartials()
    }

    @Test fun readFailingHalfway_leavesNoPartialFile() {
        val s = file("data/big.bin", "x".repeat(10_000))
        val dest = dir("out")
        val r = ops.copy(
            listOf(item(s)), dest.path, ConflictPolicy.SKIP,
            FakeSource(failReadAfterBytes = mapOf(s.path to 4_000))
        )
        assertEquals(FileErrorReason.IO, r.failures.single().reason)
        assertEquals(0, dest.listFiles()!!.size)
        noPartials()
    }

    @Test fun oneFailureDoesNotStopTheOthers() {
        val bad = file("data/bad.bin", "x".repeat(1000)); val good = file("data/good.txt", "g")
        val dest = dir("out")
        val r = ops.copy(
            listOf(item(bad), item(good)), dest.path, ConflictPolicy.SKIP,
            FakeSource(failReadAfterBytes = mapOf(bad.path to 10))
        )
        assertEquals(1, r.succeeded)
        assertEquals("bad.bin", r.failures.single().name)
        assertEquals("g", File(dest, "good.txt").readText())
    }

    @Test fun cancel_passesExceptionThroughAndCleansUp() {
        file("data/game/a.txt", "A"); file("data/game/b.txt", "B")
        val dest = dir("out")
        var checks = 0
        assertThrows(CancelledForTest::class.java) {
            ops.copy(
                listOf(item(File(tmp.root, "data/game"))), dest.path, ConflictPolicy.SKIP, FakeSource(),
                checkCancelled = { if (++checks > 4) throw CancelledForTest() }
            )
        }
        assertEquals(0, dest.listFiles()!!.size)
        noPartials()
    }

    @Test fun unsafeChildName_isRejected() {
        val game = dir("data/game")
        val dest = dir("out")
        val source = FakeSource(extraEntries = mapOf(game.path to listOf(RemoteEntry("..", false, 1, 1))))
        val r = ops.copy(listOf(item(game)), dest.path, ConflictPolicy.SKIP, source)
        assertEquals(FileErrorReason.UNSUPPORTED, r.failures.single().reason)
        assertEquals(0, dest.listFiles()!!.size)
        assertTrue(source.opened.isEmpty())
    }

    @Test fun missingDestination_isReported() {
        val s = file("data/a.txt", "x")
        val r = ops.copy(listOf(item(s)), File(tmp.root, "nope").path, ConflictPolicy.SKIP, FakeSource())
        assertEquals(FileErrorReason.DESTINATION_MISSING, r.failures.single().reason)
    }

    @Test fun linkLoop_stopsWithError() {
        // A source that reports the same folder inside itself forever.
        val dest = dir("out")
        val loop = object : RemoteFileSource {
            override fun list(path: String) = listOf(RemoteEntry("again", true, 0, 0))
            override fun openRead(path: String): InputStream = throw IOException()
        }
        val r = ops.copy(listOf(RemoteItem("loop", "/x/loop", true, 0)), dest.path, ConflictPolicy.SKIP, loop)
        assertEquals(FileErrorReason.UNSUPPORTED, r.failures.single().reason)
        assertEquals(0, dest.listFiles()!!.size)
        noPartials()
    }

    @Test fun findConflicts_listsExistingNames() {
        file("out/a.txt", "x"); dir("out/folder")
        val conflicts = ops.findConflicts(listOf("a.txt", "b.txt", "folder"), File(tmp.root, "out").path)
        assertEquals(listOf("a.txt", "folder"), conflicts)
    }

    private class CancelledForTest : RuntimeException()
}

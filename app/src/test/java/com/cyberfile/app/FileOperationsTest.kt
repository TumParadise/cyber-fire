package com.cyberfile.app

import com.cyberfile.app.data.fileops.FileOperations
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileOpException
import com.cyberfile.app.domain.model.SortKey
import com.cyberfile.app.domain.model.SortOption
import com.cyberfile.app.domain.model.TransferMode
import com.cyberfile.app.domain.model.isSystemRestrictedPath
import com.cyberfile.app.domain.model.sortedBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileOperationsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val ops = FileOperations()
    /** Refuses to rename originals, forcing move to copy then delete. */
    private val noDirectMove = FileOperations { from, to ->
        if (from.name.startsWith(".cyberfile-partial-")) from.renameTo(to) else false
    }

    private fun dir(path: String) = File(tmp.root, path).apply { mkdirs() }
    private fun file(path: String, text: String) =
        File(tmp.root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun run(
        o: FileOperations, source: File, dest: File, mode: TransferMode,
        policy: ConflictPolicy = ConflictPolicy.SKIP
    ) = o.transfer(listOf(source.path), dest.path, mode, policy)
    private fun noPartials() =
        assertFalse(tmp.root.walk().any { it.name.startsWith(".cyberfile-partial-") })

    @Test fun copyFolderRecursively() {
        file("a/sub/x.txt", "hello"); dir("a/empty"); val dest = dir("dest")
        assertEquals(1, run(ops, File(tmp.root, "a"), dest, TransferMode.COPY).succeeded)
        assertEquals("hello", File(dest, "a/sub/x.txt").readText())
        assertTrue(File(dest, "a/empty").isDirectory)
        assertTrue(File(tmp.root, "a/sub/x.txt").exists())
        noPartials()
    }

    @Test fun skipNeverOverwrites() {
        val s = file("src/a.txt", "new"); val old = file("dest/a.txt", "old")
        val r = run(ops, s, old.parentFile!!, TransferMode.MOVE)
        assertEquals(1, r.skipped)
        assertEquals("old", old.readText()); assertEquals("new", s.readText())
    }

    @Test fun keepBothNumbersNames() {
        val s = file("src/a.txt", "new"); val old = file("dest/a.txt", "old"); file("dest/a (1).txt", "one")
        run(ops, s, old.parentFile!!, TransferMode.COPY, ConflictPolicy.KEEP_BOTH)
        assertEquals("old", old.readText())
        assertEquals("new", File(tmp.root, "dest/a (2).txt").readText())
    }

    @Test fun keepBothDotFileAndDottedFolder() {
        val dotFile = file("src/.nomedia", ""); file("dest/.nomedia", "")
        val folder = dir("src/v1.2"); dir("dest/v1.2"); val dest = File(tmp.root, "dest")
        run(ops, dotFile, dest, TransferMode.COPY, ConflictPolicy.KEEP_BOTH)
        run(ops, folder, dest, TransferMode.COPY, ConflictPolicy.KEEP_BOTH)
        assertTrue(File(dest, ".nomedia (1)").exists()); assertTrue(File(dest, "v1.2 (1)").isDirectory)
    }

    @Test fun copyIntoOwnFolderDuplicates() {
        val s = file("src/a.txt", "x")
        run(ops, s, s.parentFile!!, TransferMode.COPY, ConflictPolicy.KEEP_BOTH)
        assertTrue(s.exists()); assertTrue(File(tmp.root, "src/a (1).txt").exists())
    }

    @Test fun moveIntoOwnFolderIsNoOp() {
        val s = file("src/a.txt", "x")
        val r = run(ops, s, s.parentFile!!, TransferMode.MOVE, ConflictPolicy.KEEP_BOTH)
        assertEquals(1, r.skipped); assertEquals("x", s.readText())
        assertTrue(ops.findConflicts(listOf(s.path), s.parent!!, TransferMode.MOVE).isEmpty())
    }

    @Test fun refusesFolderIntoItself() {
        file("a/x", "1"); val inner = dir("a/b"); val a = File(tmp.root, "a")
        for (dest in listOf(a, inner)) for (mode in TransferMode.values()) {
            assertEquals(FileErrorReason.INTO_ITSELF, run(ops, a, dest, mode).failures.single().reason)
        }
        assertTrue(File(a, "x").exists()); noPartials()
    }

    @Test fun siblingWithSamePrefixIsAllowed() {
        file("a/x", "1"); val sibling = dir("ab")
        assertEquals(1, run(ops, File(tmp.root, "a"), sibling, TransferMode.COPY).succeeded)
    }

    @Test fun moveFallbackCopiesThenDeletes() {
        file("a/sub/x", "data"); val dest = dir("dest")
        assertEquals(1, run(noDirectMove, File(tmp.root, "a"), dest, TransferMode.MOVE).succeeded)
        assertFalse(File(tmp.root, "a").exists()); assertEquals("data", File(dest, "a/sub/x").readText())
        noPartials()
    }

    @Test fun cancelKeepsSourceAndRemovesPartial() {
        val s = file("src/big", "x".repeat(2_000_000)); val dest = dir("dest")
        var calls = 0
        assertThrows(InterruptedException::class.java) {
            noDirectMove.transfer(listOf(s.path), dest.path, TransferMode.MOVE, ConflictPolicy.SKIP,
                checkCancelled = { if (++calls > 5) throw InterruptedException() })
        }
        assertEquals(2_000_000L, s.length()); assertTrue(dest.list()!!.isEmpty())
    }

    @Test fun unreadableContentFailsMoveAndKeepsSource() {
        file("a/ok", "1")
        java.nio.file.Files.createSymbolicLink(File(tmp.root, "a/link").toPath(), File(tmp.root, "a/ok").toPath())
        val dest = dir("dest")
        val r = run(noDirectMove, File(tmp.root, "a"), dest, TransferMode.MOVE)
        assertEquals(FileErrorReason.UNSUPPORTED, r.failures.single().reason)
        assertTrue(File(tmp.root, "a/ok").exists()); assertTrue(dest.list()!!.isEmpty())
    }

    @Test fun oneFailureDoesNotStopTheRest() {
        val s = file("src/a", "1"); val dest = dir("dest")
        val r = ops.transfer(listOf(File(tmp.root, "gone").path, s.path), dest.path,
            TransferMode.COPY, ConflictPolicy.SKIP)
        assertEquals(1, r.succeeded); assertEquals(FileErrorReason.SOURCE_MISSING, r.failures.single().reason)
    }

    @Test fun deleteReportsMissing() {
        val a = file("d/a", "1")
        val r = ops.delete(listOf(a.path, File(tmp.root, "none").path))
        assertEquals(1, r.succeeded); assertEquals(1, r.failures.size); assertFalse(a.exists())
    }

    @Test fun renameRules() {
        val a = file("r/a.txt", "1"); file("r/b.txt", "2")
        assertThrows(FileOpException::class.java) { ops.renameEntry(a.path, "b.txt") }
        for (bad in listOf("", " ", ".", "..", "x/y")) {
            assertThrows(FileOpException::class.java) { ops.renameEntry(a.path, bad) }
        }
        ops.renameEntry(a.path, "A.txt")
        assertEquals(setOf("A.txt", "b.txt"), File(tmp.root, "r").list()!!.toSet())
    }

    @Test fun caseOnlyRenameDoesNotReplaceAnotherFile() {
        // This JVM's file system is case-sensitive, so both can exist.
        val a = file("r/a", "lower"); val upper = file("r/A", "upper")
        assertThrows(FileOpException::class.java) { ops.renameEntry(a.path, "A") }
        assertEquals("lower", a.readText()); assertEquals("upper", upper.readText())
    }

    @Test fun sortKeepsFoldersFirst() {
        val items = listOf(
            FileItem("b.txt", "/b", false, 10, 1), FileItem("a.zip", "/a", false, 5, 2),
            FileItem("z", "/z", true, 0, 0))
        fun names(k: SortKey, asc: Boolean) = items.sortedBy(SortOption(k, asc)).map { it.name }
        assertEquals(listOf("z", "a.zip", "b.txt"), names(SortKey.NAME, true))
        assertEquals(listOf("z", "b.txt", "a.zip"), names(SortKey.SIZE, false))
        assertEquals(listOf("z", "b.txt", "a.zip"), names(SortKey.TYPE, true))
        assertEquals(listOf("z", "a.zip", "b.txt"), names(SortKey.DATE, false))
    }

    @Test fun restrictedPaths() {
        assertTrue(isSystemRestrictedPath("/r/Android/data", "/r"))
        assertTrue(isSystemRestrictedPath("/r/Android/obb/x", "/r"))
        assertFalse(isSystemRestrictedPath("/r/Android", "/r"))
        assertFalse(isSystemRestrictedPath("/r/Android/media", "/r"))
        assertFalse(isSystemRestrictedPath("/r/Download/Android/data", "/r"))
    }
}

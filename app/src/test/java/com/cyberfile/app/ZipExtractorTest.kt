package com.cyberfile.app

import com.cyberfile.app.data.fileops.ZipExtractor
import com.cyberfile.app.domain.model.FileErrorReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipExtractorTest {
    @get:Rule val tmp = TemporaryFolder()

    // Tiny reserve so the default 100 MB free-space rule does not depend on the test machine.
    private val extractor = ZipExtractor(reserveBytes = 0)

    /** Entries are (name, bytes?) — null bytes means a folder entry. */
    private fun makeZip(
        name: String,
        vararg entries: Pair<String, ByteArray?>,
        charset: Charset = Charsets.UTF_8,
        dir: File = tmp.root
    ): File {
        val file = File(dir, name)
        ZipOutputStream(file.outputStream(), charset).use { zip ->
            for ((entryName, bytes) in entries) {
                zip.putNextEntry(ZipEntry(entryName))
                if (bytes != null) zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    private fun text(s: String) = s.toByteArray()
    private fun noPartials() =
        assertFalse(tmp.root.walk().any { it.name.startsWith(".cyberfile-partial-") })

    @Test fun extractsNestedFilesAndEmptyFoldersNextToTheArchive() {
        val zip = makeZip(
            "photos.zip",
            "a.txt" to text("A"), "sub/b.txt" to text("BB"), "sub/deep/c.txt" to text("CCC"),
            "emptydir/" to null
        )
        val result = extractor.extract(zip.path)
        assertNull(result.failure)
        assertEquals(3, result.files)
        val out = File(result.folderPath!!)
        assertEquals(File(tmp.root, "photos"), out)
        assertEquals("A", File(out, "a.txt").readText())
        assertEquals("BB", File(out, "sub/b.txt").readText())
        assertEquals("CCC", File(out, "sub/deep/c.txt").readText())
        assertTrue(File(out, "emptydir").isDirectory)
        assertTrue(zip.exists())          // the archive itself is never touched
        noPartials()
    }

    @Test fun existingFolderIsNeverMergedIntoOrOverwritten() {
        val zip = makeZip("data.zip", "x.txt" to text("new"))
        File(tmp.root, "data").mkdirs()
        File(tmp.root, "data/x.txt").writeText("old")
        val first = extractor.extract(zip.path)
        assertEquals(File(tmp.root, "data (1)").path, first.folderPath)
        val second = extractor.extract(zip.path)
        assertEquals(File(tmp.root, "data (2)").path, second.folderPath)
        assertEquals("old", File(tmp.root, "data/x.txt").readText())
        assertEquals("new", File(tmp.root, "data (1)/x.txt").readText())
        noPartials()
    }

    @Test fun zipSlipEntriesRejectTheWholeArchiveAndWriteNothing() {
        val unsafe = listOf("../evil.txt", "a/../../evil.txt", "/abs/evil.txt", "C:/evil.txt", "..\\evil.txt")
        for (name in unsafe) {
            val zip = makeZip("bad.zip", "good.txt" to text("ok"), name to text("x"))
            val result = extractor.extract(zip.path)
            assertNull("$name should be rejected", result.folderPath)
            assertEquals(name, FileErrorReason.UNSAFE_ARCHIVE, result.failure!!.reason)
            assertFalse(File(tmp.root, "bad").exists())
            assertFalse(File(tmp.root.parentFile, "evil.txt").exists())
            assertFalse(File(tmp.root, "evil.txt").exists())
            zip.delete()
        }
        noPartials()
    }

    @Test fun dotsInsideANameAreFine() {
        val zip = makeZip("ok.zip", "a..b/file..txt" to text("1"), "..hidden" to text("2"))
        val result = extractor.extract(zip.path)
        assertNull(result.failure)
        assertEquals(2, result.files)
    }

    @Test fun thaiNamesInUtf8() {
        val zip = makeZip("ไทย.zip", "รายงาน/สรุปผล.txt" to text("สวัสดี"))
        val result = extractor.extract(zip.path)
        assertNull(result.failure)
        assertEquals(File(tmp.root, "ไทย").path, result.folderPath)
        assertEquals("สวัสดี", File(result.folderPath!!, "รายงาน/สรุปผล.txt").readText())
    }

    @Test fun legacyThaiCodePageNames() {
        val cp874 = runCatching { Charset.forName("windows-874") }.getOrNull() ?: return
        val zip = makeZip("old.zip", "เอกสาร.txt" to text("x"), charset = cp874)
        val result = extractor.extract(zip.path)
        assertNull(result.failure)
        assertTrue(File(result.folderPath!!, "เอกสาร.txt").exists())
    }

    @Test fun notAZipIsReportedAsCorruptWithNothingLeftBehind() {
        val fake = File(tmp.root, "fake.zip").apply { writeBytes(ByteArray(500) { it.toByte() }) }
        val result = extractor.extract(fake.path)
        assertEquals(FileErrorReason.CORRUPT_ARCHIVE, result.failure!!.reason)
        assertFalse(File(tmp.root, "fake").exists())
        noPartials()
    }

    @Test fun truncatedZipIsCorruptAndLeavesNothing() {
        // Random bytes do not compress, so cutting the file really removes the end of the archive.
        val random = ByteArray(50_000).also { java.util.Random(42).nextBytes(it) }
        val whole = makeZip("whole.zip", "big.bin" to random)
        assertTrue(whole.length() > 40_000)
        val cut = File(tmp.root, "cut.zip").apply { writeBytes(whole.readBytes().copyOf(30_000)) }
        val result = extractor.extract(cut.path)
        assertEquals(FileErrorReason.CORRUPT_ARCHIVE, result.failure!!.reason)
        assertFalse(File(tmp.root, "cut").exists())
        noPartials()
    }

    @Test fun missingArchive() {
        val result = extractor.extract(File(tmp.root, "nope.zip").path)
        assertEquals(FileErrorReason.SOURCE_MISSING, result.failure!!.reason)
    }

    @Test fun cancellationRemovesThePartialFolder() {
        val zip = makeZip("many.zip", *(1..20).map { "f$it.txt" to text("x$it") }.toTypedArray())
        var calls = 0
        assertThrows(CancellationException::class.java) {
            extractor.extract(zip.path, checkCancelled = { if (++calls > 8) throw CancellationException() })
        }
        assertFalse(File(tmp.root, "many").exists())
        noPartials()
    }

    @Test fun notEnoughSpaceIsCheckedUpFront() {
        val zip = makeZip("big.zip", "a.bin" to ByteArray(10_000))
        val tight = ZipExtractor(usableSpace = { 5_000 }, reserveBytes = 0)
        val result = tight.extract(zip.path)
        assertEquals(FileErrorReason.NOT_ENOUGH_SPACE, result.failure!!.reason)
        assertFalse(File(tmp.root, "big").exists())
        noPartials()
    }

    @Test fun reserveIsKeptFree() {
        val zip = makeZip("r.zip", "a.bin" to ByteArray(1_000))
        val ok = ZipExtractor(usableSpace = { 2_000 }, reserveBytes = 500).extract(zip.path)
        assertNull(ok.failure)
        File(tmp.root, "r").deleteRecursively()
        val tooTight = ZipExtractor(usableSpace = { 1_400 }, reserveBytes = 500).extract(zip.path)
        assertEquals(FileErrorReason.NOT_ENOUGH_SPACE, tooTight.failure!!.reason)
    }

    @Test fun tooManyEntriesRejected() {
        val zip = makeZip("e.zip", *(1..5).map { "f$it" to text("x") }.toTypedArray())
        val result = ZipExtractor(reserveBytes = 0, maxEntries = 4).extract(zip.path)
        assertEquals(FileErrorReason.UNSAFE_ARCHIVE, result.failure!!.reason)
        assertFalse(File(tmp.root, "e").exists())
    }

    @Test fun duplicateEntryNamesAreWrittenOnceAndCounted() {
        // ZipOutputStream refuses duplicate names, so build the archive bytes with two distinct names
        // and patch the second name in the local and central headers to match the first.
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("a.txt")); zip.write(text("first")); zip.closeEntry()
                zip.putNextEntry(ZipEntry("b.txt")); zip.write(text("later")); zip.closeEntry()
            }
        }.toByteArray()
        val patched = String(bytes, Charsets.ISO_8859_1).replace("b.txt", "a.txt").toByteArray(Charsets.ISO_8859_1)
        val zip = File(tmp.root, "dup.zip").apply { writeBytes(patched) }
        val result = extractor.extract(zip.path)
        assertNull(result.failure)
        assertEquals(1, result.files)
        assertEquals(1, result.skipped)
        // Which of the two payloads a ZipFile hands back for a duplicated name depends on the runtime,
        // so only the guarantees are checked: one file, nothing overwritten, the other one skipped.
        assertEquals(listOf("a.txt"), File(result.folderPath!!).list()!!.toList())
    }

    @Test fun modificationTimeIsKept() {
        val file = File(tmp.root, "t.zip")
        val time = 1_500_000_000_000L
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("old.txt").apply { this.time = time })
            zip.write(text("x")); zip.closeEntry()
        }
        val result = extractor.extract(file.path)
        val extracted = File(result.folderPath!!, "old.txt")
        assertTrue(Math.abs(extracted.lastModified() - time) < 3_000)
    }

    @Test fun nameWithoutExtensionAndDotFiles() {
        val a = makeZip("archive", "x.txt" to text("1"))
        assertEquals(File(tmp.root, "archive (1)").path, extractor.extract(a.path).folderPath)
        val b = makeZip("backup.2026.zip", "x.txt" to text("1"))
        assertEquals(File(tmp.root, "backup.2026").path, extractor.extract(b.path).folderPath)
        assertNotNull(File(tmp.root, "archive (1)/x.txt"))
    }

    @Test fun emptyArchiveMakesAnEmptyFolder() {
        val zip = makeZip("empty.zip")
        val result = extractor.extract(zip.path)
        assertNull(result.failure)
        assertEquals(0, result.files)
        assertTrue(File(tmp.root, "empty").isDirectory)
    }
}

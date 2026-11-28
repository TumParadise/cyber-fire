package com.cyberfile.app

import com.cyberfile.app.domain.model.FileCategory
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.SearchQuery
import com.cyberfile.app.domain.model.categoryOf
import com.cyberfile.app.domain.model.extensionOf
import com.cyberfile.app.domain.model.isZip
import com.cyberfile.app.domain.model.parseExtensions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryTest {
    private fun file(name: String, size: Long = 100, modified: Long = 1_000) =
        FileItem(name, "/r/$name", false, size, modified)
    private fun folder(name: String) = FileItem(name, "/r/$name", true, 0, 1_000)

    @Test fun extensionAndCategory() {
        assertEquals("pdf", extensionOf("Report.PDF"))
        assertEquals("", extensionOf(".bashrc"))
        assertEquals("", extensionOf("name."))
        assertEquals("", extensionOf("noext"))
        assertEquals("gz", extensionOf("a.tar.gz"))
        assertEquals(FileCategory.IMAGES, categoryOf("a.JPG"))
        assertEquals(FileCategory.VIDEOS, categoryOf("a.mp4"))
        assertEquals(FileCategory.AUDIO, categoryOf("a.flac"))
        assertEquals(FileCategory.DOCUMENTS, categoryOf("a.docx"))
        assertEquals(FileCategory.APK, categoryOf("a.apk"))
        assertEquals(FileCategory.ARCHIVES, categoryOf("a.7z"))
        assertEquals(FileCategory.OTHER, categoryOf("a.xyz"))
        assertEquals(FileCategory.OTHER, categoryOf("noext"))
    }

    @Test fun onlyRealZipFilesCanBeExtracted() {
        assertTrue(file("a.zip").isZip())
        assertTrue(file("B.ZIP").isZip())
        assertFalse(file("a.rar").isZip())
        assertFalse(file("zip").isZip())
        assertFalse(folder("folder.zip").isZip())
    }

    @Test fun emptyQueryMatchesEverything() {
        val q = SearchQuery()
        assertTrue(q.isEmpty)
        assertTrue(q.matches(file("a.txt")))
        assertTrue(q.matches(folder("dir")))
        assertTrue(SearchQuery(text = "   ").isEmpty)
    }

    @Test fun textIsCaseInsensitiveAndAllWordsMustMatch() {
        val q = SearchQuery(text = "holiday PHOTO")
        assertTrue(q.matches(file("My_photo_holiday.JPG")))
        assertFalse(q.matches(file("holiday.jpg")))
        assertTrue(q.matches(folder("Holiday photos")))
    }

    @Test fun thaiNameMatches() {
        assertTrue(SearchQuery(text = "รายงาน").matches(file("รายงานประจำเดือน.pdf")))
        assertFalse(SearchQuery(text = "สรุป").matches(file("รายงานประจำเดือน.pdf")))
    }

    @Test fun extensionFilter() {
        val q = SearchQuery(extensions = parseExtensions(".PDF, docx"))
        assertTrue(q.matches(file("a.pdf")))
        assertTrue(q.matches(file("a.DOCX")))
        assertFalse(q.matches(file("a.txt")))
        assertFalse(q.matches(file("pdf")))
    }

    @Test fun categoryFilterAndExtensionCombine() {
        val q = SearchQuery(category = FileCategory.IMAGES, extensions = setOf("png"))
        assertTrue(q.matches(file("a.png")))
        assertFalse(q.matches(file("a.jpg")))
        assertFalse(q.matches(file("a.pdf")))
    }

    @Test fun sizeAndDateFilters() {
        val q = SearchQuery(minSizeBytes = 100, maxSizeBytes = 200, modifiedAfter = 5_000)
        assertTrue(q.matches(file("a", size = 100, modified = 5_000)))
        assertTrue(q.matches(file("a", size = 200, modified = 9_000)))
        assertFalse(q.matches(file("a", size = 99, modified = 9_000)))
        assertFalse(q.matches(file("a", size = 201, modified = 9_000)))
        assertFalse(q.matches(file("a", size = 150, modified = 4_999)))
    }

    @Test fun fileOnlyFiltersExcludeFolders() {
        assertFalse(SearchQuery(category = FileCategory.IMAGES).matches(folder("Pictures")))
        assertFalse(SearchQuery(minSizeBytes = 0).matches(folder("dir")))
        assertFalse(SearchQuery(modifiedAfter = 0).matches(folder("dir")))
        assertTrue(SearchQuery(text = "pic").matches(folder("Pictures")))
    }

    @Test fun filesOnlyExcludesFoldersEvenWithoutOtherFilters() {
        val q = SearchQuery(filesOnly = true)
        assertFalse(q.isEmpty)
        assertFalse(q.matches(folder("dir")))
        assertTrue(q.matches(file("a.txt")))
    }

    @Test fun parseExtensionsHandlesSeparatorsAndJunk() {
        assertEquals(setOf("pdf", "mp4", "jpg"), parseExtensions("pdf, .MP4;jpg"))
        assertEquals(emptySet<String>(), parseExtensions("  , ; ."))
    }
}

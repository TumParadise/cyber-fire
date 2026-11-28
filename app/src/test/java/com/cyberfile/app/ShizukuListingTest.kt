package com.cyberfile.app

import com.cyberfile.app.shizuku.DirectoryListingCodec
import com.cyberfile.app.shizuku.RemoteEntry
import com.cyberfile.app.shizuku.isAllowedShizukuPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class ShizukuListingTest {

    private fun encode(entries: List<RemoteEntry>): ByteArray =
        ByteArrayOutputStream().also {
            DirectoryListingCodec.writeListing(it, entries.asSequence())
        }.toByteArray()

    private fun decode(bytes: ByteArray) = DirectoryListingCodec.read(ByteArrayInputStream(bytes))

    @Test
    fun roundTrip_largeListingWithThaiNames() {
        val entries = List(20_000) { RemoteEntry("ไฟล์ $it", it % 2 == 0, it.toLong(), 1000L + it) }
        assertEquals(entries, decode(encode(entries)))
    }

    @Test
    fun emptyFolder_isValid() {
        assertEquals(emptyList<RemoteEntry>(), decode(encode(emptyList())))
    }

    @Test
    fun truncatedAtAnyPoint_isAnError() {
        val bytes = encode(listOf(RemoteEntry("a", false, 1, 2), RemoteEntry("b", true, 0, 3)))
        for (length in 0 until bytes.size) {
            assertThrows(IOException::class.java) { decode(bytes.copyOf(length)) }
        }
    }

    @Test
    fun errorReply_isThrownNotShownAsEmpty() {
        val output = ByteArrayOutputStream()
        DirectoryListingCodec.writeError(output, "Cannot read folder")
        val error = assertThrows(IOException::class.java) { decode(output.toByteArray()) }
        assertEquals("Cannot read folder", error.message)
    }

    @Test
    fun pathPolicy() {
        assertTrue(isAllowedShizukuPath("/storage/emulated/0/Android/data"))
        assertTrue(isAllowedShizukuPath("/storage/emulated/0/Android/obb/com.example/x"))
        assertTrue(isAllowedShizukuPath("/storage/emulated/10/Android/data/a"))
        assertFalse(isAllowedShizukuPath("/storage/emulated/0/Android"))
        assertFalse(isAllowedShizukuPath("/storage/emulated/0/Android/database"))
        assertFalse(isAllowedShizukuPath("/storage/emulated/0/Download"))
        assertFalse(isAllowedShizukuPath("/data/data/com.example"))
    }
}

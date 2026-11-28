package com.cyberfile.app.shizuku

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

data class RemoteEntry(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long
)

/**
 * Wire format between the user service and the app. A stream is used because one
 * Binder reply is limited to about 1 MB. A listing is only valid if the end marker
 * arrives, so a service that dies halfway is never shown as a shorter folder.
 */
object DirectoryListingCodec {
    private const val STATUS_OK = 0
    private const val STATUS_ERROR = 1
    private const val ENTRY = 1
    private const val END = 0

    fun writeListing(output: OutputStream, entries: Sequence<RemoteEntry>) {
        val data = DataOutputStream(output.buffered())
        data.writeByte(STATUS_OK)
        for (entry in entries) {
            data.writeByte(ENTRY)
            data.writeUTF(entry.name)
            data.writeBoolean(entry.isDirectory)
            data.writeLong(entry.sizeBytes)
            data.writeLong(entry.lastModified)
        }
        data.writeByte(END)
        data.flush()
    }

    fun writeError(output: OutputStream, message: String) {
        val data = DataOutputStream(output.buffered())
        data.writeByte(STATUS_ERROR)
        data.writeUTF(message.take(1000))
        data.flush()
    }

    @Throws(IOException::class)
    fun read(input: InputStream, checkCancelled: () -> Unit = {}): List<RemoteEntry> {
        val data = DataInputStream(input.buffered())
        when (val status = data.readUnsignedByte()) {
            STATUS_OK -> Unit
            STATUS_ERROR -> throw IOException(data.readUTF())
            else -> throw IOException("Unknown listing status: $status")
        }
        val entries = mutableListOf<RemoteEntry>()
        while (true) {
            checkCancelled()
            when (val marker = data.readUnsignedByte()) {
                END -> return entries
                ENTRY -> entries += RemoteEntry(
                    name = data.readUTF(),
                    isDirectory = data.readBoolean(),
                    sizeBytes = data.readLong(),
                    lastModified = data.readLong()
                )
                else -> throw IOException("Unknown listing marker: $marker")
            }
        }
    }
}

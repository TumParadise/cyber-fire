package com.cyberfile.app.data.fileops

import java.io.File
import java.util.UUID

/** "a.txt" -> "a (1).txt"; folders and dot-files keep the whole name as the stem. */
internal fun freeName(directory: File, name: String, isDirectory: Boolean): File {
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

/** A hidden name for an unfinished copy; it is renamed to the real name only when complete. */
internal fun temporaryFile(directory: File) =
    File(directory, ".cyberfile-partial-${UUID.randomUUID()}")

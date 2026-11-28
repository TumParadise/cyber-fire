package com.cyberfile.app.domain.model

/** A single file or folder entry. */
data class FileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val location: FileLocation = FileLocation.DirectPath(path)
)

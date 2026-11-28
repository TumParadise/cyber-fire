package com.cyberfile.app.domain.storage

import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation

/**
 * Common contract for storage backends.
 *
 * Implementations may represent direct file-system access,
 * Storage Access Framework, MediaStore, or other storage sources.
 */
interface StorageProvider {

    /**
     * Returns true when this provider can handle the supplied location.
     */
    fun supports(location: FileLocation): Boolean

    /**
     * Lists the direct children of a directory.
     */
    suspend fun list(
        parent: FileLocation
    ): Result<List<FileItem>>

    /**
     * Creates a folder inside the supplied parent directory.
     */
    suspend fun createFolder(
        parent: FileLocation,
        name: String
    ): Result<FileItem>

    /**
     * Renames a file or directory.
     */
    suspend fun rename(
        item: FileItem,
        newName: String
    ): Result<FileItem>

    /**
     * Deletes one or more entries.
     *
     * Individual failures are reported separately so a batch
     * operation does not lose information about partial success.
     */
    suspend fun delete(
        items: List<FileItem>,
        onProgress: (FileItem) -> Unit = {}
    ): StorageOperationResult
}

data class StorageOperationResult(
    val succeeded: List<FileItem> = emptyList(),
    val failed: List<StorageOperationFailure> = emptyList()
) {
    val isSuccessful: Boolean
        get() = failed.isEmpty()
}

data class StorageOperationFailure(
    val item: FileItem,
    val reason: String,
    val cause: Throwable? = null
)

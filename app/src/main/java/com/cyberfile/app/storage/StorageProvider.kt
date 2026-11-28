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

   */**
     * Returns true when this *rovider can handle the supplied lo*ation.
     */
    fun supports(lo*ation: FileLocation): Boolean

   */**
     * Lists the direct childr*n of a directory.
     */
    susp*nd fun list(
        parent: FileL*cation
    ): Result<List<FileItem*>

    /**
     * Creates a folder*inside the supplied parent directo*y.
     */
    suspend fun createF*lder(
        parent: FileLocation*
        name: String
    ): Resul*<FileItem>

    /**
     * Renames*a file or directory.
     */
    s*spend fun rename(
        item: Fi*eItem,
        newName: String
   *): Result<FileItem>

    /**
     * Deletes one or more entries.
    **
     * Individual failures are r*ported separately so a batch
     * operation does not lose informati*n about partial success.
     */
 *  suspend fun delete(
        item*: List<FileItem>,
        onProgre*s: (FileItem) -> Unit = {}
    ): *torageOperationResult
}

data clas* StorageOperationResult(
    val s*cceeded: List<FileItem> = emptyLis*(),
    val failed: List<StorageOp*rationFailure> = emptyList()
) {
 *  val isSuccessful: Boolean
      * get() = failed.isEmpty()
}

data *lass StorageOperationFailure(
    *al item: FileItem,
    val reason:*String,
    val cause: Throwable? * null
)

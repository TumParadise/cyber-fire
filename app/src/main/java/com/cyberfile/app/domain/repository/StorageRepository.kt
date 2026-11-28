package com.cyberfile.app.domain.repository

import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.DuplicateGroup
import com.cyberfile.app.domain.model.ExtractResult
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.SearchOutcome
import com.cyberfile.app.domain.model.SearchQuery
import com.cyberfile.app.domain.model.StorageAnalysis
import com.cyberfile.app.domain.model.StorageInfo
import com.cyberfile.app.domain.model.TransferMode

/** Single entry point the UI layer talks to for file-system access. */
interface StorageRepository {
    /** Root of the primary shared storage, e.g. /storage/emulated/0 */
    val rootPath: String

    suspend fun listFiles(path: String): Result<List<FileItem>>
    suspend fun rename(item: FileItem, newName: String): Result<Unit>
    suspend fun createFolder(parentPath: String, name: String): Result<Unit>
    suspend fun findConflicts(
        sources: List<FileItem>, destinationDir: String, mode: TransferMode
    ): Result<List<String>>
    suspend fun transfer(
        sources: List<FileItem>,
        destinationDir: String,
        mode: TransferMode,
        policy: ConflictPolicy,
        onProgress: (String) -> Unit
    ): OperationResult
    suspend fun delete(items: List<FileItem>, onProgress: (String) -> Unit): OperationResult
    suspend fun getStorageInfo(): Result<StorageInfo>

    /**
     * Extracts a ZIP into a new folder next to it. Failures come back in the result; only
     * cancellation is thrown. Nothing is left behind when it fails or is cancelled.
     */
    suspend fun extractZip(item: FileItem, onProgress: (String) -> Unit): ExtractResult

    // The three calls below can take a while: they run off the main thread and stop when the
    // calling coroutine is cancelled (the CancellationException propagates to the caller).

    /** Matches under [startPath]; see FileScanner.search for how [limit] and [newestFirst] behave. */
    suspend fun search(
        startPath: String,
        query: SearchQuery,
        limit: Int,
        newestFirst: Boolean,
        onProgress: (Int) -> Unit
    ): SearchOutcome

    /** Scans all shared storage once: totals per category, biggest files, duplicate candidates. */
    suspend fun analyzeStorage(onProgress: (Int) -> Unit): StorageAnalysis

    /** Compares the candidates by size, then content. Read-only. */
    suspend fun findDuplicates(
        candidates: List<FileItem>,
        onProgress: (String) -> Unit
    ): List<DuplicateGroup>
}

package com.cyberfile.app.domain.repository

import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.DuplicateGroup
import com.cyberfile.app.domain.model.ExtractResult
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.SearchOutcome
import com.cyberfile.app.domain.model.SearchQuery
import com.cyberfile.app.domain.model.StorageAnalysis
import com.cyberfile.app.domain.model.StorageInfo
import com.cyberfile.app.domain.model.TransferMode

/** Single entry point the UI layer talks to for storage access. */
interface StorageRepository {
    val rootPath: String

    suspend fun listFiles(location: FileLocation): Result<List<FileItem>>
    suspend fun listFiles(path: String): Result<List<FileItem>> =
        listFiles(FileLocation.DirectPath(path))

    suspend fun rename(item: FileItem, newName: String): Result<Unit>

    suspend fun createFolder(parent: FileLocation, name: String): Result<Unit>
    suspend fun createFolder(parentPath: String, name: String): Result<Unit> =
        createFolder(FileLocation.DirectPath(parentPath), name)

    suspend fun findConflicts(
        sources: List<FileItem>, destination: FileLocation, mode: TransferMode
    ): Result<List<String>>
    suspend fun findConflicts(
        sources: List<FileItem>, destinationDir: String, mode: TransferMode
    ): Result<List<String>> = findConflicts(
        sources,
        FileLocation.DirectPath(destinationDir),
        mode
    )

    suspend fun transfer(
        sources: List<FileItem>,
        destination: FileLocation,
        mode: TransferMode,
        policy: ConflictPolicy,
        onProgress: (String) -> Unit
    ): OperationResult
    suspend fun transfer(
        sources: List<FileItem>,
        destinationDir: String,
        mode: TransferMode,
        policy: ConflictPolicy,
        onProgress: (String) -> Unit
    ): OperationResult = transfer(
        sources,
        FileLocation.DirectPath(destinationDir),
        mode,
        policy,
        onProgress
    )

    suspend fun delete(items: List<FileItem>, onProgress: (String) -> Unit): OperationResult
    suspend fun getStorageInfo(): Result<StorageInfo>
    suspend fun extractZip(item: FileItem, onProgress: (String) -> Unit): ExtractResult
    suspend fun search(
        startPath: String,
        query: SearchQuery,
        limit: Int,
        newestFirst: Boolean,
        onProgress: (Int) -> Unit
    ): SearchOutcome
    suspend fun analyzeStorage(onProgress: (Int) -> Unit): StorageAnalysis
    suspend fun findDuplicates(
        candidates: List<FileItem>,
        onProgress: (String) -> Unit
    ): List<DuplicateGroup>
}

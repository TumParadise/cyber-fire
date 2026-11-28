package com.cyberfile.app.data.repository

import android.os.Environment
import com.cyberfile.app.data.fileops.FileOperations
import com.cyberfile.app.data.fileops.FileScanner
import com.cyberfile.app.data.fileops.ZipExtractor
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
import com.cyberfile.app.domain.repository.StorageRepository
import com.cyberfile.app.domain.storage.StorageProviderRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val ANALYSIS_TOP_FILES = 30

/**
 * Storage repository.
 *
 * Basic file browsing, folder creation, rename, and transfer operations
 * are routed through StorageProviderRegistry.
 *
 * Delete, search, analysis, duplicate detection,
 * and ZIP extraction continue to use the existing backend
 * until their provider migration is completed.
 */
@Singleton
class StorageRepositoryImpl @Inject constructor(
    private val storageProviderRegistry: StorageProviderRegistry
) : StorageRepository {

    override val rootPath: String =
        Environment.getExternalStorageDirectory().absolutePath

    private val operations = FileOperations()
    private val scanner = FileScanner(rootPath)
    private val zipExtractor = ZipExtractor()

    override suspend fun listFiles(
        path: String
    ): Result<List<FileItem>> {
        val location = FileLocation.DirectPath(path)
        val provider = storageProviderRegistry.providerFor(location)

        return provider.list(location)
    }

    override suspend fun rename(
        item: FileItem,
        newName: String
    ): Result<Unit> {
        val provider = storageProviderRegistry.providerFor(item.location)

        return provider.rename(
            item = item,
            newName = newName
        ).map { Unit }
    }

    override suspend fun createFolder(
        parentPath: String,
        name: String
    ): Result<Unit> {
        val location = FileLocation.DirectPath(parentPath)
        val provider = storageProviderRegistry.providerFor(location)

        return provider.createFolder(
            parent = location,
            name = name
        ).map { Unit }
    }

    override suspend fun findConflicts(
        sources: List<FileItem>,
        destinationDir: String,
        mode: TransferMode
    ): Result<List<String>> {
        val destination = FileLocation.DirectPath(destinationDir)
        val provider = storageProviderRegistry.providerFor(destination)

        return provider.findConflicts(
            sources = sources,
            destination = destination,
            mode = mode
        )
    }

    override suspend fun transfer(
        sources: List<FileItem>,
        destinationDir: String,
        mode: TransferMode,
        policy: ConflictPolicy,
        onProgress: (String) -> Unit
    ): OperationResult {
        val destination = FileLocation.DirectPath(destinationDir)
        val provider = storageProviderRegistry.providerFor(destination)

        return provider.transfer(
            sources = sources,
            destination = destination,
            mode = mode,
            policy = policy,
            onProgress = { item -> onProgress(item.name) }
        )
    }

    override suspend fun delete(
        items: List<FileItem>,
        onProgress: (String) -> Unit
    ): OperationResult =
        withContext(Dispatchers.IO) {
            operations.delete(
                items.map { it.path },
                checkCancelled = {
                    ensureActive()
                },
                onProgress = onProgress
            )
        }

    override suspend fun getStorageInfo(): Result<StorageInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val root =
                    Environment.getExternalStorageDirectory()

                val total = root.totalSpace
                val free = root.freeSpace

                StorageInfo(
                    totalBytes = total,
                    usedBytes = total - free,
                    freeBytes = free
                )
            }
        }

    override suspend fun extractZip(
        item: FileItem,
        onProgress: (String) -> Unit
    ): ExtractResult =
        withContext(Dispatchers.IO) {
            zipExtractor.extract(
                item.path,
                checkCancelled = {
                    ensureActive()
                },
                onProgress = onProgress
            )
        }

    override suspend fun search(
        startPath: String,
        query: SearchQuery,
        limit: Int,
        newestFirst: Boolean,
        onProgress: (Int) -> Unit
    ): SearchOutcome =
        withContext(Dispatchers.IO) {
            scanner.search(
                startPath,
                query,
                limit,
                newestFirst,
                checkCancelled = {
                    ensureActive()
                },
                onProgress = onProgress
            )
        }

    override suspend fun analyzeStorage(
        onProgress: (Int) -> Unit
    ): StorageAnalysis =
        withContext(Dispatchers.IO) {
            scanner.analyze(
                rootPath,
                topN = ANALYSIS_TOP_FILES,
                checkCancelled = {
                    ensureActive()
                },
                onProgress = onProgress
            )
        }

    override suspend fun findDuplicates(
        candidates: List<FileItem>,
        onProgress: (String) -> Unit
    ): List<DuplicateGroup> =
        withContext(Dispatchers.IO) {
            scanner.findDuplicates(
                candidates,
                checkCancelled = {
                    ensureActive()
                },
                onProgress = onProgress
            )
        }

    private fun File.toFileItem(): FileItem =
        FileItem(
            name = name,
            path = absolutePath,
            isDirectory = isDirectory,
            sizeBytes = if (isDirectory) 0L else length(),
            lastModified = lastModified(),
            location = FileLocation.DirectPath(absolutePath)
        )
}

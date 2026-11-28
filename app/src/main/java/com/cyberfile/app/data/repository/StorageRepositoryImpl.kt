package com.cyberfile.app.data.repository

import android.os.Environment
import com.cyberfile.app.data.fileops.FileOperations
import com.cyberfile.app.data.fileops.FileScanner
import com.cyberfile.app.data.fileops.ZipExtractor
import com.cyberfile.app.data.storage.ShizukuStorageProvider
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.DuplicateGroup
import com.cyberfile.app.domain.model.ExtractResult
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.FileOpException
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
import javax.inject.Inject
import javax.inject.Singleton

private const val ANALYSIS_TOP_FILES = 30

@Singleton
class StorageRepositoryImpl @Inject constructor(
    private val storageProviderRegistry: StorageProviderRegistry,
    private val shizukuProvider: ShizukuStorageProvider
) : StorageRepository {

    override val rootPath: String =
        Environment.getExternalStorageDirectory().absolutePath

    private val operations = FileOperations()
    private val scanner = FileScanner(rootPath)
    private val zipExtractor = ZipExtractor()

    override suspend fun listFiles(
        location: FileLocation
    ): Result<List<FileItem>> {
        return storageProviderRegistry.providerFor(location).list(location)
    }

    override suspend fun rename(
        item: FileItem,
        newName: String
    ): Result<Unit> {
        return storageProviderRegistry.providerFor(item.location)
            .rename(item, newName)
            .map { Unit }
    }

    override suspend fun createFolder(
        parent: FileLocation,
        name: String
    ): Result<Unit> {
        return storageProviderRegistry.providerFor(parent)
            .createFolder(parent, name)
            .map { Unit }
    }

    override suspend fun findConflicts(
        sources: List<FileItem>,
        destination: FileLocation,
        mode: TransferMode
    ): Result<List<String>> {
        if (sources.any { it.location is FileLocation.ShizukuPath }) {
            if (!isCopyOut(sources, destination, mode)) {
                return Result.failure(
                    FileOpException(FileErrorReason.UNSUPPORTED, sources.first().name)
                )
            }
            return shizukuProvider.findCopyOutConflicts(sources, destination.value)
        }
        return storageProviderRegistry.providerFor(destination).findConflicts(
            sources = sources,
            destination = destination,
            mode = mode
        )
    }

    override suspend fun transfer(
        sources: List<FileItem>,
        destination: FileLocation,
        mode: TransferMode,
        policy: ConflictPolicy,
        onProgress: (String) -> Unit
    ): OperationResult {
        // Items from Android/data or Android/obb can only be copied out, into a normal folder.
        if (sources.any { it.location is FileLocation.ShizukuPath }) {
            if (!isCopyOut(sources, destination, mode)) {
                return OperationResult(
                    failures = sources.map { FileFailure(it.name, FileErrorReason.UNSUPPORTED) }
                )
            }
            return shizukuProvider.copyOut(sources, destination.value, policy) { onProgress(it.name) }
        }
        return storageProviderRegistry.providerFor(destination).transfer(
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
    ): OperationResult = withContext(Dispatchers.IO) {
        // FileOperations works on plain paths, so other kinds of location must never reach it.
        if (items.any { it.location is FileLocation.ShizukuPath }) {
            return@withContext OperationResult(
                failures = items.map { FileFailure(it.name, FileErrorReason.UNSUPPORTED) }
            )
        }
        operations.delete(
            items.map { it.path },
            checkCancelled = { ensureActive() },
            onProgress = onProgress
        )
    }

    override suspend fun getStorageInfo(): Result<StorageInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val root = Environment.getExternalStorageDirectory()
                val total = root.totalSpace
                val free = root.freeSpace
                StorageInfo(totalBytes = total, usedBytes = total - free, freeBytes = free)
            }
        }

    override suspend fun extractZip(
        item: FileItem,
        onProgress: (String) -> Unit
    ): ExtractResult = withContext(Dispatchers.IO) {
        zipExtractor.extract(
            item.path,
            checkCancelled = { ensureActive() },
            onProgress = onProgress
        )
    }

    override suspend fun search(
        startPath: String,
        query: SearchQuery,
        limit: Int,
        newestFirst: Boolean,
        onProgress: (Int) -> Unit
    ): SearchOutcome = withContext(Dispatchers.IO) {
        scanner.search(
            startPath,
            query,
            limit,
            newestFirst,
            checkCancelled = { ensureActive() },
            onProgress = onProgress
        )
    }

    override suspend fun analyzeStorage(
        onProgress: (Int) -> Unit
    ): StorageAnalysis = withContext(Dispatchers.IO) {
        scanner.analyze(
            rootPath,
            topN = ANALYSIS_TOP_FILES,
            checkCancelled = { ensureActive() },
            onProgress = onProgress
        )
    }

    override suspend fun findDuplicates(
        candidates: List<FileItem>,
        onProgress: (String) -> Unit
    ): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        scanner.findDuplicates(
            candidates,
            checkCancelled = { ensureActive() },
            onProgress = onProgress
        )
    }

    private fun isCopyOut(sources: List<FileItem>, destination: FileLocation, mode: TransferMode) =
        mode == TransferMode.COPY &&
            destination is FileLocation.DirectPath &&
            sources.all { it.location is FileLocation.ShizukuPath }
}

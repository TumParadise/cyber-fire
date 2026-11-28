package com.cyberfile.app.data.storage

import com.cyberfile.app.data.fileops.FileOperations
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.TransferMode
import com.cyberfile.app.domain.storage.StorageOperationFailure
import com.cyberfile.app.domain.storage.StorageOperationResult
import com.cyberfile.app.domain.storage.StorageProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

@Singleton
class DirectFileStorageProvider @Inject constructor() : StorageProvider {

    private val operations = FileOperations()

    override fun supports(location: FileLocation): Boolean {
        return location is FileLocation.DirectPath
    }

    override suspend fun list(
        parent: FileLocation
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val directory = parent.requireDirectFile()

            if (!directory.exists()) {
                throw IOException("Folder does not exist: ${directory.absolutePath}")
            }

            if (!directory.isDirectory) {
                throw IOException("Location is not a folder: ${directory.absolutePath}")
            }

            val children = directory.listFiles()
                ?: throw IOException("Cannot read folder: ${directory.absolutePath}")

            children.map { it.toFileItem() }
        }
    }

    override suspend fun createFolder(
        parent: FileLocation,
        name: String
    ): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            val parentDirectory = parent.requireDirectFile()
            operations.createFolder(parentDirectory.absolutePath, name)
            File(parentDirectory, name.trim()).toFileItem()
        }
    }

    override suspend fun rename(
        item: FileItem,
        newName: String
    ): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            val source = item.location.requireDirectFile()
            operations.renameEntry(source.absolutePath, newName)
            File(source.parentFile, newName.trim()).toFileItem()
        }
    }

    override suspend fun findConflicts(
        sources: List<FileItem>,
        destination: FileLocation,
        mode: TransferMode
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            operations.findConflicts(
                sources = sources.map { it.location.requireDirectFile().absolutePath },
                destinationDir = destination.requireDirectFile().absolutePath,
                mode = mode
            )
        }
    }

    override suspend fun transfer(
        sources: List<FileItem>,
        destination: FileLocation,
        mode: TransferMode,
        policy: ConflictPolicy,
        onProgress: (FileItem) -> Unit
    ): OperationResult = withContext(Dispatchers.IO) {
        val itemsByPath = sources.associateBy {
            it.location.requireDirectFile().absolutePath
        }
        val itemsByName = sources.groupBy { it.name }

        operations.transfer(
            sources = itemsByPath.keys.toList(),
            destinationDir = destination.requireDirectFile().absolutePath,
            mode = mode,
            policy = policy,
            checkCancelled = {
                coroutineContext.ensureActive()
            },
            onProgress = { name ->
                itemsByName[name]?.firstOrNull()?.let(onProgress)
            }
        )
    }

    override suspend fun delete(
        items: List<FileItem>,
        onProgress: (FileItem) -> Unit
    ): StorageOperationResult = withContext(Dispatchers.IO) {
        val succeeded = mutableListOf<FileItem>()
        val failed = mutableListOf<StorageOperationFailure>()

        for (item in items) {
            coroutineContext.ensureActive()

            try {
                val file = item.location.requireDirectFile()
                val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()

                if (!deleted && file.exists()) {
                    throw IOException("Cannot delete: ${file.absolutePath}")
                }

                succeeded += item
            } catch (error: Exception) {
                failed += StorageOperationFailure(
                    item = item,
                    reason = error.message ?: "Delete failed",
                    cause = error
                )
            }

            onProgress(item)
        }

        StorageOperationResult(
            succeeded = succeeded,
            failed = failed
        )
    }

    private fun FileLocation.requireDirectFile(): File {
        val directPath = this as? FileLocation.DirectPath
            ?: throw IllegalArgumentException(
                "DirectFileStorageProvider supports DirectPath only"
            )

        return File(directPath.value)
    }

    private fun File.toFileItem(): FileItem {
        return FileItem(
            name = name,
            path = absolutePath,
            isDirectory = isDirectory,
            sizeBytes = if (isDirectory) 0L else length(),
            lastModified = lastModified(),
            location = FileLocation.DirectPath(absolutePath)
        )
    }
}

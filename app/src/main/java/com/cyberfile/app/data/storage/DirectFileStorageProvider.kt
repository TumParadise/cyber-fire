package com.cyberfile.app.data.storage

import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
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

    override fun supports(location: FileLocation): Boolean {
        return location is FileLocation.DirectPath
    }

    override suspend fun list(
        parent: FileLocation
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val directory = parent.requireDirectFile()

            if (!directory.exists()) {
                throw IOException(
                    "Folder does not exist: ${directory.absolutePath}"
                )
            }

            if (!directory.isDirectory) {
                throw IOException(
                    "Location is not a folder: ${directory.absolutePath}"
                )
            }

            val children = directory.listFiles()
                ?: throw IOException(
                    "Cannot read folder: ${directory.absolutePath}"
                )

            children.map { it.toFileItem() }
        }
    }

    override suspend fun createFolder(
        parent: FileLocation,
        name: String
    ): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidName(name)

            val parentDirectory = parent.requireDirectFile()
            val newDirectory = File(parentDirectory, name)

            if (newDirectory.exists()) {
                throw IOException(
                    "A file or folder with this name already exists"
                )
            }

            if (!newDirectory.mkdir()) {
                throw IOException(
                    "Cannot create folder: ${newDirectory.absolutePath}"
                )
            }

            newDirectory.toFileItem()
        }
    }

    override suspend fun rename(
        item: FileItem,
        newName: String
    ): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidName(newName)

            val source = item.location.requireDirectFile()

            val parent = source.parentFile
                ?: throw IOException("Item has no parent folder")

            val destination = File(parent, newName)

            if (destination.exists()) {
                throw IOException(
                    "A file or folder with this name already exists"
                )
            }

            if (!source.renameTo(destination)) {
                throw IOException(
                    "Cannot rename: ${source.absolutePath}"
                )
            }

            destination.toFileItem()
        }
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

                val deleted = if (file.isDirectory) {
                    file.deleteRecursively()
                } else {
                    file.delete()
                }

                if (!deleted && file.exists()) {
                    throw IOException(
                        "Cannot delete: ${file.absolutePath}"
                    )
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

    private fun requireValidName(name: String) {
        require(name.isNotBlank()) {
            "Name cannot be blank"
        }

        require('/' !in name && '\\' !in name) {
            "Name cannot contain path separators"
        }

        require(name != "." && name != "..") {
            "Invalid file name"
        }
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

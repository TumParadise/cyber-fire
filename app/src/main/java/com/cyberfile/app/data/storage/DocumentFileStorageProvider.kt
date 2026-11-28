package com.cyberfile.app.data.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.TransferMode
import com.cyberfile.app.domain.storage.StorageOperationFailure
import com.cyberfile.app.domain.storage.StorageOperationResult
import com.cyberfile.app.domain.storage.StorageProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DocumentFileStorageProvider @Inject constructor(
    @ApplicationContext private val context: Context
) : StorageProvider {
    override fun supports(location: FileLocation) = location is FileLocation.DocumentUri

    override suspend fun list(parent: FileLocation): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val directory = parent.requireDocumentFile()
            if (!directory.exists() || !directory.isDirectory) throw IOException("Document location is not a readable folder")
            directory.listFiles().map { it.toFileItem() }
        }
    }

    override suspend fun createFolder(parent: FileLocation, name: String): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidName(name)
            val directory = parent.requireDocumentFile()
            if (directory.findFile(name) != null) throw IOException("A file or folder with this name already exists")
            (directory.createDirectory(name) ?: throw IOException("Cannot create document folder")).toFileItem()
        }
    }

    override suspend fun rename(item: FileItem, newName: String): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            requireValidName(newName)
            val document = item.location.requireDocumentFile()
            if (!document.renameTo(newName)) throw IOException("Cannot rename document: ${item.name}")
            document.toFileItem()
        }
    }

    override suspend fun findConflicts(sources: List<FileItem>, destination: FileLocation, mode: TransferMode): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val directory = destination.requireDocumentFile()
            sources.mapNotNull { if (directory.findFile(it.name) != null) it.name else null }
        }
    }

    override suspend fun transfer(sources: List<FileItem>, destination: FileLocation, mode: TransferMode, policy: ConflictPolicy, onProgress: (FileItem) -> Unit): OperationResult =
        OperationResult(failures = sources.map { FileFailure(it.name, FileErrorReason.UNSUPPORTED) })

    override suspend fun delete(items: List<FileItem>, onProgress: (FileItem) -> Unit): StorageOperationResult = withContext(Dispatchers.IO) {
        val succeeded = mutableListOf<FileItem>()
        val failed = mutableListOf<StorageOperationFailure>()
        items.forEach { item ->
            val error = runCatching {
                val document = item.location.requireDocumentFile()
                if (!document.delete()) throw IOException("Cannot delete document: ${item.name}")
            }.exceptionOrNull()
            if (error == null) succeeded += item else failed += StorageOperationFailure(item, error.message ?: "Delete failed", error)
            onProgress(item)
        }
        StorageOperationResult(succeeded, failed)
    }

    private fun FileLocation.requireDocumentFile(): DocumentFile {
        val value = (this as? FileLocation.DocumentUri)?.value ?: throw IllegalArgumentException("DocumentFileStorageProvider supports DocumentUri only")
        val uri = Uri.parse(value)
        return DocumentFile.fromTreeUri(context, uri) ?: DocumentFile.fromSingleUri(context, uri) ?: throw IOException("Cannot open document URI")
    }

    private fun DocumentFile.toFileItem(): FileItem {
        val displayName = name ?: uri.lastPathSegment ?: "Document"
        return FileItem(displayName, uri.toString(), isDirectory, if (isDirectory) 0L else length(), lastModified(), FileLocation.DocumentUri(uri.toString()))
    }

    private fun requireValidName(name: String) {
        require(name.isNotBlank()) { "Name cannot be blank" }
        require('/' !in name && '\\' !in name) { "Name cannot contain path separators" }
        require(name != "." && name != "..") { "Invalid file name" }
    }
}

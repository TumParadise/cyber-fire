package com.cyberfile.app.domain.storage

import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.TransferMode

interface StorageProvider {

fun supports(location: FileLocation): Boolean

suspend fun list(
parent: FileLocation
): Result<List<FileItem>>

suspend fun createFolder(
parent: FileLocation,
name: String
): Result<FileItem>

suspend fun rename(
item: FileItem,
newName: String
): Result<FileItem>

suspend fun findConflicts(
sources: List<FileItem>,
destination: FileLocation,
mode: TransferMode
): Result<List<String>>

suspend fun transfer(
sources: List<FileItem>,
destination: FileLocation,
mode: TransferMode,
policy: ConflictPolicy,
onProgress: (FileItem) -> Unit = {}
): OperationResult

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

package com.cyberfile.app.data.storage

import android.os.ParcelFileDescriptor
import com.cyberfile.app.domain.model.ConflictPolicy
import com.cyberfile.app.domain.model.FileErrorReason
import com.cyberfile.app.domain.model.FileFailure
import com.cyberfile.app.domain.model.FileItem
import com.cyberfile.app.domain.model.FileLocation
import com.cyberfile.app.domain.model.OperationResult
import com.cyberfile.app.domain.model.ShizukuError
import com.cyberfile.app.domain.model.ShizukuException
import com.cyberfile.app.domain.model.TransferMode
import com.cyberfile.app.domain.storage.StorageOperationFailure
import com.cyberfile.app.domain.storage.StorageOperationResult
import com.cyberfile.app.domain.storage.StorageProvider
import com.cyberfile.app.shizuku.DirectoryListingCodec
import com.cyberfile.app.shizuku.ShizukuAccess
import com.cyberfile.app.shizuku.ShizukuServiceClient
import com.cyberfile.app.shizuku.ShizukuStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val READ_ONLY = "Shizuku locations are read-only"

/** Read-only for now: it can list folders, every other operation is rejected. */
@Singleton
class ShizukuStorageProvider @Inject constructor(
    private val client: ShizukuServiceClient
) : StorageProvider {

    override fun supports(location: FileLocation): Boolean = location is FileLocation.ShizukuPath

    override suspend fun list(parent: FileLocation): Result<List<FileItem>> =
        withContext(Dispatchers.IO) {
            try {
                if (ShizukuAccess.status() != ShizukuStatus.READY) {
                    throw ShizukuException(ShizukuError.NOT_READY, "Shizuku is not ready")
                }
                val path = (parent as FileLocation.ShizukuPath).value
                val pipe = client.get().list(path)
                val entries = ParcelFileDescriptor.AutoCloseInputStream(pipe).use { input ->
                    DirectoryListingCodec.read(input) { ensureActive() }
                }
                Result.success(
                    entries.map { entry ->
                        val childPath = path.trimEnd('/') + "/" + entry.name
                        FileItem(
                            name = entry.name,
                            path = childPath,
                            isDirectory = entry.isDirectory,
                            sizeBytes = entry.sizeBytes,
                            lastModified = entry.lastModified,
                            location = FileLocation.ShizukuPath(childPath)
                        )
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: ShizukuException) {
                Result.failure(e)
            } catch (e: Exception) {
                // Includes RemoteException and RuntimeException from a service that just died.
                val error = if (ShizukuAccess.status() == ShizukuStatus.READY) {
                    ShizukuError.FAILED
                } else {
                    ShizukuError.NOT_READY
                }
                Result.failure(ShizukuException(error, e.message ?: "Shizuku listing failed", e))
            }
        }

    override suspend fun createFolder(parent: FileLocation, name: String): Result<FileItem> =
        Result.failure(UnsupportedOperationException(READ_ONLY))

    override suspend fun rename(item: FileItem, newName: String): Result<FileItem> =
        Result.failure(UnsupportedOperationException(READ_ONLY))

    override suspend fun findConflicts(
        sources: List<FileItem>,
        destination: FileLocation,
        mode: TransferMode
    ): Result<List<String>> = Result.failure(UnsupportedOperationException(READ_ONLY))

    override suspend fun transfer(
        sources: List<FileItem>,
        destination: FileLocation,
        mode: TransferMode,
        policy: ConflictPolicy,
        onProgress: (FileItem) -> Unit
    ): OperationResult =
        OperationResult(failures = sources.map { FileFailure(it.name, FileErrorReason.UNSUPPORTED) })

    override suspend fun delete(
        items: List<FileItem>,
        onProgress: (FileItem) -> Unit
    ): StorageOperationResult =
        StorageOperationResult(failed = items.map { StorageOperationFailure(it, READ_ONLY) })
}

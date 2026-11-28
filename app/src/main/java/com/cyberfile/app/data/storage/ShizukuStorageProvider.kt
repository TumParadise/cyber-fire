package com.cyberfile.app.data.storage

import android.os.ParcelFileDescriptor
import android.os.RemoteException
import com.cyberfile.app.data.fileops.CopyOutOperations
import com.cyberfile.app.data.fileops.RemoteFileSource
import com.cyberfile.app.data.fileops.RemoteItem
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
import com.cyberfile.app.shizuku.IShizukuFileService
import com.cyberfile.app.shizuku.RemoteEntry
import com.cyberfile.app.shizuku.ShizukuAccess
import com.cyberfile.app.shizuku.ShizukuServiceClient
import com.cyberfile.app.shizuku.ShizukuStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val READ_ONLY = "Shizuku locations are read-only"

/**
 * Read-only: it can list folders and copy items out to normal storage ([copyOut]).
 * Every operation that would change Android/data or Android/obb is rejected.
 */
@Singleton
class ShizukuStorageProvider @Inject constructor(
    private val client: ShizukuServiceClient
) : StorageProvider {

    private val copyOutOperations = CopyOutOperations()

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

    /** Names in [destinationDir] that copying [sources] out would collide with. */
    suspend fun findCopyOutConflicts(sources: List<FileItem>, destinationDir: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching { copyOutOperations.findConflicts(sources.map { it.name }, destinationDir) }
        }

    /** Copies items from Android/data or Android/obb into [destinationDir]. The source is never changed. */
    suspend fun copyOut(
        sources: List<FileItem>,
        destinationDir: String,
        policy: ConflictPolicy,
        onProgress: (FileItem) -> Unit
    ): OperationResult = withContext(Dispatchers.IO) {
        if (sources.any { it.location !is FileLocation.ShizukuPath }) {
            return@withContext OperationResult(
                failures = sources.map { FileFailure(it.name, FileErrorReason.UNSUPPORTED) }
            )
        }
        val service: IShizukuFileService = (try {
            if (ShizukuAccess.status() != ShizukuStatus.READY) null else client.get()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }) ?: return@withContext OperationResult(
            failures = sources.map { FileFailure(it.name, FileErrorReason.SHIZUKU_NOT_READY) }
        )
        val itemsByName = sources.groupBy { it.name }
        copyOutOperations.copy(
            sources = sources.map {
                RemoteItem(it.name, it.location.value, it.isDirectory, it.lastModified)
            },
            destinationDir = File(destinationDir).absolutePath,
            policy = policy,
            source = ServiceFileSource(service),
            checkCancelled = { ensureActive() },
            onProgress = { name -> itemsByName[name]?.firstOrNull()?.let(onProgress) }
        )
    }
}

/** Blocking reads through the user service. Binder failures become IOException so one item fails, not the app. */
private class ServiceFileSource(private val service: IShizukuFileService) : RemoteFileSource {

    override fun list(path: String): List<RemoteEntry> = remote {
        ParcelFileDescriptor.AutoCloseInputStream(service.list(path)).use { DirectoryListingCodec.read(it) }
    }

    override fun openRead(path: String): InputStream = remote {
        ParcelFileDescriptor.AutoCloseInputStream(service.openRead(path))
    }

    private inline fun <T> remote(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: RemoteException) {
        throw IOException(e.message ?: "Shizuku call failed", e)
    } catch (e: RuntimeException) {
        // SecurityException / IllegalStateException from the service, or a dead binder.
        throw IOException(e.message ?: "Shizuku call failed", e)
    }
}

package com.cyberfile.app.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private const val BIND_TIMEOUT_MS = 15_000L
/** Increase when ShizukuFileService or its AIDL changes, so an old process is replaced. */
private const val SERVICE_VERSION = 1

/** Binds the user service once and reuses it until it disconnects. */
@Singleton
class ShizukuServiceClient @Inject constructor(
    @ApplicationContext context: Context
) {
    private val args = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, ShizukuFileService::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("files")
        .version(SERVICE_VERSION)

    private val mutex = Mutex()

    @Volatile
    private var service: IShizukuFileService? = null
    private var pending: CompletableDeferred<IShizukuFileService>? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null || !binder.pingBinder()) {
                pending?.completeExceptionally(IOException("Shizuku returned a dead binder"))
                return
            }
            val connected = IShizukuFileService.Stub.asInterface(binder)
            service = connected
            pending?.complete(connected)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            pending?.completeExceptionally(IOException("Shizuku file service disconnected"))
        }
    }

    suspend fun get(): IShizukuFileService = mutex.withLock {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return@withLock it }
        withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<IShizukuFileService>()
            pending = deferred
            try {
                Shizuku.bindUserService(args, connection)
                withTimeoutOrNull(BIND_TIMEOUT_MS) { deferred.await() }
                    ?: throw IOException("Timed out starting the Shizuku file service")
            } finally {
                pending = null
            }
        }
    }
}

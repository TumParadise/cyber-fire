package com.cyberfile.app.domain.storage

import com.cyberfile.app.domain.model.FileLocation
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StorageProviderRegistry @Inject constructor(
    private val providers: Set<@JvmSuppressWildcards StorageProvider>
) {

    fun providerFor(location: FileLocation): StorageProvider {
        return providers.firstOrNull { provider ->
            provider.supports(location)
        } ?: throw IllegalArgumentException(
            "No StorageProvider supports ${location::class.simpleName}"
        )
    }
}

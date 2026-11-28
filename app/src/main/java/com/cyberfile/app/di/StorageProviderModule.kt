package com.cyberfile.app.di

import com.cyberfile.app.data.storage.DirectFileStorageProvider
import com.cyberfile.app.data.storage.DocumentFileStorageProvider
import com.cyberfile.app.data.storage.ShizukuStorageProvider
import com.cyberfile.app.domain.storage.StorageProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class StorageProviderModule {

    @Binds
    @IntoSet
    @Singleton
    abstract fun bindDirectFileStorageProvider(
        implementation: DirectFileStorageProvider
    ): StorageProvider

    @Binds
    @IntoSet
    @Singleton
    abstract fun bindDocumentFileStorageProvider(
        implementation: DocumentFileStorageProvider
    ): StorageProvider

    @Binds
    @IntoSet
    @Singleton
    abstract fun bindShizukuStorageProvider(
        implementation: ShizukuStorageProvider
    ): StorageProvider
}

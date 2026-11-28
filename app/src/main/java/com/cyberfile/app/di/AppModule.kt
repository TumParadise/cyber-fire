package com.cyberfile.app.di

import com.cyberfile.app.data.repository.StorageRepositoryImpl
import com.cyberfile.app.domain.repository.StorageRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    @Binds
    abstract fun bindStorageRepository(impl: StorageRepositoryImpl): StorageRepository
}

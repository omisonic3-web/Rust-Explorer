package com.example.filexplorer.di

import android.content.Context
import androidx.room.Room
import com.example.filexplorer.data.archive.ArchiveRepositoryImpl
import com.example.filexplorer.data.db.AppDatabase
import com.example.filexplorer.data.local.LocalStorageSource
import com.example.filexplorer.data.repo.*
import com.example.filexplorer.domain.repository.*
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds abstract fun storage(i: StorageRepositoryImpl): StorageRepository
    @Binds abstract fun source(i: LocalStorageSource): StorageSource
    @Binds abstract fun library(i: LibraryRepositoryImpl): LibraryRepository
    @Binds abstract fun trash(i: TrashRepositoryImpl): TrashRepository
    @Binds abstract fun archive(i: ArchiveRepositoryImpl): ArchiveRepository
    @Binds abstract fun insights(i: InsightsRepositoryImpl): InsightsRepository
    @Binds abstract fun remotes(i: com.example.filexplorer.data.remote.RemoteAccountRepositoryImpl): RemoteAccountRepository
}

@Module
@InstallIn(SingletonComponent::class)
object DbModule {
    @Provides @Singleton
    fun db(@ApplicationContext ctx: Context): AppDatabase = Room.databaseBuilder(ctx, AppDatabase::class.java, "explorer.db").addMigrations(com.example.filexplorer.data.db.MIGRATION_1_2, com.example.filexplorer.data.db.MIGRATION_2_3).build()
}

@Module
@InstallIn(SingletonComponent::class)
object NetModule {
    @Provides @Singleton
    fun okHttp(): okhttp3.OkHttpClient = okhttp3.OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build()
}

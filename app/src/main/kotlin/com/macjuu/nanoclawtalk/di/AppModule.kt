package com.macjuu.nanoclawtalk.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.macjuu.nanoclawtalk.data.AndroidPhotoCompressor
import com.macjuu.nanoclawtalk.data.AttachmentFiles
import com.macjuu.nanoclawtalk.data.MobileApi
import com.macjuu.nanoclawtalk.data.PhotoCompressor
import com.macjuu.nanoclawtalk.data.SendScheduler
import com.macjuu.nanoclawtalk.data.ThreadDao
import com.macjuu.nanoclawtalk.data.ThreadDatabase
import com.macjuu.nanoclawtalk.data.ThreadRepository
import com.macjuu.nanoclawtalk.ptt.PttSendSink
import com.macjuu.nanoclawtalk.settings.AndroidKeystoreCipher
import com.macjuu.nanoclawtalk.settings.CredentialCipher
import com.macjuu.nanoclawtalk.settings.NtfyApi
import com.macjuu.nanoclawtalk.voice.AndroidTtsProbe
import com.macjuu.nanoclawtalk.voice.TtsProbe
import com.macjuu.nanoclawtalk.work.WorkManagerSendScheduler
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import java.io.File
import javax.inject.Singleton

/** The composition root: one DataStore, one cipher, one database, one HTTP client. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideSettingsDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("settings") }

    @Provides
    @Singleton
    fun provideCredentialCipher(): CredentialCipher = AndroidKeystoreCipher()

    @Provides
    @Singleton
    fun provideThreadDatabase(
        @ApplicationContext context: Context,
    ): ThreadDatabase =
        Room
            .databaseBuilder(context, ThreadDatabase::class.java, "thread.db")
            .addMigrations(
                ThreadDatabase.MIGRATION_1_2,
                ThreadDatabase.MIGRATION_2_3,
                ThreadDatabase.MIGRATION_3_4,
                ThreadDatabase.MIGRATION_4_5,
            ).build()

    @Provides
    @Singleton
    fun provideThreadDao(database: ThreadDatabase): ThreadDao = database.threadDao()

    @Provides
    @Singleton
    fun provideHttpClient(): HttpClient = MobileApi.defaultHttpClient()

    @Provides
    @Singleton
    fun provideAttachmentFiles(
        @ApplicationContext context: Context,
    ): AttachmentFiles = AttachmentFiles(File(context.filesDir, "images"), File(context.cacheDir, "attachments"))

    @Provides
    @Singleton
    fun providePhotoCompressor(): PhotoCompressor = AndroidPhotoCompressor()

    @Provides
    @Singleton
    fun provideMobileApi(httpClient: HttpClient): MobileApi = MobileApi(httpClient)

    @Provides
    @Singleton
    fun provideNtfyApi(httpClient: HttpClient): NtfyApi = NtfyApi(httpClient)

    @Provides
    @Singleton
    fun provideTtsProbe(
        @ApplicationContext context: Context,
    ): TtsProbe = AndroidTtsProbe(context)

    @Provides
    fun providePttSendSink(repository: ThreadRepository): PttSendSink = PttSendSink { text -> repository.send(text) }

    @Provides
    @Singleton
    fun provideSendScheduler(
        @ApplicationContext context: Context,
    ): SendScheduler = WorkManagerSendScheduler(context)
}

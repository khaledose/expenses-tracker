package com.expensetracker.data.llm.local

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

/** Local LiteRT provider wiring. No WorkManager or UI lives here. */
@Module
@InstallIn(SingletonComponent::class)
object LocalLlmModule {

    @Provides
    @Singleton
    fun provideModelStorageLocation(
        @ApplicationContext context: Context,
    ): ModelStorageLocation = AndroidModelStorageLocation(context)

    @Provides
    @Singleton
    fun provideLocalModelManager(
        storage: ModelStorageLocation,
        engineRegistry: LocalEngineRegistry,
    ): LocalModelManager = DefaultLocalModelManager(
        // Resolved per access, so granting file access retargets the next
        // refresh instead of pinning the app-private directory for the process.
        modelsDir = { storage.dir },
        artifact = LocalModelArtifacts.GEMMA_4_E4B,
        httpClient = buildLocalModelHttpClient(),
        engineRegistry = engineRegistry,
    )

    @Provides
    @Singleton
    fun provideDeviceCapabilityGate(
        @ApplicationContext context: Context,
    ): DeviceCapabilityGate = AndroidDeviceCapabilityGate(context)

    @Provides
    @Singleton
    fun provideLiteRtGenerator(
        @ApplicationContext context: Context,
        modelManager: LocalModelManager,
        engineRegistry: LocalEngineRegistry,
    ): LiteRtGenerator = LiteRtEngineGenerator(
        cacheDir = File(context.cacheDir, "litert"),
        modelFileProvider = { modelManager.modelFileIfReady() },
        engineRegistry = engineRegistry,
    )
}

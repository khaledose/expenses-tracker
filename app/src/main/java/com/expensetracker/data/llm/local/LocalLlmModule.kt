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
    fun provideLocalModelManager(
        @ApplicationContext context: Context,
        engineRegistry: LocalEngineRegistry,
    ): LocalModelManager = DefaultLocalModelManager(
        modelsDir = File(context.filesDir, "models"),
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

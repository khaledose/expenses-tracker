package com.expensetracker.data.llm.remote

import com.expensetracker.BuildConfig
import com.expensetracker.data.secret.SecretStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Remote LLM wiring. The transport is a singleton separate from the sync
 * client, and it never receives the sync token.
 *
 * Cleartext HTTP is enabled only in debug builds and only for loopback hosts
 * (see [RemoteEndpointParser]); release builds accept HTTPS only.
 */
@Module
@InstallIn(SingletonComponent::class)
object RemoteLlmModule {

    @Provides
    @Singleton
    fun provideRemoteCapabilityCache(): RemoteCapabilityCache = RemoteCapabilityCache()

    @Provides
    @Singleton
    fun provideOpenAiCompatibleClient(
        capabilityCache: RemoteCapabilityCache,
    ): OpenAiCompatibleClient = OpenAiCompatibleClient(
        capabilityCache = capabilityCache,
        allowCleartextLoopback = BuildConfig.DEBUG,
    )

    @Provides
    @Singleton
    fun provideRemoteModelCatalog(
        client: OpenAiCompatibleClient,
        secretStore: SecretStore,
    ): RemoteModelCatalog = RemoteModelCatalog(client, secretStore)

    @Provides
    @Singleton
    fun provideRemoteLlmParserFactory(
        client: OpenAiCompatibleClient,
        secretStore: SecretStore,
    ): RemoteLlmParserFactory = RemoteLlmParserFactory(client, secretStore)
}

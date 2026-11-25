package com.expensetracker.data.secret

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SecretModule {

    @Binds
    @Singleton
    abstract fun bindSecretStore(implementation: AndroidKeystoreSecretStore): SecretStore
}

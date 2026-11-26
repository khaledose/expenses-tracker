package com.expensetracker.ui.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Runtime `READ_SMS` probe for the optional inbox import. Kept separate from
 * the `RECEIVE_SMS` checker because live ingestion does not need inbox access,
 * and behind an interface for ViewModel tests.
 */
fun interface ReadSmsPermissionChecker {
    fun isGranted(): Boolean
}

class AndroidReadSmsPermissionChecker(
    private val context: Context,
) : ReadSmsPermissionChecker {

    override fun isGranted(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED
}

@Module
@InstallIn(SingletonComponent::class)
object PermissionsUiModule {

    @Provides
    @Singleton
    fun provideReadSmsPermissionChecker(
        @ApplicationContext context: Context,
    ): ReadSmsPermissionChecker = AndroidReadSmsPermissionChecker(context)
}

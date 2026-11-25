package com.expensetracker.ui.settings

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

/** Runtime SMS permission probe. Kept behind an interface for ViewModel tests. */
fun interface SmsPermissionChecker {
    fun isGranted(): Boolean
}

class AndroidSmsPermissionChecker(
    private val context: Context,
) : SmsPermissionChecker {

    override fun isGranted(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED
}

@Module
@InstallIn(SingletonComponent::class)
object SettingsUiModule {

    @Provides
    @Singleton
    fun provideSmsPermissionChecker(
        @ApplicationContext context: Context,
    ): SmsPermissionChecker = AndroidSmsPermissionChecker(context)
}

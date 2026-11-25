package com.expensetracker

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Custom WorkManager configuration is required for `@HiltWorker`: the default
 * `androidx.startup` initializer is removed in the manifest, and WorkManager
 * asks this application for the worker factory. Initialization stays lazy, so
 * opening Room/SQLCipher still happens on first database access.
 */
@HiltAndroidApp
class ExpensesTrackerApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}

package com.expensetracker

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.expensetracker.data.sync.ConnectivityMonitor
import com.expensetracker.data.sync.SyncScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Custom WorkManager configuration is required for `@HiltWorker`: the default
 * `androidx.startup` initializer is removed in the manifest, and WorkManager
 * asks this application for the worker factory.
 *
 * Startup also installs the durable 15-minute sync safety net and starts the
 * connectivity callback. Neither opens the encrypted database: WorkManager
 * initializes its own (payload-free) database, and the sync worker opens Room
 * only when it actually runs.
 */
@HiltAndroidApp
class ExpensesTrackerApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var connectivityMonitor: ConnectivityMonitor

    @Inject
    lateinit var syncScheduler: SyncScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Unique periodic work with KEEP: repeated process starts never reset
        // the schedule or duplicate the worker.
        syncScheduler.ensurePeriodic()
        // Best-effort immediate sync while the process is alive; WorkManager's
        // network constraint still gates the actual request.
        connectivityMonitor.start()
    }
}

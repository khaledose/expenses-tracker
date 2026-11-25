package com.expensetracker.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Schedules an immediate sync when a validated internet network becomes
 * available. This is a while-process-alive optimization only; durable retries
 * are owned by WorkManager. There is no foreground service.
 *
 * [start] is idempotent. [stop] exists for completeness/tests.
 */
@Singleton
class ConnectivityMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val scheduler: SyncScheduler,
) {

    private val connectivityManager: ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)

    /** Test seam: replace with a test dispatcher to observe scheduling synchronously. */
    internal var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val started = AtomicBoolean(false)

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handleCapabilities(connectivityManager?.getNetworkCapabilities(network))
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities,
        ) {
            handleCapabilities(networkCapabilities)
        }
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        val manager = connectivityManager
        if (manager == null) {
            started.set(false)
            return
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: RuntimeException) {
            // Registration is best-effort; the periodic worker remains the
            // safety net for devices that refuse the callback.
            started.set(false)
        }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        try {
            connectivityManager?.unregisterNetworkCallback(callback)
        } catch (_: RuntimeException) {
            // Never registered / already torn down.
        }
    }

    internal fun handleCapabilities(capabilities: NetworkCapabilities?) {
        if (capabilities == null) return
        handleNetworkState(
            hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
    }

    /** Pure gate, kept separate so scheduling is testable without a real network. */
    internal fun handleNetworkState(hasInternet: Boolean, isValidated: Boolean) {
        if (!hasInternet || !isValidated) return
        scope.launch { scheduler.scheduleNow() }
    }
}

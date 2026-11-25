package com.expensetracker.data.sync

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 4 seam for the sync engine. Successful SMS processing calls
 * [scheduleNow]; Phase 5 replaces the no-op binding with WorkManager-backed
 * one-time sync scheduling.
 */
interface SyncScheduler {
    suspend fun scheduleNow()
}

/**
 * Placeholder binding for Phase 4. Deliberately does nothing: no sync
 * networking, worker, or outbox draining is implemented yet.
 */
@Singleton
class NoOpSyncScheduler @Inject constructor() : SyncScheduler {
    override suspend fun scheduleNow() = Unit
}

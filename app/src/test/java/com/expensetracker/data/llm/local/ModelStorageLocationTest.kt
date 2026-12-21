package com.expensetracker.data.llm.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure storage-access decision, no Android runtime needed. */
class ModelStorageLocationTest {

    @Test
    fun android11AndUpNeedsAllFilesAccess() {
        assertFalse(
            canUseSharedModelStorage(
                sdkInt = 34,
                isExternalStorageManager = false,
                legacyWriteGranted = true,
            ),
        )
        assertTrue(
            canUseSharedModelStorage(
                sdkInt = 34,
                isExternalStorageManager = true,
                legacyWriteGranted = false,
            ),
        )
    }

    @Test
    fun android10UsesTheLegacyFlag() {
        assertTrue(
            canUseSharedModelStorage(
                sdkInt = 29,
                isExternalStorageManager = false,
                legacyWriteGranted = false,
            ),
        )
    }

    @Test
    fun android8And9NeedTheWritePermission() {
        assertFalse(
            canUseSharedModelStorage(
                sdkInt = 28,
                isExternalStorageManager = false,
                legacyWriteGranted = false,
            ),
        )
        assertTrue(
            canUseSharedModelStorage(
                sdkInt = 26,
                isExternalStorageManager = false,
                legacyWriteGranted = true,
            ),
        )
    }
}

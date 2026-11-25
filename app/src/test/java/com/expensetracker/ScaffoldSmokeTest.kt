package com.expensetracker

import com.expensetracker.ui.setup.SetupCopy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaffoldSmokeTest {

    @Test
    fun applicationIdIsStable() {
        assertEquals("com.expensetracker", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun setupPlaceholderHasCopy() {
        assertTrue(SetupCopy.TITLE.isNotBlank())
        assertTrue(SetupCopy.SUBTITLE.isNotBlank())
        assertTrue(SetupCopy.PLACEHOLDER.isNotBlank())
    }
}

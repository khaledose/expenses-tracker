package com.expensetracker

import com.expensetracker.ui.settings.SettingsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaffoldSmokeTest {

    @Test
    fun applicationIdIsStable() {
        assertEquals("com.expensetracker", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun setupScreenHasCopy() {
        assertTrue(SettingsText.TITLE.isNotBlank())
        assertTrue(SettingsText.SUBTITLE.isNotBlank())
        assertTrue(SettingsText.SMS_DISCLOSURE.isNotBlank())
        assertTrue(SettingsText.STATUS_NO_CONTENT_NOTE.isNotBlank())
    }
}

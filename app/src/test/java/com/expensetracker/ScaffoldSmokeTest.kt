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
    fun settingsSubpagesHaveCopy() {
        assertTrue(SettingsText.SMS_ACCESS_DISCLOSURE.isNotBlank())
        assertTrue(SettingsText.SMS_ACCESS_HELP_BODY.isNotBlank())
        assertTrue(SettingsText.SYNC_SECTION_SUBTITLE.isNotBlank())
        assertTrue(SettingsText.SYNC_NOT_CONFIGURED.isNotBlank())
    }
}

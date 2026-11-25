package com.expensetracker.data.llm.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCapabilityTest {

    private val fourGb = DeviceCapabilityRules.MIN_TOTAL_RAM_BYTES
    private val sixGb = DeviceCapabilityRules.PREFERRED_TOTAL_RAM_BYTES

    @Test
    fun a64BitDeviceAtTheMinimumIsSupportedButNotPreferred() {
        val assessment = DeviceCapabilityRules.assess(
            is64Bit = true,
            totalRamBytes = fourGb,
            isLowRamDevice = false,
        )

        assertTrue(assessment.supported)
        assertNull(assessment.reason)
        assertTrue(assessment.is64Bit)
        assertFalse(assessment.isPreferredRam)
    }

    @Test
    fun sixGbIsPreferred() {
        val assessment = DeviceCapabilityRules.assess(true, sixGb, false)

        assertTrue(assessment.supported)
        assertTrue(assessment.isPreferredRam)
    }

    @Test
    fun a32BitDeviceIsRejectedEvenWithEnoughRam() {
        val assessment = DeviceCapabilityRules.assess(
            is64Bit = false,
            totalRamBytes = sixGb,
            isLowRamDevice = false,
        )

        assertFalse(assessment.supported)
        assertEquals(DeviceCapabilityReason.NOT_64_BIT, assessment.reason)
    }

    @Test
    fun aLowRamDeviceIsRejected() {
        val assessment = DeviceCapabilityRules.assess(
            is64Bit = true,
            totalRamBytes = sixGb,
            isLowRamDevice = true,
        )

        assertFalse(assessment.supported)
        assertEquals(DeviceCapabilityReason.LOW_RAM_DEVICE, assessment.reason)
    }

    @Test
    fun aDeviceBelowTheNominalFourGbFloorIsRejected() {
        val assessment = DeviceCapabilityRules.assess(
            is64Bit = true,
            totalRamBytes = fourGb - 1,
            isLowRamDevice = false,
        )

        assertFalse(assessment.supported)
        assertEquals(DeviceCapabilityReason.INSUFFICIENT_RAM, assessment.reason)
    }

    @Test
    fun theFakeGateCanSimulateAnUnsupportedDevice() {
        val fake = FakeDeviceCapabilityGate(
            FakeDeviceCapabilityGate.unsupportedAssessment(
                DeviceCapabilityReason.LOW_RAM_DEVICE,
            ),
        )

        val assessment = fake.assess()

        assertFalse(assessment.supported)
        assertEquals(DeviceCapabilityReason.LOW_RAM_DEVICE, assessment.reason)
        assertEquals(1, fake.calls)
    }
}

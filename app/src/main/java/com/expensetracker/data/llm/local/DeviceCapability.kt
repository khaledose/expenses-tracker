package com.expensetracker.data.llm.local

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Process

/** Why local inference is unavailable on this device. */
enum class DeviceCapabilityReason {
    NOT_64_BIT,
    LOW_RAM_DEVICE,
    INSUFFICIENT_RAM,
}

/** Result of the local-inference capability gate. */
data class DeviceCapabilityAssessment(
    val supported: Boolean,
    val is64Bit: Boolean,
    val totalRamBytes: Long,
    val isLowRamDevice: Boolean,
    val isPreferredRam: Boolean,
    val reason: DeviceCapabilityReason? = null,
)

/**
 * Device gate for local inference. Gemma 4 E4B reports roughly 3.3 GB peak RSS
 * on Android CPU, so local parsing requires a 64-bit, non-low-RAM device with
 * at least 6 GB total RAM. 8 GB or more is preferred.
 */
interface DeviceCapabilityGate {
    fun assess(): DeviceCapabilityAssessment
}

object DeviceCapabilityRules {

    /**
     * Android reports less than the nominal RAM (a 6 GB phone typically
     * reports ~5.7-5.9 GiB), so the gate uses 5.5 GiB to represent a nominal
     * 6 GB device. Devices that still OOM fall back to rules.
     */
    const val MIN_TOTAL_RAM_BYTES: Long = 5_905_580_032L // 5.5 GiB
    const val PREFERRED_TOTAL_RAM_BYTES: Long = 8L * 1024 * 1024 * 1024

    fun assess(
        is64Bit: Boolean,
        totalRamBytes: Long,
        isLowRamDevice: Boolean,
    ): DeviceCapabilityAssessment {
        val preferred = totalRamBytes >= PREFERRED_TOTAL_RAM_BYTES
        val reason = when {
            !is64Bit -> DeviceCapabilityReason.NOT_64_BIT
            isLowRamDevice -> DeviceCapabilityReason.LOW_RAM_DEVICE
            totalRamBytes < MIN_TOTAL_RAM_BYTES -> DeviceCapabilityReason.INSUFFICIENT_RAM
            else -> null
        }
        return DeviceCapabilityAssessment(
            supported = reason == null,
            is64Bit = is64Bit,
            totalRamBytes = totalRamBytes,
            isLowRamDevice = isLowRamDevice,
            isPreferredRam = preferred,
            reason = reason,
        )
    }
}

/** Android implementation backed by [ActivityManager] memory info. */
class AndroidDeviceCapabilityGate(
    context: Context,
) : DeviceCapabilityGate {

    private val appContext: Context = context.applicationContext

    override fun assess(): DeviceCapabilityAssessment {
        val activityManager = appContext.getSystemService(ActivityManager::class.java)
        val memoryInfo = ActivityManager.MemoryInfo()
        runCatching { activityManager?.getMemoryInfo(memoryInfo) }

        val is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() && Process.is64Bit()
        return DeviceCapabilityRules.assess(
            is64Bit = is64Bit,
            totalRamBytes = memoryInfo.totalMem,
            isLowRamDevice = activityManager?.isLowRamDevice ?: false,
        )
    }
}

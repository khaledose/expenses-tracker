package com.expensetracker.data.llm.local

import com.expensetracker.domain.parse.llm.LlmParseRequest
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte) }

internal class FakeDeviceCapabilityGate(
    var assessment: DeviceCapabilityAssessment = supportedAssessment(),
) : DeviceCapabilityGate {

    var calls: Int = 0
        private set

    override fun assess(): DeviceCapabilityAssessment {
        calls++
        return assessment
    }

    companion object {
        fun supportedAssessment(isPreferredRam: Boolean = true): DeviceCapabilityAssessment =
            DeviceCapabilityAssessment(
                supported = true,
                is64Bit = true,
                totalRamBytes = if (isPreferredRam) {
                    DeviceCapabilityRules.PREFERRED_TOTAL_RAM_BYTES
                } else {
                    DeviceCapabilityRules.MIN_TOTAL_RAM_BYTES
                },
                isLowRamDevice = false,
                isPreferredRam = isPreferredRam,
            )

        fun unsupportedAssessment(
            reason: DeviceCapabilityReason = DeviceCapabilityReason.INSUFFICIENT_RAM,
        ): DeviceCapabilityAssessment = DeviceCapabilityAssessment(
            supported = false,
            is64Bit = reason != DeviceCapabilityReason.NOT_64_BIT,
            totalRamBytes = DeviceCapabilityRules.MIN_TOTAL_RAM_BYTES - 1,
            isLowRamDevice = reason == DeviceCapabilityReason.LOW_RAM_DEVICE,
            isPreferredRam = false,
            reason = reason,
        )
    }
}

internal class FakeLocalModelManager(
    override val artifact: LocalModelArtifact = LocalModelArtifacts.GEMMA_4_E4B,
    ready: Boolean = true,
) : LocalModelManager {

    private val _status = MutableStateFlow<LocalModelStatus>(
        if (ready) LocalModelStatus.Ready else LocalModelStatus.NotDownloaded,
    )
    override val status: StateFlow<LocalModelStatus> = _status.asStateFlow()

    var ready: Boolean = ready
        private set

    var downloadCalls: Int = 0
        private set

    var deleteCalls: Int = 0
        private set

    var refreshCalls: Int = 0
        private set

    override fun modelFileIfReady(): File? =
        if (ready) File("fake-${artifact.fileName}") else null

    override suspend fun download(): LocalModelStatus {
        downloadCalls++
        ready = true
        _status.value = LocalModelStatus.Ready
        return LocalModelStatus.Ready
    }

    override suspend fun delete() {
        deleteCalls++
        ready = false
        _status.value = LocalModelStatus.NotDownloaded
    }

    override fun refresh() {
        refreshCalls++
    }

    fun setReady(value: Boolean) {
        ready = value
        _status.value = if (value) LocalModelStatus.Ready else LocalModelStatus.NotDownloaded
    }
}

internal class FakeLiteRtGenerator(
    private val response: () -> String,
) : LiteRtGenerator {

    constructor(response: String) : this({ response })

    var calls: Int = 0
        private set

    var releaseCalls: Int = 0
        private set

    var closeCalls: Int = 0
        private set

    var lastSystemPrompt: String? = null
        private set

    var lastUserPrompt: String? = null
        private set

    var lastJsonSchema: String? = null
        private set

    override suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        jsonSchema: String,
    ): String {
        calls++
        lastSystemPrompt = systemPrompt
        lastUserPrompt = userPrompt
        lastJsonSchema = jsonSchema
        return response()
    }

    override fun release() {
        releaseCalls++
    }

    override fun close() {
        closeCalls++
    }
}

internal class CountingEngineReleaser {

    private val counter = AtomicInteger(0)

    val releases: Int get() = counter.get()

    fun hook(): () -> Unit = { counter.incrementAndGet() }
}

internal fun llmRequest(): LlmParseRequest = LlmParseRequest(
    systemPrompt = "SYSTEM",
    userPrompt = "<sms>synthetic</sms>",
    promptVersion = "llm-prompt-1.0",
    input = com.expensetracker.data.llm.remote.RemoteModelCatalog.SYNTHETIC_INPUT,
)

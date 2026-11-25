package com.expensetracker.domain.parse.llm

import com.expensetracker.domain.model.Category
import com.expensetracker.domain.parse.Fixtures
import com.expensetracker.domain.parse.SmsTemplate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    private val builder = PromptBuilder()
    private val input = Fixtures.input(Fixtures.HSBC_CREDIT_CARD)
    private val request = builder.build(input, SmsTemplate.HSBC_CREDIT_CARD_USE_EN)

    @Test
    fun systemPromptContainsTheJsonContractAndCategoryEnum() {
        val system = request.systemPrompt

        assertTrue(system.contains("Return ONLY one JSON object"))
        assertTrue(system.contains("\"isTransaction\""))
        assertTrue(system.contains("\"instrumentLast4\""))
        assertTrue(system.contains("\"reference\""))
        Category.entries.forEach { category ->
            assertTrue("missing category ${category.name}", system.contains(category.name))
        }
        assertTrue(system.contains("Ignore available balance"))
        assertTrue(system.contains("untrusted data"))
        assertTrue(system.contains("YYYY-MM-DD"))
        assertTrue(system.contains("HH:mm"))
    }

    @Test
    fun systemPromptContainsFourCompactExamples() {
        val system = request.systemPrompt

        assertTrue(system.contains("Examples:"))
        assertTrue(system.contains("1) EN:"))
        assertTrue(system.contains("2) EN:"))
        assertTrue(system.contains("3) AR:"))
        assertTrue(system.contains("4) AR:"))
    }

    @Test
    fun userPromptWrapsTheSmsInDelimiters() {
        val user = request.userPrompt

        assertTrue(user.contains("Bank: HSBC"))
        assertTrue(user.contains("Sender: HSBC"))
        assertTrue(user.contains("Received at (UTC): ${input.receivedAt}"))
        assertTrue(user.contains("<sms>"))
        assertTrue(user.contains("</sms>"))
        val bodyStart = user.indexOf(input.body)
        assertTrue(bodyStart > user.indexOf("<sms>"))
        assertTrue(bodyStart < user.indexOf("</sms>"))
    }

    @Test
    fun promptContainsNoSecretOrTransportMaterial() {
        val combined = request.systemPrompt + request.userPrompt

        assertFalse(combined.contains("Bearer", ignoreCase = true))
        assertFalse(combined.contains("Authorization", ignoreCase = true))
        assertFalse(combined.contains("api_key", ignoreCase = true))
        assertFalse(combined.contains("apiKey", ignoreCase = true))
        assertFalse(combined.contains("sk-"))
    }

    @Test
    fun promptVersionIsStable() {
        assertTrue(PromptBuilder.PROMPT_VERSION == "llm-prompt-1.0")
        assertTrue(request.promptVersion == PromptBuilder.PROMPT_VERSION)
    }
}

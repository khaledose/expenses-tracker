package com.expensetracker.data.llm.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteEndpointTest {

    private fun valid(raw: String, allowCleartext: Boolean = false): RemoteEndpoint {
        val result = RemoteEndpointParser.parse(raw, allowCleartext)
        assertTrue("expected valid endpoint for $raw, got $result", result is RemoteEndpointResult.Valid)
        return (result as RemoteEndpointResult.Valid).endpoint
    }

    private fun invalid(raw: String): RemoteEndpointError {
        val result = RemoteEndpointParser.parse(raw)
        assertTrue("expected invalid endpoint for $raw, got $result", result is RemoteEndpointResult.Invalid)
        return (result as RemoteEndpointResult.Invalid).error
    }

    @Test
    fun normalizesBaseUrlAndDerivesBothEndpoints() {
        val endpoint = valid("  https://api.openai.com/v1/  ")

        assertEquals("https://api.openai.com/v1", endpoint.baseUrl)
        assertEquals("https://api.openai.com/v1/chat/completions", endpoint.chatCompletionsUrl)
        assertEquals("https://api.openai.com/v1/models", endpoint.modelsUrl)
        assertEquals("https://api.openai.com", endpoint.origin)
        assertEquals("https://api.openai.com", endpoint.consentOrigin)
        assertEquals("api.openai.com", endpoint.host)
        assertEquals(443, endpoint.port)
        assertEquals("/v1", endpoint.basePath)
    }

    @Test
    fun normalizesBareHostWithoutVerticalPath() {
        val endpoint = valid("https://api.openai.com")

        assertEquals("https://api.openai.com", endpoint.baseUrl)
        assertEquals("https://api.openai.com/chat/completions", endpoint.chatCompletionsUrl)
        assertEquals("https://api.openai.com/models", endpoint.modelsUrl)
    }

    @Test
    fun fullChatCompletionsUrlIsAcceptedAndModelsAreDerived() {
        val endpoint = valid("https://api.example.com/openai/v1/chat/completions/")

        assertEquals("https://api.example.com/openai/v1", endpoint.baseUrl)
        assertEquals("https://api.example.com/openai/v1/chat/completions", endpoint.chatCompletionsUrl)
        assertEquals("https://api.example.com/openai/v1/models", endpoint.modelsUrl)
    }

    @Test
    fun nonDefaultPortIsPreservedInOrigin() {
        val endpoint = valid("https://api.example.com:8443/v1")

        assertEquals(8443, endpoint.port)
        assertEquals("https://api.example.com:8443", endpoint.origin)
        assertEquals("https://api.example.com:8443/v1/chat/completions", endpoint.chatCompletionsUrl)
    }

    @Test
    fun cleartextHttpIsRejectedByDefault() {
        assertEquals(
            RemoteEndpointError.CLEARTEXT_NOT_ALLOWED,
            invalid("http://localhost:8080/v1"),
        )
    }

    @Test
    fun cleartextLoopbackIsAllowedOnlyWhenExplicitlyEnabled() {
        val endpoint = valid("http://localhost:8080/v1", allowCleartext = true)

        assertEquals("http://localhost:8080", endpoint.origin)
        assertEquals("http://localhost:8080/v1/models", endpoint.modelsUrl)
    }

    @Test
    fun cleartextNonLoopbackStaysRejectedEvenWhenEnabled() {
        val result = RemoteEndpointParser.parse("http://api.example.com/v1", allowCleartextLoopback = true)

        assertEquals(
            RemoteEndpointError.CLEARTEXT_NOT_ALLOWED,
            (result as RemoteEndpointResult.Invalid).error,
        )
    }

    @Test
    fun rejectsUnsupportedSchemes() {
        assertEquals(RemoteEndpointError.UNSUPPORTED_SCHEME, invalid("ftp://api.example.com/v1"))
        assertEquals(RemoteEndpointError.UNSUPPORTED_SCHEME, invalid("file:///tmp/models"))
    }

    @Test
    fun rejectsBlankAndHostlessUrls() {
        assertEquals(RemoteEndpointError.BLANK, invalid("   "))
        assertEquals(RemoteEndpointError.INVALID_URL, invalid("https://"))
        assertEquals(RemoteEndpointError.INVALID_URL, invalid("api.openai.com/v1"))
        assertTrue(invalid("https:///v1") in setOf(
            RemoteEndpointError.MISSING_HOST,
            RemoteEndpointError.INVALID_URL,
        ))
    }

    @Test
    fun rejectsQueryFragmentAndEmbeddedCredentials() {
        assertEquals(
            RemoteEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED,
            invalid("https://api.example.com/v1?api_key=sk-secret"),
        )
        assertEquals(
            RemoteEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED,
            invalid("https://api.example.com/v1#token"),
        )
        assertEquals(
            RemoteEndpointError.EMBEDDED_CREDENTIALS,
            invalid("https://user:sk-secret@api.example.com/v1"),
        )
    }

    @Test
    fun normalizedUrlsNeverContainApiKeyMaterial() {
        val endpoint = valid("https://api.example.com/v1")

        assertFalse(endpoint.chatCompletionsUrl.contains("sk-"))
        assertFalse(endpoint.modelsUrl.contains("sk-"))
        assertFalse(endpoint.baseUrl.contains("?"))
        assertFalse(endpoint.chatCompletionsUrl.contains("?"))
    }
}

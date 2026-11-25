package com.expensetracker.data.llm.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteConsentTest {

    private fun endpoint(raw: String, allowCleartext: Boolean = false): RemoteEndpoint {
        val result = RemoteEndpointParser.parse(raw, allowCleartext)
        return (result as RemoteEndpointResult.Valid).endpoint
    }

    @Test
    fun originConsentMatchesExactly() {
        val https = endpoint("https://api.example.com/v1")

        assertTrue(RemoteEndpointParser.consentGranted("https://api.example.com", https))
        assertTrue(RemoteEndpointParser.consentGranted("https://api.example.com:443", https))
        assertTrue(RemoteEndpointParser.consentGranted("  https://API.EXAMPLE.COM/v1  ", https))
    }

    @Test
    fun originConsentDoesNotCarryAcrossSchemeOrPort() {
        val https = endpoint("https://api.example.com/v1")

        assertFalse(RemoteEndpointParser.consentGranted("http://api.example.com", https))
        assertFalse(RemoteEndpointParser.consentGranted("https://api.example.com:8443", https))
    }

    @Test
    fun legacyHostOnlyConsentGrantsOnlyCanonicalHttps() {
        val https = endpoint("https://api.example.com/v1")
        assertTrue(RemoteEndpointParser.consentGranted("api.example.com", https))
        assertTrue(RemoteEndpointParser.consentGranted("API.EXAMPLE.COM.", https))

        val localhost = endpoint("http://localhost:8080/v1", allowCleartext = true)
        assertFalse(RemoteEndpointParser.consentGranted("localhost", localhost))
        assertTrue(
            RemoteEndpointParser.consentGranted("http://localhost:8080", localhost),
        )

        val customPort = endpoint("https://api.example.com:8443/v1")
        assertFalse(RemoteEndpointParser.consentGranted("api.example.com", customPort))
    }

    @Test
    fun blankOrMissingConsentIsDenied() {
        val https = endpoint("https://api.example.com/v1")

        assertFalse(RemoteEndpointParser.consentGranted(null, https))
        assertFalse(RemoteEndpointParser.consentGranted("", https))
        assertFalse(RemoteEndpointParser.consentGranted("   ", https))
        assertFalse(RemoteEndpointParser.consentGranted("https://", https))
    }

    @Test
    fun differentHostIsDenied() {
        val https = endpoint("https://api.example.com/v1")

        assertFalse(RemoteEndpointParser.consentGranted("https://evil.example.com", https))
        assertFalse(RemoteEndpointParser.consentGranted("evil.example.com", https))
    }
}

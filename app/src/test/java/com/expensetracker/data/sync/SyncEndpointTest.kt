package com.expensetracker.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEndpointTest {

    private fun valid(raw: String, allowCleartext: Boolean = false): SyncEndpoint {
        val result = SyncEndpointParser.parse(raw, allowCleartext)
        assertTrue("expected valid endpoint for $raw, got $result", result is SyncEndpointResult.Valid)
        return (result as SyncEndpointResult.Valid).endpoint
    }

    private fun invalid(raw: String, allowCleartext: Boolean = false): SyncEndpointError {
        val result = SyncEndpointParser.parse(raw, allowCleartext)
        assertTrue("expected invalid endpoint for $raw, got $result", result is SyncEndpointResult.Invalid)
        return (result as SyncEndpointResult.Invalid).error
    }

    @Test
    fun blankIsRejected() {
        assertEquals(SyncEndpointError.BLANK, invalid(""))
        assertEquals(SyncEndpointError.BLANK, invalid("   "))
    }

    @Test
    fun rootBasePathUsesVersionedBatchPath() {
        assertEquals(
            "https://sync.example.test/v1/transactions:batch",
            valid("https://sync.example.test").batchUrl,
        )
        assertEquals(
            "https://sync.example.test/v1/transactions:batch",
            valid("https://sync.example.test/").batchUrl,
        )
    }

    @Test
    fun versionedBasePathAppendsBatchSuffix() {
        val endpoint = valid("  https://sync.example.test/v1/  ")

        assertEquals("https://sync.example.test/v1/transactions:batch", endpoint.batchUrl)
        assertEquals("https", endpoint.scheme)
        assertEquals("sync.example.test", endpoint.host)
        assertEquals(443, endpoint.port)
        assertEquals("https://sync.example.test", endpoint.origin)
    }

    @Test
    fun fullBatchUrlIsAcceptedAsIs() {
        assertEquals(
            "https://sync.example.test/v1/transactions:batch",
            valid("https://sync.example.test/v1/transactions:batch").batchUrl,
        )
        assertEquals(
            "https://sync.example.test/v1/transactions:batch",
            valid("https://sync.example.test/v1/transactions:batch/").batchUrl,
        )
    }

    @Test
    fun customBasePathGetsBatchSuffix() {
        assertEquals(
            "https://sync.example.test/api/transactions:batch",
            valid("https://sync.example.test/api").batchUrl,
        )
        assertEquals(
            "https://sync.example.test/prefix/v1/transactions:batch",
            valid("https://sync.example.test/prefix/v1").batchUrl,
        )
    }

    @Test
    fun nonDefaultPortIsPreserved() {
        val endpoint = valid("https://sync.example.test:8443/v1")

        assertEquals("https://sync.example.test:8443/v1/transactions:batch", endpoint.batchUrl)
        assertEquals(8443, endpoint.port)
        assertEquals("https://sync.example.test:8443", endpoint.origin)
    }

    @Test
    fun unsupportedSchemeIsRejected() {
        assertEquals(SyncEndpointError.UNSUPPORTED_SCHEME, invalid("ftp://sync.example.test/v1"))
        assertEquals(SyncEndpointError.UNSUPPORTED_SCHEME, invalid("ws://sync.example.test/v1"))
    }

    @Test
    fun missingHostAndMalformedUrlsAreRejected() {
        assertEquals(SyncEndpointError.MISSING_HOST, invalid("https:///v1"))
        assertEquals(SyncEndpointError.INVALID_URL, invalid("not a url"))
        assertEquals(SyncEndpointError.INVALID_URL, invalid("https://"))
    }

    @Test
    fun credentialsInUrlAreRejected() {
        assertEquals(
            SyncEndpointError.EMBEDDED_CREDENTIALS,
            invalid("https://user:secret@sync.example.test/v1"),
        )
    }

    @Test
    fun queryAndFragmentAreRejected() {
        assertEquals(
            SyncEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED,
            invalid("https://sync.example.test/v1?token=leak"),
        )
        assertEquals(
            SyncEndpointError.QUERY_OR_FRAGMENT_NOT_ALLOWED,
            invalid("https://sync.example.test/v1#fragment"),
        )
    }

    @Test
    fun cleartextIsRejectedInReleasePolicy() {
        assertEquals(
            SyncEndpointError.CLEARTEXT_NOT_ALLOWED,
            invalid("http://127.0.0.1:8080/v1"),
        )
        assertEquals(
            SyncEndpointError.CLEARTEXT_NOT_ALLOWED,
            invalid("http://sync.example.test/v1"),
        )
    }

    @Test
    fun debugPolicyAllowsCleartextLoopbackOnly() {
        assertEquals(
            "http://127.0.0.1:8080/v1/transactions:batch",
            valid("http://127.0.0.1:8080/v1", allowCleartext = true).batchUrl,
        )
        assertEquals(
            "http://localhost:8080/v1/transactions:batch",
            valid("http://localhost:8080/v1", allowCleartext = true).batchUrl,
        )
        assertEquals(
            SyncEndpointError.CLEARTEXT_NOT_ALLOWED,
            invalid("http://sync.example.test/v1", allowCleartext = true),
        )
    }

    @Test
    fun httpsLoopbackIsAlwaysAllowed() {
        assertEquals(
            "https://127.0.0.1:8443/v1/transactions:batch",
            valid("https://127.0.0.1:8443/v1").batchUrl,
        )
    }

    @Test
    fun profileAndCategoryBatchUrlsAreDerivedFromTheSameBase() {
        val endpoint = valid("https://sync.example.test/v1")
        assertEquals(
            "https://sync.example.test/v1/profiles:batch",
            endpoint.profilesUrl,
        )
        assertEquals(
            "https://sync.example.test/v1/categories:batch",
            endpoint.categoriesUrl,
        )

        val root = valid("https://sync.example.test")
        assertEquals("https://sync.example.test/v1/profiles:batch", root.profilesUrl)
        assertEquals("https://sync.example.test/v1/categories:batch", root.categoriesUrl)
    }

    @Test
    fun fullProfileOrCategoryBatchUrlIsReducedToItsBase() {
        listOf(
            "https://sync.example.test/v1/profiles:batch",
            "https://sync.example.test/v1/categories:batch",
        ).forEach { raw ->
            val endpoint = valid(raw)
            assertEquals(
                "https://sync.example.test/v1/transactions:batch",
                endpoint.batchUrl,
            )
            assertEquals("https://sync.example.test/v1", endpoint.baseUrl)
        }
    }

    @Test
    fun baseUrlRoundTripsToTheSameBatchUrl() {
        assertEquals(
            "https://sync.example.test/v1",
            valid("https://sync.example.test").baseUrl,
        )
        assertEquals(
            "https://sync.example.test/v1",
            valid("https://sync.example.test/v1/transactions:batch").baseUrl,
        )

        listOf(
            "https://sync.example.test",
            "https://sync.example.test/v1",
            "https://sync.example.test/api",
            "https://sync.example.test/v1/transactions:batch",
            "http://127.0.0.1:8080/v1",
        ).forEach { raw ->
            val allowCleartext = raw.startsWith("http://")
            val endpoint = valid(raw, allowCleartext = allowCleartext)
            assertEquals(
                endpoint.batchUrl,
                valid(endpoint.baseUrl, allowCleartext = allowCleartext).batchUrl,
            )
        }
    }
}

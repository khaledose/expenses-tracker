package com.expensetracker.data.llm.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

internal const val TEST_API_KEY: String = "sk-test-do-not-log"
internal const val TEST_MODEL: String = "test-model"
internal const val TEST_SYSTEM_PROMPT: String = "SYSTEM: return one JSON object"
internal const val TEST_USER_PROMPT: String = "<sms>synthetic test message</sms>"

internal fun chatResponseBody(content: String): String {
    val encoded = JsonPrimitive(content).toString()
    return """{"id":"chatcmpl-test","choices":[{"index":0,"message":{"role":"assistant","content":$encoded},"finish_reason":"stop"}]}"""
}

internal fun chatResponseBodyWithParts(vararg parts: String): String {
    val encoded = parts.joinToString(",") { """{"type":"text","text":${JsonPrimitive(it)}}""" }
    return """{"choices":[{"message":{"role":"assistant","content":[$encoded]}}]}"""
}

internal fun errorResponseBody(message: String): String =
    """{"error":{"message":${JsonPrimitive(message)},"type":"invalid_request_error"}}"""

internal fun requestJson(body: String): JsonObject =
    Json.parseToJsonElement(body).jsonObject

internal fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

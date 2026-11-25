package com.expensetracker.domain.parse.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

sealed interface LlmResponseParseResult {
    data class Success(val json: JsonObject) : LlmResponseParseResult

    data class Failure(val error: LlmValidationError) : LlmResponseParseResult
}

/**
 * Defensive model-output decoder. Accepts bare JSON, fenced JSON, and JSON
 * embedded in surrounding prose; extracts the first balanced object so braces
 * inside strings cannot truncate it.
 */
class LlmResponseParser {

    fun parse(rawText: String): LlmResponseParseResult {
        val objectText = extractObjectText(rawText)
            ?: return LlmResponseParseResult.Failure(
                LlmValidationError(LlmErrorCode.NOT_JSON),
            )
        val element = runCatching {
            Json.parseToJsonElement(objectText)
        }.getOrNull() ?: return LlmResponseParseResult.Failure(
            LlmValidationError(LlmErrorCode.NOT_JSON),
        )
        val json = element as? JsonObject ?: return LlmResponseParseResult.Failure(
            LlmValidationError(LlmErrorCode.NOT_JSON),
        )
        return LlmResponseParseResult.Success(json)
    }

    internal fun extractObjectText(rawText: String): String? {
        val withoutFences = stripCodeFence(rawText)
        return firstBalancedObject(withoutFences)
    }

    private fun stripCodeFence(rawText: String): String {
        var text = rawText.trim()
        if (!text.startsWith("```")) return text

        text = text.removePrefix("```")
        if (text.startsWith("json", ignoreCase = true)) {
            text = text.substring(4)
        }
        text = text.trimStart('\n', '\r', ' ', '\t')
        val closing = text.lastIndexOf("```")
        if (closing >= 0) text = text.substring(0, closing)
        return text
    }

    private fun firstBalancedObject(text: String): String? {
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false

        for (index in text.indices) {
            val c = text[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> {
                    if (depth == 0) start = index
                    depth++
                }

                '}' -> {
                    if (depth > 0) {
                        depth--
                        if (depth == 0 && start >= 0) {
                            return text.substring(start, index + 1)
                        }
                    }
                }
            }
        }
        return null
    }
}

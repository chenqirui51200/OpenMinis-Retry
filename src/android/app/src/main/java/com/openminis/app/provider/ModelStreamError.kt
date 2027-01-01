package com.openminis.app.provider

import com.openminis.app.data.model.*
import org.json.JSONObject

/** Only error envelopes, never text deltas, reach the error classifier. */
internal object ModelStreamError {
    private val terminal = setOf("failed", "cancelled", "canceled")
    private val failures = setOf("error", "response.error", "response.failed", "response.cancelled", "response.canceled")
    private fun hasError(o: JSONObject?): Boolean = when (val err = o?.opt("error")) {
        is JSONObject -> true
        is String -> err.isNotBlank() && err != "null"
        else -> false
    }

    fun failed(event: JSONObject): Boolean {
        val response = event.optJSONObject("response")
        return hasError(event) || hasError(response) || response?.optString("status") in terminal ||
            event.optString("type") in failures
    }

    fun from(event: JSONObject): LLMError {
        val response = event.optJSONObject("response")
        val source = response?.optJSONObject("error") ?: event.optJSONObject("error") ?: event
        val nodes = listOfNotNull(source, response, event).distinct()
        fun fields(vararg names: String) = nodes.asSequence().flatMap { obj -> names.asSequence().map { obj.optString(it) } }
        val status = fields("status_code", "http_status", "status", "code").mapNotNull { it.toIntOrNull() }.firstOrNull { it in 400..599 }
        val code = fields("code", "status", "type").map { it.lowercase() }.firstOrNull {
            it !in ignored && it.toIntOrNull() == null && valid.matches(it)
        } ?: "unknown"
        val message = nodes.asSequence().flatMap { obj ->
            sequenceOf(obj.opt("message") as? String, obj.opt("error") as? String)
        }.filterNotNull().firstOrNull { it.isNotBlank() } ?: "Model stream error"
        val detail = "[$code] ${RateLimitText.summarize(message).orEmpty()}"
        if (RetryTransport.noReplay(detail)) return LLMError.ProviderError(detail, status)
        val wait = fields("retry_after", "retry_after_seconds").mapNotNull {
            RateLimitText.parseRetryAfter(it, System.currentTimeMillis())
        }.firstOrNull()
        if (status != 499 && status != 413 && GatewayLimit.matches(detail)) {
            GatewayLimit.http(status ?: 429, detail, wait?.toString())?.let { return it }
        }
        val mapped = status ?: statusFor(code)
        return when (mapped) {
            401, 403 -> LLMError.InvalidApiKey(detail)
            429 -> LLMError.RateLimited(wait, detail)
            500, 502, 503, 504, 529 -> LLMError.TransientError(detail, mapped, retryAfterSec = wait)
            else -> LLMError.ProviderError(detail, mapped, wait)
        }
    }

    fun statusFor(code: String): Int? = when (code) {
            "context_length_exceeded", "invalid_request_error", "invalid_argument", "bad_request" -> 400
            "invalid_api_key", "authentication_error", "unauthenticated", "invalid_token", "token_expired" -> 401
            "permission_denied", "permission_error", "access_denied" -> 403
            "model_not_found", "not_found_error", "not_found", "deploymentnotfound" -> 404
            "timeout", "request_timeout", "timeout_error", "request_timeout_error" -> 408
            "conflict", "aborted", "already_exists" -> 409
            "request_too_large", "payload_too_large" -> 413
            "unprocessable_entity", "validation_error" -> 422
            "rate_limit_exceeded", "rate_limit_error", "rate_limit", "too_many_requests", "resource_exhausted", "rate_limit_reached", "throttling_exception", "requests_limit_exceeded" -> 429
            "cancelled", "canceled", "request_cancelled", "request_canceled", "response.cancelled", "response.canceled" -> 499
            "server_error", "internal_server_error", "internal", "internal_error", "api_error" -> 500
            "bad_gateway" -> 502
            "service_unavailable", "unavailable", "engine_overloaded" -> 503
            "gateway_timeout", "deadline_exceeded" -> 504
            "overloaded_error" -> 529
            else -> null
        }

    private val ignored = setOf("null", "error", "unknown", "failed", "response.failed", "response.error", "response.completed", "response", "invalid_response", "completed")
    private val valid = Regex("[a-z0-9_.-]{1,64}")
}

package com.openminis.app.data.model

import com.openminis.app.data.ContextOverflowGuard
import com.openminis.app.data.RequestTooLargeGuard

/** Stable names are used as preference keys. A null rule means upstream behaviour, NOT zero. */
enum class RetryKind {
    NETWORK, TIMEOUT, STREAM, RATE_LIMIT, CONCURRENCY, SILENT, EMPTY, DSML,
    HTTP_500, HTTP_502, HTTP_503, HTTP_504, HTTP_529, SERVER_OTHER,
    AUTH, CERTIFICATE, CLIENT, PROVIDER, TRANSIENT, DECODE, UNKNOWN,
    DNS, CONNECT, HTTP_404, HTTP_409, HTTP_422, HTTP_522, HTTP_524;

    internal val parent: RetryKind? get() = when (this) {
        DNS, CONNECT -> NETWORK
        HTTP_404, HTTP_409, HTTP_422 -> CLIENT
        HTTP_522, HTTP_524 -> SERVER_OTHER
        else -> null
    }

    internal fun seed(): RetryRule = when (this) {
        CONCURRENCY -> RetryRule(IntervalMode.DOUBLE, 3, listOf(5))
        RATE_LIMIT -> RetryRule(IntervalMode.FIXED, 1, listOf(5))
        DSML -> RetryRule(IntervalMode.FIXED, 2, listOf(0))
        EMPTY -> RetryRule(IntervalMode.FIXED, 1, listOf(0))
        AUTH, CERTIFICATE, CLIENT, PROVIDER, SERVER_OTHER, DECODE, UNKNOWN, HTTP_404, HTTP_409, HTTP_422, HTTP_522, HTTP_524 -> RetryRule(IntervalMode.FIXED, 0, listOf(5))
        TIMEOUT, SILENT, TRANSIENT, STREAM -> RetryRule(IntervalMode.SERIES, 3, listOf(3, 2, 4))
        else -> RetryRule(IntervalMode.DOUBLE, 3, listOf(1))
    }

    companion object {
        fun classify(e: Throwable, hasOutput: Boolean): RetryKind? {
            if (RetryTransport.cancelled(e)) return null
            if (e is LLMError.RateLimited) return if (GatewayLimit.matches(e.detail)) CONCURRENCY else RATE_LIMIT
            val detail = when (e) {
                is LLMError.ProviderError -> e.detail
                is LLMError.TransientError -> e.detail
                else -> null
            }
            if (GatewayLimit.turnLimit(detail)) return null
            // Permanent refusals / exhausted output budgets must not accidentally
            // consume an explicit generic Provider retry rule.
            if (RetryTransport.noReplay(detail)) return null
            val status = when (e) {
                is LLMError.TransientError -> e.httpStatus
                is LLMError.ProviderError -> e.httpStatus
                else -> null
            }
            if (status == 413 || (e is LLMError.ProviderError &&
                (ContextOverflowGuard.isContextOverflow(status, detail) || RequestTooLargeGuard.classify(status, detail) != null))) return null
            if (status == 499) return null
            if (GatewayLimit.matches(detail)) return CONCURRENCY
            if (e is LLMError.TransientError) e.retryKind?.let { return it }
            if (status == 429) return RATE_LIMIT
            if (status == 408) return TIMEOUT
            if (status == 401 || status == 403) return AUTH
            val server = (e as? LLMError)?.httpServerErrorStatus
            if (server != null) return when (server) {
                500 -> HTTP_500
                502 -> HTTP_502
                503 -> HTTP_503
                504 -> HTTP_504
                529 -> HTTP_529
                522 -> HTTP_522
                524 -> HTTP_524
                else -> SERVER_OTHER
            }
            return when (e) {
                is LLMError.RateLimited -> RATE_LIMIT
                is LLMError.InvalidApiKey -> AUTH
                is LLMError.CertificateError -> CERTIFICATE
                is LLMError.DecodingError, is org.json.JSONException -> DECODE
                is LLMError.ProviderError -> when {
                    status == null || status == 0 -> RetryTransport.detail(e.detail, hasOutput) ?: PROVIDER
                    status == 404 -> HTTP_404
                    status == 409 -> HTTP_409
                    status == 422 -> HTTP_422
                    e.httpStatus in 400..499 -> CLIENT
                    else -> PROVIDER
                }
                is LLMError.TransientError -> when (status) {
                    404 -> HTTP_404
                    409 -> HTTP_409
                    422 -> HTTP_422
                    in 400..499 -> CLIENT
                    else -> RetryTransport.detail(e.detail, hasOutput) ?: TRANSIENT
                }
                else -> RetryTransport.exception(e, hasOutput)
            }
        }
    }
}

/** Match the structured code BEFORE reducing HTTP bodies to display messages. */
internal object GatewayLimit {
    // A turn cap is not a transient client error or a context-size rejection.
    private val turnCap = Regex(
        """(?i)(?:this conversation has reached\s+\d+\s+model turns\b|当前会话模型已回复\s*\d+\s*轮[，, ]*达到上限)""",
    )
    fun turnLimit(text: String?) = text != null && turnCap.containsMatchIn(text)

    private val code = Regex("""(?i)\bgateway_concurrency_limit\b""")
    fun matches(detail: String?) = detail != null && (code.containsMatchIn(detail) ||
        detail.contains("Concurrency limit exceeded for account", ignoreCase = true))

    fun http(status: Int, body: String, retryAfter: String?): LLMError? {
        if (status == 400 && turnLimit(body)) {
            val message = RateLimitText.summarize(body)
            return LLMError.ProviderError("[400] " + if (turnLimit(message)) message else turnCap.find(body)!!.value, status)
        }
        if (status == 499 || status == 413) return LLMError.ProviderError("[$status] " + RateLimitText.summarize(body).orEmpty(), status)
        if (status in 400..499 && body.trimStart().startsWith("{")) {
            val code = runCatching {
                val json = org.json.JSONObject(body)
                val err = json.optJSONObject("error") ?: json
                err.optString("code").ifBlank { err.optString("type") }.lowercase()
            }.getOrNull()
            if (code != null && code.length <= 64 && RetryTransport.noReplay("[$code]"))
                return LLMError.ProviderError("[$code] " + RateLimitText.summarize(body).orEmpty(), status)
        }
        if (!matches(body)) return null
        val detail = "[gateway_concurrency_limit] " + (RateLimitText.summarize(body) ?: "Concurrency limit exceeded for account")
        val seconds = RateLimitText.parseRetryAfter(retryAfter, System.currentTimeMillis())
        return when (status) {
            429 -> LLMError.RateLimited(seconds, detail)
            500, 502, 503, 504, 529 -> LLMError.TransientError(detail, status, RetryKind.CONCURRENCY, retryAfterSec = seconds)
            else -> LLMError.ProviderError(detail, status, seconds)
        }
    }
}

internal enum class IntervalMode { FIXED, DOUBLE, SERIES }
internal enum class RetryEnd { DEFAULT, NEXT, STOP }

internal data class RetryRule(val mode: IntervalMode, val count: Int, val seconds: List<Int>) {
    init {
        require(count in 0..MAX_COUNT && seconds.all { it in 0..MAX_SECONDS })
        require(seconds.size == if (mode == IntervalMode.SERIES) count else 1)
    }

    fun delayAt(index: Int): Int {
        require(index in 0 until count)
        return when (mode) {
            IntervalMode.FIXED -> seconds.first()
            IntervalMode.DOUBLE -> (seconds.first() shl index.coerceAtMost(12)).coerceAtMost(MAX_SECONDS)
            IntervalMode.SERIES -> seconds[index]
        }
    }

    fun encode() = "${mode.name}:$count:${seconds.joinToString(",")}"

    companion object {
        const val MAX_COUNT = 100
        const val MAX_SECONDS = 3600
        fun parse(mode: IntervalMode, count: String, value: String): RetryRule? {
            val n = count.toIntOrNull()?.takeIf { it in 0..MAX_COUNT } ?: return null
            val parts = if (value.isBlank()) emptyList() else value.trim().split(Regex("\\s*[,，]\\s*|\\s+"))
            val times = parts.map { it.toIntOrNull()?.takeIf { s -> s in 0..MAX_SECONDS } ?: return null }
            if (times.size != (if (mode == IntervalMode.SERIES) n else 1)) return null
            return RetryRule(mode, n, times)
        }

        fun decode(raw: String): RetryRule? {
            val p = raw.split(':', limit = 3)
            if (p.size != 3) return null
            val mode = IntervalMode.entries.firstOrNull { it.name == p[0] } ?: return null
            return parse(mode, p[1], p[2])
        }
    }
}

internal data class RequestRetryPolicy(
    val enabled: Boolean = true,
    val respectServer: Boolean = true,
    val end: RetryEnd = RetryEnd.DEFAULT,
    val rules: Map<RetryKind, RetryRule> = emptyMap(),
    val historyKeep: Int = 0,
    val customKeep: Int? = null,
    val summaryOutside: Boolean = false,
) {
    fun rule(kind: RetryKind) = rules[kind] ?: kind.parent?.let { rules[it] }
    fun legacy(kind: RetryKind) = enabled && rule(kind) == null
    fun fallback(default: Boolean) = when (end) {
        RetryEnd.DEFAULT -> default
        RetryEnd.NEXT -> true
        RetryEnd.STOP -> false
    }
}

internal data class RetryStep(val attempt: Int, val max: Int, val delaySec: Int)

/** Per request and per group member. Different configured errors cannot steal each other's retries. */
internal class RetryBudget(private val policy: RequestRetryPolicy) {
    private val used = IntArray(RetryKind.entries.size)
    fun reset() = used.fill(0)
    fun forceSwitch(kind: RetryKind) = policy.end == RetryEnd.NEXT &&
        (kind == RetryKind.STREAM || !policy.legacy(kind))
    fun available(kind: RetryKind): Boolean = policy.enabled && used[kind.ordinal] < (policy.rule(kind)?.count ?: 0)

    fun take(kind: RetryKind, retryAfter: Int? = null): RetryStep? {
        if (!available(kind)) return null
        val rule = checkNotNull(policy.rule(kind))
        val index = used[kind.ordinal]
        val server = if ((kind == RetryKind.RATE_LIMIT || kind == RetryKind.CONCURRENCY) && policy.respectServer) retryAfter ?: 0 else 0
        if (server > RetryRule.MAX_SECONDS) return null // never shorten a server embargo
        val delay = maxOf(server, rule.delayAt(index))
        used[kind.ordinal]++
        return RetryStep(index + 1, rule.count, delay)
    }
}

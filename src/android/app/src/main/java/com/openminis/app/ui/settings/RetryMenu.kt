package com.openminis.app.ui.settings

import com.openminis.app.R
import com.openminis.app.data.model.*

/** A picker and an index over the real policy, never a second table of HTTP ranges. */
internal object RetryMenu {
    val sections = listOf(
        R.string.r6_link to listOf(RetryKind.NETWORK, RetryKind.DNS, RetryKind.CONNECT, RetryKind.TIMEOUT, RetryKind.CERTIFICATE),
        R.string.r6_output to listOf(RetryKind.STREAM, RetryKind.SILENT, RetryKind.EMPTY, RetryKind.DSML, RetryKind.DECODE),
        R.string.r6_limit to listOf(RetryKind.RATE_LIMIT, RetryKind.CONCURRENCY),
        R.string.r6_client to listOf(RetryKind.AUTH, RetryKind.HTTP_404, RetryKind.HTTP_409, RetryKind.HTTP_422, RetryKind.CLIENT),
        R.string.r6_server to listOf(RetryKind.HTTP_500, RetryKind.HTTP_502, RetryKind.HTTP_503, RetryKind.HTTP_504, RetryKind.HTTP_522, RetryKind.HTTP_524, RetryKind.HTTP_529, RetryKind.SERVER_OTHER),
        R.string.r6_other to listOf(RetryKind.TRANSIENT, RetryKind.PROVIDER, RetryKind.UNKNOWN),
    )
    private val terms = mapOf(
        RetryKind.TIMEOUT to "sockettimeout timed out timeout request_timeout read write no response from the server first answer 首次响应 超时 逾時",
        RetryKind.NETWORK to "socket closed connection reset broken pipe eof 断开 连接重置",
        RetryKind.CONNECT to "connection refused no route",
        RetryKind.CERTIFICATE to "ssl tls certificate",
        RetryKind.STREAM to "stream closed sse timeout socket reset eof broken pipe upstream http/2 http/3 http2 http3 stream failed stalled mid-generation 断流 中断",
        RetryKind.SILENT to "stream closed without producing any data server returned an empty response 空流",
        RetryKind.EMPTY to "empty response thinking no text",
        RetryKind.RATE_LIMIT to "rate_limit_exceeded resource_exhausted retry-after",
        RetryKind.CONCURRENCY to "gateway_concurrency_limit retry-after",
        RetryKind.AUTH to "invalid_api_key permission_denied unauthenticated",
        RetryKind.HTTP_404 to "not_found model_not_found",
        RetryKind.HTTP_500 to "internal server_error api_error",
        RetryKind.HTTP_503 to "upstream service temporarily unavailable 上游 服务暂时不可用", RetryKind.HTTP_504 to "deadline_exceeded",
        RetryKind.HTTP_529 to "overloaded_error", RetryKind.DECODE to "json parse"
    )
    private val number = Regex("""(?i)^(?:http\s*[:/-]?\s*)?([45]\d\d)$""")
    fun code(q: String) = number.matchEntire(q.trim())?.groupValues?.get(1)?.toInt()
    fun matches(k: RetryKind, label: String, query: String): Boolean {
        val q = query.trim()
        if (q.isBlank()) return true
        code(q)?.let { return RetryKind.classify(LLMError.ProviderError("", it), false) == k }
        val named = com.openminis.app.provider.ModelStreamError.statusFor(q.lowercase())
        if (named != null) return RetryKind.classify(LLMError.ProviderError("",named),false) == k
        // Pasted gateway diagnostics should find the rule that actually handles them.
        val diagnostic = q.removePrefix("Provider error:").removePrefix("Transient error:").trim()
        if (diagnostic.startsWith("[") || diagnostic.contains('_') ||
            diagnostic.startsWith("No response from the server ", true)) {
            val detail = if (diagnostic.startsWith("upstream_", true)) "[$diagnostic]" else diagnostic
            RetryTransport.detail(detail, false)?.let { return it == k }
        }
        val haystack = "$label ${k.name} ${terms[k].orEmpty()}".lowercase()
        return q.lowercase().split(' ').all { it in haystack }
    }
    fun visible(labels: List<String>, query: String, customizedOnly: Boolean, policy: RequestRetryPolicy) =
        sections.mapNotNull { (header, kinds) ->
            val rows = kinds.filter { k ->
                (!customizedOnly || k in policy.rules) && matches(k, labels[k.ordinal], query)
            }
            if (rows.isEmpty()) null else header to rows
        }

    fun edit(p: RequestRetryPolicy, k: RetryKind, value: RetryRule?) = p.copy(
        rules = if (value == null) p.rules - k else p.rules + (k to value))
}

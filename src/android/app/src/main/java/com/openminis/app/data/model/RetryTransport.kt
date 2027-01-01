package com.openminis.app.data.model

import com.openminis.app.provider.TlsFailure
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException

/** Only for failed model requests, never tool output, terminal text or a normal EOF. */
internal object RetryTransport {
    private fun causes(e: Throwable) = generateSequence(e) { it.cause }.take(16)
    private val cancelledText = Regex("""(?i)^(?:(?:call|request|operation|stream) (?:was )?)?cancel(?:l)?ed(?: by (?:user|client))?[.!]?$""")
    fun cancelled(e: Throwable): Boolean = causes(e).any {
        it is CancellationException || it is LLMError.Cancelled ||
            (it is IOException && cancelledText.matches(it.message.orEmpty().trim()))
    }

    private val timeout = Regex("""(?i)^(?:(?:upstream|request|response|gateway|socket|connect(?:ion)?|read|write|operation|client|server|i/o|dial|tcp) +){0,4}(?:timeout|timed out|deadline exceeded|context deadline exceeded)(?:[.:,]| after |$)""")
    private val stream = Regex("""(?i)^(?:(?:sse|upstream|response|http/2) )?stream (?:was |is |has been )?(?:closed|reset|aborted|interrupted)(?:[.:,]| before | without | prematurely| unexpectedly| by (?:peer|server)|$)""")
    // A gateway can report a protocol failure *inside* a successful SSE response.
    // Require a protocol for "failed"/"error"; bare stream errors can include refusals.
    private val protocolStream = Regex("""(?i)^(?:upstream +)?(?:http/?[23]|sse) +stream +(?:(?:was |is |has been )?(?:reset|closed|interrupted|aborted)|failed|error)(?:[.:,]|$| by (?:peer|server)| unexpectedly| before )""")
    private val unavailable = Regex("""(?i)upstream service (?:is )?temporarily unavailable[.!]?""")
    // Watchdogs normally set retryKind directly. Also recognize their exact text after wrapping.
    private val firstAnswer = Regex("""(?i)no response from the server [0-9]+ seconds after the request [—-] it had not started answering[.]?""")
    private val stalled = Regex("""(?i)no response from the server for [0-9]+ seconds [—-] the stream stalled mid-generation[.]?""")
    private val closed = Regex("""(?i)^(?:(?:upstream|remote|tcp|ssl) )?(?:(?:socket|connection|channel) (?:was |is |has been )?(?:closed|reset|aborted)|broken pipe|unexpected (?:eof|end of stream)|eof|econnreset|epipe)(?:[.:,]| on | by (?:peer|server)| unexpectedly| prematurely|$)""")
    private val tag = Regex("""^\[([a-zA-Z0-9_.-]{1,64})]\s*""")

    // A specific status, provider retryKind, cancellation or payload guard wins first.
    fun detail(raw: String, output: Boolean): RetryKind? {
        val value = raw.take(512).trim()
        if (value.isEmpty()) return null
        val prefix = tag.find(value)
        val code = prefix?.groupValues?.get(1).orEmpty().replace('_',' ')
        val text = value.drop(prefix?.value?.length ?: 0)
        if (text.equals("stream closed normally",true) || text.equals("socket closed normally",true)) return null
        if (text.startsWith("stream closed without producing any data", true) ||
            text.startsWith("Server returned an empty response", true)) return RetryKind.SILENT
        if (cancelledText.matches(text)) return null
        if (firstAnswer.matches(text)) return RetryKind.TIMEOUT
        if (stalled.matches(text) || protocolStream.containsMatchIn(code) || protocolStream.containsMatchIn(text))
            return RetryKind.STREAM
        // Reuse the service-unavailable rule without inventing an HTTP status.
        // upstream_error by itself can also mean bad credentials or a rejected request.
        if ((code.isEmpty() || code.equals("unknown", true) || code.equals("upstream error", true)) &&
            unavailable.matches(text)) return RetryKind.HTTP_503
        if (timeout.containsMatchIn(code) || timeout.containsMatchIn(text) ||
            text in setOf("超时", "响应超时", "读超时", "写超时", "请求超时", "连接超时", "读取超时", "写入超时"))
            return if (output) RetryKind.STREAM else RetryKind.TIMEOUT
        if (stream.containsMatchIn(code) || stream.containsMatchIn(text)) return RetryKind.STREAM
        if (closed.containsMatchIn(code) || closed.containsMatchIn(text))
            return if (output) RetryKind.STREAM else RetryKind.NETWORK
        return null
    }

    fun exception(e: Throwable, output: Boolean): RetryKind? {
        val chain = causes(e).toList()
        if (TlsFailure.classify(e) != null) return RetryKind.CERTIFICATE
        if (chain.any { it is org.json.JSONException || it is kotlinx.serialization.SerializationException })
            return RetryKind.DECODE
        if (chain.any { it is SocketTimeoutException || it is TimeoutException })
            return if (output) RetryKind.STREAM else RetryKind.TIMEOUT
        if (chain.any { it is UnknownHostException }) return if (output) RetryKind.STREAM else RetryKind.DNS
        val io = chain.filterIsInstance<IOException>()
        // Prefer a more specific nested timeout to an outer connection failure.
        val hints = chain.asReversed().mapNotNull { cause ->
            if (cause === e && e is LLMError) null
            else if (cause is IOException || e is LLMError.Unknown || cause is java.util.concurrent.TimeoutException)
                detail(cause.message.orEmpty(), output) else null
        }
        if (RetryKind.TIMEOUT in hints) return RetryKind.TIMEOUT
        if (RetryKind.STREAM in hints) return RetryKind.STREAM
        if (io.any { it is ConnectException || it is NoRouteToHostException })
            return if (output) RetryKind.STREAM else RetryKind.CONNECT
        if (io.isNotEmpty() || e is LLMError.NetworkError || RetryKind.NETWORK in hints)
            return if (output) RetryKind.STREAM else RetryKind.NETWORK
        return hints.firstOrNull() ?: if (e is LLMError.Unknown) RetryKind.UNKNOWN else null
    }

    // Soft errors in 200/SSE responses and exceptions thrown before the
    // provider has wrapped an IOException must reach the default ladder too.
    fun additionalTransient(e: Throwable, kind: RetryKind?): Boolean {
        // Only a soft 503 from detail(). Real 503 ProviderErrors can be permanent
        // (e.g. no model available), so keep their immediate fallback behavior.
        if (kind == RetryKind.HTTP_503) return e is LLMError.ProviderError &&
            (e.httpStatus == null || e.httpStatus == 0) && e.httpServerErrorStatus == null &&
            detail(e.detail, false) == RetryKind.HTTP_503
        if (kind !in setOf(RetryKind.NETWORK, RetryKind.DNS, RetryKind.CONNECT,
                RetryKind.STREAM, RetryKind.TIMEOUT, RetryKind.SILENT)) return false
        if (e is LLMError.ProviderError) return e.httpStatus == null || e.httpStatus == 0 || e.httpStatus == 408
        return e is IOException || e is TimeoutException || e is LLMError.Unknown || causes(e).any { it is IOException || it is TimeoutException }
    }

    fun noReplay(text: String?): Boolean {
        val tagName = text?.let { tag.find(it.trimStart())?.groupValues?.get(1)?.lowercase() }
        return tagName in setOf("content_filter", "content_policy_violation", "safety_violation", "refusal",
            "max_output_tokens", "max_tokens", "response.cancelled", "response.canceled", "request_cancelled", "cancelled", "canceled", "request_canceled") ||
            text?.startsWith("Response ended incomplete (reason: max_output_tokens)") == true
    }
}

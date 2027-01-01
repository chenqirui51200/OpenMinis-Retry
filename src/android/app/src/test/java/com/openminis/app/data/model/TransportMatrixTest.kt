package com.openminis.app.data.model

import com.openminis.app.provider.*
import com.openminis.app.provider.openai.OpenAIProvider
import com.openminis.app.provider.anthropic.AnthropicProvider
import com.openminis.app.provider.gemini.GeminiProvider
import java.io.*
import java.net.*
import java.util.concurrent.TimeoutException
import java.util.concurrent.CancellationException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransportMatrixTest {
    private fun expected(n: Int): RetryKind? = when (n) {
        401,403 -> RetryKind.AUTH
        404 -> RetryKind.HTTP_404
        408 -> RetryKind.TIMEOUT
        409 -> RetryKind.HTTP_409
        413,499 -> null
        422 -> RetryKind.HTTP_422
        429 -> RetryKind.RATE_LIMIT
        500 -> RetryKind.HTTP_500
        502 -> RetryKind.HTTP_502
        503 -> RetryKind.HTTP_503
        504 -> RetryKind.HTTP_504
        522 -> RetryKind.HTTP_522
        524 -> RetryKind.HTTP_524
        529 -> RetryKind.HTTP_529
        else -> if (n < 500) RetryKind.CLIENT else RetryKind.SERVER_OTHER
    }

    @Test fun allHttpMappersAndEventForms() {
        val model = LLMModel(id="fixture", displayName="fixture", provider="test")
        val path = "http://127.0.0.1:1"
        val providers = listOf(OpenAIProvider(apiKey="test",model=model,basePath=path,useResponsesAPI=true),
            AnthropicProvider(apiKey="test",model=model,basePath=path), GeminiProvider("test",model,path))
        for (provider in providers) {
            val method = provider.javaClass.getDeclaredMethod("mapHttpError",Int::class.javaPrimitiveType,String::class.java,String::class.java)
            method.isAccessible = true
            for(n in 400..599) {
                val err = method.invoke(provider,n,"fixture",null) as LLMError
                assertEquals("${provider.name} $n",expected(n),RetryKind.classify(err,false))
            }
        }
        for(n in 400..599) for (key in listOf("code","status_code","status","http_status")) {
            val error=JSONObject().put(key,n.toString()).put("message","timeout")
            val e=ModelStreamError.from(JSONObject().put("error",error))
            assertEquals("$key=$n",expected(n),RetryKind.classify(e,false))
        }
    }

    @Test fun transportPhases() {
        for(e in listOf(SocketTimeoutException(), TimeoutException(), IOException("timeout"),
            InterruptedIOException("Read timed out"), LLMError.NetworkError(IOException("write timeout")),
            LLMError.Unknown(RuntimeException(TimeoutException())), LLMError.ProviderError("[unknown] timeout"),
            LLMError.ProviderError("connect timeout"), LLMError.ProviderError("[read_timeout] busy"))) {
            assertEquals(e.toString(),RetryKind.TIMEOUT,RetryKind.classify(e,false))
            assertEquals(e.toString(),RetryKind.STREAM,RetryKind.classify(e,true))
        }
        for(msg in listOf("Socket closed","Broken pipe","Connection reset by peer","unexpected end of stream","EOF")) {
            for(e in listOf(SocketException(msg), LLMError.ProviderError(msg))) {
                assertEquals(msg,RetryKind.NETWORK,RetryKind.classify(e,false))
                assertEquals(msg,RetryKind.STREAM,RetryKind.classify(e,true))
            }
        }
        assertEquals(RetryKind.SILENT,RetryKind.classify(LLMError.ProviderError("stream closed without producing any data"),false))
        assertEquals(RetryKind.STREAM,RetryKind.classify(LLMError.ProviderError("Stream closed before the final event"),false))
        assertEquals(RetryKind.PROVIDER,RetryKind.classify(LLMError.ProviderError("invalid timeout parameter"),false))
        assertEquals(RetryKind.PROVIDER,RetryKind.classify(LLMError.ProviderError("Stream closed normally"),false))
        assertEquals(RetryKind.CERTIFICATE,RetryKind.classify(LLMError.NetworkError(javax.net.ssl.SSLPeerUnverifiedException("timeout")),true))
    }
    @Test fun guardAndBudget() {
        for(e in listOf(LLMError.Cancelled(),LLMError.NetworkError(IOException("Canceled")),
            LLMError.Unknown(CancellationException("timeout")),LLMError.ProviderError("[content_filter] timeout"),
            LLMError.ProviderError("maximum context length",400),LLMError.ProviderError("This conversation has reached 100 model turns",400)))
            assertNull(e.toString(),RetryKind.classify(e,false))
        for(k in RetryKind.entries) {
            val rule=RetryRule(IntervalMode.SERIES,2,listOf(2,6))
            val policy=RequestRetryPolicy(rules=mapOf(k to rule))
            val budget=RetryBudget(policy)
            assertEquals(2,budget.take(k)?.delaySec);assertEquals(6,budget.take(k)?.delaySec);assertNull(budget.take(k))
            assertNull(RetryBudget(policy.copy(enabled=false)).take(k))
            assertNull(RetryBudget(policy.copy(rules=mapOf(k to RetryRule(IntervalMode.FIXED,0,listOf(0))))).take(k))
        }
    }
    @Test fun upstreamProtocolFailures() {
        for (detail in listOf(
            "[upstream_http2_stream_error]Upstream HTTP/2 stream failed",
            "[upstream_http2_stream_error] gateway failure", "Upstream HTTP/2 stream failed",
            "[upstream_http3_stream_error] failed", "HTTP/3 stream reset by peer", "Upstream SSE stream failed."
        )) for (output in listOf(false,true)) {
            val e = LLMError.ProviderError(detail)
            assertEquals(detail, RetryKind.STREAM, RetryKind.classify(e,output))
            assertTrue(RetryTransport.additionalTransient(e,RetryKind.STREAM))
        }
    }

    @Test fun watchdogAndServiceUnavailable() {
        val watch = com.openminis.app.provider.openai.StreamSilenceWatch(172000L,120000L,0L)
        val first = watch.failure(checkNotNull(watch.check(172000000000L)))
        assertEquals("No response from the server 172 seconds after the request — it had not started answering",first.detail)
        assertEquals(RetryKind.TIMEOUT,RetryKind.classify(first,false))
        assertEquals(RetryKind.TIMEOUT,RetryKind.classify(LLMError.TransientError(first.detail),false))
        watch.onLine(true,1000000L)
        val idle = watch.failure(checkNotNull(watch.check(120001000000L)))
        assertEquals(RetryKind.STREAM,RetryKind.classify(idle,true))
        assertEquals(RetryKind.STREAM,RetryKind.classify(LLMError.ProviderError(idle.detail),true))
        val down = ModelStreamError.from(JSONObject().put("error", JSONObject().put("code","upstream_error")
            .put("message","Upstream service temporarily unavailable")))
        assertNull(down.httpServerErrorStatus)
        for (hasOutput in listOf(false,true)) assertEquals(RetryKind.HTTP_503,RetryKind.classify(down,hasOutput))
        assertTrue(RetryTransport.additionalTransient(down,RetryKind.HTTP_503))
    }

    @Test fun gatewayGuardsAndSearch() {
        val stream = "[upstream_http2_stream_error] Upstream HTTP/2 stream failed"
        val unavailable = "[upstream_error] Upstream service temporarily unavailable"
        for (raw in listOf(stream,unavailable)) for (status in 400..599)
            assertEquals("$raw $status", expected(status),RetryKind.classify(LLMError.ProviderError(raw,status),false))
        for (raw in listOf("[upstream_error] invalid key", "[upstream_error] busy", "stream failed",
            "[upstream_http2_stream_error] stream closed normally", "[upstream_http2_stream_error] Cancelled by user"))
            assertEquals(raw,RetryKind.PROVIDER,RetryKind.classify(LLMError.ProviderError(raw),false))
        assertNull(RetryKind.classify(LLMError.ProviderError("[content_filter] Upstream HTTP/2 stream failed"),true))
        assertFalse(RetryTransport.additionalTransient(LLMError.ProviderError("no_available_providers",503),RetryKind.HTTP_503))
        for ((query,kind) in listOf("upstream_http2_stream_error" to RetryKind.STREAM,
            "Provider error:$stream" to RetryKind.STREAM, "Provider error: $unavailable" to RetryKind.HTTP_503,
            "Transient error: No response from the server 172 seconds after the request — it had not started answering" to RetryKind.TIMEOUT))
            assertEquals(query,listOf(kind),RetryKind.entries.filter {
                com.openminis.app.ui.settings.RetryMenu.matches(it,"",query) })
    }

    @Test fun controls() {
        val e=ModelStreamError.from(JSONObject().put("error",JSONObject().put("code","rate_limit_exceeded").put("retry_after",9)))
        assertEquals(9,(e as LLMError.RateLimited).retryAfterSec)
        assertFalse(ModelStreamError.failed(JSONObject().put("type","response.output_text.delta").put("delta","timeout")))
        assertNull(RetryKind.classify(ModelStreamError.from(JSONObject().put("type","response.cancelled")),false))
        assertEquals(RetryKind.TIMEOUT,RetryKind.classify(ModelStreamError.from(JSONObject().put("error","timeout")),false))
    }
}

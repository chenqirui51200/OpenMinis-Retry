package com.openminis.app.ui.chat

import com.openminis.app.data.model.*
import com.openminis.app.provider.openai.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import java.util.concurrent.CopyOnWriteArrayList

class RollingWireTest {
    private fun user(s:String) = LLMMessage(LLMMessage.Role.USER,s)
    private fun ai(s:String) = LLMMessage(LLMMessage.Role.ASSISTANT,s)
    private val scope = RollingWindow.Scope("one","a",1)
    private val sample = listOf(user("archived text"),ai("old answer"),user("new question"),ai("recent answer"),user("latest user"))
    private val done = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"condensed\"}\n\ndata: {\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}\n\n"
    private suspend fun loopback(reply:String, protocol:String="responses", test:suspend (com.openminis.app.provider.LLMProvider,List<JSONObject>)->Unit) {
        val bodies = CopyOnWriteArrayList<JSONObject>()
        val server = ServerSocket(0,12,InetAddress.getByName("127.0.0.1"))
        val worker=thread(isDaemon=true) {
            while(!server.isClosed) {
                val conn = try {server.accept()} catch (_:java.net.SocketException) {break}
                conn.use { socket ->
                    socket.soTimeout=12000
                    val input=socket.getInputStream().buffered()
                    fun line():String {
                        val b=StringBuilder()
                        while(b.length<65536) {
                            val c=input.read();check(c>=0);if(c==10) return b.toString().trimEnd('\r');b.append(c.toChar())
                        };error("Header too long")
                    }
                    val path=line().split(' ')[1]
                    val headers=generateSequence{line().takeIf{it.isNotEmpty()}}.associate{it.substringBefore(':').lowercase() to it.substringAfter(':').trim()}
                    val size=headers.getValue("content-length").toInt();require(size in 1..2000000)
                    val data=ByteArray(size);java.io.DataInputStream(input).readFully(data)
                    val body=JSONObject(String(data,Charsets.UTF_8));body.put("fixture_path",path);bodies.add(body)
                    val bytes=reply.toByteArray()
                    val res="HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\nContent-Length: ${bytes.size}\r\n\r\n"
                    socket.getOutputStream().apply {write(res.toByteArray());write(bytes);flush()}
                }
            }
        }
        try {
            val local="http://127.0.0.1:${server.localPort}/v1"
            val provider=OpenAIProvider(apiKey="fixture",model=LLMModel(id="gpt-5-test",displayName="test",provider="test"),
                basePath="http://127.0.0.1:${server.localPort}/v1",useResponsesAPI=true)
            val model = LLMModel(id="fixture", displayName="fixture", provider="test")
            val client = when(protocol) {
                "gemini" -> com.openminis.app.provider.gemini.GeminiProvider("fixture",model,local)
                "anthropic" -> com.openminis.app.provider.anthropic.AnthropicProvider("fixture",model,local)
                "chat" -> OpenAIProvider(apiKey="fixture", model=model,basePath=local,useResponsesAPI=false)
                else -> provider
            }
            withTimeout(25000) { test(client,bodies) }
            assertTrue(bodies.isNotEmpty());for (body in bodies) {
                if(protocol!="responses") {
                    val path = body.getString("fixture_path")
                    assertTrue(path,when(protocol) {
                        "chat" -> path.endsWith("/chat/completions")
                        "anthropic" -> path.endsWith("/messages")
                        else -> path.contains("streamGenerateContent")
                    })
                    continue
                }
                assertEquals("/v1/responses",body.getString("fixture_path"));assertFalse(body.has("messages"))
                assertTrue(body.getBoolean("stream"));assertFalse(body.getBoolean("store"));assertTrue(body.has("input"))
            }
        } finally { server.close();worker.join(1000) }
    }
    @Test fun httpSummaryAndMainAndParallelTools() = runBlocking {
        loopback(done) { provider,bodies ->
            val rolling = RollingWindow()
            val ids = listOf("call_one","call_two")
            val h = sample.take(3) + listOf(ai("").copy(contentParts=ids.map { AgentContentPart.ToolUse(it,"read",JSONObject()) }),
                user("").copy(contentParts=ids.map { AgentContentPart.ToolResult(it,"read","result $it") }),user("latest user"))
            val report=rolling.prepare(h,scope,8192) { rolling.generate(provider,it) }
            assertTrue(report!!.summarized)
            val req=RequestContextBuilder.build(RequestContextBuilder.Input(history=h,windowTurns=1,windowRewrite=rolling.lookup(scope)))
            provider.sendMessage(req.messages,null,256)
            assertEquals(2,bodies.size)
            val first=bodies.first().getJSONArray("input").toString()
            assertTrue(first.contains("archived text"));assertFalse(first.contains("new question"));assertFalse(first.contains("latest user"));assertFalse(bodies.first().has("tools"))
            val json=bodies[1].getJSONArray("input")
            assertTrue(json.getJSONObject(0).getString("content").contains("condensed"));assertFalse(json.toString().contains("old answer"))
            assertTrue(json.getJSONObject(0).getString("content").endsWith("new question"))
            for(i in 0..1) {
                assertEquals("function_call",json.getJSONObject(i+1).getString("type"))
                assertEquals("function_call_output",json.getJSONObject(i+3).getString("type"))
                assertEquals(ids[i],json.getJSONObject(i+1).getString("call_id"));assertEquals(ids[i],json.getJSONObject(i+3).getString("call_id"))
            }
            assertEquals("latest user",json.getJSONObject(5).getString("content"))
        }
    }
    @Test fun httpQuote98Of100() = runBlocking {
        loopback(done) { provider,bodies ->
            val h=(1..100).flatMap { listOf(user("question-$it!"),ai("reply-$it!")) }+user("latest")
            val req=RequestContextBuilder.build(RequestContextBuilder.Input(history=h,windowTurns=98))
            provider.sendMessage(req.messages,null,256)
            val json=bodies.single().getJSONArray("input")
            assertEquals(197,json.length());assertEquals(98,(0 until json.length()).count{json.getJSONObject(it).optString("role")=="assistant"})
            val prefix=json.getJSONObject(0).getString("content");assertTrue(prefix.contains("reply-2!"));assertTrue(prefix.endsWith("question-3!"))
            assertEquals("latest",json.getJSONObject(196).getString("content"))
        }
    }
    private suspend fun checkFrame(frame:String,kind:RetryKind) {
        loopback("data: $frame\n\n") { provider,_ ->
            val error=runCatching { provider.streamMessage(sample,null,256).collect { } }.exceptionOrNull()
            val actual=generateSequence(error){it.cause}.filterIsInstance<LLMError>().firstOrNull()
            assertNotNull(error.toString(),actual);assertEquals(kind,RetryKind.classify(actual!!,false))
        }
    }
    @Test fun independentErrorFrame()=runBlocking { checkFrame("""{"type":"error","code":"rate_limit_exceeded","message":"slow"}""",RetryKind.RATE_LIMIT) }
    @Test fun nestedFailedFrame()=runBlocking { checkFrame("""{"type":"response.failed","response":{"error":{"code":"server_error","message":"busy"}}}""",RetryKind.HTTP_500) }
    @Test fun movingCacheAndEdit()=runBlocking {
        val r=RollingWindow();val seen=mutableListOf<String>()
        suspend fun run(h:List<LLMMessage>) { r.prepare(h,scope,4096){seen+=it;"short"} }
        run(sample);run(sample);assertEquals(1,seen.size)
        val h=sample+ai("third")+user("fourth");run(h)
        assertEquals(2,seen.size);assertFalse(seen.last().contains("old answer"));assertTrue(seen.last().contains("recent answer"));assertFalse(seen.last().contains("third"))
        run(listOf(user("edited"))+h.drop(1));assertTrue(seen.last().contains("edited"));assertTrue(seen.last().contains("old answer"))
        assertTrue(QuotedHistory.project(h,1,r.lookup(scope)).first().content.contains("archived text"))
    }

    @Test fun failureAndCancellation()=runBlocking {
        val r=RollingWindow();val result=r.prepare(sample,scope,4096){error("busy")}
        assertEquals(QuotedHistory.Issue.SUMMARY,result!!.issue)
        assertEquals(QuotedHistory.apply(sample,1),QuotedHistory.project(sample,1,r.lookup(scope)))
        val job=launch(start=CoroutineStart.UNDISPATCHED){r.prepare(sample,scope,4096){awaitCancellation()}}
        job.cancelAndJoin();assertTrue(job.isCancelled)
    }
    @Test fun summaryBoundaryToolAnd100Turns()=runBlocking {
        val r=RollingWindow(); val s=scope.copy(keep=98)
        val h=sample.take(2)+listOf(user("inspect"),ai("").copy(contentParts=listOf(AgentContentPart.ToolUse("call_X|fc_X","read",JSONObject()))),
            user("").copy(contentParts=listOf(AgentContentPart.ToolResult("call_X","read","old result"),AgentContentPart.Text("retained"))),ai("response3"))+
            (4..100).flatMap{listOf(user("q$it"),ai("a$it"))}+user("tail")
        var source=""; r.prepare(h,s,4096){ source=it;"short" }
        assertTrue(source.contains("old result")); assertFalse(source.contains("retained"))
        val req=RequestContextBuilder.build(RequestContextBuilder.Input(history=h,windowTurns=98,windowRewrite=r.lookup(s)))
        assertTrue(req.diagnostics.compaction.window!!.summarized);assertEquals(98,req.messages.count{it.role==LLMMessage.Role.ASSISTANT})
        assertEquals(h.takeLast(196),req.messages.takeLast(196));assertEquals("tail",req.messages.last().content)
    }
    @Test fun everyRetryKindIsReachable() {
        val errors=mutableListOf<Throwable>(java.io.IOException(),java.net.SocketTimeoutException(),java.net.UnknownHostException(),java.net.ConnectException(),
            LLMError.RateLimited(),LLMError.TransientError("gateway_concurrency_limit"),LLMError.ProviderError("bad"),LLMError.TransientError("busy"),
            LLMError.InvalidApiKey(),LLMError.Unknown(null),LLMError.DecodingError(Exception()),
            LLMError.CertificateError("example.invalid",com.openminis.app.provider.TlsFailure.Kind.entries.first(),Exception()))
        for(code in listOf(400,404,409,422,500,502,503,504,520,522,524,529)) errors+=LLMError.ProviderError("fixture",code)
        for(k in listOf(RetryKind.SILENT,RetryKind.STREAM,RetryKind.EMPTY,RetryKind.DSML)) errors+=LLMError.TransientError("fixture",retryKind=k)
        assertEquals(RetryKind.entries.toSet(),errors.mapNotNull { RetryKind.classify(it,false) }.toSet())
        for(e in listOf(LLMError.Cancelled(),LLMError.ProviderError("[context_length_exceeded] context length exceeded",400),LLMError.ProviderError("payload",413),LLMError.ProviderError("[content_filter] no"))) assertNull(RetryKind.classify(e,false))
        val rules=mapOf(RetryKind.CLIENT to RetryRule(IntervalMode.FIXED,1,listOf(8)))
        assertEquals(8,RetryBudget(RequestRetryPolicy(rules=rules)).take(RetryKind.HTTP_404)?.delaySec)
    }

    @Test fun sameHistoryBothModesRealHttp() = runBlocking {
        loopback(done) { provider, bodies ->
            val logs = org.json.JSONArray()
            for (summary in listOf(false,true)) {
                val cache=RollingWindow(); val sc=scope.copy(keep=98)
                val stream=(1..102).flatMap { listOf(user("问题-$it!"),ai("answer-$it!")) }
                var summaries=0
                for (n in listOf(97,98,99,100,100,101,102)) {
                    val original=stream.take(n*2)+user("CURRENT")
                    val before=bodies.size
                    if(summary) cache.prepare(original,sc,16384) { source ->
                        summaries++
                        assertFalse(source.contains("CURRENT"));assertFalse(source.contains("answer-${n-97}!"))
                        cache.generate(provider,source)
                    }
                    val req=RequestContextBuilder.build(RequestContextBuilder.Input(history=original,windowTurns=98,
                        windowRewrite=if(summary) cache.lookup(sc) else null))
                    val featured=summary && n>98
                    assertEquals(featured,req.diagnostics.compaction.window!!.summarized)
                    provider.sendMessage(req.messages,null,256)
                    val last=bodies.last();val items=last.getJSONArray("input");val count=minOf(98,n);val off=n-count
                    assertEquals(count*2+1,items.length());assertEquals("CURRENT",items.getJSONObject(count*2).getString("content"))
                    for (i in 1..count) {
                        val q=items.getJSONObject((i-1)*2);val a=items.getJSONObject(i*2-1)
                        assertEquals("assistant",a.getString("role"));assertEquals("user",q.getString("role"))
                        assertEquals("answer-${off+i}!",a.getString("content"));assertTrue(q.getString("content").endsWith("问题-${off+i}!"))
                    }
                    val first=items.getJSONObject(0).getString("content")
                    if(n<=98)assertEquals("问题-1!",first) else if(summary){
                        assertTrue(first.contains("condensed"));assertFalse(first.contains("answer-1!"))
                    } else for(i in 1..off){
                        assertEquals(2,first.split("answer-$i!").size);assertEquals(2,first.split("问题-$i!").size)
                    }
                    val example=JSONObject().put("mode",if(summary) "summary" else "quote").put("n",n).put("calls",bodies.size-before)
                        .put("input_count",items.length()).put("assistant_count",count).put("first",first).put("last",items.getJSONObject(items.length()-1))
                    if(bodies.size-before>1)example.put("summary_input",bodies[before].getJSONArray("input"))
                    logs.put(example)
                }
                assertEquals(if(summary) 4 else 0,summaries)
            }
            val proof=java.io.File("build/reports/window-http.json");proof.parentFile!!.mkdirs();proof.writeText(logs.toString(2))
        }
    }
    @Test fun pairedBoundaryOverHttpInBothModes()=runBlocking {
        loopback(done) { provider, bodies ->
            val ids=listOf("call_one","call_two")
            fun batch(ids:List<String>)=ai("").copy(contentParts=ids.map{AgentContentPart.ToolUse("$it|fc_$it","read",JSONObject())})
            fun results(ids:List<String>)=ids.map{AgentContentPart.ToolResult(it,"read","result_$it")}
            val old=listOf("call_old1","call_old2")
            val h=listOf(user("archive"),batch(old),user("").copy(contentParts=results(old)+AgentContentPart.Text("keep this")),
                batch(ids),user("").copy(contentParts=results(ids)),user("CURRENT"))
            for(summary in listOf(false,true)) {
                val c=RollingWindow()
                if(summary)c.prepare(h,scope,8192){txt->assertTrue(txt.contains("result_call_old2"));assertFalse(txt.contains("keep this"));c.generate(provider,txt)}
                val request=RequestContextBuilder.build(RequestContextBuilder.Input(history=h,windowTurns=1,windowRewrite=if(summary)c.lookup(scope) else null))
                assertEquals(summary,request.diagnostics.compaction.window!!.summarized)
                provider.sendMessage(request.messages,null,256)
                val items=bodies.last().getJSONArray("input");assertEquals(6,items.length())
                val prefix=items.getJSONObject(0).getString("content");assertTrue(prefix.endsWith("keep this"));assertEquals(!summary,prefix.contains("result_call_old1"))
                for(i in 0..1){
                    val tool=items.getJSONObject(i+1);val output=items.getJSONObject(i+3)
                    assertEquals("function_call",tool.getString("type"));assertEquals("function_call_output",output.getString("type"))
                    assertEquals(ids[i],tool.getString("call_id"));assertEquals(ids[i],output.getString("call_id"))
                }
            }
        }
    }

    @Test fun protocolErrors() = runBlocking {
        val samples = listOf(
            Triple("responses","""{"type":"response.failed","response":{"error":{"code":"upstream_http2_stream_error","message":"Upstream HTTP/2 stream failed"}}}""",RetryKind.STREAM),
            Triple("chat","""{"error":{"code":"upstream_error","message":"Upstream service temporarily unavailable"}}""",RetryKind.HTTP_503),
            Triple("responses","""{"type":"error","message":"timeout"}""",RetryKind.TIMEOUT),
            Triple("chat","""{"error":{"code":"rate_limit_exceeded","message":"wait"}}""",RetryKind.RATE_LIMIT),
            Triple("gemini","""{"error":{"code":503,"status":"UNAVAILABLE","message":"busy"}}""",RetryKind.HTTP_503),
            Triple("anthropic","""{"type":"error","error":{"type":"overloaded_error","message":"busy"}}""",RetryKind.HTTP_529))
        for ((protocol,frame,expected) in samples) loopback("data:$frame\n\n",protocol) { client,_ ->
            val error=runCatching { client.streamMessage(sample,null,256).collect{} }.exceptionOrNull()
            val cause=generateSequence(error){it.cause}.filterIsInstance<LLMError>().firstOrNull()
            assertNotNull("$protocol: $error",cause)
            assertEquals(protocol,expected,RetryKind.classify(cause!!,false))
        }
    }

    @Test fun savedTimeoutRulesControlLoopbackRequestCount() = runBlocking {
        val k=RetryKind.TIMEOUT
        for (count in listOf(0,2)) loopback("data: {\"type\":\"error\",\"message\":\"timeout\"}\n\n") { client, bodies ->
            val p=com.openminis.app.ui.settings.RetryMenu.edit(RequestRetryPolicy(),k,RetryRule(IntervalMode.FIXED,count,listOf(0)))
            val store=mutableMapOf(RequestRetryStore.MODE to "true")
            RequestRetryStore.replace(store,"group",false,RequestRetryStore.encode(p))
            val loaded=RequestRetryStore.resolve(store,"group")
            val b=RetryBudget(loaded)
            do {
                val e=runCatching { client.streamMessage(sample,null,256).collect{} }.exceptionOrNull()
                val cause=generateSequence(e){it.cause}.filterIsInstance<LLMError>().first()
                val routed=RetryKind.classify(cause,false)
                assertEquals(k,routed);assertFalse(loaded.legacy(k))
                assertTrue(bodies.size<=count+1)
            } while(b.take(checkNotNull(routed))!=null)
            assertEquals(count+1,bodies.size)
        }
    }
}

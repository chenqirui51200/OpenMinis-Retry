package com.openminis.app.ui.chat

import com.openminis.app.data.model.*
import com.openminis.app.provider.openai.OpenAIProvider
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WindowResponsesTest {
    private fun user(s: String) = LLMMessage(LLMMessage.Role.USER, s)
    private fun ai(s: String) = LLMMessage(LLMMessage.Role.ASSISTANT, s)
    private fun inputs(messages: List<LLMMessage>) = OpenAIProvider(
        apiKey = "fixture", basePath = "https://example.invalid/v1", useResponsesAPI = true,
        model = LLMModel(id = "fixture", displayName = "Test", provider = "test", inputModalities = listOf("text", "image")),
    ).buildResponsesAPIBody(messages = messages, systemPrompt = null, maxTokens = 1024, stream = false).getJSONArray("input")
    private val sample = listOf(user("old"), ai("old answer"), user("new"), ai("new answer"), user("next"))

    @Test fun validCustomAndPersistence() {
        for (n in listOf(1, 37, 50, 80, 98, 99, 100, 211, 500)) {
            assertEquals(n, RequestRetryStore.customTurns(n.toString()))
            val p = RequestRetryPolicy(historyKeep = n, customKeep = n)
            assertEquals(p, RequestRetryStore.decode(RequestRetryStore.encode(p)))
            val disabled = p.copy(historyKeep = 0)
            assertEquals(disabled, RequestRetryStore.decode(RequestRetryStore.encode(disabled)))
        }
        for (bad in listOf("", "0", "501", "-1", "5.5", "1a", "+2", "9999999999999"))
            assertNull(RequestRetryStore.customTurns(bad))
    }
    @Test fun builderAndResponsesAgree() {
        val request = RequestContextBuilder.build(RequestContextBuilder.Input(history = sample, windowTurns = 1))
        val report = request.diagnostics.compaction.window!!
        assertEquals(2, report.total); assertEquals(1, report.retained); assertNull(report.issue)
        val items = inputs(request.messages)
        assertEquals(3, items.length())
        val text = items.getJSONObject(0).getString("content")
        assertTrue(text.contains("old answer")); assertTrue(text.endsWith("new"))
        assertEquals("new answer", items.getJSONObject(1).getString("content"))
        assertEquals("next",items.getJSONObject(2).getString("content"))
        assertEquals("old", sample.first().content)
    }
    @Test fun largeCustomAndExact() {
        val h = (1..501).flatMap { listOf(user("q$it"),ai("a$it")) } + user("end")
        for (n in listOf(1,37,100,500)) {
            val messages = QuotedHistory.apply(h,n)
            assertEquals(n, messages.count { it.role == LLMMessage.Role.ASSISTANT })
            assertSame(messages, QuotedHistory.apply(messages,n))
        }
    }
    @Test fun olderAudioFallsBackWithoutLosingMedia() {
        val h = listOf(user("old").copy(audioParts = listOf(LLMMessage.AudioPart("wav", "AQID")))) + sample.drop(1)
        var state: QuotedHistory.Report? = null
        val unchanged = QuotedHistory.apply(h,1) { state = it }
        assertSame(h, unchanged); assertEquals(QuotedHistory.Issue.AUDIO, state!!.issue)
        assertTrue(inputs(unchanged).toString().contains("input_audio"))
    }
    private fun call(i: Int) = AgentContentPart.ToolUse("call_$i|fc_$i", "read_image", JSONObject())
    private fun result(i: Int) = AgentContentPart.ToolResult("call_$i", "read_image", "done$i")
    @Test fun invalidPairsAreReported() {
        for (answers in listOf(listOf(result(3)),listOf(result(1)),listOf(result(1),result(1)))) {
            val h = listOf(user("a"), ai("").copy(contentParts = listOf(call(1),call(2))),
                user("").copy(contentParts = answers),ai("done"),user("next"))
            var state: QuotedHistory.Report? = null
            assertSame(h, QuotedHistory.apply(h,1) { state = it })
            assertEquals(QuotedHistory.Issue.TOOL_PAIR,state!!.issue)
        }
    }
    @Test fun mixedTextAndParallelCallsStayPaired() {
        val h = sample.take(3) + listOf(ai("checking").copy(contentParts = listOf(AgentContentPart.Text("checking"),call(1),call(2))),
            user("").copy(contentParts = listOf(result(1),result(2))))
        val json = inputs(QuotedHistory.apply(h,1))
        assertEquals("checking",json.getJSONObject(1).getString("content"))
        for (i in 1..2) {
            val c = json.getJSONObject(i+1); val o = json.getJSONObject(i+3)
            assertEquals("function_call",c.getString("type")); assertEquals("function_call_output",o.getString("type"))
            assertEquals(c.getString("call_id"),o.getString("call_id"))
        }
        val mixed = h.dropLast(1) + user("").copy(contentParts = listOf(result(1),result(2),AgentContentPart.Text("follow-up"))) + ai("ok")
        val compact = inputs(QuotedHistory.apply(mixed,1))
        assertEquals(2,compact.length()); val quote = compact.getJSONObject(0).getString("content")
        assertTrue(quote.contains("done1"));assertTrue(quote.contains("done2"));assertTrue(quote.endsWith("follow-up"))
    }
}

package com.openminis.app.ui.chat

import com.openminis.app.data.model.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RequestWindowTest {
    private fun user(s: String) = LLMMessage(LLMMessage.Role.USER,s)
    private fun assistant(s: String) = LLMMessage(LLMMessage.Role.ASSISTANT,s)
    private fun rounds(n: Int) = (1..n).flatMap { listOf(user("Q$it!"),assistant("A$it!")) } + user("next")
    private fun count(h: List<LLMMessage>) = h.count { it.role == LLMMessage.Role.ASSISTANT }
    @Test fun offAndExact() {
        for (n in listOf(0,1,97,98)) {
            val input=rounds(n)
            assertSame(input,QuotedHistory.apply(input,98))
        }
        val h=rounds(100)
        assertSame(h,QuotedHistory.apply(h,0))
        assertEquals(98,QuotedHistory.DEFAULT_KEEP)
    }
    @Test fun rollingNoMutationOrNesting() {
        for (n in listOf(99,100,101,150,500)) {
            val h=rounds(n)
            val v=QuotedHistory.apply(h,98)
            assertEquals(98,count(v)); assertEquals(197,v.size)
            assertTrue(v.first().content.contains("Q1!")); assertTrue(v.first().content.contains("A${n-98}!"))
            assertTrue(v.first().content.endsWith("Q${n-97}!")); assertEquals(h.last(),v.last())
            assertEquals(h,rounds(n)); assertEquals(v,QuotedHistory.apply(h,98))
            assertSame(v,QuotedHistory.apply(v,98))
        }
    }
    @Test fun batchResultsNotTurns() {
        val calls=listOf("shell_execute","file_read","memory_get","browser_use","user_ask").mapIndexed { i,s -> AgentContentPart.ToolUse("c$i|fc$i",s,JSONObject()) }
        val results=calls.mapIndexed { i,c -> AgentContentPart.ToolResult("c$i",c.name,"R$i!") }
        val h=listOf(user("go"),assistant("").copy(contentParts=calls),user("").copy(contentParts=results),assistant("ok"),user("next"))
        assertSame(h,QuotedHistory.apply(h,2))
        val v=QuotedHistory.apply(h,1)
        assertEquals(1,count(v)); assertEquals("ok",v[1].content)
        val text=v.first().contentParts.filterIsInstance<AgentContentPart.Text>().joinToString { it.text }
        calls.forEachIndexed { i,c -> assertTrue(text.contains(c.name)); assertTrue(text.contains("R$i!")) }
        assertEquals("next",v.last().content)
    }
    @Test fun latestBatchStaysStructured() {
        val use=AgentContentPart.ToolUse("z","file_read",JSONObject())
        val result=AgentContentPart.ToolResult("z","file_read","answer")
        val h=rounds(100)+listOf(assistant("").copy(contentParts=listOf(use)),user("").copy(contentParts=listOf(result)))
        assertEquals(h.takeLast(2),QuotedHistory.apply(h,98).takeLast(2))
    }
    @Test fun capNotRetried() {
        for (s in listOf("当前会话模型已回复 100 轮，达到上限。", "This conversation has reached 100 model turns.")) {
            val e=GatewayLimit.http(400,s,null)!!
            assertTrue(GatewayLimit.turnLimit(e.message)); assertNull(RetryKind.classify(e,false))
        }
        assertNull(GatewayLimit.http(400,"bad parameter",null))
    }
    @Test fun concurrencyVs429() {
        val c=RetryKind.CONCURRENCY
        for (s in listOf(400,429,503)) assertEquals(c,RetryKind.classify(GatewayLimit.http(s,"[gateway_concurrency_limit] Concurrency limit exceeded for account, please retry later","10")!!,false))
        assertEquals(RetryKind.RATE_LIMIT,RetryKind.classify(LLMError.RateLimited(),false))
        val p=RequestRetryPolicy(historyKeep=98,rules=mapOf(c to c.seed()))
        assertEquals(p,RequestRetryStore.decode(RequestRetryStore.encode(p)))
        val b=RetryBudget(p)
        assertEquals(listOf(7,10,20,null),List(4){ b.take(c,7)?.delaySec })
        b.reset(); assertEquals(5,b.take(c)?.delaySec)
        assertNull(RetryBudget(p.copy(enabled=false)).take(c))
    }
}

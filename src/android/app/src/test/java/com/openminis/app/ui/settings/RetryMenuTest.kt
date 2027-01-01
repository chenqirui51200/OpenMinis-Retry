package com.openminis.app.ui.settings

import com.openminis.app.data.model.*
import org.junit.Assert.*
import org.junit.Test

class RetryMenuTest {
    private val kinds = RetryMenu.sections.flatMap { it.second }
    @Test fun reachableOnce() {
        assertEquals(RetryKind.entries.size,kinds.size)
        assertEquals(RetryKind.entries.toSet(),kinds.toSet())
        assertEquals(6,RetryMenu.sections.size)
    }
    @Test fun codeParity() {
        val report = java.io.File("build/reports/retry-http.csv")
        report.parentFile!!.mkdirs()
        val csv=StringBuilder("HTTP,default_route\n")
        for(n in 400..599){
            val expected = RetryKind.classify(LLMError.ProviderError("fixture",n),false)
            val shown = kinds.filter { RetryMenu.matches(it,"","HTTP $n") }
            assertEquals(n.toString(),listOfNotNull(expected),shown)
            csv.append("$n,${expected?.name ?: if (n==413) "SIZE_GUARD" else "NO_REPLAY"}\n")
        }
        report.writeText(csv.toString())
        assertTrue(RetryMenu.matches(RetryKind.SILENT,"","server returned an empty response"))
        assertTrue(RetryMenu.matches(RetryKind.NETWORK,"","socket closed"))
        assertTrue(RetryMenu.matches(RetryKind.STREAM,"","stream closed"))
        assertTrue(RetryMenu.matches(RetryKind.RATE_LIMIT,"","resource_exhausted"))
        assertTrue(RetryMenu.matches(RetryKind.TIMEOUT,"","timeout"))
    }
    @Test fun editStoreResolveAndRetryEveryRow() {
        for (kind in kinds) for (mode in IntervalMode.entries) {
            val raw = mutableMapOf(RequestRetryStore.MODE to "true")
            val root = RequestRetryPolicy(historyKeep=98,summaryOutside=true)
            raw.putAll(RequestRetryStore.encode(root))
            val rule = RetryRule.parse(mode,"2",if(mode==IntervalMode.SERIES) "3,7" else "3")!!
            val edit = RetryMenu.edit(root,kind,rule)
            RequestRetryStore.replace(raw,"A",false,RequestRetryStore.encode(edit))
            val loaded=RequestRetryStore.resolve(raw,"A")
            assertEquals(edit,loaded);assertEquals(root,RequestRetryStore.resolve(raw,"B"))
            val b=RetryBudget(loaded)
            assertEquals(3,b.take(kind)?.delaySec)
            assertEquals(when(mode){IntervalMode.FIXED->3;IntervalMode.DOUBLE->6;IntervalMode.SERIES->7},b.take(kind)?.delaySec)
            assertNull(b.take(kind));assertEquals(root,RetryMenu.edit(loaded,kind,null))
            assertNull(RetryBudget(loaded.copy(enabled=false)).take(kind))
            raw[RequestRetryStore.MODE]="false";assertEquals(root,RequestRetryStore.resolve(raw,"A"))
        }
    }

    @Test fun nativeRuleListFilterPreservesEntriesAndCustomOnly() {
        val labels = RetryKind.entries.map { it.name }
        val original = RequestRetryPolicy()
        val modified = RetryMenu.edit(original, RetryKind.HTTP_524, RetryRule(IntervalMode.FIXED, 0, listOf(1)))
        fun visible(q: String, only: Boolean, p: RequestRetryPolicy = modified) =
            RetryMenu.visible(labels, q, only, p).flatMap { it.second }
        assertEquals(kinds, visible("",false))
        assertTrue(visible("", true, original).isEmpty())
        assertEquals(listOf(RetryKind.HTTP_524),visible("",true))
        assertEquals(listOf(RetryKind.HTTP_524),visible("HTTP 524",true))
        assertTrue(visible("503",true).isEmpty())
        assertTrue(visible("413",false).isEmpty())
        assertTrue(visible("499",false).isEmpty())
        assertEquals(listOf(RetryKind.SERVER_OTHER),visible("520",false))
        assertTrue(visible("Socket closed",false).contains(RetryKind.NETWORK))
        assertEquals(kinds,visible("",false))
    }
}

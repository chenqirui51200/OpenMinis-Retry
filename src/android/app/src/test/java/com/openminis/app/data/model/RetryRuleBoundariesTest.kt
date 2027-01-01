package com.openminis.app.data.model

import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class RetryRuleBoundariesTest {
    @Test fun seriesAndPerModelReset() {
        val n = RetryKind.NETWORK
        val c = RetryKind.CONCURRENCY
        val p = RequestRetryPolicy(rules = mapOf(n to RetryRule.parse(IntervalMode.SERIES, "3", "1，4, 9")!!, c to c.seed()))
        val b = RetryBudget(p)
        assertEquals(1, b.take(n)?.delaySec)
        assertEquals(5, b.take(c)?.delaySec)
        assertEquals(4, b.take(n)?.delaySec)
        assertEquals(9, b.take(n)?.delaySec)
        assertNull(b.take(n)); assertEquals(10, b.take(c)?.delaySec)
        b.reset(); assertEquals(RetryStep(1, 3, 1), b.take(n))
    }
    @Test fun serverWaitAndFixedDelay() {
        val k = RetryKind.RATE_LIMIT
        val p = RequestRetryPolicy(rules = mapOf(k to RetryRule(IntervalMode.FIXED, 2, listOf(6))))
        val b = RetryBudget(p)
        assertNull(b.take(k, 3601)); assertEquals(12, b.take(k, 12)?.delaySec)
        assertEquals(6, b.take(k, 1)?.delaySec); assertNull(b.take(k))
        assertEquals(6, RetryBudget(p.copy(respectServer = false)).take(k, 13)?.delaySec)
    }
    @Test fun disableAndLegacy() {
        val k = RetryKind.HTTP_503
        val p = RequestRetryPolicy(rules = mapOf(k to RetryRule(IntervalMode.FIXED, 0, listOf(0))))
        assertNull(RetryBudget(p).take(k)); assertFalse(p.legacy(k)); assertTrue(p.legacy(RetryKind.TIMEOUT))
        assertFalse(p.copy(enabled = false).legacy(RetryKind.TIMEOUT))
        assertFalse(p.copy(end = RetryEnd.STOP).fallback(true)); assertTrue(p.copy(end = RetryEnd.NEXT).fallback(false))
        assertEquals(RequestRetryPolicy(), RequestRetryStore.decode(emptyMap<String, String>()))
    }
    @Test fun validateAndCap() {
        assertNull(RetryRule.parse(IntervalMode.SERIES, "2", "5"))
        assertNull(RetryRule.parse(IntervalMode.FIXED, "101", "5"))
        assertNull(RetryRule.parse(IntervalMode.FIXED, "1", "3601"))
        assertEquals(3600, RetryRule(IntervalMode.DOUBLE, 100, listOf(1)).delayAt(99))
        for (k in RetryKind.entries) assertEquals(k.seed(), RetryRule.decode(k.seed().encode()))
    }
    @Test fun errorRoutes() {
        assertNull(RetryKind.classify(CancellationException(), false))
        assertEquals(RetryKind.NETWORK, RetryKind.classify(IOException(), false))
        assertEquals(RetryKind.TIMEOUT, RetryKind.classify(SocketTimeoutException(), false))
        assertEquals(RetryKind.STREAM, RetryKind.classify(SocketTimeoutException(), true))
        assertEquals(RetryKind.HTTP_503, RetryKind.classify(LLMError.TransientError("busy",503),false))
        assertEquals(RetryKind.CLIENT, RetryKind.classify(LLMError.ProviderError("invalid",400),false))
        assertEquals(RetryKind.AUTH, RetryKind.classify(LLMError.InvalidApiKey(),false))
    }
}

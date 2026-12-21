package dev.hondana.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ConcurrencyLimiterTest {

    @Test fun `nunca supera el limite`() = runBlocking {
        val limiter = ConcurrencyLimiter(pollMs = 5)
        val peak = AtomicInteger(0)
        (1..10).map {
            async(kotlinx.coroutines.Dispatchers.Default) {
                limiter.withSlot(limit = { 2 }) {
                    peak.accumulateAndGet(limiter.active) { a, b -> maxOf(a, b) }
                    delay(20)
                }
            }
        }.awaitAll()
        assertTrue("pico ${peak.get()}", peak.get() <= 2)
        assertEquals(0, limiter.active)
    }

    @Test fun `bajar el limite en caliente frena a los nuevos`() = runBlocking {
        val limiter = ConcurrencyLimiter(pollMs = 5)
        var limit = 3
        val release = CompletableDeferred<Unit>()
        val holders = (1..3).map { async(kotlinx.coroutines.Dispatchers.Default) { limiter.withSlot({ limit }) { release.await() } } }
        withTimeout(2_000) { while (limiter.active < 3) delay(5) }
        limit = 1
        val started = CompletableDeferred<Int>()
        val late = async(kotlinx.coroutines.Dispatchers.Default) { limiter.withSlot({ limit }) { started.complete(limiter.active) } }
        delay(50)
        assertTrue("no debe empezar con 3 en marcha y límite 1", !started.isCompleted)
        release.complete(Unit)
        holders.awaitAll()
        late.await()
        assertEquals(1, started.await())
    }

    @Test fun `libera el hueco aunque el bloque falle`() = runBlocking {
        val limiter = ConcurrencyLimiter(pollMs = 5)
        runCatching { limiter.withSlot({ 1 }) { error("x") } }
        assertEquals(0, limiter.active)
    }
}

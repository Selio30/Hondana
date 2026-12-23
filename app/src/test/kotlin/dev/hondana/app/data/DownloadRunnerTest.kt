package dev.hondana.app.data

import dev.hondana.app.data.DownloadRunner.Result
import dev.hondana.core.database.DownloadQueueDao
import dev.hondana.core.database.DownloadQueueEntity
import dev.hondana.core.database.PendingDownload
import dev.hondana.core.database.QueuedChapter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadRunnerTest {

    /** Cola en memoria. El servidor de un capítulo es su centena: 101 y 102 son de «s1»; 201, de «s2». */
    private class FakeQueue(vararg ids: Long) : DownloadQueueDao {
        val items = MutableStateFlow(ids.map { DownloadQueueEntity(position = it, chapterId = it) })
        val left get() = items.value.filter { it.error == null }.map { it.chapterId }
        val errors get() = items.value.mapNotNull { i -> i.error?.let { i.chapterId to it } }.toMap()

        override fun observe(): Flow<List<DownloadQueueEntity>> = items
        override fun observeWithSeries(): Flow<List<QueuedChapter>> = emptyFlow()
        override suspend fun pending() = left.map { PendingDownload(it, "s${it / 100}") }
        override suspend fun add(items: List<DownloadQueueEntity>) = this.items.update { old -> old + items.filter { n -> old.none { it.chapterId == n.chapterId } } }
        override suspend fun setError(chapterId: Long, error: String) = items.update { l -> l.map { if (it.chapterId == chapterId) it.copy(error = error) else it } }
        override suspend fun retry(chapterIds: List<Long>) = items.update { l -> l.map { if (it.chapterId in chapterIds) it.copy(error = null) else it } }
        override suspend fun retryFailed() = items.update { l -> l.map { it.copy(error = null) } }
        override suspend fun remove(chapterId: Long) = items.update { l -> l.filter { it.chapterId != chapterId } }
        override suspend fun failed() = errors.size
        override suspend fun removeAll(chapterIds: List<Long>) = items.update { l -> l.filterNot { it.chapterId in chapterIds } }
        override suspend fun clear() { items.value = emptyList() }
        override suspend fun all() = error("no se usa")
        override suspend fun insertAll(items: List<DownloadQueueEntity>) = error("no se usa")
    }

    @Test fun `vacía la cola en orden sin pasarse del límite`() = runTest {
        val queue = FakeQueue(101, 102, 103, 104, 105)
        val started = mutableListOf<Long>()
        var now = 0
        var peak = 0
        val runner = DownloadRunner(queue, maxConcurrent = { 2 }) { id, _ ->
            started += id
            now++
            peak = maxOf(peak, now)
            delay(100)
            now--
        }
        assertEquals(Result.DONE, runner.run())
        assertEquals(listOf(101L, 102, 103, 104, 105), started)
        assertEquals(2, peak)
        assertEquals(emptyList<Long>(), queue.left)
        assertEquals(5, runner.state.value.done)
        assertFalse(runner.active)
    }

    @Test fun `cambiar el límite en Ajustes se nota sin reiniciar`() = runTest {
        val queue = FakeQueue(101, 102, 103)
        var limit = 1
        val runner = DownloadRunner(queue, maxConcurrent = { limit }) { _, _ -> awaitCancellation() }
        val run = launch { runner.run() }
        runCurrent()
        assertEquals(setOf(101L), runner.state.value.progress.keys)
        limit = 3
        advanceTimeBy(2_500)
        assertEquals(setOf(101L, 102L, 103L), runner.state.value.progress.keys)
        run.cancelAndJoin()
    }

    @Test fun `recoge lo que se añade con la tanda en marcha`() = runTest {
        val queue = FakeQueue(101)
        val done = mutableListOf<Long>()
        val runner = DownloadRunner(queue, maxConcurrent = { 1 }) { id, _ -> delay(100); done += id }
        val run = async { runner.run() }
        advanceTimeBy(50)
        queue.add(listOf(DownloadQueueEntity(chapterId = 102)))
        runner.wake()
        assertEquals(Result.DONE, run.await())
        assertEquals(listOf(101L, 102L), done)
    }

    @Test fun `un capítulo roto se reintenta, se marca y no frena a los demás`() = runTest {
        val queue = FakeQueue(101, 102)
        var tries = 0
        val runner = DownloadRunner(queue, maxConcurrent = { 1 }) { id, _ ->
            if (id == 101L) {
                tries++
                throw IOException("El capítulo no tiene páginas")
            }
        }
        assertEquals(Result.DONE, runner.run())
        assertEquals(3, tries)
        assertEquals(mapOf(101L to "El capítulo no tiene páginas"), queue.errors)
        assertEquals(DownloadRunner.State(done = 1, failed = 1), runner.state.value)
    }

    @Test fun `un fallo pasajero no llega a verse`() = runTest {
        val queue = FakeQueue(101)
        var tries = 0
        val runner = DownloadRunner(queue, maxConcurrent = { 1 }) { _, _ -> if (++tries < 3) throw IOException("corte") }
        assertEquals(Result.DONE, runner.run())
        assertEquals(emptyMap<Long, String>(), queue.errors)
        assertEquals(1, runner.state.value.done)
    }

    @Test fun `si un servidor está caído lo suyo espera y lo del otro se baja`() = runTest {
        val queue = FakeQueue(101, 102, 201)
        val runner = DownloadRunner(queue, maxConcurrent = { 1 }, isServerDown = { it == "s1" }) { id, _ ->
            if (id < 200) throw IOException("HTTP 502 en la página 1")
        }
        assertEquals(Result.RETRY_LATER, runner.run())
        assertEquals(listOf(101L, 102L), queue.left)
        assertEquals("no se dan por fallidos", emptyMap<Long, String>(), queue.errors)
        assertEquals(1, runner.state.value.done)
    }

    @Test fun `parar la tanda deja lo pendiente en la cola y se puede seguir`() = runTest {
        val queue = FakeQueue(101, 102)
        val gate = CompletableDeferred<Unit>()
        val runner = DownloadRunner(queue, maxConcurrent = { 1 }) { id, _ -> if (id == 102L) gate.await() }
        val first = launch { runner.run() }
        runCurrent()
        assertTrue(runner.active)
        first.cancelAndJoin()
        assertFalse(runner.active)
        assertEquals(listOf(102L), queue.left)
        gate.complete(Unit)
        assertEquals(Result.DONE, runner.run())
        assertEquals(emptyList<Long>(), queue.left)
    }

    @Test fun `cancelar un capítulo en marcha deja sitio al siguiente`() = runTest {
        val queue = FakeQueue(101, 102)
        val runner = DownloadRunner(queue, maxConcurrent = { 1 }) { id, _ -> if (id == 101L) awaitCancellation() }
        val run = async { runner.run() }
        runCurrent()
        queue.remove(101)
        runner.cancel(101)
        assertEquals(Result.DONE, run.await())
        assertEquals(1, runner.state.value.done)
    }

    @Test fun `en pausa no empieza nada`() = runTest {
        val queue = FakeQueue(101)
        val runner = DownloadRunner(queue, maxConcurrent = { 1 }, isPaused = { true }) { _, _ -> error("no debería bajar nada") }
        assertEquals(Result.DONE, runner.run())
        assertEquals(listOf(101L), queue.left)
    }
}

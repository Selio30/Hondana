package dev.hondana.app.ui.downloads

import dev.hondana.source.api.ServerDownload
import dev.hondana.source.api.ServerDownloads
import dev.hondana.source.api.ServerDownloadsSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException

@OptIn(ExperimentalCoroutinesApi::class)
class ServerDownloadsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class FakeServer(var running: Boolean = true, var pending: Int = 105) : ServerDownloadsSource {
        var failure: IOException? = null
        override suspend fun serverDownloads(): ServerDownloads {
            failure?.let { throw it }
            return ServerDownloads(running, listOf(ServerDownload("Sousou no Frieren", null, "Capítulo 44", 0.5f, 43, 148, pending, 0)))
        }

        /** Como Suwayomi 2.4: arranca enseguida, pero no contesta. */
        override suspend fun resumeServerDownloads() {
            running = true
            awaitCancellation()
        }
    }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `sin un servidor que descargue no hay pestaña`() = runTest(dispatcher) {
        val vm = ServerDownloadsViewModel { null }
        runCurrent()
        assertFalse(vm.state.value.available)
    }

    @Test fun `va contando mientras se mira y deja de preguntar al salir`() = runTest(dispatcher) {
        val server = FakeServer()
        val vm = ServerDownloadsViewModel { server }
        vm.watch()
        runCurrent()
        assertTrue(vm.state.value.available)
        assertEquals(105, vm.state.value.downloads?.pending)
        server.pending = 104
        advanceTimeBy(4_100)
        assertEquals(104, vm.state.value.downloads?.pending)
        vm.stopWatching()
        server.pending = 1
        advanceTimeBy(20_000)
        assertEquals(104, vm.state.value.downloads?.pending)
    }

    @Test fun `si se ha parado se puede reanudar sin esperar su respuesta`() = runTest(dispatcher) {
        val server = FakeServer(running = false)
        val vm = ServerDownloadsViewModel { server }
        vm.watch()
        runCurrent()
        assertTrue(vm.state.value.stopped)
        vm.resume()
        assertTrue(vm.state.value.resuming)
        advanceTimeBy(4_100)
        assertFalse(vm.state.value.stopped)
        assertFalse(vm.state.value.resuming)
        vm.stopWatching()
    }

    @Test fun `parado pero sin nada pendiente no es un problema`() = runTest(dispatcher) {
        val vm = ServerDownloadsViewModel { FakeServer(running = false, pending = 0) }
        vm.watch()
        runCurrent()
        assertFalse(vm.state.value.stopped)
        vm.stopWatching()
    }

    @Test fun `si el servidor no responde lo dice y se recupera solo`() = runTest(dispatcher) {
        val server = FakeServer().apply { failure = ConnectException() }
        val vm = ServerDownloadsViewModel { server }
        vm.watch()
        runCurrent()
        assertEquals("Sin conexión con el servidor", vm.state.value.error)
        server.failure = null
        advanceTimeBy(4_100)
        assertEquals(null, vm.state.value.error)
        vm.stopWatching()
    }
}

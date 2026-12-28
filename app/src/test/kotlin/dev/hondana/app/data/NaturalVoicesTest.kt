package dev.hondana.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class NaturalVoicesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = MockWebServer()
    private val contents = mapOf("a.bin" to ByteArray(200_000) { (it * 7).toByte() }, "b.json" to "hola".toByteArray())
    private val ready = AtomicInteger()
    private val failures: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Lo que contesta el servidor a cada petición; por defecto, el archivo desde donde se pida. */
    @Volatile private var answer: (RecordedRequest) -> MockResponse? = { null }

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request) ?: whole(request)
        }
        server.start()
    }

    @After fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun name(request: RecordedRequest) = request.requestUrl!!.pathSegments.last()

    private fun whole(request: RecordedRequest, from: Int = request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0): MockResponse {
        val bytes = contents.getValue(name(request))
        return MockResponse().setResponseCode(if (from > 0) 206 else 200).setBody(Buffer().write(bytes, from, bytes.size - from))
    }

    /** Promete [size] bytes, pero se corta al acabar los que trae. */
    private fun cut(response: MockResponse, size: Int) = response.setHeader("Content-Length", size).setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)

    private fun voices() = NaturalVoices(
        context, OkHttpClient.Builder().readTimeout(5, TimeUnit.SECONDS).build(), scope,
        contents.map { (name, bytes) -> VoiceFile(name, bytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }) },
        server.url("/voces").toString(), retryMs = 1, onReady = { ready.incrementAndGet() }, onFailed = { failures += it },
    )

    private inline fun <reified T : VoicesState> NaturalVoices.waitFor(): T = runBlocking { withTimeout(20_000) { state.first { it is T } as T } }

    @Test fun `se bajan una vez, se avisa y al volver a abrir la app siguen ahí`() {
        val voices = voices()
        assertEquals(VoicesState.Absent(200_004), voices.state.value)
        assertEquals(null, voices.folder)
        voices.download()
        voices.waitFor<VoicesState.Ready>()
        contents.forEach { (name, bytes) -> assertArrayEquals(bytes, File(voices.folder!!, name).readBytes()) }
        assertEquals(1, ready.get())
        assertEquals(VoicesState.Ready, voices().state.value)
    }

    @Test fun `si se corta sigue por donde iba`() {
        val cuts = AtomicInteger()
        answer = { request ->
            // Las tres primeras veces manda un trozo y cierra.
            if (name(request) != "a.bin" || cuts.incrementAndGet() > 3) null
            else {
                val from = request.headers["Range"]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                val bytes = contents.getValue("a.bin")
                cut(MockResponse().setResponseCode(if (from > 0) 206 else 200).setBody(Buffer().write(bytes, from, 40_000)), bytes.size - from)
            }
        }
        val voices = voices()
        voices.download()
        voices.waitFor<VoicesState.Ready>()
        assertArrayEquals(contents["a.bin"], File(voices.folder!!, "a.bin").readBytes())
        val asked = generateSequence { server.takeRequest(0, TimeUnit.SECONDS) }.filter { name(it) == "a.bin" }.map { it.headers["Range"] }.toList()
        assertEquals("cada vez pide menos: $asked", listOf(null, "bytes=40000-", "bytes=80000-", "bytes=120000-"), asked)
    }

    @Test fun `si el servidor no sabe seguir, empieza de nuevo sin mezclarlo`() {
        val first = AtomicInteger()
        answer = { request ->
            when {
                name(request) != "a.bin" -> null
                first.incrementAndGet() == 1 -> cut(MockResponse().setBody(Buffer().write(contents.getValue("a.bin"), 0, 50_000)), 200_000)
                else -> whole(request, from = 0)
            }
        }
        val voices = voices()
        voices.download()
        voices.waitFor<VoicesState.Ready>()
        assertArrayEquals(contents["a.bin"], File(voices.folder!!, "a.bin").readBytes())
    }

    @Test fun `lo que llega dañado no se usa`() {
        answer = { request -> if (name(request) == "a.bin") MockResponse().setBody(Buffer().write(ByteArray(200_000))) else null }
        val voices = voices()
        voices.download()
        assertTrue(voices.waitFor<VoicesState.Failed>().message.contains("dañadas"))
        assertEquals(null, voices.folder)
        assertEquals(0, ready.get())
        answer = { null }
        voices.download()
        voices.waitFor<VoicesState.Ready>()
    }

    @Test fun `si el servidor no las da se dice y no se insiste para siempre`() {
        answer = { MockResponse().setResponseCode(404) }
        val voices = voices()
        voices.download()
        assertTrue(voices.waitFor<VoicesState.Failed>().message.contains("404"))
        assertEquals(4, server.requestCount)
        assertEquals("también lo sabe quien ya no mira la hoja", 1, failures.size)
    }

    @Test fun `al fallar se pueden volver a pedir en el mismo instante`() {
        answer = { MockResponse().setResponseCode(404) }
        val voices = voices()
        // Sin cambiar de hilo: se piden mientras la descarga que ha fallado todavía se está cerrando.
        scope.launch(Dispatchers.Unconfined) {
            voices.state.first { it is VoicesState.Failed }
            answer = { null }
            voices.download()
        }
        voices.download()
        voices.waitFor<VoicesState.Ready>()
    }

    @Test fun `al cancelar se guarda lo bajado, y al quitarlas no queda nada`() {
        answer = { request -> if (name(request) == "a.bin") whole(request).throttleBody(20_000, 100, TimeUnit.MILLISECONDS) else null }
        val voices = voices()
        voices.download()
        runBlocking { withTimeout(20_000) { voices.state.first { it is VoicesState.Downloading && it.progress > 0.2f } } }
        voices.cancel()
        val left = (voices.state.value as VoicesState.Absent).missing
        assertTrue("queda por bajar $left", left in 1..170_000)
        answer = { null }
        voices.download()
        voices.waitFor<VoicesState.Ready>()
        voices.delete()
        assertEquals(VoicesState.Absent(200_004), voices.waitFor<VoicesState.Absent>())
        assertEquals(false, File(context.filesDir, "voces").exists())
    }
}

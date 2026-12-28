package dev.hondana.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class AppUpdaterTest {

    private val server = MockWebServer().apply { start() }

    /** Por su número y no por su nombre, que en algunos PC a veces no se encuentra. */
    private val endpoint = "http://127.0.0.1:${server.port}/repo"
    private val settings = SettingsRepository(ApplicationProvider.getApplicationContext<Context>(), PlainCipher())
    private val scope = CoroutineScope(Dispatchers.Default)
    private val updater = AppUpdater(ApplicationProvider.getApplicationContext(), OkHttpClient(), settings, scope, endpoint, installed = "0.9.1")
    private val apk = ByteArray(200_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }

    @Before fun setUp() = runBlocking {
        settings.saveUpdateToken("clave")
        settings.saveLastUpdateCheck(0)
    }

    @After fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun release(tag: String, digest: String? = "sha256:$sha") = MockResponse().setBody(
        """{"tag_name":"$tag","body":"## Novedades\n- Algo nuevo","assets":[
            {"id":1,"name":"sha256.txt","size":64},
            {"id":7,"name":"hondana-$tag.apk","size":${apk.size},"digest":${digest?.let { "\"$it\"" }}}]}""",
    )

    @Test fun `compara versiones por números`() {
        assertTrue(AppUpdater.isNewer("0.10.0", "0.9.1"))
        assertTrue(AppUpdater.isNewer("1.0", "0.9.1"))
        assertFalse(AppUpdater.isNewer("0.9.1", "0.9.1-debug"))
        assertFalse(AppUpdater.isNewer("0.9", "0.9.1"))
    }

    @Test fun `encuentra la versión nueva con la clave guardada`() = runBlocking {
        server.enqueue(release("v0.10.0"))
        assertEquals(AppRelease("0.10.0", "## Novedades\n- Algo nuevo", apk.size.toLong(), 7, sha), updater.find())
        val request = server.takeRequest()
        assertEquals("/repo/releases/latest", request.path)
        assertEquals("Bearer clave", request.getHeader("Authorization"))
    }

    @Test fun `si ya es la instalada no hay nada que hacer`() = runBlocking {
        server.enqueue(release("v0.9.1"))
        assertNull(updater.find())
    }

    @Test fun `con una clave mala o caducada lo dice`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(404)) // y sin ella tampoco
        updater.check()
        val failed = withTimeout(10_000) { updater.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertTrue(failed.message.contains("clave"))
        assertTrue(failed.badKey && failed.noAccess)
    }

    @Test fun `con el repositorio público no hace falta clave`() = runBlocking {
        settings.saveUpdateToken("")
        server.enqueue(release("v0.10.0"))
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        val found = updater.find()!!
        assertEquals("0.10.0", found.version)
        assertTrue(updater.download(found) { }.readBytes().contentEquals(apk))
        repeat(2) { assertNull(server.takeRequest().getHeader("Authorization")) }
    }

    @Test fun `con el repositorio público, una clave caducada no estorba`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(release("v0.10.0"))
        assertEquals("0.10.0", updater.find()?.version)
        assertEquals("Bearer clave", server.takeRequest().getHeader("Authorization"))
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun `sin clave, si no se ven las versiones lo dice sin culpar a la clave`() = runBlocking {
        settings.saveUpdateToken("")
        server.enqueue(MockResponse().setResponseCode(404))
        updater.check()
        val failed = withTimeout(10_000) { updater.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertTrue(failed.noAccess)
        assertFalse(failed.badKey)
        assertEquals(1, server.requestCount)
    }

    @Test fun `si GitHub no admite más consultas no es cosa de la clave`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setHeader("x-ratelimit-remaining", "0"))
        updater.check()
        val failed = withTimeout(10_000) { updater.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertFalse(failed.noAccess || failed.badKey)
        assertTrue(failed.message, failed.message.contains("consultas"))
    }

    @Test fun `descarga el APK y comprueba que ha llegado entero`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        val progress = mutableListOf<Float>()
        val file = updater.download(AppRelease("0.10.0", "", apk.size.toLong(), 7, sha)) { progress += it }
        assertTrue(file.readBytes().contentEquals(apk))
        assertEquals(1f, progress.last())
        assertEquals("/repo/releases/assets/7", server.takeRequest().path)
    }

    @Test fun `una descarga dañada no se instala`() = runBlocking {
        server.enqueue(MockResponse().setBody(Buffer().write(apk.copyOf().also { it[100] = 0 })))
        try {
            updater.download(AppRelease("0.10.0", "", apk.size.toLong(), 7, sha)) { }
            fail("debería fallar")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("dañada"))
        }
    }

    @Test fun `antes de instalar hace una copia de seguridad, y si no puede instala igual`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var copies = 0
        val updater = AppUpdater(context, OkHttpClient(), settings, scope, endpoint, installed = "0.9.1") {
            copies++
            throw IOException("sin sitio")
        }
        server.enqueue(MockResponse().setBody(Buffer().write(apk)))
        updater.install(AppRelease("0.10.0", "", apk.size.toLong(), 7, sha))
        withTimeout(10_000) { while (context.packageManager.packageInstaller.allSessions.isEmpty() && updater.state.value !is UpdateState.Failed) delay(10) }
        assertEquals(1, copies)
        assertEquals("se la ha pasado a Android", 1, context.packageManager.packageInstaller.allSessions.size)
        assertTrue("${updater.state.value}", updater.state.value is UpdateState.Installing)
    }

    // Cada prueba, en sus propios días: los ajustes son un archivo compartido, y a veces se lee aún la fecha que dejó la anterior.

    @Test fun `busca sola una vez al día, y mientras haya una por instalar vuelve a mirar`() = runBlocking {
        val day = 24 * 60 * 60 * 1000L
        server.enqueue(release("v0.10.0"))
        updater.checkDaily(now = 100 * day)
        val found = withTimeout(10_000) { updater.state.first { it is UpdateState.Available } }
        assertEquals("0.10.0", (found as UpdateState.Available).release.version)
        assertTrue("mientras haya una por instalar se vuelve a mirar al abrir la app", settings.lastUpdateCheck() != 100 * day)
        assertEquals(1, server.requestCount)
    }

    @Test fun `sin clave también busca sola, y si no puede no molesta hasta mañana`() = runBlocking {
        val day = 24 * 60 * 60 * 1000L
        settings.saveUpdateToken("")
        server.enqueue(MockResponse().setResponseCode(404))
        updater.checkDaily(now = 300 * day)
        withTimeout(10_000) { while (settings.lastUpdateCheck() != 300 * day) delay(10) }
        assertEquals(UpdateState.Idle, updater.state.value)
        server.enqueue(release("v0.10.0"))
        updater.checkDaily(now = 301 * day)
        withTimeout(10_000) { updater.state.first { it is UpdateState.Available } }
        assertEquals(2, server.requestCount)
    }

    @Test fun `si está al día no vuelve a mirar hasta mañana, y si la clave ya no vale lo dice`() = runBlocking {
        val day = 24 * 60 * 60 * 1000L
        server.enqueue(release("v0.9.1"))
        updater.checkDaily(now = 10 * day)
        withTimeout(10_000) { while (settings.lastUpdateCheck() != 10 * day) delay(10) }
        updater.checkDaily(now = 10 * day + 1)
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(404)) // y el repositorio es privado
        updater.checkDaily(now = 12 * day)
        val state = withTimeout(10_000) { updater.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertTrue(state.badKey)
        assertEquals(3, server.requestCount)
    }
}

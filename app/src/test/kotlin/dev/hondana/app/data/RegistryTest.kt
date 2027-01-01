package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ReadingStatus
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Lo que se envía al registro del homelab (repositorio `hondana-registro`). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class RegistryTest {

    @get:Rule val app = TestApp()

    private val server = MockWebServer()
    private val received = CopyOnWriteArrayList<JsonObject>()
    @Volatile private var code = 200
    @Volatile private var before: () -> Unit = { }

    private val registry by lazy { Registry(app.db, app.settings, OkHttpClient()) }
    private val sync by lazy { ProgressSync(app.db, app.get(), app.get(), registry) }

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer clave-buena") return MockResponse().setResponseCode(401)
                before()
                if (code != 200) return MockResponse().setResponseCode(code)
                if (request.path == "/api/series") received += Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                return MockResponse().setBody("""{"nombre":"hondana-registro"}""")
            }
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private fun connect(key: String = "clave-buena") = app.run { app.settings.save(app.settings.current().copy(registryUrl = server.url("/").toString(), registryKey = key)) }

    private fun series(id: Int = 1, chapters: Int = 3, read: Int = 0) =
        app.add(FakeKavita.Series(id, "Serie $id", (1..chapters).map { FakeKavita.Chapter(id * 100 + it, number = it.toFloat(), title = "Capítulo $it", read = if (it <= read) 20 else 0) })).single()

    private fun read(s: SeriesEntity, chapter: Int = 0) = app.run { app.get<ProgressRepository>().save(app.db.chapterDao().forSeries(s.id)[chapter], 20, completed = true) }

    private fun pending() = app.run { app.db.registryQueueDao().pending() }

    private fun sent() = received.flatMap { it.getValue("series").jsonArray }.map { it.jsonObject }

    @Test fun `sin registro no se guarda ni se envía nada`() {
        read(series())
        assertEquals(0, pending().size)
        assertTrue(app.run { registry.send() })
    }

    @Test fun `envía cómo queda cada serie que cambia, una vez`() {
        connect()
        val s = series()
        read(s)
        app.run { app.get<OwnTracking>().setScore(s.id, 8) }
        assertTrue(app.run { sync.send() })
        val state = sent().single()
        assertEquals(listOf("kavita/1/1", "8", "READING", "3"), listOf("key", "score", "status", "total").map { state.getValue(it).jsonPrimitive.content })
        assertEquals("solo lo leído", 1, state.getValue("chapters").jsonArray.size)
        assertTrue(app.run { sync.send() })
        assertEquals(1, received.size)
    }

    @Test fun `lo que se desmarca también se dice`() {
        connect()
        val s = series(read = 2)
        val read = app.chapters(s).take(2)
        app.run { app.get<SeriesRepository>().setRead(read, false); registry.send() }
        assertEquals(0, sent().single().getValue("chapters").jsonArray.size)
    }

    @Test fun `si cambian los capítulos en el servidor, el registro se entera sin leer nada`() {
        connect()
        val s = series(chapters = 4)
        read(s)
        assertTrue(app.run { registry.send() })
        fun refresh() = app.run { app.get<SeriesRepository>().refresh(s.id); registry.send() }
        assertTrue(refresh())
        assertEquals("sin cambios no se envía nada", 1, received.size)

        app.kavita.series.getValue(1).chapters.removeAt(3)
        assertTrue(refresh())
        assertEquals(listOf("4", "3"), sent().map { it.getValue("total").jsonPrimitive.content })
        assertEquals(1, sent().last().getValue("chapters").jsonArray.size)

        series(id = 2) // de lo que no se ha empezado no hay nada que contar
        app.kavita.series.getValue(2).chapters.removeAt(0)
        app.run { app.get<SeriesRepository>().refresh(app.db.seriesDao().all().first { it.remoteId == "1/2" }.id) }
        assertEquals(0, pending().size)
    }

    @Test fun `con un Kavita instalado de cero se envía con sus números de ahora`() {
        fun install(vararg names: String, day: Int) = names.forEachIndexed { i, name ->
            app.kavita.series[i + 1] = FakeKavita.Series(i + 1, name, listOf(FakeKavita.Chapter(i + 1, number = 1f)), created = "2026-12-%02dT10:00:00".format(day))
        }
        connect()
        install("Berserk", "Monster", day = 1)
        app.run { app.get<LibraryRepository>().refresh(); app.get<SeriesRepository>().loadNew() }
        read(app.run { app.db.seriesDao().all() }.first { it.title == "Berserk" })
        assertTrue(app.run { registry.send() })
        install("Monster", "Berserk", day = 20)
        app.run { app.get<LibraryRepository>().refresh(); registry.markAll(); registry.send() }
        assertEquals("sin saber cuáles son no se envía nada", 1, sent().size)
        app.run { app.get<SeriesRepository>().loadNew(); registry.send() }
        assertEquals(listOf("kavita/1/1" to "1001/1", "kavita/1/2" to "1002/2"), sent().map { s ->
            s.getValue("key").jsonPrimitive.content to s.getValue("chapters").jsonArray.single().jsonObject.getValue("key").jsonPrimitive.content
        })
    }

    @Test fun `apagado espera, y lo que cambia mientras se envía no se pierde`() {
        connect()
        val s = series()
        read(s)
        code = 502
        assertFalse(app.run { sync.send() })
        assertEquals(1, pending().size)
        code = 200
        val second = app.chapters(s)[1]
        // Esto pasa en el hilo del servidor, mientras contesta.
        before = { before = { }; Thread.sleep(5); runBlocking { app.get<ProgressRepository>().save(second, 20, completed = true) } }
        assertTrue(app.run { registry.send() })
        assertEquals("ha vuelto a cambiar", 1, pending().size)
        app.run { registry.send() }
        assertEquals(2, sent().last().getValue("chapters").jsonArray.size)
        assertEquals(0, pending().size)
    }

    @Test fun `lo que no entiende no se queda atascado`() {
        connect()
        read(series())
        code = 400
        assertTrue(app.run { registry.send() })
        assertEquals(0, pending().size)
    }

    @Test fun `comprueba la clave y que ahí esté el registro`() {
        connect("clave-mala")
        assertEquals("La clave del registro no es válida", app.run { registry.check() }.exceptionOrNull()?.message)
        connect()
        assertTrue(app.run { registry.check() }.isSuccess)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setBody("<html>otra cosa</html>")
        }
        assertEquals("En esa dirección no está el registro de Hondana", app.run { registry.check() }.exceptionOrNull()?.message)
    }

    @Test fun `si no puede leer la clave no llama, que al quinto intento el registro lo bloquea una hora`() {
        connect()
        read(series())
        val otherPhone = object : SecretCipher {
            override fun encrypt(plain: String) = SecretCipher.PREFIX + plain
            override fun decrypt(stored: String): String? = null
        }
        val restored = Registry(app.db, SettingsRepository(app.context, otherPhone), OkHttpClient())
        repeat(5) { assertFalse(app.run { restored.send() }) }
        assertEquals("Falta la clave del registro: vuelve a ponerla en Ajustes", app.run { restored.check() }.exceptionOrNull()?.message)
        assertEquals(0, server.requestCount)
        assertTrue(app.run { registry.send() })
        assertEquals("lo leído entre tanto no se pierde", 1, sent().size)
    }

    @Test fun `al conectarlo empieza con todo lo que ya se hubiera leído`() {
        series(1, read = 2)
        series(2)
        val rated = series(3)
        app.run { app.get<OwnTracking>().setScore(rated.id, 7) }
        connect()
        app.run { registry.markAll(); registry.send() }
        assertEquals(setOf("kavita/1/1", "kavita/1/3"), sent().map { it.getValue("key").jsonPrimitive.content }.toSet())
    }

    /** El mismo archivo lo lee la prueba del servicio: si uno de los dos cambia lo que espera del otro, falla. */
    @Test fun `lo que se envía es lo que el servicio entiende`() {
        connect()
        val s = series(read = 1)
        app.mal.loggedIn = true
        app.mal.list(98720)
        app.run {
            app.get<TrackRepository>().link("mal", s.id, 98720)
            app.db.seriesDao().edit(s.id) { it.copy(readingStatus = ReadingStatus.READING, score = 8, startedOn = "2026-12-03") }
            app.db.chapterDao().updateProgress(app.db.chapterDao().forSeries(s.id)[1].id, 7, false, 1_798_300_000_000)
            registry.mark(listOf(s.id)); registry.send()
        }
        val example = Json.parseToJsonElement(File("src/test/resources/registro-ejemplo.json").readText())
        assertEquals(example, received.single().withoutClock())
    }

    /** La hora del cambio es la de la prueba. */
    private fun JsonElement.withoutClock(): JsonElement = JsonObject(
        jsonObject + ("series" to kotlinx.serialization.json.JsonArray(jsonObject.getValue("series").jsonArray.map { JsonObject(it.jsonObject + ("changedAt" to JsonPrimitive(1_798_390_000_000))) })),
    )
}

package dev.hondana.tracker.mangaupdates

import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.advancedBy
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MangaUpdatesTrackerTest {

    /** Un MangaUpdates de pega: recuerda en qué lista está la serie, por dónde se va y la nota. */
    private var list: Int? = null
    private var listType = "read"
    private var chapter = 0
    private var volume = 0
    private var rating: Double? = null
    private var valid = "sesion"
    private var addIgnoresProgress = false
    private var busy = 0
    private val calls = CopyOnWriteArrayList<String>()

    private val server = MockWebServer()
    private val store = object : MangaUpdatesTokenStore {
        var token: String? = "sesion"
        override suspend fun load() = token
        override suspend fun save(token: String?) { this.token = token }
    }
    private lateinit var tracker: MangaUpdatesTracker

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request)
        }
        server.start()
        tracker = MangaUpdatesTracker(store, OkHttpClient(), "Hondana/pruebas", server.url("/v1/").toString(), waitMs = 1)
    }

    @After fun tearDown() = server.shutdown()

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)

    private fun answer(r: RecordedRequest): MockResponse {
        val path = r.path!!.removePrefix("/v1/")
        val body = r.body.readUtf8()
        calls += "${r.method} $path $body".trim()
        assertEquals("Hondana/pruebas", r.getHeader("User-Agent"))
        if (busy > 0) { busy--; return MockResponse().setResponseCode(412) }
        val public = Regex("series/\\d+").matches(path) || path == "series/search" || path == "account/login"
        if (!public && r.getHeader("Authorization") != "Bearer $valid") return MockResponse().setResponseCode(401)
        fun sent(key: String) = Regex("\"$key\":(\\d+)").find(body)?.groupValues?.get(1)?.toInt()
        fun number(key: String) = sent(key)!!
        return when {
            path == "account/login" ->
                if ("\"password\":\"buena\"" in body) json("""{"status":"success","reason":"ok","context":{"session_token":"nueva","uid":7}}""") else MockResponse().setResponseCode(401)
            path == "series/search" -> json("""{"total_hits":1,"results":[{"record":{"series_id":$ID,"title":"Haikyu!! &amp; m&aacute;s","type":"Novel","year":"2012-2020","image":{"url":{"original":"o","thumb":"https://cdn/t.png"}}}}]}""")
            path == "series/$ID" -> json("""{"series_id":$ID,"title":"Haikyu!!","type":"Manga","year":"2012","latest_chapter":145,"status":"45 Volumes (Complete)","completed":true}""")
            path == "series/$ID/rating" -> when (r.method) {
                "PUT" -> { rating = number("rating").toDouble(); json("{}") }
                "DELETE" -> { rating = null; json("{}") }
                else -> rating?.let { json("""{"rating":$it}""") } ?: MockResponse().setResponseCode(404)
            }
            path == "lists/series/$ID" -> list?.let { json("""{"series":{"id":$ID},"list_id":$it,"list_type":"$listType","status":{"volume":$volume,"chapter":$chapter}}""") } ?: MockResponse().setResponseCode(404)
            path == "lists/series" || path == "lists/series/update" -> {
                assertEquals("se añade si no estaba y se cambia si estaba", list == null, path == "lists/series")
                list = number("list_id")
                when {
                    path == "lists/series/update" -> {
                        sent("chapter")?.let { chapter = it }
                        volume = maxOf(sent("volume") ?: volume, 1) // el de verdad no deja menos de un tomo, aunque no se le diga nada
                    }
                    !addIgnoresProgress -> { chapter = number("chapter"); volume = number("volume") }
                }
                json("""{"status":"success","reason":"ok"}""")
            }
            else -> MockResponse().setResponseCode(404)
        }
    }

    @Test fun `entra con usuario y contraseña y solo guarda la sesión`() = runTest {
        store.token = null
        val error = runCatching { tracker.login("yo", "mala") }.exceptionOrNull()
        assertEquals("Usuario o contraseña incorrectos", error?.message)
        assertFalse(tracker.isLoggedIn())
        tracker.login(" yo ", "buena")
        assertEquals("nueva", store.token)
        assertTrue(calls.last().contains("\"username\":\"yo\""))
    }

    @Test fun `busca y enseña tipo, año y portada`() = runTest {
        val r = tracker.search("haikyuu").single()
        assertEquals(listOf(ID, "novel", 2012, "https://cdn/t.png"), listOf(r.remoteId, r.mediaType, r.startYear, r.coverUrl))
        assertTrue(r.title.startsWith("Haikyu!! & m"))
    }

    @Test fun `los capítulos traducidos no se toman por el total, y los tomos sí`() = runTest {
        val e = tracker.getEntry(ID)!!
        assertNull(e.totalChapters)
        assertEquals(45, e.totalVolumes)
        assertEquals(TrackStatus.NOT_IN_LIST, e.status)
        assertNull("no existe", tracker.getEntry(1))
    }

    @Test fun `la añade a la lista con el progreso, también si al añadirla no le hace caso`() = runTest {
        for (ignores in listOf(false, true)) {
            list = null; chapter = 0; volume = 0; addIgnoresProgress = ignores
            tracker.update(tracker.getEntry(ID)!!.copy(status = TrackStatus.READING, chaptersRead = 12, volumesRead = 1), force = true)
            assertEquals("$ignores", listOf(0, 12, 1), listOf(list, chapter, volume))
        }
    }

    @Test fun `una lista propia se respeta al leer y se deja al cambiar de estado`() = runTest {
        list = 104; chapter = 5
        val e = tracker.getEntry(ID)!!
        assertEquals(TrackStatus.READING, e.status)
        tracker.update(e.copy(chaptersRead = 6), force = true)
        assertEquals(104 to 6, list to chapter)
        tracker.update(e.copy(chaptersRead = 6, status = TrackStatus.COMPLETED), force = true)
        assertEquals(2, list)
        assertEquals(TrackStatus.COMPLETED, tracker.getEntry(ID)!!.status)
    }

    @Test fun `sin forzar nunca baja`() = runTest {
        list = 0; chapter = 50; volume = 6
        tracker.update(tracker.getEntry(ID)!!.copy(chaptersRead = 40, volumesRead = 5))
        assertEquals(50 to 6, chapter to volume)
    }

    @Test fun `leer no redondea la nota, y ponerla o quitarla la cambia`() = runTest {
        list = 0; rating = 8.5
        val e = tracker.getEntry(ID)!!
        assertEquals(9 to 85, e.score to e.exactScore)
        val read = tracker.update(e.copy(chaptersRead = 3), force = true)
        assertEquals(8.5, rating!!, 0.0)
        val rated = tracker.update(read.copy(score = 7), force = true)
        assertEquals(7.0, rating!!, 0.0)
        tracker.update(rated.copy(score = 0), force = true)
        assertNull(rating)
    }

    @Test fun `si pide esperar entre dos cambios, espera y sigue`() = runTest {
        list = 0
        val e = tracker.getEntry(ID)!!
        busy = 2
        tracker.update(e.copy(chaptersRead = 9), force = true)
        assertEquals(9, chapter)
        busy = 99
        assertTrue(runCatching { tracker.search("x") }.exceptionOrNull() is IOException)
    }

    @Test fun `como no dice de cuántos capítulos es, terminada la da quien lo sabe`() = runTest {
        list = 0; chapter = 400
        val e = tracker.getEntry(ID)!!
        assertEquals(TrackStatus.READING, e.advancedBy(402, 0, "2026-12-27")!!.status)
        assertEquals(TrackStatus.COMPLETED, e.advancedBy(402, 0, "2026-12-27", ended = true)!!.status)
        assertEquals("los dos de más son extras", TrackStatus.COMPLETED to 404, e.copy(totalChapters = 404).advancedBy(402, 0, "2026-12-27", ended = true)!!.run { status to chaptersRead })
        assertEquals("si dice muchos más, manda él", TrackStatus.READING, e.copy(totalChapters = 600).advancedBy(402, 0, "2026-12-27", ended = true)!!.status)
    }

    @Test fun `completada antes de tiempo, vuelve a leyendo al leer uno de después`() = runTest {
        list = 2; chapter = 43
        val e = tracker.getEntry(ID)!!
        assertEquals(TrackStatus.COMPLETED, e.status)
        assertEquals(TrackStatus.READING, e.advancedBy(44, 0, "2026-12-28")!!.status)
        assertEquals(TrackStatus.COMPLETED, e.advancedBy(50, 0, "2026-12-28", ended = true)!!.status)
        assertEquals("no se sabe por dónde se iba: la terminó en otro sitio", TrackStatus.COMPLETED, e.copy(chaptersRead = 0).advancedBy(3, 0, "2026-12-28")!!.status)
        assertEquals("el servicio sabe que son 43", TrackStatus.COMPLETED, e.copy(totalChapters = 43).advancedBy(44, 0, "2026-12-28")!!.status)
    }

    @Test fun `al avanzar solo se envía el capítulo, y el servicio pone un tomo por su cuenta`() = runTest {
        for (ignores in listOf(false, true)) {
            list = null; chapter = 0; volume = 0; addIgnoresProgress = ignores
            tracker.update(tracker.getEntry(ID)!!.copy(status = TrackStatus.READING, chaptersRead = 1), force = true)
            tracker.update(tracker.getEntry(ID)!!.copy(chaptersRead = 3), force = true)
            assertFalse(calls.last { "lists/series/update" in it }.contains("volume"))
            assertEquals("$ignores", 3 to 1, chapter to volume)
        }
        tracker.update(tracker.getEntry(ID)!!.copy(volumesRead = 2), force = true)
        assertEquals("los que sí se leen, sí", 3 to 2, chapter to volume)
        tracker.update(tracker.getEntry(ID)!!.copy(status = TrackStatus.ON_HOLD), force = true)
        assertEquals("al cambiar solo de lista no se toca", Triple(4, 3, 2), Triple(list, chapter, volume))
        assertFalse(calls.last { "update" in it }.contains("status"))
    }

    @Test fun `una obra de un tomo no se completa porque el servicio diga que va por el 1`() = runTest {
        list = 0; chapter = 1; volume = 1
        val e = tracker.getEntry(ID)!!.copy(totalVolumes = 1)
        assertEquals(TrackStatus.READING, e.advancedBy(2, 0, "2026-12-27")!!.status)
        assertEquals("con el tomo leído, sí", TrackStatus.COMPLETED, e.advancedBy(7, 1, "2026-12-27")!!.status)
    }

    @Test fun `una sesión caducada se cierra`() = runTest {
        valid = "otra"
        assertTrue(runCatching { tracker.getEntry(ID) }.exceptionOrNull() is MangaUpdatesNotLoggedInException)
        assertFalse(tracker.isLoggedIn())
        assertTrue(runCatching { tracker.getEntry(ID) }.exceptionOrNull() is MangaUpdatesNotLoggedInException)
    }

    @Test fun `el id de las direcciones va en base 36`() {
        assertEquals(ID, MangaUpdatesTracker.idFromUrl("https://www.mangaupdates.com/series/ul2du3n/haikyu"))
        assertNull(MangaUpdatesTracker.idFromUrl("https://www.mangaupdates.com/series.html?id=12345"))
        assertEquals("https://www.mangaupdates.com/series/ul2du3n", MangaUpdatesTracker.webUrl(ID))
    }

    private companion object {
        const val ID = 66577264547L
    }
}

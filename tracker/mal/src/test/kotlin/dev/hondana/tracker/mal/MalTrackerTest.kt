package dev.hondana.tracker.mal

import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.advancedBy
import dev.hondana.tracker.api.at
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MalTrackerTest {

    private val base = TrackEntry(
        remoteId = 1, title = "Test", status = TrackStatus.PLAN_TO_READ,
        chaptersRead = 10, volumesRead = 1, score = 0, totalChapters = 50, totalVolumes = 5,
    )

    @Test fun `extrae id de MAL de una URL`() {
        assertEquals(2L, malIdFromUrl("https://myanimelist.net/manga/2/Berserk"))
        assertNull(malIdFromUrl("https://anilist.co/manga/30002"))
    }

    @Test fun `code verifier cumple PKCE`() {
        val v = MalOAuth.generateCodeVerifier()
        assertEquals(128, v.length)
        assertTrue(v.all { it.isLetterOrDigit() || it in "-._~" })
    }

    @Test fun `el progreso nunca retrocede`() {
        assertNull(base.advancedBy(chaptersRead = 5, volumesRead = 0, today = "2026-12-21"))
    }

    @Test fun `empezar a leer pasa a reading con fecha de inicio`() {
        val e = base.advancedBy(chaptersRead = 11, volumesRead = 1, today = "2026-12-21")!!
        assertEquals(TrackStatus.READING, e.status)
        assertEquals("2026-12-21", e.startDate)
        assertNull(e.finishDate)
    }

    @Test fun `si la obra está leída entera, los extras que cuenta de más se dan por leídos`() {
        fun ended(total: Int?, read: Int) = base.copy(totalChapters = total, totalVolumes = null).advancedBy(chaptersRead = read, volumesRead = 0, today = "2026-12-29", ended = true)!!
        assertEquals(TrackStatus.COMPLETED to 207, ended(total = 207, read = 206).run { status to chaptersRead })
        assertEquals(TrackStatus.COMPLETED to 206, ended(total = null, read = 206).run { status to chaptersRead })
        assertEquals("dice muchos más: manda él", TrackStatus.READING to 100, ended(total = 200, read = 100).run { status to chaptersRead })
        val following = base.copy(totalChapters = 207, totalVolumes = null).advancedBy(chaptersRead = 206, volumesRead = 0, today = "2026-12-29")!!
        assertEquals("aún se está leyendo", TrackStatus.READING to 206, following.run { status to chaptersRead })
    }

    @Test fun `llegar al final marca completed`() {
        val e = base.advancedBy(chaptersRead = 50, volumesRead = 5, today = "2026-12-21")!!
        assertEquals(TrackStatus.COMPLETED, e.status)
        assertEquals("2026-12-21", e.finishDate)
    }

    @Test fun `update no reduce el progreso remoto`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(
            """{"id":1,"title":"Test","num_chapters":50,"my_list_status":{"status":"reading","num_chapters_read":20,"num_volumes_read":2,"score":8}}""",
        ))
        server.enqueue(MockResponse().setBody(
            """{"status":"reading","num_chapters_read":20,"num_volumes_read":2,"score":8}""",
        ))
        server.start()

        val store = object : MalTokenStore {
            var t: MalTokens? = MalTokens("access", "refresh", Long.MAX_VALUE)
            override suspend fun load() = t
            override suspend fun save(tokens: MalTokens?) { t = tokens }
        }
        val http = OkHttpClient()
        val tracker = MalTracker(MalOAuth("id", "hondana://mal-auth", http), store, http, server.url("/v2/").toString())

        val result = tracker.update(base.copy(status = TrackStatus.READING, chaptersRead = 15), force = false)

        server.takeRequest() // GET
        val patch = server.takeRequest()
        assertEquals("PATCH", patch.method)
        assertEquals("Bearer access", patch.getHeader("Authorization"))
        assertTrue(patch.body.readUtf8().contains("num_chapters_read=20"))
        assertEquals(20, result.chaptersRead)
        server.shutdown()
    }

    private class Store(var tokens: MalTokens?) : MalTokenStore {
        override suspend fun load() = tokens
        override suspend fun save(tokens: MalTokens?) { this.tokens = tokens }
    }

    /** Pide una entrada con una sesión a la que le queda [left] y con [renewal] como respuesta de MAL al renovarla (null: sin red). */
    private fun session(left: Long, renewal: MockResponse?): Triple<Store, Throwable?, List<Throwable>> {
        val server = MockWebServer().apply { start() }
        if (renewal != null) server.enqueue(renewal)
        server.enqueue(MockResponse().setBody("""{"id":1,"title":"Test","num_chapters":50}"""))
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.url.host != "myanimelist.net") return@addInterceptor chain.proceed(request)
            if (renewal == null) throw java.net.UnknownHostException("myanimelist.net")
            chain.proceed(request.newBuilder().url(server.url("/token")).build())
        }.build()
        val store = Store(MalTokens("access", "refresh", System.currentTimeMillis() + left))
        val tracker = MalTracker(MalOAuth("id", "hondana://mal-auth", http), store, http, server.url("/v2/").toString())
        val escaped = java.util.Collections.synchronizedList(ArrayList<Throwable>())
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> escaped += e }
        try {
            val error = kotlinx.coroutines.runBlocking { runCatching { tracker.getEntry(1) }.exceptionOrNull() }
            Thread.sleep(200)
            return Triple(store, error, escaped.toList())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
            server.shutdown()
        }
    }

    @Test fun `un corte al renovar la sesión no la cierra`() {
        val hour = 3_600_000L
        for ((case, renewal) in listOf("sin red" to null, "MAL caído" to MockResponse().setResponseCode(503), "bloqueo" to MockResponse().setResponseCode(403))) {
            val (valid, noError, _) = session(left = 12 * hour, renewal)
            assertEquals("$case: la que hay aún vale", null, noError)
            assertEquals(case, "refresh", valid.tokens?.refreshToken)

            val (expired, error, escaped) = session(left = -hour, renewal)
            assertTrue("$case: $error", error is java.io.IOException && error !is MalNotLoggedInException)
            assertEquals("$case: se reintentará", "refresh", expired.tokens?.refreshToken)
            assertEquals(emptyList<Throwable>(), escaped)
        }
    }

    @Test fun `solo se cierra si MAL dice que ya no vale`() {
        for (code in listOf(400, 401)) {
            val (store, error, _) = session(left = -1, MockResponse().setResponseCode(code))
            assertTrue("$error", error is MalNotLoggedInException)
            assertNull(store.tokens)
        }
    }

    @Test fun `una respuesta que no se entiende no cierra ni la sesión ni la app`() {
        val (store, error, escaped) = session(left = -1, MockResponse().setBody("<html>Mantenimiento</html>"))
        assertTrue("$error", error is java.io.IOException)
        assertEquals("refresh", store.tokens?.refreshToken)
        assertEquals(emptyList<Throwable>(), escaped)
    }

    @Test fun `una serie ya empezada no recibe la fecha de hoy como la de inicio`() {
        val started = base.copy(status = TrackStatus.READING, chaptersRead = 31)
        assertNull(started.advancedBy(chaptersRead = 32, volumesRead = 0, today = "2026-12-21")!!.startDate)
        assertNull(started.at(chaptersRead = 20, volumesRead = 0, today = "2026-12-21").startDate)
        assertNull("al vincular algo que ya se había leído", base.copy(chaptersRead = 0).advancedBy(50, 5, "2026-12-21", linking = true)!!.run { startDate ?: finishDate })
        assertEquals("2026-12-21", base.copy(chaptersRead = 0).advancedBy(1, 0, "2026-12-21", linking = true)!!.startDate)
    }

    @Test fun `una relectura no se toca sola`() {
        assertNull(base.copy(chaptersRead = 3, rereading = true).advancedBy(50, 5, "2026-12-21"))
    }

    @Test fun `reabrir una completada quita la fecha de fin, y buscar incluye las de adultos`() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse().setBody("""{"status":"reading","num_chapters_read":20,"num_volumes_read":2,"score":8}"""))
        server.enqueue(MockResponse().setBody("""{"data":[]}"""))
        val http = OkHttpClient()
        val tracker = MalTracker(MalOAuth("id", "hondana://mal-auth", http), Store(MalTokens("access", "refresh", Long.MAX_VALUE)), http, server.url("/v2/").toString())
        val completed = base.copy(status = TrackStatus.COMPLETED, chaptersRead = 50, startDate = "2024-05", finishDate = "2026-01-01")
        tracker.update(completed.at(chaptersRead = 20, volumesRead = 2, today = "2026-12-21"), force = true)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("finish_date=&") || body.endsWith("finish_date="))
        assertTrue("una fecha a medias no se puede devolver: se deja como está", "start_date" !in body)
        tracker.search("x")
        assertTrue(server.takeRequest().path!!.contains("nsfw=true"))
        server.shutdown()
    }
}

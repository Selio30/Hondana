package dev.hondana.tracker.mal

import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.advancedBy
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
}

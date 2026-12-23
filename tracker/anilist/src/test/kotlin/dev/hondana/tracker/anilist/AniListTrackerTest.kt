package dev.hondana.tracker.anilist

import dev.hondana.core.network.HondanaJson
import dev.hondana.tracker.api.TrackStatus
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AniListTrackerTest {

    private val server = MockWebServer().apply { start() }
    private val store = object : AniListTokenStore {
        var token: String? = "tok"
        override suspend fun load() = token
        override suspend fun save(token: String?) { this.token = token }
    }
    private val tracker = AniListTracker(store, OkHttpClient(), server.url("/").toString())

    @After fun tearDown() = server.shutdown()

    private fun respond(json: String) = server.enqueue(MockResponse().setBody(json).setHeader("Content-Type", "application/json"))

    @Test fun `busca sin token y mapea los resultados`() = runTest {
        store.token = null
        respond("""{"data":{"Page":{"media":[{"id":30002,"format":"NOVEL","chapters":null,"volumes":26,
            "title":{"userPreferred":"Mushoku Tensei","romaji":"Mushoku Tensei","english":null},
            "coverImage":{"medium":"https://img/1.jpg"},"startDate":{"year":2014}}]}}}""")
        val r = tracker.search("mushoku").single()
        assertEquals(30002L, r.remoteId)
        assertEquals("novel", r.mediaType)
        assertEquals(26, r.totalVolumes)
        assertNull(r.totalChapters)
        assertEquals(2014, r.startYear)
        val sent = server.takeRequest()
        assertNull(sent.getHeader("Authorization"))
        assertTrue(sent.body.readUtf8().contains("\"q\":\"mushoku\""))
    }

    @Test fun `lee la entrada con nota en escala 0-100 y fechas parciales`() = runTest {
        respond("""{"data":{"Media":{"id":1,"chapters":120,"volumes":null,"title":{"userPreferred":"Frieren"},
            "mediaListEntry":{"status":"CURRENT","progress":44,"progressVolumes":5,"score":85,
            "startedAt":{"year":2024,"month":3,"day":7},"completedAt":{"year":null,"month":null,"day":null}}}}}""")
        val e = tracker.getEntry(1)
        assertEquals(TrackStatus.READING, e.status)
        assertEquals(44, e.chaptersRead)
        assertEquals(9, e.score) // 85 → 9 (redondeo)
        assertEquals("2024-03-07", e.startDate)
        assertNull(e.finishDate)
        assertEquals("Bearer tok", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun `sin lista la serie no esta en la lista`() = runTest {
        respond("""{"data":{"Media":{"id":1,"chapters":null,"volumes":null,"title":{"romaji":"X"},"mediaListEntry":null}}}""")
        val e = tracker.getEntry(1)
        assertEquals(TrackStatus.NOT_IN_LIST, e.status)
        assertEquals("X", e.title)
    }

    @Test fun `actualizar envia scoreRaw, estado y fechas`() = runTest {
        respond("""{"data":{"SaveMediaListEntry":{"status":"COMPLETED","progress":120,"progressVolumes":12,"score":70}}}""")
        val entry = dev.hondana.tracker.api.TrackEntry(1, "Frieren", TrackStatus.COMPLETED, 120, 12, 7, 120, null, "2024-03-07", "2024-12-01")
        val saved = tracker.update(entry, force = true)
        assertEquals(TrackStatus.COMPLETED, saved.status)
        assertEquals(7, saved.score)
        val vars = HondanaJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["variables"]!!.jsonObject
        assertEquals(70, vars["scoreRaw"]!!.jsonPrimitive.int)
        assertEquals("COMPLETED", vars["status"]!!.jsonPrimitive.content)
        assertEquals(12, vars["completedAt"]!!.jsonObject["month"]!!.jsonPrimitive.int)
    }

    @Test fun `un 401 cierra la sesion`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        try {
            tracker.getEntry(1); fail()
        } catch (_: AniListNotLoggedInException) {
        }
        assertFalse(tracker.isLoggedIn())
    }

    @Test fun `una sesión caducada llega como 400 y también la cierra`() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"data":null,"errors":[{"message":"Invalid token","status":400}]}"""))
        try {
            tracker.getEntry(1); fail()
        } catch (_: AniListNotLoggedInException) {
        }
        assertFalse(tracker.isLoggedIn())
    }

    @Test fun `los errores de GraphQL llegan con su mensaje`() = runTest {
        respond("""{"data":null,"errors":[{"message":"Not Found.","status":404}]}""")
        try {
            tracker.getEntry(99); fail()
        } catch (e: java.io.IOException) {
            assertEquals("AniList: Not Found.", e.message)
        }
    }

    private fun saved() = HondanaJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["variables"]!!.jsonObject

    @Test fun `leer un capítulo no redondea la nota ni deshace una relectura`() = runTest {
        respond("""{"data":{"Media":{"id":1,"chapters":120,"volumes":null,"title":{"userPreferred":"Frieren"},
            "mediaListEntry":{"status":"REPEATING","progress":44,"progressVolumes":5,"score":85,"startedAt":null,"completedAt":null}}}}""")
        repeat(2) { respond("""{"data":{"SaveMediaListEntry":{"status":"REPEATING","progress":45,"progressVolumes":5,"score":85}}}""") }
        val entry = tracker.getEntry(1)
        assertTrue(entry.rereading)
        server.takeRequest()
        val after = tracker.update(entry.copy(chaptersRead = 45), force = true)
        saved().let { assertNull(it["scoreRaw"]); assertEquals("REPEATING", it["status"]!!.jsonPrimitive.content) }
        tracker.update(after.copy(score = 6), force = true)
        assertEquals("al cambiarla sí se envía", 60, saved()["scoreRaw"]!!.jsonPrimitive.int)
    }

    @Test fun `si AniList está caído se dice, sin tecnicismos`() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>Bad gateway</html>"))
        assertEquals("AniList: HTTP 502", runCatching { tracker.getEntry(1) }.exceptionOrNull()?.message)
    }
}

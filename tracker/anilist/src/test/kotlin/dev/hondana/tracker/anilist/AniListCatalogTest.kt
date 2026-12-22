package dev.hondana.tracker.anilist

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AniListCatalogTest {

    private val server = MockWebServer().apply { start() }
    private val catalog = AniListCatalog(OkHttpClient(), server.url("/").toString())

    @After fun tearDown() = server.shutdown()

    private fun media(id: Int, title: String) = """{"id":$id,"idMal":null,"format":"MANGA","title":{"userPreferred":"$title"},
        "synonyms":[],"startDate":{"year":null},"coverImage":{"medium":null}}"""

    @Test fun `por id trae los demás nombres y el id de MyAnimeList`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"Page":{"media":[{"id":118586,"idMal":126287,"format":"MANGA","title":{"userPreferred":"Sousou no Frieren",
                "romaji":"Sousou no Frieren","english":"Frieren: Beyond Journey’s End","native":"葬送のフリーレン"},"synonyms":["Frieren at the Funeral"],
                "startDate":{"year":2020},"coverImage":{"medium":"https://img/f.jpg"}}]}}}""",
            ),
        )
        val frieren = catalog.byAniListIds(listOf(118586)).single()
        assertEquals(
            CatalogEntry(
                118586, 126287, "Sousou no Frieren",
                listOf("Sousou no Frieren", "Frieren: Beyond Journey’s End", "葬送のフリーレン", "Frieren at the Funeral"),
                isNovel = false, year = 2020, coverUrl = "https://img/f.jpg",
            ),
            frieren,
        )
        val sent = server.takeRequest()
        assertNull(sent.getHeader("Authorization"))
        assertTrue(sent.body.readUtf8().contains("\"ids\":[118586]"))
    }

    @Test fun `sin ids no pregunta nada`() = runTest {
        assertEquals(emptyList<CatalogEntry>(), catalog.byMalIds(emptyList()))
        assertEquals(emptyMap<String, List<CatalogEntry>>(), catalog.search(emptyList()))
        assertEquals(0, server.requestCount)
    }

    @Test fun `busca varios títulos en una petición`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":{"q0":{"media":[${media(1, "Berserk")}]},"q1":{"media":[]}}}"""))
        val found = catalog.search(listOf("Berserk", "Nada", "Berserk"))
        assertEquals(listOf("Berserk"), found.getValue("Berserk").map { it.title })
        assertEquals(emptyList<CatalogEntry>(), found.getValue("Nada"))
        assertEquals(1, server.requestCount)
        assertTrue(server.takeRequest().body.readUtf8().contains("\"q1\":\"Nada\""))
    }

    @Test fun `si AniList pide esperar, espera y sigue`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "30"))
        server.enqueue(MockResponse().setBody("""{"data":{"q0":{"media":[${media(1, "Berserk")}]}}}"""))
        assertEquals(1, catalog.search(listOf("Berserk")).getValue("Berserk").size)
        assertEquals(30_000L, testScheduler.currentTime)
    }

    @Test fun `si no deja de pedirlo, lo dice`() = runTest {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "1")) }
        try {
            catalog.search(listOf("Berserk"))
            fail("debería fallar")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("limitado"))
        }
    }
}

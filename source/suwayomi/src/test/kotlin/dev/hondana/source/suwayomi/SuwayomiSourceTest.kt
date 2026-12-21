package dev.hondana.source.suwayomi

import dev.hondana.core.model.PublicationStatus
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuwayomiSourceTest {

    @Test fun `lee la biblioteca por GraphQL con basic auth`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(
            """
            {"data":{"mangas":{"nodes":[
              {"id":5,"title":"One Piece","thumbnailUrl":"/api/v1/manga/5/thumbnail","genre":["Action"],"status":"ONGOING","unreadCount":3}
            ],"pageInfo":{"hasNextPage":true}}}}
            """.trimIndent(),
        ))
        server.start()

        val source = SuwayomiSource(
            SuwayomiConfig("s1", "Suwayomi", server.url("/").toString(), "user", "pass", SuwayomiAuth.BASIC_AUTH),
            OkHttpClient(),
        )
        val page = source.getSeries(library = null, page = 1)

        val request = server.takeRequest()
        assertEquals("/api/graphql", request.path)
        assertTrue(request.getHeader("Authorization")!!.startsWith("Basic "))
        assertTrue(page.hasNextPage)
        val series = page.items.single()
        assertEquals("One Piece", series.title)
        assertEquals(PublicationStatus.ONGOING, series.status)
        assertEquals(server.url("/api/v1/manga/5/thumbnail").toString(), series.coverUrl)
        server.shutdown()
    }

    @Test fun `modo LOGIN obtiene JWT y lo reenvia como Bearer`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"data":{"login":{"accessToken":"acc","refreshToken":"ref"}}}"""))
        server.enqueue(MockResponse().setBody("""{"data":{"categories":{"nodes":[{"id":0,"name":"Default"}]}}}"""))
        server.start()

        val libs = SuwayomiSource(SuwayomiConfig("s1", "S", server.url("/").toString(), "selio30", "pw"), OkHttpClient())
            .getLibraries()

        val login = server.takeRequest()
        assertTrue(login.body.readUtf8().contains("login("))
        assertEquals("Bearer acc", server.takeRequest().getHeader("Authorization"))
        assertEquals("Default", libs.single().name)
        server.shutdown()
    }

    @Test(expected = java.io.IOException::class)
    fun `los errores GraphQL se propagan`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"errors":[{"message":"boom"}]}"""))
        server.start()
        try {
            SuwayomiSource(SuwayomiConfig("s1", "S", server.url("/").toString()), OkHttpClient()).getLibraries()
        } finally {
            server.shutdown()
        }
    }
}

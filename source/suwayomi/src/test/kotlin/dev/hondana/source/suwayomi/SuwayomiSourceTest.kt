package dev.hondana.source.suwayomi

import dev.hondana.core.model.RemoteKey
import dev.hondana.source.api.ServerDownload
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
              {"id":5,"title":"One Piece","sourceId":"2499283573021220255","url":"/manga/one-piece","thumbnailUrl":"/api/v1/manga/5/thumbnail","genre":["Action"],"status":"ONGOING","unreadCount":3}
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
        assertTrue(Regex("\\bsourceId url\\b").containsMatchIn(request.body.readUtf8()))
        assertTrue(page.hasNextPage)
        val series = page.items.single()
        assertEquals("One Piece", series.title)
        assertEquals("la misma en cualquier Suwayomi", "2499283573021220255/manga/one-piece", series.identity)
        assertEquals(PublicationStatus.ONGOING, series.status)
        assertEquals(server.url("/api/v1/manga/5/thumbnail").toString(), series.coverUrl)
        server.shutdown()
    }

    @Test fun `modo LOGIN obtiene JWT y lo reenvia como Bearer`() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404)) // sin formulario de SIMPLE_LOGIN
        server.enqueue(MockResponse().setBody("""{"data":{"login":{"accessToken":"acc","refreshToken":"ref"}}}"""))
        server.enqueue(MockResponse().setBody("""{"data":{"categories":{"nodes":[{"id":0,"name":"Default"}]}}}"""))
        server.start()

        val libs = SuwayomiSource(SuwayomiConfig("s1", "S", server.url("/").toString(), "lector", "pw"), OkHttpClient())
            .getLibraries()

        assertEquals("/login.html", server.takeRequest().path)
        val login = server.takeRequest()
        assertTrue(login.body.readUtf8().contains("login("))
        assertEquals("Bearer acc", server.takeRequest().getHeader("Authorization"))
        assertEquals("Default", libs.single().name)
        server.shutdown()
    }

    @Test fun `SIMPLE_LOGIN usa el formulario y la cookie de sesion`() = runTest {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .addHeader("Set-Cookie", "JSESSIONID=abc; Path=/; HttpOnly")
                .setBody("""<form method="POST"><input name="user"/><input type="password" name="pass"/>
                    <input type="hidden" name="csrf-token" value="tok-123"/></form>"""),
        )
        server.enqueue(MockResponse().setResponseCode(303).addHeader("Location", "/"))
        server.enqueue(MockResponse().setBody("""{"data":{"categories":{"nodes":[{"id":0,"name":"Default"}]}}}"""))
        server.start()

        val source = SuwayomiSource(SuwayomiConfig("s1", "S", server.url("/").toString(), "lector", "pw"), OkHttpClient())
        val libs = source.getLibraries()

        server.takeRequest() // GET login.html
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        val form = post.body.readUtf8()
        assertTrue(form.contains("user=lector") && form.contains("pass=pw") && form.contains("csrf-token=tok-123"))
        assertEquals("JSESSIONID=abc", post.getHeader("Cookie"))
        val graphql = server.takeRequest()
        assertEquals("JSESSIONID=abc", graphql.getHeader("Cookie"))
        assertEquals(null, graphql.getHeader("Authorization"))
        assertEquals("Default", libs.single().name)
        assertEquals("JSESSIONID=abc", source.imageHeaders()["Cookie"])
        server.shutdown()
    }

    @Test fun `SIMPLE_LOGIN con contrasena erronea`() = runTest {
        val server = MockWebServer()
        val loginPage = """<form method="POST"><input name="user"/><input type="password" name="pass"/></form>"""
        server.enqueue(MockResponse().setBody(loginPage))
        server.enqueue(MockResponse().setBody(loginPage)) // vuelve a mostrar el formulario
        server.start()
        val result = runCatching {
            SuwayomiSource(SuwayomiConfig("s1", "S", server.url("/").toString(), "lector", "mal"), OkHttpClient()).getLibraries()
        }
        assertTrue(result.exceptionOrNull() is dev.hondana.source.api.SourceAuthException)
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

    @Test fun `resume la cola de descargas del servidor por serie`() = runTest {
        val server = MockWebServer()
        val frieren = """{"id":16223,"title":"Sousou No Frieren","thumbnailUrl":"/api/v1/manga/16223/thumbnail","downloadCount":43,"chapters":{"totalCount":148}}"""
        val berserk = """{"id":7,"title":"Berserk","thumbnailUrl":null,"downloadCount":455,"chapters":{"totalCount":456}}"""
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"downloadStatus":{"state":"STARTED","queue":[
                    {"state":"DOWNLOADING","progress":0.04347826,"chapter":{"name":"Capítulo 44"},"manga":$frieren},
                    {"state":"QUEUED","progress":0.0,"chapter":{"name":"Capítulo 45"},"manga":$frieren},
                    {"state":"ERROR","progress":0.0,"chapter":{"name":"Capítulo 46"},"manga":$frieren},
                    {"state":"QUEUED","progress":0.0,"chapter":{"name":"Capítulo 387"},"manga":$berserk}]}}}""",
            ),
        )
        server.start()
        val source = SuwayomiSource(SuwayomiConfig("s1", "S", server.url("/").toString(), "u", "p", SuwayomiAuth.BASIC_AUTH), OkHttpClient())

        val downloads = source.serverDownloads()

        assertTrue(downloads.running)
        assertEquals(3, downloads.pending)
        assertEquals(
            listOf(
                ServerDownload("Sousou No Frieren", server.url("/api/v1/manga/16223/thumbnail").toString(), "Capítulo 44", 0.04347826f, 43, 148, pending = 2, failed = 1),
                ServerDownload("Berserk", null, null, 0f, 455, 456, pending = 1, failed = 0),
            ),
            downloads.series,
        )
        server.shutdown()
    }

    @Test fun `si la sesión ha caducado se vuelve a entrar, y los errores no llevan la traza del servidor`() = runTest {
        val server = MockWebServer().apply { start() }
        fun login(token: String) {
            server.enqueue(MockResponse().setResponseCode(404)) // sin formulario
            server.enqueue(MockResponse().setBody("""{"data":{"login":{"accessToken":"$token","refreshToken":"r"},"refreshToken":{"accessToken":"$token"}}}"""))
        }
        login("vieja")
        server.enqueue(MockResponse().setBody("""{"errors":[{"message":"Exception while fetching data (/fetchChapterPages) : Unauthorized"}],"data":{"fetchChapterPages":null}}"""))
        login("nueva")
        server.enqueue(MockResponse().setBody("""{"data":{"fetchChapterPages":{"pages":["/a","/b"]}}}"""))
        server.enqueue(MockResponse().setBody("""{"errors":[{"message":"java.lang.IllegalStateException: No hay páginas\n\tat suwayomi.Main.kt:7"}],"data":null}"""))
        val source = SuwayomiSource(SuwayomiConfig("s1", "S", server.url("/").toString(), "u", "p"), OkHttpClient())
        val chapter = dev.hondana.core.model.Chapter(RemoteKey("s1", "5"), RemoteKey("s1", "1"), "Capítulo", 1f)
        assertEquals(2, source.getPages(chapter).size)
        assertEquals("Suwayomi: No hay páginas", runCatching { source.getPages(chapter) }.exceptionOrNull()?.message)
        server.shutdown()
    }
}

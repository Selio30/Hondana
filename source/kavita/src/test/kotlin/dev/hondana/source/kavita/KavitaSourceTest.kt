package dev.hondana.source.kavita

import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.RemoteKey
import kotlinx.coroutines.test.runTest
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
import org.junit.Test

class KavitaSourceTest {

    private val server = MockWebServer()
    private var authCalls = 0

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/api/Plugin/authenticate")) {
                    authCalls++
                    return MockResponse().setBody("""{"username":"u","token":"jwt$authCalls"}""")
                }
                // Simula un JWT caducado: el primero se rechaza.
                if (request.getHeader("Authorization") == "Bearer jwt1") return MockResponse().setResponseCode(401)
                return when {
                    path.startsWith("/api/Library/libraries") ->
                        MockResponse().setBody("""[{"id":1,"name":"Manga","type":0},{"id":2,"name":"Novelas","type":4}]""")
                    path.startsWith("/api/Series/v2") -> MockResponse()
                        .setHeader("Pagination", """{"currentPage":1,"itemsPerPage":50,"totalItems":2,"totalPages":1}""")
                        .setBody("""[{"id":10,"name":"Frieren","libraryId":1},{"id":11,"name":"Mushoku Tensei","libraryId":2,"format":3}]""")
                    path == "/api/Series/10" || path == "/api/Series/12" -> MockResponse().setBody("""{"id":${path.takeLast(2)},"name":"Serie","libraryId":1}""")
                    path.startsWith("/api/Series/metadata") -> {
                        val rating = if (path.endsWith("=12")) 13 else 12
                        MockResponse().setBody("""{"genres":[{"title":"Drama"}],"ageRating":$rating,"publicationStatus":2}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    @Test fun `renueva el token ante 401 y mapea series`() = runTest {
        val source = KavitaSource(KavitaConfig("k1", "Kavita", server.url("/").toString(), "key"), OkHttpClient())

        val page = source.getSeries(library = null, page = 1)

        assertEquals(2, authCalls)
        assertFalse(page.hasNextPage)
        assertEquals(listOf("Frieren", "Mushoku Tensei"), page.items.map { it.title })
        assertEquals(MediaKind.MANGA, page.items[0].kind)
        assertEquals(MediaKind.LIGHT_NOVEL, page.items[1].kind)
        assertEquals("1/10", page.items[0].key.remoteId)
        assertTrue(page.items[0].coverUrl!!.contains("seriesId=10"))
    }

    /** Lo que se escapa en un hilo de OkHttp cierra la app en Android. */
    private fun <T> escaping(block: () -> T): Pair<T, List<Throwable>> {
        val escaped = java.util.Collections.synchronizedList(ArrayList<Throwable>())
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> escaped += e }
        try {
            return block().also { Thread.sleep(200) } to escaped.toList()
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    @Test fun `si no se puede iniciar sesión falla la petición, no la app`() {
        val answers = mapOf(
            "apagado detrás del proxy" to MockResponse().setResponseCode(502),
            "clave cambiada" to MockResponse().setResponseCode(401),
            "el proxy contesta con una página" to MockResponse().setBody("<html>Bad gateway</html>"),
        )
        for ((case, answer) in answers) {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = answer
            }
            val source = KavitaSource(KavitaConfig("k1", "Kavita", server.url("/").toString(), "key"), OkHttpClient())
            val (error, escaped) = escaping { kotlinx.coroutines.runBlocking { runCatching { source.getSeries(library = null, page = 1) }.exceptionOrNull() } }
            assertTrue("$case: $error", error is java.io.IOException)
            assertEquals(case, emptyList<Throwable>(), escaped)
            if (case == "clave cambiada") assertEquals("API key de Kavita no válida", error!!.message)
        }
    }

    @Test fun `lo clasificado solo para adultos lleva el género +18 y lo violento no`() = runTest {
        val source = KavitaSource(KavitaConfig("k1", "Kavita", server.url("/").toString(), "key"), OkHttpClient())
        assertEquals(listOf("Drama"), source.getSeriesDetail(RemoteKey("k1", "1/10")).genres)
        assertEquals(listOf("Drama", "+18"), source.getSeriesDetail(RemoteKey("k1", "1/12")).genres)
    }

    @Test fun `la API key no va en la portada que se guarda y se añade al pedirla`() = runTest {
        val base = server.url("/").toString()
        val source = KavitaSource(KavitaConfig("k1", "Kavita", base, "clave-secreta"), OkHttpClient())
        val stored = source.getSeries(library = null, page = 1).items[0].coverUrl!!
        assertFalse(stored.contains("clave-secreta"))

        assertEquals("$stored&apiKey=clave-secreta", source.authorizeImageUrl(stored))
        // Una dirección antigua con otra clave se pide con la actual, y las ajenas no se tocan.
        assertEquals("$stored&apiKey=clave-secreta", source.authorizeImageUrl("$stored&apiKey=vieja"))
        assertEquals("https://otro.sitio/api/Image/x", source.authorizeImageUrl("https://otro.sitio/api/Image/x"))
    }

    @Test fun `la portada de un volumen sale de la clave del capítulo y no lleva la API key`() {
        val source = KavitaSource(KavitaConfig("k1", "Kavita", "https://kavita.casa/", "clave"), OkHttpClient())
        val url = source.volumeCoverUrl(RemoteKey("k1", "77/801"))
        assertEquals("https://kavita.casa/api/Image/volume-cover?volumeId=77", url)
        assertEquals("$url&apiKey=clave", source.authorizeImageUrl(url))
    }

    @Test fun `cabecera de paginacion`() {
        assertTrue(KavitaSource.hasNextPage("""{"totalPages":3}""", 1, 50))
        assertFalse(KavitaSource.hasNextPage("""{"totalPages":3}""", 3, 50))
    }
}

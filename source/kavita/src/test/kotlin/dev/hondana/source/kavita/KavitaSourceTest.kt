package dev.hondana.source.kavita

import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.RemoteKey
import kotlinx.coroutines.async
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

    @Test fun `la lista y la ficha dicen lo mismo de cómo está una serie, y se nota lo que cambia`() = runTest {
        fun serie(pages: Int = 40, read: Int = 3, added: String = "2026-12-13T11:55:57.1") =
            """{"id":10,"name":"Frieren","libraryId":1,"pages":$pages,"pagesRead":$read,"lastChapterAddedUtc":"$added"}"""
        suspend fun revisions(json: String) = kavita("Series/v2" to "[$json]", "Series/metadata" to "{}", "Series/10" to json, "Library" to """[{"id":1,"name":"Manga"}]""")
            .let { it.getSeries(library = null, page = 1).items.single().revision to it.getSeriesDetail(RemoteKey("k1", "1/10")).revision }
        val (list, detail) = revisions(serie())
        assertEquals(list, detail)
        val others = listOf(serie(pages = 60), serie(read = 4), serie(added = "2026-12-14T09:00:00")).map { revisions(it).first }
        assertEquals("cada cambio da una distinta", 4, (others + list).distinct().size)
        assertEquals("un Kavita que no lo dice", null, revisions("""{"id":10,"name":"Frieren","libraryId":1}""").first)
    }

    @Test fun `la misma serie en un Kavita instalado de cero no lleva la misma seña`() = runTest {
        suspend fun identity(created: String?) = """{"id":10,"name":"Frieren","libraryId":1${created?.let { ""","created":"$it"""" }.orEmpty()}}""".let { json ->
            val source = kavita("Series/v2" to "[$json]", "Series/metadata" to "{}", "Series/10" to json, "Library" to """[{"id":1,"name":"Manga"}]""")
            val (list, detail) = source.getSeries(library = null, page = 1).items.single().identity to source.getSeriesDetail(RemoteKey("k1", "1/10")).identity
            assertEquals("en la lista y en la ficha, la misma", list, detail)
            list
        }
        val before = identity("2026-12-13T11:55:57.1234567")
        assertEquals("da igual con cuántos decimales la diga", before, identity("2026-12-13T11:55:57.12"))
        assertTrue(before != null && before != identity("2026-12-31T20:10:03.5"))
        assertEquals("sin fecha no se sabe", listOf(null, null), listOf(identity(null), identity("0001-01-01T00:00:00")))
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
        assertEquals("https://kavita.casa/api/Image/chapter-cover?chapterId=801", source.chapterCoverUrl(RemoteKey("k1", "77/801")))
    }

    @Test fun `cabecera de paginacion`() {
        assertTrue(KavitaSource.hasNextPage("""{"totalPages":3}""", 1, 50))
        assertFalse(KavitaSource.hasNextPage("""{"totalPages":3}""", 3, 50))
    }

    /** Kavita de pega que siempre deja entrar y contesta con [answers] según el principio de la dirección. */
    private fun kavita(vararg answers: Pair<String, String>): KavitaSource {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                if (path.startsWith("/api/Plugin")) return MockResponse().setBody("""{"token":"jwt"}""").setBodyDelay(100, java.util.concurrent.TimeUnit.MILLISECONDS)
                return answers.firstOrNull { path.startsWith("/api/" + it.first) }?.let { MockResponse().setBody(it.second) } ?: MockResponse().setResponseCode(404)
            }
        }
        return KavitaSource(KavitaConfig("k1", "Kavita", server.url("/").toString(), "key"), OkHttpClient())
    }

    @Test fun `los tomos sin título dicen cuál son, y el tomo 0 es un tomo`() = runTest {
        fun chapter(id: Int, title: String, name: String = "", number: String = "-100000", extra: String = "") =
            """{"id":$id,"title":"$title","titleName":"$name","minNumber":$number,"pages":10,"files":[{"format":1}]$extra}"""
        val source = kavita("Series/volumes" to """[
            {"id":1,"name":"-100000","minNumber":-100000,"chapters":[${chapter(1, "12", number = "12")},${chapter(2, "-100000", "Extra de verano")}]},
            {"id":2,"name":"0","minNumber":0,"chapters":[${chapter(3, "-100000")}]},
            {"id":3,"name":"3","minNumber":3,"chapters":[${chapter(4, "-100000", extra = ""","createdUtc":"2024-01-02T03:04:05.123"""")}]}]""")
        val chapters = source.getChapters(RemoteKey("k1", "1/10"))
        assertEquals(listOf("12", "Extra de verano", "Volumen 0", "Volumen 3"), chapters.map { it.title })
        assertEquals(listOf(null, null, 0f, 3f), chapters.map { it.volume })
        assertEquals(java.time.Instant.parse("2024-01-02T03:04:05.123Z").toEpochMilli(), chapters.last().uploadedAtEpochMs)
        assertEquals(null, "0001-01-01T00:00:00".toEpochMs())
    }

    @Test fun `se sabe desde cuándo tiene cada capítulo su archivo, y con otro las páginas se piden de nuevo`() = runTest {
        suspend fun chapter(file: String): Pair<dev.hondana.core.model.Chapter, String> {
            val source = kavita(
                "Series/volumes" to """[{"id":1,"name":"-100000","minNumber":-100000,"chapters":[{"id":7,"title":"7","minNumber":7,"pages":2,
                    "created":"2026-11-28T21:42:10.5","createdUtc":"2026-11-28T20:42:10.5","files":[{"format":1$file}]}]}]""",
            )
            return source.getChapters(RemoteKey("k1", "1/10")).single().let { it to source.getPages(it).first().url }
        }
        val (before, page) = chapter(""","created":"2026-11-28T21:42:10.5"""")
        val (after, newPage) = chapter(""","created":"2026-12-29T00:33:00"""")
        assertEquals("los archivos vienen en la hora del servidor", java.time.Instant.parse("2026-12-28T23:33:00Z").toEpochMilli(), after.fileSinceEpochMs)
        assertEquals("el capítulo es el mismo de siempre", before.uploadedAtEpochMs, after.uploadedAtEpochMs)
        assertEquals(before.uploadedAtEpochMs, before.fileSinceEpochMs)
        assertFalse(page == newPage)
        assertEquals("si no lo dice, no se inventa", null, chapter("").first.fileSinceEpochMs)
    }

    @Test fun `la página por la que se va es la misma en la web y en la app`() = runTest {
        fun chapter(id: Int, read: Int, format: Int = 1) = """{"id":$id,"title":"$id","minNumber":$id,"pages":20,"pagesRead":$read,"files":[{"format":$format}]}"""
        val source = kavita(
            "Series/volumes" to """[{"id":1,"name":"-100000","minNumber":-100000,"chapters":[${chapter(1, 0)},${chapter(2, 9)},${chapter(3, 20)},${chapter(4, 9, format = 3)}]}]""",
            "Reader/progress" to "true",
        )
        val chapters = source.getChapters(RemoteKey("k1", "1/10"))
        // La web en la página 10 guarda un 9. En un libro el 9 es su archivo, y se queda igual.
        assertEquals(listOf(0 to false, 10 to false, 20 to true, 9 to false), chapters.map { it.lastPageRead to it.isRead })
        suspend fun sent(chapter: dev.hondana.core.model.Chapter, page: Int, completed: Boolean = false): String {
            source.updateProgress(chapter, dev.hondana.core.model.ReadingProgress(chapter.key, page, completed))
            while (true) server.takeRequest().let { if (it.path!!.startsWith("/api/Reader/progress")) return it.body.readUtf8() }
        }
        assertTrue(sent(chapters[1], page = 10).contains("\"pageNum\":9"))
        assertTrue("sin empezar", sent(chapters[1], page = 0).contains("\"pageNum\":0"))
        assertTrue(sent(chapters[1], page = 20, completed = true).contains("\"pageNum\":20"))
        assertTrue(sent(chapters[3], page = 9).contains("\"pageNum\":9"))
    }

    @Test fun `la sinopsis llega sin etiquetas`() = runTest {
        val source = kavita("Series/metadata" to """{"summary":"<p>Un mago &amp; un dragón.</p>"}""", "Series/10" to """{"id":10,"name":"X","libraryId":1}""", "Library" to "[]")
        assertEquals("Un mago & un dragón.", source.getSeriesDetail(RemoteKey("k1", "1/10")).summary)
    }

    @Test fun `muchas peticiones a la vez no se quedan esperando la sesión para siempre`() {
        val source = kavita("Series/volumes" to "[]")
        kotlinx.coroutines.runBlocking {
            kotlinx.coroutines.withTimeout(10_000) {
                (1..12).map { id -> async(kotlinx.coroutines.Dispatchers.IO) { source.getChapters(RemoteKey("k1", "1/$id")) } }.forEach { it.await() }
            }
        }
    }

    @Test fun `la sesión se renueva antes de caducar`() {
        fun token(exp: Long) = "x." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":$exp}""".toByteArray()) + ".y"
        assertTrue(token(1_000).expiresSoon(nowMs = 900_000))
        assertFalse(token(1_000).expiresSoon(nowMs = 0))
        assertFalse("si no se entiende, se usa", "jwt".expiresSoon())
    }
}

package dev.hondana.app

import java.io.File
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.buffer
import okio.source

/** Un Kavita de pega: contesta dentro del propio cliente. Cualquier otra dirección da «sin red». */
class FakeKavita : Interceptor {

    data class Chapter(
        val id: Int,
        /** Sin tomo, como lo guarda Kavita. */
        val volume: Float = LOOSE,
        /** El capítulo de un tomo entero, como lo guarda Kavita. */
        val number: Float = LOOSE,
        val pages: Int = 20,
        val read: Int = 0,
        val title: String = "",
        val pdf: Boolean = false,
        val epub: File? = null,
        val created: String? = null,
    )

    class Series(val id: Int, val name: String, chapters: List<Chapter> = emptyList(), val novel: Boolean = false, val ageRating: Int = 0, val genres: List<String> = emptyList(), val summary: String? = null) {
        val chapters = CopyOnWriteArrayList(chapters)
        val remoteId get() = "${library()}/$id"
        fun library() = if (novel) 2 else 1
    }

    val series = ConcurrentHashMap<Int, Series>()

    @Volatile var offline = false

    /** Código con el que contestar a cada petición («Reader/progress»); 200, lo normal. */
    @Volatile var status: (path: String, request: Request) -> Int = { _, _ -> 200 }

    /** Se llama justo antes de contestar: sirve para tardar o para que pase algo mientras tanto. */
    @Volatile var before: (path: String) -> Unit = { }

    val requests = CopyOnWriteArrayList<String>()

    /** El progreso recibido: capítulo y páginas leídas. */
    val sent = CopyOnWriteArrayList<Pair<Int, Int>>()

    /** Leer en la web de Kavita. */
    fun read(chapterId: Int, pages: Int) {
        val owner = series.values.first { s -> s.chapters.any { it.id == chapterId } }
        val at = owner.chapters.indexOfFirst { it.id == chapterId }
        owner.chapters[at] = owner.chapters[at].copy(read = pages)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (offline || request.url.host != HOST) throw UnknownHostException("sin red en las pruebas")
        val path = request.url.encodedPath.removePrefix("/api/")
        requests += path
        // La respuesta se prepara antes de tardar: así llega con lo que había al pedirla.
        val code = status(path, request)
        val body = if (code == 200) answer(path, request) else "{}".toResponseBody(JSON)
        before(path)
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message(if (code == 200) "OK" else "Error").body(body).build()
    }

    private fun answer(path: String, request: Request): ResponseBody {
        fun param(name: String) = request.url.queryParameter(name)!!.toInt()
        return when {
            path == "Plugin/authenticate" -> """{"username":"yo","token":"t"}""".toResponseBody(JSON)
            path == "Library/libraries" -> """[{"id":1,"name":"Manga","type":0},{"id":2,"name":"Novelas","type":4}]""".toResponseBody(JSON)
            path == "Series/v2" -> buildJsonArray { series.values.sortedBy { it.id }.forEach { addJsonObject { series(it) } } }.toString().toResponseBody(JSON)
            path == "Series/metadata" -> metadata(series.getValue(param("seriesId")))
            path == "Series/volumes" -> volumes(series.getValue(param("seriesId")))
            path == "Reader/progress" -> {
                val json = Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
                val chapter = json.getValue("chapterId").jsonPrimitive.int
                val page = json.getValue("pageNum").jsonPrimitive.int
                sent += chapter to page
                if (series.values.any { s -> s.chapters.any { it.id == chapter } }) read(chapter, page)
                "true".toResponseBody(JSON)
            }
            path == "Download/chapter" -> chapter(param("chapterId")).epub!!.let { it.source().buffer().asResponseBody(null, it.length()) }
            path.startsWith("Series/") -> buildJsonObject { series(series.getValue(path.removePrefix("Series/").toInt())) }.toString().toResponseBody(JSON)
            else -> "".toResponseBody()
        }
    }

    private fun chapter(id: Int) = series.values.flatMap { it.chapters }.first { it.id == id }

    private fun JsonObjectBuilder.series(s: Series) {
        put("id", s.id)
        put("name", s.name)
        put("libraryId", s.library())
        put("pages", s.chapters.sumOf { it.pages })
        put("pagesRead", s.chapters.sumOf { it.read })
        put("format", if (s.novel) 3 else 1)
    }

    private fun metadata(s: Series) = buildJsonObject {
        put("ageRating", s.ageRating)
        s.summary?.let { put("summary", it) }
        putJsonArray("genres") { s.genres.forEach { addJsonObject { put("title", it) } } }
    }.toString().toResponseBody(JSON)

    private fun volumes(s: Series) = buildJsonArray {
        s.chapters.groupBy { it.volume }.toSortedMap().forEach { (number, chapters) ->
            addJsonObject {
                put("id", 1_000 + chapters.first().id)
                put("name", number.toInt().toString())
                put("minNumber", number)
                putJsonArray("chapters") {
                    chapters.forEach { c ->
                        addJsonObject {
                            put("id", c.id)
                            put("minNumber", c.number)
                            put("title", c.title.ifEmpty { c.number.toInt().toString() })
                            put("titleName", c.title)
                            put("pages", c.pages)
                            put("pagesRead", c.read)
                            c.created?.let { put("createdUtc", it) }
                            putJsonArray("files") { addJsonObject { put("format", if (c.pdf) 4 else if (c.epub != null) 3 else 1) } }
                        }
                    }
                }
            }
        }
    }.toString().toResponseBody(JSON)

    companion object {
        const val HOST = "kavita.pruebas"
        const val URL = "https://$HOST"
        const val LOOSE = -100_000f
        private val JSON = "application/json".toMediaType()
    }
}

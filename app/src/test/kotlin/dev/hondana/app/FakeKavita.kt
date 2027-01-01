package dev.hondana.app

import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.util.Date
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
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer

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
        /** El CBZ entero. Sin él, el usuario no tiene permiso para descargar. */
        val archive: ByteArray? = null,
        val created: String? = null,
        /** Cuándo llegó el archivo que tiene ahora, si no es el del principio. */
        val file: String? = null,
    )

    class Series(
        val id: Int, val name: String, chapters: List<Chapter> = emptyList(), val novel: Boolean = false, val ageRating: Int = 0, val genres: List<String> = emptyList(),
        val summary: String? = null,
        /** Cuándo la encontró este Kavita, en su hora. */
        val created: String? = null,
    ) {
        val chapters = CopyOnWriteArrayList(chapters)

        /** Cómo va la obra según Kavita: 0, abierta, que es también lo que pone cuando no lo sabe; 2, terminada; 4, terminada y le faltan. */
        @Volatile var publication: Int? = null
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

    /** Desde qué byte se ha servido cada descarga. */
    val downloads = CopyOnWriteArrayList<Long>()

    /** Corta la conexión tras servir estos bytes de una descarga. */
    @Volatile var cutAfter: Long? = null

    /** La fecha de los archivos: cambia si se sustituyen. */
    @Volatile var fileDate = "Tue, 01 Dec 2026 22:27:10 GMT"

    /** La fecha de las portadas; cambia si se cambian. Sin ella, no la dice. */
    @Volatile var coverDate: Date? = null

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
        if (code == 200 && path == "Download/chapter") return download(request).also { before(path) }
        if (code == 200 && path.startsWith("Image/")) coverDate?.let { date ->
            val headers = Headers.Builder().set("Last-Modified", date).build()
            val same = request.header("If-Modified-Since") == headers["Last-Modified"]
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (same) 304 else 200).message("-").headers(headers).body("".toResponseBody()).build()
        }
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
            path.startsWith("Series/") -> buildJsonObject { series(series.getValue(path.removePrefix("Series/").toInt())) }.toString().toResponseBody(JSON)
            else -> "".toResponseBody()
        }
    }

    /** Como Kavita: el archivo tal cual, y solo lo que falta si se pide así y sigue siendo el mismo. */
    private fun download(request: Request): Response {
        val chapter = chapter(request.url.queryParameter("chapterId")!!.toInt())
        val file = chapter.epub?.readBytes() ?: chapter.archive
        val from = request.header("Range")?.removeSurrounding("bytes=", "-")?.toLong()?.takeIf { request.header("If-Range") == fileDate } ?: 0
        val answer = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("-")
        if (file == null) return answer.code(403).body("{}".toResponseBody(JSON)).build()
        if (from > 0 && from >= file.size) return answer.code(416).body("".toResponseBody()).build()
        downloads += from
        val rest = Buffer().write(file, from.toInt(), file.size - from.toInt())
        val length = rest.size
        val served = cutAfter?.let { limit ->
            object : ForwardingSource(rest) {
                private var left = limit
                override fun read(sink: Buffer, byteCount: Long): Long {
                    if (left == 0L) throw IOException("se ha cortado la conexión")
                    return super.read(sink, minOf(byteCount, left)).also { left -= it }
                }
            }
        } ?: rest
        return answer.code(if (from > 0) 206 else 200).header("Last-Modified", fileDate).body(served.buffer().asResponseBody(null, length)).build()
    }

    private fun chapter(id: Int) = series.values.flatMap { it.chapters }.first { it.id == id }

    private fun JsonObjectBuilder.series(s: Series) {
        put("id", s.id)
        put("name", s.name)
        put("libraryId", s.library())
        put("pages", s.chapters.sumOf { it.pages })
        put("pagesRead", s.chapters.sumOf { it.read })
        put("format", if (s.novel) 3 else 1)
        s.created?.let { put("created", it) }
        // Los ids van en aumento: el mayor dice cuál fue el último en llegar.
        put("lastChapterAddedUtc", "2026-12-01T10:00:00.${s.chapters.maxOfOrNull { it.id } ?: 0}")
    }

    private fun metadata(s: Series) = buildJsonObject {
        put("ageRating", s.ageRating)
        s.publication?.let { put("publicationStatus", it) }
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
                            c.created?.let { put("createdUtc", it); put("created", it) }
                            putJsonArray("files") {
                                addJsonObject {
                                    put("format", if (c.pdf) 4 else if (c.epub != null) 3 else 1)
                                    (c.file ?: c.created)?.let { put("created", it) }
                                }
                            }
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

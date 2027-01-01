package dev.hondana.source.kavita

import dev.hondana.core.model.Chapter
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.Library
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.PageRef
import dev.hondana.core.model.Paged
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingProgress
import dev.hondana.core.model.RemoteKey
import dev.hondana.core.model.Series
import dev.hondana.core.model.SourceType
import dev.hondana.core.model.synopsis
import dev.hondana.core.network.HondanaJson
import dev.hondana.core.network.blockingIo
import dev.hondana.core.network.normalizeBaseUrl
import dev.hondana.source.api.MediaSource
import dev.hondana.source.api.SourceAuthException
import dev.hondana.source.api.SourceCapability
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Base64
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

data class KavitaConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    /** La clave OPDS del usuario (Kavita → Ajustes de usuario → Auth Keys / OPDS). */
    val apiKey: String,
)

/**
 * Fuente Kavita. Claves remotas:
 * - Series: "libraryId/seriesId"
 * - Capítulo: "volumeId/chapterId"
 */
class KavitaSource(
    private val config: KavitaConfig,
    baseClient: OkHttpClient,
) : MediaSource {

    override val id: String = config.id
    override val name: String = config.name
    override val type: SourceType = SourceType.KAVITA
    override val capabilities: Set<SourceCapability> =
        setOf(SourceCapability.DOWNLOAD_FILE, SourceCapability.BOOKS)

    private val baseUrl = normalizeBaseUrl(config.baseUrl)
    private val tokenMutex = Mutex()

    @Volatile
    private var token: String? = null

    /**
     * Cliente sin autenticación JWT, solo para obtener el token. Con su propia cola: en la común caben cinco peticiones por servidor, y si
     * las cinco estuvieran esperando el token, la que lo pide no saldría nunca.
     */
    private val authApi: KavitaApi = retrofit(baseClient.newBuilder().dispatcher(Dispatcher()).build()).create(KavitaApi::class.java)

    private val api: KavitaApi = retrofit(
        baseClient.newBuilder().addInterceptor(AuthInterceptor()).build(),
    ).create(KavitaApi::class.java)

    private fun retrofit(client: OkHttpClient) = Retrofit.Builder()
        .baseUrl("$baseUrl/")
        .client(client)
        .addConverterFactory(HondanaJson.asConverterFactory("application/json".toMediaType()))
        .build()

    private suspend fun ensureToken(forceRefresh: Boolean = false): String = tokenMutex.withLock {
        token?.takeUnless { forceRefresh || it.expiresSoon() }?.let { return it }
        try {
            authApi.authenticate(config.apiKey, PLUGIN_NAME).token.also { token = it }
        } catch (e: HttpException) {
            if (e.code() == 401 || e.code() == 400) {
                throw SourceAuthException("API key de Kavita no válida", e)
            }
            throw e
        }
    }

    private inner class AuthInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val current = blockingIo { ensureToken() }
            val response = chain.proceed(chain.request().withBearer(current))
            if (response.code != 401) return response
            response.close()
            val refreshed = blockingIo { ensureToken(forceRefresh = true) }
            return chain.proceed(chain.request().withBearer(refreshed))
        }

        private fun okhttp3.Request.withBearer(t: String) =
            newBuilder().header("Authorization", "Bearer $t").build()
    }

    override suspend fun ping(): Result<Unit> = runCatching {
        ensureToken(forceRefresh = true)
        api.libraries()
        Unit
    }

    @Volatile
    private var librariesCache: List<Library>? = null

    override suspend fun getLibraries(): List<Library> = librariesCache ?: api.libraries().map {
        Library(
            key = RemoteKey(id, it.id.toString()),
            name = it.name,
            kind = libraryKind(it.type),
        )
    }.also { librariesCache = it }

    override suspend fun getSeries(library: Library?, page: Int, query: String?): Paged<Series> {
        val statements = buildList {
            if (library != null) {
                add(KavitaFilterStatementDto(KavitaComparison.EQUAL, KavitaFilterField.LIBRARIES, library.key.remoteId))
            }
            if (!query.isNullOrBlank()) {
                add(KavitaFilterStatementDto(KavitaComparison.MATCHES, KavitaFilterField.SERIES_NAME, query))
            }
        }
        val response = api.series(page, PAGE_SIZE, KavitaFilterV2Dto(statements = statements))
        if (!response.isSuccessful) throw HttpException(response)
        val kindByLibrary = getLibraries().associate { it.key.remoteId.toInt() to it.kind }
        val items = response.body().orEmpty().map { it.toSeries(kindByLibrary[it.libraryId]) }
        return Paged(items, hasNextPage = hasNextPage(response.headers()["Pagination"], page, items.size))
    }

    override suspend fun getSeriesDetail(key: RemoteKey): Series {
        val (_, seriesId) = key.split()
        val dto = api.seriesById(seriesId)
        val meta = api.metadata(seriesId)
        val kind = getLibraries().firstOrNull { it.key.remoteId == dto.libraryId.toString() }?.kind
        return dto.toSeries(kind).copy(
            summary = meta.summary?.synopsis(),
            authors = meta.writers.map { it.name },
            genres = meta.genres.map { it.title } + listOfNotNull("+18".takeIf { meta.ageRating >= ADULTS_ONLY }),
            status = when (meta.publicationStatus) {
                0 -> PublicationStatus.ONGOING
                1 -> PublicationStatus.HIATUS
                2 -> PublicationStatus.COMPLETED
                3 -> PublicationStatus.CANCELLED
                4 -> PublicationStatus.ENDED
                else -> PublicationStatus.UNKNOWN
            },
            externalLinks = meta.webLinks?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
        )
    }

    override suspend fun getChapters(seriesKey: RemoteKey): List<Chapter> {
        val (_, seriesId) = seriesKey.split()
        return api.volumes(seriesId).flatMap { volume ->
            volume.chapters.map { ch ->
                val format = when (ch.files.firstOrNull()?.format) {
                    3 -> ChapterFormat.EPUB
                    4 -> ChapterFormat.PDF
                    else -> ChapterFormat.IMAGES
                }
                Chapter(
                    key = RemoteKey(id, "${volume.id}/${ch.id}"),
                    seriesKey = seriesKey,
                    // Un tomo entero no lleva título propio: Kavita pone su número interno, que no dice nada.
                    title = listOf(ch.titleName, ch.title).firstOrNull { it.isTitle() }
                        ?: volume.minNumber.takeIf { it in 0f..<SPECIALS }?.let { "Volumen ${volume.name?.takeIf { name -> name.isTitle() } ?: it.toString().removeSuffix(".0")}" }
                        ?: listOf(ch.range, volume.name).firstOrNull { it.isTitle() }
                        ?: "Capítulo ${ch.minNumber.toString().removeSuffix(".0")}".takeIf { ch.minNumber >= 0f }
                        ?: "Sin título",
                    number = ch.minNumber,
                    volume = volume.minNumber.takeIf { it >= 0f },
                    pageCount = ch.pages,
                    isRead = ch.pages > 0 && ch.pagesRead >= ch.pages,
                    lastPageRead = toPagesRead(ch.pagesRead, ch.pages, format),
                    format = format,
                    uploadedAtEpochMs = ch.createdUtc?.toEpochMs(),
                    fileSinceEpochMs = ch.fileSince(),
                )
            }
        }
    }

    override suspend fun getPages(chapter: Chapter): List<PageRef> {
        val (_, chapterId) = chapter.key.split()
        val count = chapter.pageCount ?: 0
        return (0 until count).map { page ->
            PageRef(
                index = page,
                url = "$baseUrl/api/Reader/image".toHttpUrl().newBuilder()
                    .addQueryParameter("chapterId", chapterId.toString())
                    .addQueryParameter("page", page.toString())
                    // Kavita no lo mira: es para que, al sustituir el archivo, no salgan las páginas guardadas del anterior.
                    .apply { chapter.fileSinceEpochMs?.let { addQueryParameter("v", "$it-$count") } }
                    .addQueryParameter("apiKey", config.apiKey)
                    .addQueryParameter("extractPdf", "true")
                    .build().toString(),
            )
        }
    }

    override suspend fun getDownload(chapter: Chapter): PageRef {
        val (_, chapterId) = chapter.key.split()
        return PageRef(
            index = 0,
            url = "$baseUrl/api/Download/chapter?chapterId=$chapterId",
            headers = mapOf("Authorization" to "Bearer ${ensureToken()}"),
        )
    }

    override suspend fun getProgress(chapter: Chapter): ReadingProgress {
        val (_, chapterId) = chapter.key.split()
        val dto = api.getProgress(chapterId)
        return ReadingProgress(
            chapterKey = chapter.key,
            page = toPagesRead(dto.pageNum, chapter.pageCount ?: 0, chapter.format),
            completed = chapter.pageCount?.let { dto.pageNum >= it } ?: false,
            locator = dto.bookScrollId,
        )
    }

    override suspend fun updateProgress(chapter: Chapter, progress: ReadingProgress) {
        val (volumeId, chapterId) = chapter.key.split()
        val (libraryId, seriesId) = chapter.seriesKey.split()
        val page = when {
            progress.completed -> chapter.pageCount ?: progress.page
            chapter.format == ChapterFormat.EPUB -> progress.page
            else -> (progress.page - 1).coerceAtLeast(0)
        }
        val response = api.saveProgress(
            KavitaProgressDto(
                volumeId = volumeId,
                chapterId = chapterId,
                pageNum = page,
                seriesId = seriesId,
                libraryId = libraryId,
                bookScrollId = progress.locator,
            ),
        )
        if (!response.isSuccessful) throw HttpException(response)
    }

    /** Sin API key: esta dirección se guarda y viaja en las copias (ver [authorizeImageUrl]). */
    fun coverUrl(seriesId: Int): String = "$baseUrl/api/Image/series-cover?seriesId=$seriesId"

    override fun volumeCoverUrl(chapterKey: RemoteKey): String {
        val (volumeId) = chapterKey.split()
        return "$baseUrl/api/Image/volume-cover?volumeId=$volumeId"
    }

    override fun chapterCoverUrl(chapterKey: RemoteKey): String {
        val (_, chapterId) = chapterKey.split()
        return "$baseUrl/api/Image/chapter-cover?chapterId=$chapterId"
    }

    override fun authorizeImageUrl(url: String): String {
        if (!url.startsWith("$baseUrl/api/Image/")) return url
        return url.toHttpUrl().newBuilder().setQueryParameter("apiKey", config.apiKey).build().toString()
    }

    /**
     * Kavita guarda la página que se está viendo, contando desde 0, y al terminar, el total. En la app son páginas leídas, desde 1. En los
     * libros no hay páginas sino archivos, y las dos cuentan igual.
     */
    private fun toPagesRead(pageNum: Int, pages: Int, format: ChapterFormat): Int =
        if (format == ChapterFormat.EPUB || pageNum <= 0 || pageNum >= pages) pageNum else pageNum + 1

    private fun KavitaSeriesDto.toSeries(kind: MediaKind?): Series = Series(
        key = RemoteKey(this@KavitaSource.id, "$libraryId/$id"),
        title = name,
        kind = kind ?: if (format == 3) MediaKind.LIGHT_NOVEL else MediaKind.MANGA,
        coverUrl = coverUrl(id),
        unreadCount = null,
        // Un capítulo nuevo, uno que se quita y lo que se lee en la web.
        revision = lastChapterAddedUtc?.let { "$it/$pages/$pagesRead" },
        // Un Kavita instalado de cero vuelve a numerar desde el 1, pero no encuentra cada serie en el mismo momento que el de antes.
        identity = created?.toEpochMs()?.let { "${it / 1_000}" },
    )

    companion object {
        /** Desde aquí es solo para adultos; «R18+» (12) lo llevan también series violentas. */
        const val ADULTS_ONLY = 13
        const val PLUGIN_NAME = "Hondana"
        private const val PAGE_SIZE = 50

        internal fun libraryKind(type: Int): MediaKind =
            if (type == 2 || type == 4) MediaKind.LIGHT_NOVEL else MediaKind.MANGA

        /** Cabecera "Pagination": {"currentPage":1,"itemsPerPage":50,"totalItems":120,"totalPages":3}. */
        internal fun hasNextPage(header: String?, page: Int, received: Int): Boolean {
            if (header == null) return received >= PAGE_SIZE
            return runCatching {
                val obj = Json.parseToJsonElement(header).jsonObject
                page < obj.getValue("totalPages").jsonPrimitive.int
            }.getOrDefault(received >= PAGE_SIZE)
        }
    }
}

/** Números que Kavita usa por dentro: -100000, sin tomo o sin capítulo; 100000, los especiales. */
private const val SPECIALS = 100_000f

/**
 * Cuándo llegó el archivo que tiene ahora el capítulo. De los archivos Kavita solo dice la hora del servidor; cuánto se lleva con la UTC se sabe
 * por el capítulo, que viene en las dos.
 */
private fun KavitaChapterDto.fileSince(): Long? {
    val file = files.mapNotNull { it.created?.toEpochMs() }.maxOrNull() ?: return null
    return file - (created?.toEpochMs() ?: return null) + (createdUtc?.toEpochMs() ?: return null)
}

private fun String?.isTitle(): Boolean = !isNullOrBlank() && trim().removePrefix("-") != "100000"

/** Kavita da las fechas en UTC, con o sin la Z. La que no tiene es la del año 1. */
internal fun String.toEpochMs(): Long? = runCatching { LocalDateTime.parse(removeSuffix("Z")).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()?.takeIf { it > 0 }

/** La sesión (un JWT) dice cuándo caduca: se renueva antes, para no empezar una descarga con ella caducada. */
internal fun String.expiresSoon(nowMs: Long = System.currentTimeMillis()): Boolean = runCatching {
    val payload = String(Base64.getUrlDecoder().decode(split('.')[1]))
    Json.parseToJsonElement(payload).jsonObject.getValue("exp").jsonPrimitive.long * 1_000 - nowMs < 5 * 60_000L
}.getOrDefault(false)

private fun RemoteKey.split(): Pair<Int, Int> {
    val parts = remoteId.split('/')
    require(parts.size == 2) { "Clave Kavita inválida: $remoteId" }
    return parts[0].toInt() to parts[1].toInt()
}

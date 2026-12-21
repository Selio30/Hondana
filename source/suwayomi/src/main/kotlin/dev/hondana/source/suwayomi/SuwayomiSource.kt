package dev.hondana.source.suwayomi

import dev.hondana.core.model.Chapter
import dev.hondana.core.model.Library
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.PageRef
import dev.hondana.core.model.Paged
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingProgress
import dev.hondana.core.model.RemoteKey
import dev.hondana.core.model.Series
import dev.hondana.core.model.SourceType
import dev.hondana.core.network.HondanaJson
import dev.hondana.core.network.normalizeBaseUrl
import dev.hondana.source.api.MediaSource
import dev.hondana.source.api.SourceAuthException
import dev.hondana.source.api.SourceCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Modo de autenticación del servidor (server.authMode). */
enum class SuwayomiAuth {
    NONE,
    BASIC_AUTH,
    /** SIMPLE_LOGIN / UI_LOGIN: mutación `login` → JWT (accessToken + refreshToken). */
    LOGIN,
}

data class SuwayomiConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String = "",
    val password: String = "",
    val auth: SuwayomiAuth = if (username.isBlank()) SuwayomiAuth.NONE else SuwayomiAuth.LOGIN,
)

/**
 * Fuente Suwayomi-server mediante su API GraphQL (/api/graphql).
 * Claves remotas: categoría = categoryId, serie = mangaId, capítulo = chapterId.
 */
class SuwayomiSource(
    private val config: SuwayomiConfig,
    baseClient: OkHttpClient,
) : MediaSource {

    override val id: String = config.id
    override val name: String = config.name
    override val type: SourceType = SourceType.SUWAYOMI
    override val capabilities: Set<SourceCapability> =
        setOf(SourceCapability.SERVER_DOWNLOADS, SourceCapability.FETCH_UPDATES)

    private val baseUrl = normalizeBaseUrl(config.baseUrl)
    private val basicHeader: String? = config.username.takeIf { config.auth == SuwayomiAuth.BASIC_AUTH && it.isNotBlank() }
        ?.let { Credentials.basic(it, config.password) }

    /** Cliente sin autenticación, para la mutación de login. */
    private val anonClient: OkHttpClient = baseClient

    private val tokenMutex = Mutex()

    @Volatile private var accessToken: String? = null
    @Volatile private var refreshToken: String? = null

    private val client: OkHttpClient = baseClient.newBuilder()
        .addInterceptor { chain ->
            val req = chain.request()
            chain.proceed(currentAuthHeader()?.let { req.newBuilder().header("Authorization", it).build() } ?: req)
        }
        .build()

    private fun currentAuthHeader(): String? = when (config.auth) {
        SuwayomiAuth.NONE -> null
        SuwayomiAuth.BASIC_AUTH -> basicHeader
        SuwayomiAuth.LOGIN -> accessToken?.let { "Bearer $it" }
    }

    override fun imageHeaders(): Map<String, String> =
        currentAuthHeader()?.let { mapOf("Authorization" to it) }.orEmpty()

    /** Obtiene o renueva el JWT en modo LOGIN. */
    private suspend fun ensureLogin(force: Boolean) {
        if (config.auth != SuwayomiAuth.LOGIN) return
        tokenMutex.withLock {
            if (!force && accessToken != null) return
            val refresh = refreshToken
            if (force && refresh != null) {
                val renewed = runCatching {
                    execute(anonClient, Queries.REFRESH, buildJsonObject { put("refreshToken", refresh) }, RefreshData.serializer())
                }.getOrNull()
                if (renewed != null) {
                    accessToken = renewed.refreshToken.accessToken
                    return
                }
            }
            val login = runCatching {
                execute(
                    anonClient,
                    Queries.LOGIN,
                    buildJsonObject {
                        put("username", config.username)
                        put("password", config.password)
                    },
                    LoginData.serializer(),
                )
            }.getOrElse { throw SourceAuthException("Usuario o contraseña de Suwayomi incorrectos", it) }
            accessToken = login.login.accessToken
            refreshToken = login.login.refreshToken
        }
    }

    override suspend fun ping(): Result<Unit> = runCatching { getLibraries(); Unit }

    override suspend fun getLibraries(): List<Library> =
        query(Queries.CATEGORIES, JsonObject(emptyMap()), CategoriesData.serializer())
            .categories.nodes.map { Library(RemoteKey(id, it.id.toString()), it.name, MediaKind.MANGA) }

    override suspend fun getSeries(library: Library?, page: Int, query: String?): Paged<Series> {
        val vars = buildJsonObject {
            put("offset", (page - 1) * PAGE_SIZE)
            put("first", PAGE_SIZE)
            put("query", query.orEmpty())
            library?.let { put("categoryId", it.key.remoteId.toInt()) }
        }
        val data = query(
            if (library != null) Queries.LIBRARY_BY_CATEGORY else Queries.LIBRARY,
            vars,
            MangasData.serializer(),
        )
        return Paged(data.mangas.nodes.map { it.toSeries() }, data.mangas.pageInfo.hasNextPage)
    }

    override suspend fun getSeriesDetail(key: RemoteKey): Series {
        val data = query(Queries.MANGA, buildJsonObject { put("id", key.remoteId.toInt()) }, MangaData.serializer())
        val m = data.manga
        val links = buildList {
            m.realUrl?.let(::add)
            m.trackRecords?.nodes?.filter { it.trackerId == MAL_TRACKER_ID }
                ?.forEach { add("https://myanimelist.net/manga/${it.remoteId}") }
        }
        return m.toSeries().copy(externalLinks = links)
    }

    override suspend fun getChapters(seriesKey: RemoteKey): List<Chapter> {
        val data = query(
            Queries.CHAPTERS,
            buildJsonObject { put("mangaId", seriesKey.remoteId.toInt()) },
            ChaptersData.serializer(),
        )
        return data.chapters.nodes.map {
            Chapter(
                key = RemoteKey(id, it.id.toString()),
                seriesKey = seriesKey,
                title = it.name,
                number = it.chapterNumber,
                pageCount = it.pageCount.takeIf { c -> c > 0 },
                isRead = it.isRead,
                // Suwayomi guarda el índice (base 0) de la última página vista.
                lastPageRead = if (it.isRead) it.pageCount else if (it.lastPageRead > 0) it.lastPageRead + 1 else 0,
                uploadedAtEpochMs = it.uploadDate.toLongOrNull(),
            )
        }
    }

    override suspend fun getPages(chapter: Chapter): List<PageRef> {
        val data = query(
            Queries.FETCH_PAGES,
            buildJsonObject { put("chapterId", chapter.key.remoteId.toInt()) },
            FetchPagesData.serializer(),
        )
        return data.fetchChapterPages.pages.mapIndexed { i, path ->
            PageRef(i, absolute(path), imageHeaders())
        }
    }

    override suspend fun getProgress(chapter: Chapter): ReadingProgress =
        getChapters(chapter.seriesKey).first { it.key == chapter.key }.let {
            ReadingProgress(chapter.key, it.lastPageRead, it.isRead)
        }

    override suspend fun updateProgress(chapter: Chapter, progress: ReadingProgress) {
        query(
            Queries.UPDATE_CHAPTER,
            buildJsonObject {
                put("id", chapter.key.remoteId.toInt())
                put("isRead", progress.completed)
                put("lastPageRead", (progress.page - 1).coerceAtLeast(0))
            },
            JsonElement.serializer(),
        )
    }

    /** Pide al servidor que descargue capítulos (los guarda Suwayomi, no el móvil). */
    suspend fun enqueueServerDownload(chapters: List<Chapter>) {
        query(
            Queries.ENQUEUE_DOWNLOADS,
            buildJsonObject {
                put("ids", kotlinx.serialization.json.JsonArray(chapters.map { kotlinx.serialization.json.JsonPrimitive(it.key.remoteId.toInt()) }))
            },
            JsonElement.serializer(),
        )
    }

    private fun absolute(path: String): String =
        if (path.startsWith("http")) path else "$baseUrl/${path.trimStart('/')}"

    private fun SuwayomiMangaDto.toSeries() = Series(
        key = RemoteKey(this@SuwayomiSource.id, id.toString()),
        title = title,
        kind = MediaKind.MANGA,
        coverUrl = thumbnailUrl?.let(::absolute),
        summary = description,
        authors = listOfNotNull(author, artist).distinct(),
        genres = genre,
        status = when (status) {
            "ONGOING" -> PublicationStatus.ONGOING
            "COMPLETED", "PUBLISHING_FINISHED" -> PublicationStatus.COMPLETED
            "ON_HIATUS" -> PublicationStatus.HIATUS
            "CANCELLED" -> PublicationStatus.CANCELLED
            else -> PublicationStatus.UNKNOWN
        },
        unreadCount = unreadCount,
    )

    private suspend fun <T> query(query: String, variables: JsonObject, serializer: KSerializer<T>): T {
        ensureLogin(force = false)
        return try {
            execute(client, query, variables, serializer)
        } catch (e: SourceAuthException) {
            if (config.auth != SuwayomiAuth.LOGIN) throw e
            ensureLogin(force = true)
            execute(client, query, variables, serializer)
        }
    }

    private suspend fun <T> execute(
        http: OkHttpClient,
        query: String,
        variables: JsonObject,
        serializer: KSerializer<T>,
    ): T =
        withContext(Dispatchers.IO) {
            val body = HondanaJson.encodeToString(GraphQlRequest.serializer(), GraphQlRequest(query, variables))
            val request = Request.Builder()
                .url("$baseUrl/api/graphql")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(request).execute().use { response ->
                if (response.code == 401) throw SourceAuthException("Credenciales de Suwayomi no válidas")
                if (!response.isSuccessful) throw IOException("Suwayomi HTTP ${response.code}")
                val parsed = HondanaJson.decodeFromString(
                    GraphQlResponse.serializer(serializer),
                    response.body!!.string(),
                )
                parsed.errors?.takeIf { it.isNotEmpty() }?.let { errors ->
                    if (errors.any { it.message.contains("Unauthorized", ignoreCase = true) }) {
                        throw SourceAuthException("Suwayomi: no autorizado")
                    }
                    throw IOException("Suwayomi GraphQL: ${errors.joinToString { it.message }}")
                }
                parsed.data ?: throw IOException("Suwayomi GraphQL: respuesta vacía")
            }
        }

    companion object {
        private const val PAGE_SIZE = 50
        /** Id del tracker de MyAnimeList dentro de Suwayomi. */
        const val MAL_TRACKER_ID = 1
    }
}

@Serializable
internal data class GraphQlRequest(val query: String, val variables: JsonObject)

@Serializable
internal data class GraphQlResponse<T>(val data: T? = null, val errors: List<GraphQlError>? = null)

@Serializable
internal data class GraphQlError(val message: String)

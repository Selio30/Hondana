package dev.hondana.tracker.anilist

import dev.hondana.core.network.HondanaJson
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.Tracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Token de AniList (concesión implícita: dura un año y no se renueva). */
interface AniListTokenStore {
    suspend fun load(): String?
    suspend fun save(token: String?)
}

class AniListNotLoggedInException : IOException("No has iniciado sesión en AniList")

/**
 * AniList por su API GraphQL (https://graphql.anilist.co).
 *
 * - Las novelas ligeras están en el tipo MANGA con formato NOVEL, igual que en MAL.
 * - La nota se lee y escribe en escala 0–100 (`scoreRaw`), independiente del formato que el
 *   usuario tenga configurado en AniList; en Hondana es 0–10.
 */
class AniListTracker(
    private val tokenStore: AniListTokenStore,
    private val client: OkHttpClient,
    private val endpoint: String = ENDPOINT,
) : Tracker {

    override val id: String = ID
    override val name: String = "AniList"

    override suspend fun isLoggedIn(): Boolean = tokenStore.load() != null

    override suspend fun logout() = tokenStore.save(null)

    /** Guarda el token recibido en `hondana://anilist-auth#access_token=…`. */
    suspend fun completeLogin(accessToken: String) = tokenStore.save(accessToken)

    override suspend fun search(query: String): List<TrackSearchResult> {
        val data = graphql(SEARCH, buildJsonObject { put("q", query.take(MAX_QUERY)) }, auth = false)
        return data["Page"]!!.jsonObject["media"]!!.jsonArray.map { m ->
            val o = m.jsonObject
            TrackSearchResult(
                remoteId = o.int("id")!!.toLong(),
                title = o.title(),
                mediaType = o.string("format")?.lowercase(),
                coverUrl = o["coverImage"]?.obj()?.string("medium"),
                totalChapters = o.int("chapters")?.takeIf { it > 0 },
                totalVolumes = o.int("volumes")?.takeIf { it > 0 },
                startYear = o["startDate"]?.obj()?.int("year"),
            )
        }
    }

    override suspend fun getEntry(remoteId: Long): TrackEntry {
        val media = graphql(ENTRY, buildJsonObject { put("id", remoteId) })["Media"]!!.jsonObject
        val list = media["mediaListEntry"]?.obj()
        return TrackEntry(
            remoteId = remoteId,
            title = media.title(),
            status = list?.string("status").toTrackStatus(),
            chaptersRead = list?.int("progress") ?: 0,
            volumesRead = list?.int("progressVolumes") ?: 0,
            score = ((list?.int("score") ?: 0) + 5) / 10,
            totalChapters = media.int("chapters")?.takeIf { it > 0 },
            totalVolumes = media.int("volumes")?.takeIf { it > 0 },
            startDate = list?.get("startedAt")?.obj()?.fuzzyDate(),
            finishDate = list?.get("completedAt")?.obj()?.fuzzyDate(),
        )
    }

    override suspend fun update(entry: TrackEntry, force: Boolean): TrackEntry {
        val toSend = if (force) entry else {
            val remote = getEntry(entry.remoteId)
            entry.copy(
                chaptersRead = maxOf(entry.chaptersRead, remote.chaptersRead),
                volumesRead = maxOf(entry.volumesRead, remote.volumesRead),
            )
        }
        val status = requireNotNull(toSend.status.toAniList()) { "Usa logout/delete para quitar de la lista" }
        val vars = buildJsonObject {
            put("mediaId", toSend.remoteId)
            put("status", status)
            put("progress", toSend.chaptersRead)
            put("progressVolumes", toSend.volumesRead)
            put("scoreRaw", toSend.score.coerceIn(0, 10) * 10)
            put("startedAt", fuzzyDateInput(toSend.startDate))
            put("completedAt", fuzzyDateInput(toSend.finishDate))
        }
        val saved = graphql(SAVE, vars)["SaveMediaListEntry"]!!.jsonObject
        return toSend.copy(
            status = saved.string("status").toTrackStatus(),
            chaptersRead = saved.int("progress") ?: toSend.chaptersRead,
            volumesRead = saved.int("progressVolumes") ?: toSend.volumesRead,
            score = ((saved.int("score") ?: 0) + 5) / 10,
        )
    }

    private suspend fun graphql(query: String, variables: JsonObject, auth: Boolean = true): JsonObject = withContext(Dispatchers.IO) {
        val token = if (auth) tokenStore.load() ?: throw AniListNotLoggedInException() else tokenStore.load()
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString().toRequestBody(JSON)
        val request = Request.Builder().url(endpoint.toHttpUrl()).post(body)
            .header("Accept", "application/json")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 401) {
                tokenStore.save(null) // token caducado o revocado: hay que volver a entrar
                throw AniListNotLoggedInException()
            }
            val json = HondanaJson.parseToJsonElement(response.body.string()).jsonObject
            val errors = json["errors"]?.takeIf { it !is JsonNull }?.jsonArray
            if (!response.isSuccessful || !errors.isNullOrEmpty()) {
                val msg = errors?.firstOrNull()?.obj()?.string("message") ?: "HTTP ${response.code}"
                throw IOException("AniList: $msg")
            }
            json["data"]!!.jsonObject
        }
    }

    companion object {
        const val ID = "anilist"
        const val ENDPOINT = "https://graphql.anilist.co"
        private const val MAX_QUERY = 100
        private val JSON = "application/json".toMediaType()

        /** URL para iniciar sesión (concesión implícita; la redirección configurada en AniList es hondana://anilist-auth). */
        fun authorizeUrl(clientId: String): String =
            "https://anilist.co/api/v2/oauth/authorize?client_id=$clientId&response_type=token"

        private const val SEARCH = """
            query (${'$'}q: String) {
              Page(perPage: 20) {
                media(search: ${'$'}q, type: MANGA) {
                  id format chapters volumes
                  title { userPreferred romaji english }
                  coverImage { medium }
                  startDate { year }
                }
              }
            }"""

        private const val ENTRY = """
            query (${'$'}id: Int) {
              Media(id: ${'$'}id, type: MANGA) {
                id chapters volumes
                title { userPreferred romaji english }
                mediaListEntry {
                  status progress progressVolumes
                  score(format: POINT_100)
                  startedAt { year month day }
                  completedAt { year month day }
                }
              }
            }"""

        private const val SAVE = """
            mutation (${'$'}mediaId: Int, ${'$'}status: MediaListStatus, ${'$'}progress: Int, ${'$'}progressVolumes: Int,
                      ${'$'}scoreRaw: Int, ${'$'}startedAt: FuzzyDateInput, ${'$'}completedAt: FuzzyDateInput) {
              SaveMediaListEntry(mediaId: ${'$'}mediaId, status: ${'$'}status, progress: ${'$'}progress,
                                 progressVolumes: ${'$'}progressVolumes, scoreRaw: ${'$'}scoreRaw,
                                 startedAt: ${'$'}startedAt, completedAt: ${'$'}completedAt) {
                status progress progressVolumes
                score(format: POINT_100)
              }
            }"""

        internal fun String?.toTrackStatus(): TrackStatus = when (this) {
            "CURRENT", "REPEATING" -> TrackStatus.READING
            "COMPLETED" -> TrackStatus.COMPLETED
            "PAUSED" -> TrackStatus.ON_HOLD
            "DROPPED" -> TrackStatus.DROPPED
            "PLANNING" -> TrackStatus.PLAN_TO_READ
            else -> TrackStatus.NOT_IN_LIST
        }

        internal fun TrackStatus.toAniList(): String? = when (this) {
            TrackStatus.READING -> "CURRENT"
            TrackStatus.COMPLETED -> "COMPLETED"
            TrackStatus.ON_HOLD -> "PAUSED"
            TrackStatus.DROPPED -> "DROPPED"
            TrackStatus.PLAN_TO_READ -> "PLANNING"
            TrackStatus.NOT_IN_LIST -> null
        }

        /** "2024-03-07" ↔ { year, month, day } (AniList admite fechas parciales). */
        internal fun JsonObject.fuzzyDate(): String? {
            val y = int("year") ?: return null
            val m = int("month")
            val d = int("day")
            return buildString {
                append("%04d".format(y))
                if (m != null) append("-%02d".format(m))
                if (m != null && d != null) append("-%02d".format(d))
            }
        }

        internal fun fuzzyDateInput(date: String?): JsonElement {
            val parts = date?.split('-')?.mapNotNull { it.toIntOrNull() }.orEmpty()
            if (parts.isEmpty()) return JsonNull
            return buildJsonObject {
                put("year", parts[0])
                parts.getOrNull(1)?.let { put("month", it) }
                parts.getOrNull(2)?.let { put("day", it) }
            }
        }

        private fun JsonElement.obj(): JsonObject? = this as? JsonObject
        private fun JsonObject.string(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.int(key: String): Int? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull
        private fun JsonObject.title(): String = this["title"]?.obj()?.let { t ->
            t.string("userPreferred") ?: t.string("english") ?: t.string("romaji")
        } ?: "Sin título"
    }
}

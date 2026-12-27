package dev.hondana.tracker.mangaupdates

import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.Tracker
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import java.io.IOException
import kotlin.math.roundToInt

/** La sesión de MangaUpdates. La contraseña no se guarda: solo se usa para pedirla. */
interface MangaUpdatesTokenStore {
    suspend fun load(): String?
    suspend fun save(token: String?)
}

class MangaUpdatesNotLoggedInException : IOException("No has iniciado sesión en MangaUpdates")

/**
 * MangaUpdates por su API (https://api.mangaupdates.com). Conoce obras que no están en MyAnimeList ni en AniList, también dōjinshi.
 *
 * - El estado es la lista en la que está la serie. Las listas propias del usuario se respetan: si ya está en una, no se mueve al leer.
 * - No tiene fechas de inicio y fin.
 * - De cuántos capítulos es una obra no se sabe: el número que da es el de los traducidos (145 en Haikyu!!, que tiene 402). Los tomos sí.
 */
class MangaUpdatesTracker(
    private val tokenStore: MangaUpdatesTokenStore,
    client: OkHttpClient,
    /** Su norma pide que la app se identifique. */
    userAgent: String = "Hondana",
    baseUrl: String = BASE_URL,
    waitMs: Long = 6_000,
) : Tracker {

    private val api = MangaUpdatesApi(client, baseUrl, userAgent, waitMs)

    override val id: String = ID
    override val name: String = "MangaUpdates"

    override suspend fun isLoggedIn(): Boolean = tokenStore.load() != null

    override suspend fun logout() = tokenStore.save(null)

    suspend fun login(user: String, password: String) {
        val body = buildJsonObject { put("username", user.trim()); put("password", password) }
        val answer = try {
            api.call("PUT", "account/login", body)
        } catch (_: MangaUpdatesNotLoggedInException) {
            throw IOException("Usuario o contraseña incorrectos")
        }
        tokenStore.save(answer?.obj("context")?.string("session_token") ?: throw IOException(answer?.string("reason") ?: "MangaUpdates no ha abierto la sesión"))
    }

    override suspend fun search(query: String): List<TrackSearchResult> {
        val body = buildJsonObject {
            put("search", query.take(MAX_QUERY))
            put("perpage", 20)
            put("filter_types", buildJsonArray { add(JsonPrimitive("Drama CD")); add(JsonPrimitive("Artbook")) })
        }
        return (api.call("POST", "series/search", body)?.get("results") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.obj("record")?.toResult() }
    }

    override suspend fun find(remoteId: Long): TrackSearchResult? = api.call("GET", "series/$remoteId")?.toResult()

    override suspend fun getEntry(remoteId: Long): TrackEntry? {
        val token = token()
        val series = api.call("GET", "series/$remoteId") ?: return null
        val item = signedIn { api.call("GET", "lists/series/$remoteId", token = token) }
        val rating = signedIn { api.call("GET", "series/$remoteId/rating", token = token) }?.double("rating")?.times(10)?.roundToInt() ?: 0
        val read = item?.obj("status")
        return TrackEntry(
            remoteId = remoteId,
            title = series.title(),
            status = item?.trackStatus() ?: TrackStatus.NOT_IN_LIST,
            chaptersRead = read?.int("chapter") ?: 0,
            volumesRead = read?.int("volume") ?: 0,
            score = rating.outOfTen(),
            totalChapters = null,
            totalVolumes = series.volumes(),
            exactScore = rating,
        )
    }

    override suspend fun update(entry: TrackEntry, force: Boolean): TrackEntry {
        val token = token()
        require(entry.status != TrackStatus.NOT_IN_LIST) { "Usa logout/delete para quitar de la lista" }
        suspend fun item() = signedIn { api.call("GET", "lists/series/${entry.remoteId}", token = token) }
        val current = item()
        val before = current?.obj("status")
        val toSend = if (force) entry else entry.copy(
            chaptersRead = maxOf(entry.chaptersRead, before?.int("chapter") ?: 0),
            volumesRead = maxOf(entry.volumesRead, before?.int("volume") ?: 0),
        )
        val list = current?.takeIf { it.trackStatus() == toSend.status }?.int("list_id") ?: toSend.status.toList()
        /** Al cambiarla ([known]: por dónde dice que va) solo se envía lo que cambia: si se le repite que van 0 tomos, pone 1. */
        fun body(known: JsonObject?, adding: Boolean = false) = buildJsonArray {
            addJsonObject {
                putJsonObject("series") { put("id", toSend.remoteId) }
                put("list_id", list)
                val position = buildJsonObject {
                    if (adding || (known?.int("chapter") ?: 0) != toSend.chaptersRead) put("chapter", toSend.chaptersRead)
                    if (adding || (known?.int("volume") ?: 0) != toSend.volumesRead) put("volume", toSend.volumesRead)
                }
                if (position.isNotEmpty()) put("status", position)
            }
        }
        signedIn { api.call("POST", if (current == null) "lists/series" else "lists/series/update", body(before, adding = current == null), token) }
        // Al añadirla a una lista puede no hacer caso de por dónde se va: se mira y, si hace falta, se dice aparte.
        if (current == null && (toSend.chaptersRead > 0 || toSend.volumesRead > 0)) {
            val added = item()?.obj("status")
            if ((added?.int("chapter") ?: 0) != toSend.chaptersRead || (added?.int("volume") ?: 0) != toSend.volumesRead) {
                signedIn { api.call("POST", "lists/series/update", body(added), token) }
            }
        }
        return rate(toSend, token)
    }

    /** Solo si se ha cambiado: si no, leer un capítulo redondearía un 8,5. */
    private suspend fun rate(entry: TrackEntry, token: String): TrackEntry {
        val before = entry.exactScore ?: 0
        if (entry.exactScore != null && entry.score == before.outOfTen()) return entry
        val path = "series/${entry.remoteId}/rating"
        when {
            entry.score > 0 -> signedIn { api.call("PUT", path, buildJsonObject { put("rating", entry.score.coerceAtMost(10)) }, token) }
            before > 0 -> signedIn { api.call("DELETE", path, token = token) }
        }
        return entry.copy(exactScore = entry.score * 10)
    }

    private suspend fun token(): String = tokenStore.load() ?: throw MangaUpdatesNotLoggedInException()

    private suspend fun <T> signedIn(block: suspend () -> T): T = try {
        block()
    } catch (e: MangaUpdatesNotLoggedInException) {
        tokenStore.save(null) // caducada: hay que volver a entrar
        throw e
    }

    companion object {
        const val ID = "mangaupdates"
        const val BASE_URL = "https://api.mangaupdates.com/v1/"
        private const val MAX_QUERY = 100

        /** Las direcciones llevan el id en base 36: mangaupdates.com/series/ul2du3n/haikyu. Las antiguas (series.html?id=) usan otro que ya no sirve. */
        fun idFromUrl(url: String): Long? = Regex("""mangaupdates\.com/series/([0-9a-z]+)""").find(url)?.groupValues?.get(1)?.toLongOrNull(36)

        fun webUrl(remoteId: Long): String = "https://www.mangaupdates.com/series/${remoteId.toString(36)}"

        private val LISTS = listOf(TrackStatus.READING, TrackStatus.PLAN_TO_READ, TrackStatus.COMPLETED, TrackStatus.DROPPED, TrackStatus.ON_HOLD)

        private fun TrackStatus.toList(): Int = LISTS.indexOf(this)

        /** Las listas propias van después de las cinco de siempre, y cada una dice de qué tipo es. */
        private fun JsonObject.trackStatus(): TrackStatus = LISTS.getOrNull(int("list_id") ?: -1) ?: when (string("list_type")) {
            "wish" -> TrackStatus.PLAN_TO_READ
            "complete" -> TrackStatus.COMPLETED
            "unfinished" -> TrackStatus.DROPPED
            "hold" -> TrackStatus.ON_HOLD
            else -> TrackStatus.READING
        }

        private fun JsonObject.toResult(): TrackSearchResult? {
            return TrackSearchResult(
                remoteId = (this["series_id"] as? JsonPrimitive)?.longOrNull ?: return null,
                title = title(),
                mediaType = string("type")?.lowercase(),
                coverUrl = obj("image")?.obj("url")?.string("thumb"),
                totalChapters = null,
                totalVolumes = volumes(),
                startYear = string("year")?.take(4)?.toIntOrNull(),
            )
        }

        /** «45 Volumes (Complete)». Si sigue saliendo, los que lleva no son el total. */
        private fun JsonObject.volumes(): Int? = string("status")?.let { Regex("""(\d+) Volumes? \(Complete\)""").find(it) }?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

        private fun JsonObject.title(): String = string("title")?.unescape() ?: "Sin título"

        /** Los títulos llegan preparados para una página web. */
        private fun String.unescape() = replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

        private fun Int.outOfTen(): Int = (this + 5) / 10
    }
}

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
internal fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

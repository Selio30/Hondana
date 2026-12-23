package dev.hondana.tracker.mal

import dev.hondana.core.network.HondanaJson
import dev.hondana.core.network.blockingIo
import dev.hondana.tracker.api.Tracker
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class MalTracker(
    private val oauth: MalOAuth,
    private val tokenStore: MalTokenStore,
    baseClient: OkHttpClient,
    baseUrl: String = MalApi.BASE_URL,
) : Tracker {

    override val id: String = "mal"
    override val name: String = "MyAnimeList"

    private val refreshMutex = Mutex()

    private val api: MalApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(baseClient.newBuilder().addInterceptor(AuthInterceptor()).build())
        .addConverterFactory(HondanaJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(MalApi::class.java)

    /** Completa el login tras recibir `hondana://mal-auth?code=…`. */
    suspend fun completeLogin(code: String, codeVerifier: String) {
        tokenStore.save(oauth.exchangeCode(code, codeVerifier))
    }

    override suspend fun isLoggedIn(): Boolean = tokenStore.load() != null

    override suspend fun logout() = tokenStore.save(null)

    override suspend fun search(query: String): List<TrackSearchResult> =
        api.search(query.take(MAX_QUERY)).data.map { (m) ->
            TrackSearchResult(
                remoteId = m.id,
                title = m.title,
                mediaType = m.mediaType,
                coverUrl = m.mainPicture?.medium,
                totalChapters = m.numChapters?.takeIf { it > 0 },
                totalVolumes = m.numVolumes?.takeIf { it > 0 },
                startYear = m.startDate?.take(4)?.toIntOrNull(),
            )
        }

    override suspend fun getEntry(remoteId: Long): TrackEntry {
        val m = api.manga(remoteId)
        val s = m.myListStatus
        return TrackEntry(
            remoteId = m.id,
            title = m.title,
            status = s?.status.toTrackStatus(),
            chaptersRead = s?.chaptersRead ?: 0,
            volumesRead = s?.volumesRead ?: 0,
            score = s?.score ?: 0,
            totalChapters = m.numChapters?.takeIf { it > 0 },
            totalVolumes = m.numVolumes?.takeIf { it > 0 },
            startDate = s?.startDate,
            finishDate = s?.finishDate,
            rereading = s?.rereading == true,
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
        val status = requireNotNull(toSend.status.toMal()) { "Usa logout/delete para quitar de la lista" }
        val result = api.updateStatus(
            id = toSend.remoteId,
            status = status,
            chaptersRead = toSend.chaptersRead,
            volumesRead = toSend.volumesRead,
            score = toSend.score,
            startDate = toSend.startDate.toField(),
            finishDate = toSend.finishDate.toField(),
        )
        return toSend.copy(
            status = result.status.toTrackStatus(),
            chaptersRead = result.chaptersRead,
            volumesRead = result.volumesRead,
            score = result.score,
        )
    }

    private suspend fun validAccessToken(forceRefresh: Boolean): String? = refreshMutex.withLock {
        val tokens = tokenStore.load() ?: return null
        val left = tokens.expiresAtEpochMs - System.currentTimeMillis()
        if (!forceRefresh && left >= REFRESH_MARGIN_MS) return tokens.accessToken
        val refreshed = try {
            oauth.refresh(tokens.refreshToken)
        } catch (_: MalSessionRejectedException) {
            tokenStore.save(null)
            return null
        } catch (e: IOException) {
            // Un corte de red o MAL caído no cierran la sesión: se sigue con la que hay mientras valga, y ya se renovará.
            if (!forceRefresh && left > 0) return tokens.accessToken
            throw e
        }
        tokenStore.save(refreshed)
        refreshed.accessToken
    }

    private inner class AuthInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
            val token = blockingIo { validAccessToken(forceRefresh = false) }
                ?: throw MalNotLoggedInException()
            val response = chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $token").build())
            if (response.code != 401) return response
            response.close()
            val refreshed = blockingIo { validAccessToken(forceRefresh = true) } ?: throw MalNotLoggedInException()
            return chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer $refreshed").build())
        }
    }

    /** MyAnimeList solo cambia lo que recibe: una fecha se quita enviándola vacía. Las que solo tienen año o mes no las admite de vuelta. */
    private fun String?.toField(): String? = orEmpty().takeIf { it.isEmpty() || it.length == FULL_DATE }

    companion object {
        private const val FULL_DATE = 10 // 2026-12-23
        private const val MAX_QUERY = 64
        private const val REFRESH_MARGIN_MS = 24 * 60 * 60 * 1000L
    }
}

class MalNotLoggedInException : IOException("No has iniciado sesión en MyAnimeList")

internal fun String?.toTrackStatus(): TrackStatus = when (this) {
    "reading" -> TrackStatus.READING
    "completed" -> TrackStatus.COMPLETED
    "on_hold" -> TrackStatus.ON_HOLD
    "dropped" -> TrackStatus.DROPPED
    "plan_to_read" -> TrackStatus.PLAN_TO_READ
    else -> TrackStatus.NOT_IN_LIST
}

internal fun TrackStatus.toMal(): String? = when (this) {
    TrackStatus.READING -> "reading"
    TrackStatus.COMPLETED -> "completed"
    TrackStatus.ON_HOLD -> "on_hold"
    TrackStatus.DROPPED -> "dropped"
    TrackStatus.PLAN_TO_READ -> "plan_to_read"
    TrackStatus.NOT_IN_LIST -> null
}

/** Extrae el id de MAL de una URL tipo https://myanimelist.net/manga/12345/Titulo. */
fun malIdFromUrl(url: String): Long? =
    Regex("""myanimelist\.net/manga/(\d+)""").find(url)?.groupValues?.get(1)?.toLongOrNull()

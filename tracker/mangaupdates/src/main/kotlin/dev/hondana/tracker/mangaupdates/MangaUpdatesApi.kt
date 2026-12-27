package dev.hondana.tracker.mangaupdates

import dev.hondana.core.network.HondanaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/** Las llamadas a MangaUpdates. Si pide esperar se espera y se repite: entre dos cambios quiere cinco segundos (HTTP 412). */
internal class MangaUpdatesApi(private val client: OkHttpClient, baseUrl: String, private val userAgent: String, private val waitMs: Long) {

    private val base = baseUrl.toHttpUrl()

    /** La respuesta, o null si no existe lo que se pide (404) o no contesta nada. */
    suspend fun call(method: String, path: String, body: JsonElement? = null, token: String? = null): JsonObject? {
        val request = Request.Builder().url(base.resolve(path)!!)
            .method(method, body?.toString()?.toRequestBody(JSON))
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        repeat(MAX_TRIES) {
            val wait = withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    if (response.code !in BUSY) return@withContext Answer(response.data())
                    Wait(response.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 60)?.times(1_000) ?: waitMs)
                }
            }
            when (wait) {
                is Answer -> return wait.data
                is Wait -> delay(wait.ms)
            }
        }
        throw IOException("MangaUpdates está ocupado: prueba dentro de un minuto")
    }

    private sealed interface Step
    private class Answer(val data: JsonObject?) : Step
    private class Wait(val ms: Long) : Step

    private fun Response.data(): JsonObject? {
        if (code == 401) throw MangaUpdatesNotLoggedInException()
        if (code == 404) return null
        val json = runCatching { HondanaJson.parseToJsonElement(body.string()) as? JsonObject }.getOrNull()
        if (isSuccessful) return json
        throw IOException("MangaUpdates: ${json?.string("reason")?.takeIf(String::isNotBlank) ?: "HTTP $code"}")
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val BUSY = setOf(412, 429, 503)
        const val MAX_TRIES = 4
    }
}

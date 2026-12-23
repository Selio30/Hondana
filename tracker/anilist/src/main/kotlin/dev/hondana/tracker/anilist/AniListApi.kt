package dev.hondana.tracker.anilist

import dev.hondana.core.network.HondanaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

private val JSON = "application/json".toMediaType()
private const val MAX_WAITS = 3
private const val DEFAULT_WAIT_S = 60L

/**
 * Llama a la API GraphQL de AniList. Solo admite unas decenas de peticiones por minuto: si pide esperar se espera
 * lo que diga y se repite, para que vincular muchas series seguidas no falle a medias.
 */
internal suspend fun OkHttpClient.aniList(endpoint: String, query: String, variables: JsonObject, token: String? = null): JsonObject {
    val body = buildJsonObject {
        put("query", JsonPrimitive(query))
        put("variables", variables)
    }.toString()
    val request = Request.Builder().url(endpoint.toHttpUrl()).post(body.toRequestBody(JSON))
        .header("Accept", "application/json")
        .apply { if (token != null) header("Authorization", "Bearer $token") }
        .build()
    repeat(MAX_WAITS) {
        val (data, waitSeconds) = withContext(Dispatchers.IO) {
            newCall(request).execute().use { response ->
                if (response.code == 429) null to (response.header("Retry-After")?.toLongOrNull() ?: DEFAULT_WAIT_S)
                else response.data() to 0L
            }
        }
        if (data != null) return data
        delay(waitSeconds.coerceIn(1, 90) * 1_000)
    }
    throw IOException("AniList ha limitado las peticiones: prueba dentro de un minuto")
}

private fun Response.data(): JsonObject {
    if (code == 401) throw AniListNotLoggedInException()
    // Caído o detrás de un muro contesta con una página web, no con JSON.
    val json = runCatching { HondanaJson.parseToJsonElement(body.string()).jsonObject }.getOrNull()
        ?: throw IOException(if (isSuccessful) "AniList ha contestado algo que no se entiende" else "AniList: HTTP $code")
    val errors = json["errors"]?.takeIf { it !is JsonNull }?.jsonArray
    if (!isSuccessful || !errors.isNullOrEmpty()) {
        val message = errors?.firstOrNull()?.obj()?.string("message")
        // Una sesión caducada no llega como 401, sino como 400 con este mensaje.
        if (message == "Invalid token") throw AniListNotLoggedInException()
        throw IOException("AniList: ${message ?: "HTTP $code"}")
    }
    return json["data"]!!.jsonObject
}

internal fun JsonElement.obj(): JsonObject? = this as? JsonObject
internal fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

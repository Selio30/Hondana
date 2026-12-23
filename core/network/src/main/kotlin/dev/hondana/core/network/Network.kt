package dev.hondana.core.network

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

/** Configuración JSON compartida: tolerante a campos nuevos que añadan los servidores. */
val HondanaJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
    isLenient = true
}

object HttpClients {
    /**
     * Cliente base. Cada fuente crea el suyo con `newBuilder()` para añadir su autenticación
     * sin afectar al resto, compartiendo pool de conexiones y caché.
     */
    fun base(debug: Boolean = false): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addNetworkInterceptor(CleartextLocalOnlyInterceptor())
        .apply {
            if (debug) {
                addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                        redactHeader("Authorization")
                        redactQueryParams("apiKey")
                    },
                )
            }
        }
        .build()
}

/**
 * La dirección de un servidor tal como la entiende OkHttp: en minúsculas, sin el puerto de siempre y sin la barra final. Si no lleva
 * `https://` delante se pone, salvo en la red local. Una que no se entiende se deja como está: ver [isValidBaseUrl].
 */
fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    val url = when {
        "://" in raw -> trimmed
        "http://$trimmed".toHttpUrlOrNull()?.let { LocalNetwork.isLocalHost(it.host) } == true -> "http://$trimmed"
        else -> "https://$trimmed"
    }
    return url.toHttpUrlOrNull()?.toString()?.trimEnd('/') ?: url
}

fun isValidBaseUrl(raw: String): Boolean = normalizeBaseUrl(raw).toHttpUrlOrNull() != null

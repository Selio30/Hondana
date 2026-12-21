package dev.hondana.core.network

import kotlinx.serialization.json.Json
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
                    },
                )
            }
        }
        .build()
}

/** Normaliza una URL base introducida por el usuario: añade esquema y quita la barra final. */
fun normalizeBaseUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/')
    return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "http://$trimmed"
}

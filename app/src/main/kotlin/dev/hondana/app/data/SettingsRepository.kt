package dev.hondana.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.settingsStore by preferencesDataStore("settings")

data class ServerSettings(
    val kavitaUrl: String = "",
    val kavitaApiKey: String = "",
    val suwayomiUrl: String = "",
    val suwayomiUser: String = "",
    val suwayomiPassword: String = "",
    /** NONE, BASIC_AUTH o LOGIN (SIMPLE_LOGIN/UI_LOGIN del servidor). */
    val suwayomiAuth: String = "LOGIN",
)

/**
 * Configuración de servidores.
 * TODO fase 4: cifrar API key y contraseña con Android Keystore (Tink) en lugar de DataStore plano.
 */
class SettingsRepository(private val context: Context) {

    val servers: Flow<ServerSettings> = context.settingsStore.data.map { p ->
        ServerSettings(
            kavitaUrl = p[KAVITA_URL].orEmpty(),
            kavitaApiKey = p[KAVITA_KEY].orEmpty(),
            suwayomiUrl = p[SUWA_URL].orEmpty(),
            suwayomiUser = p[SUWA_USER].orEmpty(),
            suwayomiPassword = p[SUWA_PASS].orEmpty(),
            suwayomiAuth = p[SUWA_AUTH] ?: "LOGIN",
        )
    }

    suspend fun current(): ServerSettings = servers.first()

    /** Ajustes del lector de novela (tema, tipografía…), guardados como JSON. */
    val book: Flow<BookSettings> = context.settingsStore.data.map { p ->
        p[BOOK]?.let { runCatching { json.decodeFromString(BookSettings.serializer(), it) }.getOrNull() } ?: BookSettings()
    }

    suspend fun saveBook(settings: BookSettings) {
        context.settingsStore.edit { it[BOOK] = json.encodeToString(BookSettings.serializer(), settings) }
    }

    suspend fun save(s: ServerSettings) {
        context.settingsStore.edit { p ->
            p.putOrRemove(KAVITA_URL, s.kavitaUrl)
            p.putOrRemove(KAVITA_KEY, s.kavitaApiKey)
            p.putOrRemove(SUWA_URL, s.suwayomiUrl)
            p.putOrRemove(SUWA_USER, s.suwayomiUser)
            p.putOrRemove(SUWA_PASS, s.suwayomiPassword)
            p.putOrRemove(SUWA_AUTH, s.suwayomiAuth)
        }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.putOrRemove(
        key: Preferences.Key<String>,
        value: String,
    ) {
        if (value.isBlank()) remove(key) else this[key] = value.trim()
    }

    private companion object {
        val KAVITA_URL = stringPreferencesKey("kavita_url")
        val KAVITA_KEY = stringPreferencesKey("kavita_api_key")
        val SUWA_URL = stringPreferencesKey("suwayomi_url")
        val SUWA_USER = stringPreferencesKey("suwayomi_user")
        val SUWA_PASS = stringPreferencesKey("suwayomi_password")
        val SUWA_AUTH = stringPreferencesKey("suwayomi_auth")
        val BOOK = stringPreferencesKey("book_reader")
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}

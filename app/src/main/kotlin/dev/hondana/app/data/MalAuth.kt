package dev.hondana.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.hondana.core.network.HondanaJson
import dev.hondana.tracker.mal.MalOAuth
import dev.hondana.tracker.mal.MalTokenStore
import dev.hondana.tracker.mal.MalTokens
import dev.hondana.tracker.mal.MalTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

private val Context.malStore by preferencesDataStore("mal")

/** TODO fase 4: cifrar con Android Keystore. */
class DataStoreMalTokenStore(private val context: Context) : MalTokenStore {
    private val key = stringPreferencesKey("tokens")

    override suspend fun load(): MalTokens? =
        context.malStore.data.first()[key]?.let { HondanaJson.decodeFromString(MalTokens.serializer(), it) }

    override suspend fun save(tokens: MalTokens?) {
        context.malStore.edit { p ->
            if (tokens == null) p.remove(key) else p[key] = HondanaJson.encodeToString(MalTokens.serializer(), tokens)
        }
    }
}

/** Guarda el verifier PKCE entre que se abre el navegador y vuelve la redirección. */
class MalLoginCoordinator(private val oauth: MalOAuth, private val tracker: MalTracker) {

    private var pending: MalOAuth.AuthRequest? = null

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun start(): String {
        val request = oauth.createAuthRequest()
        pending = request
        return request.url
    }

    suspend fun complete(code: String, state: String?) {
        val request = pending
        if (request == null || request.state != state) {
            _message.value = "Login de MyAnimeList inválido (state no coincide). Inténtalo de nuevo."
            return
        }
        _message.value = runCatching { tracker.completeLogin(code, request.codeVerifier) }
            .fold({ "Sesión de MyAnimeList iniciada" }, { "Error al iniciar sesión en MAL: ${it.message}" })
        pending = null
    }
}

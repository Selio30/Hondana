package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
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

/** Tokens OAuth de MyAnimeList, cifrados con [SecretCipher] (Android Keystore). */
class DataStoreMalTokenStore(private val context: Context, private val cipher: SecretCipher) : MalTokenStore {
    private val key = stringPreferencesKey("tokens")

    override suspend fun load(): MalTokens? {
        val stored = context.malStore.data.first()[key] ?: return null
        val json = cipher.decrypt(stored) ?: return null // sin clave (otro móvil): hay que volver a iniciar sesión
        val tokens = runCatchingCancellable { HondanaJson.decodeFromString(MalTokens.serializer(), json) }.getOrNull() ?: return null
        if (!cipher.isEncrypted(stored)) save(tokens) // guardado en claro por una versión anterior
        return tokens
    }

    override suspend fun save(tokens: MalTokens?) {
        context.malStore.edit { p ->
            if (tokens == null) p.remove(key) else p[key] = cipher.encrypt(HondanaJson.encodeToString(MalTokens.serializer(), tokens))
        }
    }
}

/** Guarda el verifier PKCE entre que se abre el navegador y vuelve la redirección. */
class MalLoginCoordinator(private val oauth: MalOAuth, private val tracker: MalTracker, private val progress: ProgressRepository) {

    private var pending: MalOAuth.AuthRequest? = null

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** Ya se ha enseñado: si no, saldría otra vez cada vez que se abriera Ajustes, y uno igual al anterior no se notaría. */
    fun messageShown() { _message.value = null }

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
        _message.value = runCatchingCancellable { tracker.completeLogin(code, request.codeVerifier); progress.resume() }
            .fold({ "Sesión de MyAnimeList iniciada" }, { "Error al iniciar sesión en MAL: ${it.userMessage()}" })
        pending = null
    }
}

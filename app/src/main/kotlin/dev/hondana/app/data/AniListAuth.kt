package dev.hondana.app.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.hondana.app.BuildConfig
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.tracker.anilist.AniListTokenStore
import dev.hondana.tracker.anilist.AniListTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

private val Context.aniListStore by preferencesDataStore("anilist")

/** Token de AniList cifrado con [SecretCipher] (Android Keystore). */
class DataStoreAniListTokenStore(private val context: Context, private val cipher: SecretCipher) : AniListTokenStore {
    private val key = stringPreferencesKey("token")

    override suspend fun load(): String? = context.aniListStore.data.first()[key]?.let(cipher::decrypt)

    override suspend fun save(token: String?) {
        context.aniListStore.edit { p -> if (token == null) p.remove(key) else p[key] = cipher.encrypt(token) }
    }
}

/**
 * Login de AniList con concesión implícita: el navegador vuelve a
 * `hondana://anilist-auth#access_token=…&token_type=Bearer&expires_in=…`.
 * Solo se acepta la redirección si el login se inició desde la app.
 */
class AniListLoginCoordinator(private val tracker: AniListTracker, private val progress: ProgressRepository) {

    private var pending = false

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** Ya se ha enseñado: si no, saldría otra vez cada vez que se abriera Ajustes, y uno igual al anterior no se notaría. */
    fun messageShown() { _message.value = null }

    val configured: Boolean get() = BuildConfig.ANILIST_CLIENT_ID.isNotBlank()

    fun start(): String {
        pending = true
        return AniListTracker.authorizeUrl(BuildConfig.ANILIST_CLIENT_ID)
    }

    suspend fun complete(uri: Uri) {
        if (!pending) {
            _message.value = "Login de AniList no iniciado desde Hondana. Inténtalo de nuevo desde Ajustes."
            return
        }
        pending = false
        val token = tokenFromFragment(uri.fragment)
        _message.value = if (token == null) {
            "AniList no devolvió el token de acceso"
        } else {
            runCatchingCancellable { tracker.completeLogin(token); progress.resume() }
                .fold({ "Sesión de AniList iniciada" }, { "Error al iniciar sesión en AniList: ${it.userMessage()}" })
        }
    }

    companion object {
        /** `access_token=abc&token_type=Bearer` → "abc". */
        fun tokenFromFragment(fragment: String?): String? = fragment?.split('&')
            ?.map { it.substringBefore('=') to it.substringAfter('=', "") }
            ?.firstOrNull { it.first == "access_token" }?.second?.takeIf { it.isNotBlank() }

        /** Id de AniList en un enlace externo (p. ej. los metadatos de Kavita): anilist.co/manga/30002/… */
        fun idFromUrl(url: String): Long? =
            Regex("""anilist\.co/manga/(\d+)""").find(url)?.groupValues?.get(1)?.toLongOrNull()
    }
}

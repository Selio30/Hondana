package dev.hondana.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.hondana.tracker.mangaupdates.MangaUpdatesTokenStore
import kotlinx.coroutines.flow.first

private val Context.mangaUpdatesStore by preferencesDataStore("mangaupdates")

/** La sesión de MangaUpdates cifrada con [SecretCipher] (Android Keystore). La contraseña no se guarda. */
class DataStoreMangaUpdatesTokenStore(private val context: Context, private val cipher: SecretCipher) : MangaUpdatesTokenStore {
    private val key = stringPreferencesKey("token")

    override suspend fun load(): String? = context.mangaUpdatesStore.data.first()[key]?.let(cipher::decrypt)

    override suspend fun save(token: String?) {
        context.mangaUpdatesStore.edit { p -> if (token == null) p.remove(key) else p[key] = cipher.encrypt(token) }
    }
}

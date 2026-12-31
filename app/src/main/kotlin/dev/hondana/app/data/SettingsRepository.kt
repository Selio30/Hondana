package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import androidx.datastore.preferences.core.longPreferencesKey

internal val Context.settingsStore by preferencesDataStore("settings")

data class ServerSettings(
    val kavitaUrl: String = "",
    val kavitaApiKey: String = "",
    val suwayomiUrl: String = "",
    val suwayomiUser: String = "",
    val suwayomiPassword: String = "",
    /** NONE, BASIC_AUTH o LOGIN (SIMPLE_LOGIN/UI_LOGIN del servidor). */
    val suwayomiAuth: String = "LOGIN",
    /** Buscador de mangas del homelab (manga-add). */
    val finderUrl: String = "",
    val finderUser: String = "",
    val finderPassword: String = "",
    /** Registro de lo leído en el homelab ([Registry]). */
    val registryUrl: String = "",
    val registryKey: String = "",
) {
    val hasKavita: Boolean get() = kavitaUrl.isNotBlank() && kavitaApiKey.isNotBlank()
}

/**
 * Configuración de servidores y preferencias. La API key de Kavita y las contraseñas se guardan cifradas con
 * [SecretCipher] (Android Keystore); el resto va en claro.
 */
class SettingsRepository(private val context: Context, private val cipher: SecretCipher) {

    val servers: Flow<ServerSettings> = context.settingsStore.data.map { p ->
        ServerSettings(
            kavitaUrl = p[KAVITA_URL].orEmpty(),
            kavitaApiKey = p[KAVITA_KEY]?.let(cipher::decrypt).orEmpty(),
            suwayomiUrl = p[SUWA_URL].orEmpty(),
            suwayomiUser = p[SUWA_USER].orEmpty(),
            suwayomiPassword = p[SUWA_PASS]?.let(cipher::decrypt).orEmpty(),
            finderUrl = p[FINDER_URL].orEmpty(),
            finderUser = p[FINDER_USER].orEmpty(),
            finderPassword = p[FINDER_PASS]?.let(cipher::decrypt).orEmpty(),
            registryUrl = p[REGISTRY_URL].orEmpty(),
            registryKey = p[REGISTRY_KEY]?.let(cipher::decrypt).orEmpty(),
            suwayomiAuth = p[SUWA_AUTH] ?: "LOGIN",
        )
    }.distinctUntilChanged() // todos los ajustes van en el mismo archivo: cambiar el brillo no puede cerrar la sesión de los servidores

    suspend fun current(): ServerSettings = servers.first()

    /** Sin descifrar la clave: se mira cada vez que se pasa de página. */
    val hasRegistry: Flow<Boolean> = context.settingsStore.data.map { it[REGISTRY_URL] != null && it[REGISTRY_KEY] != null }

    /** Ajustes del lector de novela (tema, tipografía…), guardados como JSON. */
    val book: Flow<BookSettings> = context.settingsStore.data.map { p ->
        p[BOOK]?.let { runCatchingCancellable { json.decodeFromString(BookSettings.serializer(), it) }.getOrNull() } ?: BookSettings()
    }

    suspend fun saveBook(settings: BookSettings) {
        context.settingsStore.edit { it[BOOK] = json.encodeToString(BookSettings.serializer(), settings) }
    }

    /** Ajustes del lector de manga (escalado, doble página, filtros…), guardados como JSON. */
    val manga: Flow<MangaSettings> = context.settingsStore.data.map { p ->
        p[MANGA]?.let { runCatchingCancellable { json.decodeFromString(MangaSettings.serializer(), it) }.getOrNull() } ?: MangaSettings()
    }

    suspend fun saveManga(settings: MangaSettings) {
        context.settingsStore.edit { it[MANGA] = json.encodeToString(MangaSettings.serializer(), settings) }
    }

    /** Vista, orden y filtros de la biblioteca. */
    val library: Flow<LibraryPrefs> = context.settingsStore.data.map { p ->
        p[LIBRARY]?.let { runCatchingCancellable { json.decodeFromString(LibraryPrefs.serializer(), it) }.getOrNull() } ?: LibraryPrefs()
    }

    suspend fun saveLibrary(prefs: LibraryPrefs) {
        context.settingsStore.edit { it[LIBRARY] = json.encodeToString(LibraryPrefs.serializer(), prefs) }
    }

    /** Comprobación periódica de capítulos nuevos. */
    val updates: Flow<UpdatePrefs> = context.settingsStore.data.map { p ->
        p[UPDATES]?.let { runCatchingCancellable { json.decodeFromString(UpdatePrefs.serializer(), it) }.getOrNull() } ?: UpdatePrefs()
    }

    suspend fun saveUpdates(prefs: UpdatePrefs) {
        context.settingsStore.edit { it[UPDATES] = json.encodeToString(UpdatePrefs.serializer(), prefs) }
    }

    val security: Flow<SecurityPrefs> = context.settingsStore.data.map { p ->
        p[SECURITY]?.let { runCatchingCancellable { json.decodeFromString(SecurityPrefs.serializer(), it) }.getOrNull() } ?: SecurityPrefs()
    }

    suspend fun saveSecurity(prefs: SecurityPrefs) {
        context.settingsStore.edit { it[SECURITY] = json.encodeToString(SecurityPrefs.serializer(), prefs) }
    }

    /** Apariencia, comportamiento global, modo incógnito y acciones de capítulos. */
    val app: Flow<AppPrefs> = context.settingsStore.data.map { p ->
        p[APP]?.let { runCatchingCancellable { json.decodeFromString(AppPrefs.serializer(), it) }.getOrNull() } ?: AppPrefs()
    }

    suspend fun saveApp(prefs: AppPrefs) {
        context.settingsStore.edit { it[APP] = json.encodeToString(AppPrefs.serializer(), prefs) }
    }

    /** Preferencias avanzadas de descargas (migra los campos legacy solo Wi-Fi / borrar leídos). */
    val downloads: Flow<DownloadPrefs> = context.settingsStore.data.map { p ->
        p[DOWNLOADS]?.let { runCatchingCancellable { json.decodeFromString(DownloadPrefs.serializer(), it) }.getOrNull() }
            ?: DownloadPrefs(
                onlyWifi = p[DOWNLOAD_WIFI] ?: true,
                deleteAfterRead = p[DELETE_READ] ?: false,
            )
    }

    suspend fun saveDownloads(prefs: DownloadPrefs) {
        context.settingsStore.edit {
            it[DOWNLOADS] = json.encodeToString(DownloadPrefs.serializer(), prefs)
            it[DOWNLOAD_WIFI] = prefs.onlyWifi
            it[DELETE_READ] = prefs.deleteAfterRead
        }
    }

    /** Cola de descargas en pausa. Aparte de [DownloadPrefs] para que no viaje en las copias de seguridad. */
    val downloadsPaused: Flow<Boolean> = context.settingsStore.data.map { it[DOWNLOADS_PAUSED] ?: false }

    suspend fun setDownloadsPaused(paused: Boolean) {
        context.settingsStore.edit { it[DOWNLOADS_PAUSED] = paused }
    }

    /**
     * Ya se ha explicado para qué es la carpeta «Hondana». Si se dijo que no, se puede activar en Ajustes. Vale para esta instalación: al
     * reinstalar, Google recupera los ajustes pero no el permiso, y sin él no se leería lo que ya está descargado.
     */
    val folderAsked: Flow<Boolean> = context.settingsStore.data.map { it[FOLDER_ASKED] == installedAt }

    suspend fun setFolderAsked() {
        context.settingsStore.edit { it[FOLDER_ASKED] = installedAt }
    }

    internal val installedAt: Long by lazy { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }

    /** Apunta que se ha pedido permiso para los avisos. Devuelve false si ya se había pedido antes. */
    suspend fun claimNotificationRequest(): Boolean {
        var first = false
        context.settingsStore.edit { first = it[NOTIFICATIONS_ASKED] != true; it[NOTIFICATIONS_ASKED] = true }
        return first
    }

    /** Copias de seguridad automáticas programadas. */
    val autoBackup: Flow<AutoBackupPrefs> = context.settingsStore.data.map { p ->
        p[AUTO_BACKUP]?.let { runCatchingCancellable { json.decodeFromString(AutoBackupPrefs.serializer(), it) }.getOrNull() } ?: AutoBackupPrefs()
    }

    suspend fun saveAutoBackup(prefs: AutoBackupPrefs) {
        context.settingsStore.edit { it[AUTO_BACKUP] = json.encodeToString(AutoBackupPrefs.serializer(), prefs) }
    }

    suspend fun save(s: ServerSettings) {
        context.settingsStore.edit { p ->
            p.putOrRemove(KAVITA_URL, s.kavitaUrl)
            p.putSecretOrRemove(KAVITA_KEY, s.kavitaApiKey)
            p.putOrRemove(SUWA_URL, s.suwayomiUrl)
            p.putOrRemove(SUWA_USER, s.suwayomiUser)
            p.putSecretOrRemove(SUWA_PASS, s.suwayomiPassword)
            p.putOrRemove(SUWA_AUTH, s.suwayomiAuth)
            p.putOrRemove(FINDER_URL, s.finderUrl)
            p.putOrRemove(FINDER_USER, s.finderUser)
            p.putSecretOrRemove(FINDER_PASS, s.finderPassword)
            p.putOrRemove(REGISTRY_URL, s.registryUrl)
            p.putSecretOrRemove(REGISTRY_KEY, s.registryKey)
        }
    }

    /** Clave de GitHub para buscar versiones nuevas de la app; vacía si no hay. */
    val updateToken: Flow<String> = context.settingsStore.data.map { it[GITHUB_TOKEN]?.let(cipher::decrypt).orEmpty() }

    suspend fun saveUpdateToken(token: String) {
        context.settingsStore.edit { it.putSecretOrRemove(GITHUB_TOKEN, token) }
    }

    suspend fun lastUpdateCheck(): Long = context.settingsStore.data.first()[LAST_UPDATE_CHECK] ?: 0L

    suspend fun saveLastUpdateCheck(at: Long) {
        context.settingsStore.edit { it[LAST_UPDATE_CHECK] = at }
    }

    /**
     * Empieza una búsqueda de capítulos nuevos ([at]). Devuelve desde cuándo son nuevos: desde ahora o, si la anterior se cortó antes de
     * avisar, desde que empezó aquella.
     */
    suspend fun beginUpdates(at: Long): Long {
        var since = at
        context.settingsStore.edit { p ->
            since = minOf(at, p[UNTOLD_SINCE] ?: at)
            p[UNTOLD_SINCE] = since
        }
        return since
    }

    /** Ya se ha avisado de lo que había. */
    suspend fun endUpdates() {
        context.settingsStore.edit { it.remove(UNTOLD_SINCE) }
    }

    /** Cifra los secretos que una versión anterior guardó en claro. Se llama al arrancar la app. */
    suspend fun encryptLegacySecrets() {
        context.settingsStore.edit { p ->
            for (key in listOf(KAVITA_KEY, SUWA_PASS)) {
                val value = p[key] ?: continue
                if (!cipher.isEncrypted(value)) p[key] = cipher.encrypt(value)
            }
        }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.putSecretOrRemove(
        key: Preferences.Key<String>,
        value: String,
    ) {
        if (value.isBlank()) remove(key) else this[key] = cipher.encrypt(value.trim())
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
        val FINDER_URL = stringPreferencesKey("finder_url")
        val FINDER_USER = stringPreferencesKey("finder_user")
        val FINDER_PASS = stringPreferencesKey("finder_password")
        val REGISTRY_URL = stringPreferencesKey("registry_url")
        val REGISTRY_KEY = stringPreferencesKey("registry_key")
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val UNTOLD_SINCE = longPreferencesKey("new_chapters_untold_since")
        val SUWA_AUTH = stringPreferencesKey("suwayomi_auth")
        val BOOK = stringPreferencesKey("book_reader")
        val DOWNLOAD_WIFI = booleanPreferencesKey("download_only_wifi")
        val DELETE_READ = booleanPreferencesKey("delete_after_read")
        val MANGA = stringPreferencesKey("manga_reader")
        val LIBRARY = stringPreferencesKey("library_prefs")
        val UPDATES = stringPreferencesKey("update_prefs")
        val SECURITY = stringPreferencesKey("security_prefs")
        val APP = stringPreferencesKey("app_prefs")
        val DOWNLOADS = stringPreferencesKey("download_prefs")
        val DOWNLOADS_PAUSED = booleanPreferencesKey("downloads_paused")
        val NOTIFICATIONS_ASKED = booleanPreferencesKey("notifications_asked")
        val FOLDER_ASKED = longPreferencesKey("folder_asked_install")
        val AUTO_BACKUP = stringPreferencesKey("auto_backup_prefs")
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}

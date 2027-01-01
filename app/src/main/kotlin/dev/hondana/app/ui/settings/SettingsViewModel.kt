package dev.hondana.app.ui.settings

import android.content.ContentResolver
import android.content.Intent
import dev.hondana.app.data.Backups
import dev.hondana.app.data.Caches
import dev.hondana.app.data.DownloadMover
import dev.hondana.app.data.HondanaFolder
import dev.hondana.app.data.ProgressRepository
import dev.hondana.core.model.runCatchingCancellable
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.BuildConfig
import dev.hondana.app.data.AppPrefs
import dev.hondana.app.data.AutoBackupPrefs
import dev.hondana.app.data.Backup
import dev.hondana.app.data.BookSettings
import dev.hondana.app.data.DownloadPrefs
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LocalFolder
import dev.hondana.app.data.MalLoginCoordinator
import dev.hondana.app.data.AniListLoginCoordinator
import dev.hondana.core.network.isValidBaseUrl
import dev.hondana.tracker.anilist.AniListTracker
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.SecurityPrefs
import dev.hondana.app.data.ServerSettings
import dev.hondana.app.data.NaturalVoices
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.ui.reader.PHONE_DEFAULT
import dev.hondana.app.ui.reader.naturalNumber
import dev.hondana.app.ui.reader.withoutNaturalVoices
import dev.hondana.app.data.SourceManager
import dev.hondana.app.data.UpdatePrefs
import dev.hondana.app.data.userMessage
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.tracker.mal.MalTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.hondana.app.data.MangaFinder
import dev.hondana.app.data.Registry
import dev.hondana.tracker.mangaupdates.MangaUpdatesTracker

data class SettingsState(
    val form: ServerSettings = ServerSettings(),
    val status: String? = null,
    val malLoggedIn: Boolean = false,
    val malConfigured: Boolean = BuildConfig.MAL_CLIENT_ID.isNotBlank(),
    val aniListLoggedIn: Boolean = false,
    val aniListConfigured: Boolean = BuildConfig.ANILIST_CLIENT_ID.isNotBlank(),
    val mangaUpdatesLoggedIn: Boolean = false,
    val app: AppPrefs = AppPrefs(),
    val library: LibraryPrefs = LibraryPrefs(),
    val manga: MangaSettings = MangaSettings(),
    val book: BookSettings = BookSettings(),
    val downloads: DownloadPrefs = DownloadPrefs(),
    val autoBackup: AutoBackupPrefs = AutoBackupPrefs(),
    /** Dónde van las copias, para enseñarlo. */
    val backupFolder: String = HondanaFolder.BACKUPS_NAME,
    /** Si se puede escribir en la carpeta «Hondana». */
    val folderAllowed: Boolean = false,
    /** Descargas que se están pasando a ella. */
    val moving: DownloadMover.State = DownloadMover.State(),
    /** Espacio ocupado por las descargas, en bytes; null mientras se calcula. */
    val downloadsBytes: Long? = null,
    /** Capítulos descargados de cada serie que ya no está en la biblioteca. */
    val downloadsOutside: Map<String, Int> = emptyMap(),
    val updates: UpdatePrefs = UpdatePrefs(),
    val security: SecurityPrefs = SecurityPrefs(),
    val categories: List<CategoryEntity> = emptyList(),
    /** Carpeta vigilada (nombre para mostrar) o null. */
    val folder: String? = null,
    val busy: Boolean = false,
    /** Series vinculadas en cada cuenta de seguimiento. */
    val linked: Map<String, Int> = emptyMap(),
) {
    val canBackUp: Boolean get() = folderAllowed || autoBackup.folderUri != null
}

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val sources: SourceManager,
    private val mal: MalTracker,
    private val malLogin: MalLoginCoordinator,
    private val aniList: AniListTracker,
    private val aniListLogin: AniListLoginCoordinator,
    private val mangaUpdates: MangaUpdatesTracker,
    private val registry: Registry,
    private val downloads: DownloadRepository,
    private val finder: MangaFinder,
    private val backup: Backup,
    private val backups: Backups,
    private val folder: HondanaFolder,
    private val mover: DownloadMover,
    private val caches: Caches,
    private val localFolder: LocalFolder,
    private val db: HondanaDatabase,
    private val contentResolver: ContentResolver,
    private val progress: ProgressRepository,
    /** Las voces de escuchar novelas, que se bajan aparte. */
    val naturalVoices: NaturalVoices,
    private val appScope: CoroutineScope,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    init {
        viewModelScope.launch { _state.update { it.copy(form = settings.current()) } }
        viewModelScope.launch { settings.app.collect { v -> _state.update { it.copy(app = v) } } }
        viewModelScope.launch { settings.library.collect { v -> _state.update { it.copy(library = v) } } }
        viewModelScope.launch { settings.manga.collect { v -> _state.update { it.copy(manga = v) } } }
        viewModelScope.launch { settings.book.collect { v -> _state.update { it.copy(book = v) } } }
        viewModelScope.launch { settings.downloads.collect { v -> _state.update { it.copy(downloads = v) } } }
        viewModelScope.launch {
            settings.autoBackup.collect { v ->
                _state.update { it.copy(autoBackup = v, backupFolder = v.folderUri?.let(::treeDisplayName) ?: HondanaFolder.BACKUPS_NAME) }
            }
        }
        viewModelScope.launch { folder.access.collect { v -> _state.update { it.copy(folderAllowed = v) } } }
        viewModelScope.launch { mover.state.collect { v -> _state.update { it.copy(moving = v) } } }
        viewModelScope.launch { settings.security.collect { v -> _state.update { it.copy(security = v) } } }
        viewModelScope.launch { settings.updates.collect { v -> _state.update { it.copy(updates = v) } } }
        viewModelScope.launch { db.categoryDao().observeAll().collect { v -> _state.update { it.copy(categories = v) } } }
        viewModelScope.launch {
            localFolder.folder.collect { uri ->
                _state.update { it.copy(folder = uri?.toString()?.let(::treeDisplayName)) }
            }
        }
        refreshDownloadsSize()
        viewModelScope.launch {
            malLogin.message.collect { msg ->
                if (msg == null) return@collect
                _state.update { it.copy(status = msg, malLoggedIn = mal.isLoggedIn()) }
                malLogin.messageShown()
            }
        }
        viewModelScope.launch {
            aniListLogin.message.collect { msg ->
                if (msg == null) return@collect
                _state.update { it.copy(status = msg, aniListLoggedIn = aniList.isLoggedIn()) }
                aniListLogin.messageShown()
            }
        }
    }

    /** Las sesiones se pueden cerrar solas (caducadas) mientras se está en otra pantalla. */
    fun refreshSessions() = viewModelScope.launch {
        val linked = db.trackLinkDao().all().groupingBy { it.tracker }.eachCount()
        _state.update { it.copy(malLoggedIn = mal.isLoggedIn(), aniListLoggedIn = aniList.isLoggedIn(), mangaUpdatesLoggedIn = mangaUpdates.isLoggedIn(), linked = linked) }
    }

    private fun treeDisplayName(uriStr: String): String =
        runCatchingCancellable {
            DocumentsContract.getTreeDocumentId(Uri.parse(uriStr)).substringAfter(':').ifEmpty { "Almacenamiento" }
        }.getOrNull() ?: uriStr

    fun edit(transform: (ServerSettings) -> ServerSettings) = _state.update { it.copy(form = transform(it.form)) }

    fun setApp(transform: (AppPrefs) -> AppPrefs) = viewModelScope.launch {
        settings.saveApp(transform(_state.value.app))
    }

    fun setLibrary(transform: (LibraryPrefs) -> LibraryPrefs) = viewModelScope.launch {
        settings.saveLibrary(transform(_state.value.library))
    }

    fun setManga(transform: (MangaSettings) -> MangaSettings) = viewModelScope.launch {
        settings.saveManga(transform(_state.value.manga))
    }

    fun setBook(transform: (BookSettings) -> BookSettings) = viewModelScope.launch {
        settings.saveBook(transform(_state.value.book))
    }

    /** Voz para escuchar cualquier libro, también en los idiomas en los que se hubiera elegido otra. null = la del móvil. Dice una muestra. */
    fun setVoice(id: String?) {
        setBook { it.copy(ttsVoice = id ?: PHONE_DEFAULT, ttsVoices = emptyMap()) }
        naturalVoices.sample.play(naturalNumber(id), _state.value.book.ttsSpeed)
    }

    fun stopSample() = naturalVoices.sample.stop()

    fun deleteNaturalVoices() {
        stopSample()
        setBook { it.withoutNaturalVoices() }
        naturalVoices.delete()
    }

    override fun onCleared() = stopSample()

    fun setDownloads(transform: (DownloadPrefs) -> DownloadPrefs) = viewModelScope.launch {
        val updated = transform(_state.value.downloads)
        settings.saveDownloads(updated)
        if (updated.deleteAfterRead) {
            downloads.deleteReadIfEnabled()
            refreshDownloadsSize()
        }
    }

    fun setAutoBackup(transform: (AutoBackupPrefs) -> AutoBackupPrefs) = viewModelScope.launch {
        settings.saveAutoBackup(transform(_state.value.autoBackup))
    }

    /** Cambia la carpeta de las copias; null = la de siempre, «Hondana/Copias». */
    fun setBackupFolder(uri: Uri?) = viewModelScope.launch {
        if (uri != null) {
            val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            if (runCatchingCancellable { contentResolver.takePersistableUriPermission(uri, access) }.isFailure) {
                _state.update { it.copy(status = "Android no deja escribir en esa carpeta: elige otra") }
                return@launch
            }
        }
        setAutoBackup { it.copy(folderUri = uri?.toString(), lastError = null) }
    }

    /** Guarda y prueba la conexión con cada servidor configurado. */
    fun saveAndTest() = viewModelScope.launch {
        val form = _state.value.form
        val wrong = listOf("Kavita" to form.kavitaUrl, "Suwayomi" to form.suwayomiUrl, "el buscador" to form.finderUrl, "el registro" to form.registryUrl)
            .firstOrNull { (_, url) -> url.isNotBlank() && !isValidBaseUrl(url) }
        if (wrong != null) {
            _state.update { it.copy(status = "La dirección de ${wrong.first} no es válida: «${wrong.second}». No se ha guardado nada.") }
            return@launch
        }
        val before = settings.current()
        settings.save(form)
        _state.update { it.copy(status = "Probando conexión…") }
        // Un registro nuevo empieza con lo que ya se hubiera leído.
        if (form.registryUrl != before.registryUrl || form.registryKey != before.registryKey) registry.markAll()
        progress.resume()
        val active = sources.sourcesFor(settings.current())
        val checks = active.map { it.name to it.ping() } +
            (if (finder.configured.first()) listOf("Buscador" to finder.check()) else emptyList()) +
            if (settings.hasRegistry.first()) listOf("Registro" to registry.check()) else emptyList()
        val report = checks.joinToString("\n") { (name, result) ->
            result.fold({ "✓ $name: conectado" }, { "✗ $name: ${it.userMessage()}" })
        }
        _state.update { it.copy(status = report.ifEmpty { "No hay servidores configurados" }) }
    }

    /** Al guardarse, HondanaApp reprograma la comprobación periódica. */
    fun setUpdates(transform: (UpdatePrefs) -> UpdatePrefs) = viewModelScope.launch {
        settings.saveUpdates(transform(_state.value.updates))
    }

    fun setSecurity(transform: (SecurityPrefs) -> SecurityPrefs) = viewModelScope.launch {
        settings.saveSecurity(transform(_state.value.security))
    }

    /** Un trabajo largo: se termina aunque se salga de Ajustes. Restaurar una copia a medias la dejaría a medias. */
    private fun busy(work: suspend () -> String) = appScope.launch {
        _state.update { it.copy(busy = true) }
        val message = runCatchingCancellable { work() }.getOrElse { it.userMessage() }
        _state.update { it.copy(busy = false, status = message) }
    }

    fun createBackup() = busy { "Copia de ${backups.save()} series guardada en ${_state.value.backupFolder}" }

    fun restoreBackup(uri: Uri) = busy {
        val r = backup.restore(uri)
        registry.markAll()
        progress.resume()
        mover.start() // lo que ya esté en la carpeta «Hondana» no hay que volver a bajarlo
        buildString {
            append("Copia restaurada: ${r.series} series, ${r.chapters} capítulos")
            if (r.skippedLocal > 0) append(". ${r.skippedLocal} archivos del móvil no estaban: vuelve a importarlos y restaura otra vez la copia para recuperar lo leído")
        }
    }

    fun setFolder(uri: Uri?) = busy {
        localFolder.set(uri)
        if (uri == null) "Carpeta quitada" else scanMessage(localFolder.scan())
    }

    fun scanFolder() = busy { scanMessage(localFolder.scan()) }

    private fun scanMessage(r: LocalFolder.Result) = buildString {
        append(if (r.imported == 0) "No hay archivos nuevos" else "Añadidos ${r.imported} archivos")
        if (r.failed.isNotEmpty()) append(". No se pudieron importar: ${r.failed.take(3).joinToString()}${if (r.failed.size > 3) "…" else ""}")
    }

    fun deleteAllDownloads() = busy {
        downloads.deleteAll()
        refreshDownloadsSize()
        "Descargas borradas"
    }

    fun deleteDownloadsOutside() = busy {
        downloads.deleteOutsideLibrary()
        refreshDownloadsSize()
        "Descargas borradas"
    }

    fun clearCache() = busy { "Caché limpiada: ${formatBytes(caches.clear())}" }

    fun refreshDownloadsSize() = viewModelScope.launch {
        val outside = downloads.outsideLibrary()
        _state.update { it.copy(downloadsOutside = outside) }
        _state.update { it.copy(downloadsBytes = downloads.usedBytes()) }
    }

    fun malAuthUrl(): String = malLogin.start()

    fun aniListAuthUrl(): String = aniListLogin.start()

    fun aniListLogout() = viewModelScope.launch {
        aniList.logout()
        _state.update { it.copy(aniListLoggedIn = false, status = "Sesión de AniList cerrada") }
    }

    /** La contraseña solo se usa aquí, para pedir la sesión. */
    fun mangaUpdatesLogin(user: String, password: String) = viewModelScope.launch {
        _state.update { it.copy(status = "Entrando en MangaUpdates…") }
        val message = runCatchingCancellable { mangaUpdates.login(user, password); progress.resume() }
            .fold({ "Sesión de MangaUpdates iniciada" }, { "MangaUpdates: ${it.userMessage()}" })
        _state.update { it.copy(status = message, mangaUpdatesLoggedIn = mangaUpdates.isLoggedIn()) }
    }

    fun mangaUpdatesLogout() = viewModelScope.launch {
        mangaUpdates.logout()
        _state.update { it.copy(mangaUpdatesLoggedIn = false, status = "Sesión de MangaUpdates cerrada") }
    }

    fun malLogout() = viewModelScope.launch {
        mal.logout()
        _state.update { it.copy(malLoggedIn = false, status = "Sesión de MyAnimeList cerrada") }
    }

    fun clearStatus() = _state.update { it.copy(status = null) }
}

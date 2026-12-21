package dev.hondana.app.ui.settings

import android.net.Uri
import android.provider.DocumentsContract
import dev.hondana.app.data.Backup
import dev.hondana.app.data.LocalFolder
import dev.hondana.app.data.SecurityPrefs
import dev.hondana.app.data.UpdatePrefs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.BuildConfig
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.userMessage
import dev.hondana.app.data.MalLoginCoordinator
import dev.hondana.app.data.ServerSettings
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.tracker.mal.MalTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsState(
    val form: ServerSettings = ServerSettings(),
    val status: String? = null,
    val malLoggedIn: Boolean = false,
    val malConfigured: Boolean = BuildConfig.MAL_CLIENT_ID.isNotBlank(),
    val downloadOnlyWifi: Boolean = true,
    val deleteAfterRead: Boolean = false,
    /** Espacio ocupado por las descargas, en bytes; null mientras se calcula. */
    val downloadsBytes: Long? = null,
    val updates: UpdatePrefs = UpdatePrefs(),
    val security: SecurityPrefs = SecurityPrefs(),
    /** Carpeta vigilada (nombre para mostrar) o null. */
    val folder: String? = null,
    val busy: Boolean = false,
)

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val sources: SourceManager,
    private val mal: MalTracker,
    private val malLogin: MalLoginCoordinator,
    private val downloads: DownloadRepository,
    private val backup: Backup,
    private val localFolder: LocalFolder,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    init {
        viewModelScope.launch {
            _state.update { it.copy(form = settings.current(), malLoggedIn = mal.isLoggedIn()) }
        }
        viewModelScope.launch {
            settings.downloadOnlyWifi.collect { v -> _state.update { it.copy(downloadOnlyWifi = v) } }
        }
        viewModelScope.launch {
            settings.deleteAfterRead.collect { v -> _state.update { it.copy(deleteAfterRead = v) } }
        }
        viewModelScope.launch { settings.security.collect { v -> _state.update { it.copy(security = v) } } }
        viewModelScope.launch {
            localFolder.folder.collect { uri ->
                val name = uri?.let { runCatching { DocumentsContract.getTreeDocumentId(it).substringAfter(':').ifEmpty { "Almacenamiento" } }.getOrNull() ?: it.toString() }
                _state.update { it.copy(folder = name) }
            }
        }
        viewModelScope.launch {
            settings.updates.collect { v -> _state.update { it.copy(updates = v) } }
        }
        refreshDownloadsSize()
        viewModelScope.launch {
            malLogin.message.collect { msg ->
                if (msg != null) _state.update { it.copy(status = msg, malLoggedIn = mal.isLoggedIn()) }
            }
        }
    }

    fun edit(transform: (ServerSettings) -> ServerSettings) = _state.update { it.copy(form = transform(it.form)) }

    /** Guarda y prueba la conexión con cada servidor configurado. */
    fun saveAndTest() = viewModelScope.launch {
        settings.save(_state.value.form)
        _state.update { it.copy(status = "Probando conexión…") }
        val active = sources.sources.first { list -> list.size == expectedSources() }
        val report = active.map { source ->
            source.ping().fold({ "✓ ${source.name}: conectado" }, { "✗ ${source.name}: ${it.userMessage()}" })
        }.joinToString("\n")
        _state.update { it.copy(status = report.ifEmpty { "No hay servidores configurados" }) }
    }

    private fun expectedSources(): Int = with(_state.value.form) {
        (if (kavitaUrl.isNotBlank() && kavitaApiKey.isNotBlank()) 1 else 0) + (if (suwayomiUrl.isNotBlank()) 1 else 0)
    }

    fun setDownloadOnlyWifi(value: Boolean) = viewModelScope.launch { settings.setDownloadOnlyWifi(value) }

    fun setDeleteAfterRead(value: Boolean) = viewModelScope.launch {
        settings.setDeleteAfterRead(value)
        if (value) {
            downloads.deleteReadIfEnabled()
            refreshDownloadsSize()
        }
    }

    /** Al guardarse, HondanaApp reprograma la comprobación periódica. */
    fun setUpdates(transform: (UpdatePrefs) -> UpdatePrefs) = viewModelScope.launch {
        settings.saveUpdates(transform(_state.value.updates))
    }

    fun setSecurity(transform: (SecurityPrefs) -> SecurityPrefs) = viewModelScope.launch {
        settings.saveSecurity(transform(_state.value.security))
    }

    private fun busy(work: suspend () -> String) = viewModelScope.launch {
        _state.update { it.copy(busy = true) }
        val message = runCatching { work() }.getOrElse { it.userMessage() }
        _state.update { it.copy(busy = false, status = message) }
    }

    fun exportBackup(uri: Uri) = busy { "Copia guardada: ${backup.export(uri)} series" }

    fun restoreBackup(uri: Uri) = busy {
        val r = backup.restore(uri)
        buildString {
            append("Copia restaurada: ${r.series} series, ${r.chapters} capítulos")
            if (r.skippedLocal > 0) append(". ${r.skippedLocal} archivos del móvil no estaban (vuelve a importarlos)")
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

    fun deleteAllDownloads() = viewModelScope.launch {
        downloads.deleteAll()
        _state.update { it.copy(status = "Descargas borradas") }
        refreshDownloadsSize()
    }

    private fun refreshDownloadsSize() = viewModelScope.launch {
        _state.update { it.copy(downloadsBytes = downloads.usedBytes()) }
    }

    fun malAuthUrl(): String = malLogin.start()

    fun malLogout() = viewModelScope.launch {
        mal.logout()
        _state.update { it.copy(malLoggedIn = false, status = "Sesión de MyAnimeList cerrada") }
    }
}

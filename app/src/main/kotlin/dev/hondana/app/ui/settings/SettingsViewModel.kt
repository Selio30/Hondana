package dev.hondana.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.BuildConfig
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
)

class SettingsViewModel(
    private val settings: SettingsRepository,
    private val sources: SourceManager,
    private val mal: MalTracker,
    private val malLogin: MalLoginCoordinator,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    init {
        viewModelScope.launch {
            _state.update { it.copy(form = settings.current(), malLoggedIn = mal.isLoggedIn()) }
        }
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
            source.ping().fold({ "✓ ${source.name}: conectado" }, { "✗ ${source.name}: ${it.message}" })
        }.joinToString("\n")
        _state.update { it.copy(status = report.ifEmpty { "No hay servidores configurados" }) }
    }

    private fun expectedSources(): Int = with(_state.value.form) {
        (if (kavitaUrl.isNotBlank() && kavitaApiKey.isNotBlank()) 1 else 0) + (if (suwayomiUrl.isNotBlank()) 1 else 0)
    }

    fun malAuthUrl(): String = malLogin.start()

    fun malLogout() = viewModelScope.launch {
        mal.logout()
        _state.update { it.copy(malLoggedIn = false, status = "Sesión de MyAnimeList cerrada") }
    }
}

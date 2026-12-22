package dev.hondana.app.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.userMessage
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.source.api.ServerDownloads
import dev.hondana.source.api.ServerDownloadsSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ServerDownloadsState(
    /** Hay un servidor configurado que descarga por su cuenta. */
    val available: Boolean = false,
    /** null hasta la primera respuesta. */
    val downloads: ServerDownloads? = null,
    val resuming: Boolean = false,
    val error: String? = null,
) {
    /** Le quedan capítulos y no los está bajando. */
    val stopped get() = downloads != null && !downloads.running && downloads.pending > 0
}

/** Lo que está bajando el servidor (Suwayomi) a su biblioteca, que es de donde lee Kavita. */
class ServerDownloadsViewModel(private val source: suspend () -> ServerDownloadsSource?) : ViewModel() {

    private val _state = MutableStateFlow(ServerDownloadsState())
    val state: StateFlow<ServerDownloadsState> = _state.asStateFlow()
    private var watching: Job? = null

    init {
        viewModelScope.launch { _state.update { it.copy(available = source() != null) } }
    }

    /** Pregunta cada pocos segundos. Llamar mientras se vea la pestaña. */
    fun watch() {
        watching?.cancel()
        watching = viewModelScope.launch {
            while (true) {
                refresh()
                delay(POLL_MS)
            }
        }
    }

    fun stopWatching() {
        watching?.cancel()
    }

    private suspend fun refresh() {
        runCatchingCancellable { source()?.serverDownloads() }.fold(
            { downloads -> _state.update { it.copy(downloads = downloads, resuming = it.resuming && downloads?.running == false, error = null) } },
            { failure -> _state.update { it.copy(error = failure.userMessage()) } },
        )
    }

    /** El servidor puede tardar medio minuto en contestar aunque ya haya arrancado: quien lo confirma es [refresh]. */
    fun resume() {
        if (_state.value.resuming) return
        _state.update { it.copy(resuming = true) }
        viewModelScope.launch { runCatchingCancellable { source()?.resumeServerDownloads() } }
        viewModelScope.launch {
            delay(RESUME_TIMEOUT_MS)
            _state.update { it.copy(resuming = false) }
        }
    }

    private companion object {
        const val POLL_MS = 4_000L
        const val RESUME_TIMEOUT_MS = 40_000L
    }
}

package dev.hondana.app.ui.finder

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.FinderCandidate
import dev.hondana.app.data.FinderJob
import dev.hondana.app.data.FinderSearch
import dev.hondana.app.data.FinderWork
import dev.hondana.app.data.MangaFinder
import dev.hondana.app.data.userMessage
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FinderState(
    /** null hasta que se leen los ajustes. */
    val configured: Boolean? = null,
    val search: FinderSearch = FinderSearch.None,
    val job: FinderJob? = null,
    /** Se está mandando una orden al servidor. */
    val sending: Boolean = false,
    val error: String? = null,
) {
    val searching get() = search is FinderSearch.Running
}

/** Buscar y añadir series con el buscador del servidor. Todo ocurre allí: aquí se pide y se pregunta cómo va. */
class FinderViewModel(private val finder: MangaFinder) : ViewModel() {

    private val _state = MutableStateFlow(FinderState())
    val state: StateFlow<FinderState> = _state.asStateFlow()
    private var watching: Job? = null

    /** Sigue la búsqueda y el trabajo del servidor hasta que acaben. Llamar mientras se vea la pantalla. */
    fun watch() {
        watching?.cancel()
        watching = viewModelScope.launch {
            val configured = finder.configured.first()
            _state.update { it.copy(configured = configured) }
            while (configured && refresh() && (_state.value.searching || _state.value.job?.status == FinderJob.Status.RUNNING)) {
                delay(POLL_MS)
            }
        }
    }

    fun stopWatching() {
        watching?.cancel()
    }

    private suspend fun refresh(): Boolean = runCatchingCancellable { finder.search() to finder.job() }.fold(
        { (search, job) -> _state.update { it.copy(search = search, job = job, error = null) }; true },
        { failure -> _state.update { it.copy(error = failure.userMessage()) }; false },
    )

    fun search(title: String, onlySpain: Boolean) = send { finder.startSearch(title, onlySpain) }

    fun searchSources(title: String, onlySpain: Boolean) = send { finder.searchSources(title, onlySpain) }

    fun add(work: FinderWork, onlySpain: Boolean) = send { finder.add(work, onlySpain) }

    fun add(candidate: FinderCandidate, onlySpain: Boolean) = send { finder.add(candidate, onlySpain) }

    fun addBest(title: String, onlySpain: Boolean) = send { finder.addBest(title, onlySpain) }

    fun addNovel(titleOrLink: String) = send { finder.addNovel(titleOrLink) }

    private fun send(order: suspend () -> Unit) {
        if (_state.value.sending) return
        viewModelScope.launch {
            _state.update { it.copy(sending = true, error = null) }
            val result = runCatchingCancellable { order() }
            _state.update { it.copy(sending = false, error = result.exceptionOrNull()?.userMessage()) }
            if (result.isSuccess) watch()
        }
    }

    private companion object {
        const val POLL_MS = 2_000L
    }
}

package dev.hondana.app.ui.link

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.LibraryLinker
import dev.hondana.app.data.LinkProposal
import dev.hondana.app.data.LinkReport
import dev.hondana.app.data.userMessage
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LinkStep {
    data object Start : LinkStep
    data class Working(val linking: Boolean, val done: Int = 0, val total: Int = 0) : LinkStep

    /** [selected]: ids de las series que se van a vincular. */
    data class Review(val proposals: List<LinkProposal>, val selected: Set<Long>) : LinkStep
    data class Done(val report: LinkReport) : LinkStep
}

data class LinkLibraryState(val step: LinkStep = LinkStep.Start, val error: String? = null)

class LinkLibraryViewModel(private val linker: LibraryLinker) : ViewModel() {

    private val _state = MutableStateFlow(LinkLibraryState())
    val state: StateFlow<LinkLibraryState> = _state.asStateFlow()

    fun search() = work(linking = false) { onProgress ->
        val proposals = linker.propose(onProgress)
        // Solo va marcado lo seguro: lo demás lo confirma el usuario.
        LinkStep.Review(proposals, proposals.filter { it.match == LinkProposal.Match.EXACT }.mapTo(HashSet()) { it.series.id })
    }

    fun toggle(seriesId: Long) = _state.update { s ->
        val review = s.step as? LinkStep.Review ?: return@update s
        s.copy(step = review.copy(selected = if (seriesId in review.selected) review.selected - seriesId else review.selected + seriesId))
    }

    /** Marca todas las de un grupo, o las desmarca si ya lo estaban. */
    fun toggleAll(seriesIds: Set<Long>) = _state.update { s ->
        val review = s.step as? LinkStep.Review ?: return@update s
        s.copy(step = review.copy(selected = if (review.selected.containsAll(seriesIds)) review.selected - seriesIds else review.selected + seriesIds))
    }

    fun link() {
        val review = _state.value.step as? LinkStep.Review ?: return
        val chosen = review.proposals.filter { it.series.id in review.selected && it.ids.isNotEmpty() }
        if (chosen.isNotEmpty()) work(linking = true) { onProgress -> LinkStep.Done(linker.link(chosen, onProgress)) }
    }

    private fun work(linking: Boolean, block: suspend ((Int, Int) -> Unit) -> LinkStep) {
        val before = _state.value.step
        _state.value = LinkLibraryState(LinkStep.Working(linking))
        viewModelScope.launch {
            val result = runCatchingCancellable { block { done, total -> _state.update { it.copy(step = LinkStep.Working(linking, done, total)) } } }
            _state.value = result.fold({ LinkLibraryState(it) }, { LinkLibraryState(before, it.userMessage()) })
        }
    }
}

package dev.hondana.app.ui.feed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.HiddenSeries
import dev.hondana.app.data.LibraryUpdates
import dev.hondana.app.data.userMessage
import dev.hondana.core.database.ChapterWithSeries
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class UpdatesUi(val chapters: List<ChapterWithSeries> = emptyList(), val checking: Boolean = false, val loaded: Boolean = false)

/** Pestaña Novedades: capítulos aparecidos al refrescar, del más reciente al más antiguo. */
class UpdatesViewModel(db: HondanaDatabase, private val updates: LibraryUpdates, hidden: HiddenSeries) : ViewModel() {

    val state: StateFlow<UpdatesUi> = combine(db.chapterDao().observeUpdates(), hidden.ids, updates.running) { chapters, hidden, running ->
        UpdatesUi(chapters.filterNot { it.chapter.seriesId in hidden }, running, loaded = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UpdatesUi())

    private val _message = MutableStateFlow<String?>(null)
    /** Resultado de la última búsqueda manual, para mostrarlo una vez. */
    val message: StateFlow<String?> = _message

    fun checkNow() = viewModelScope.launch { _message.value = runCatchingCancellable { updates.runNow()?.message() }.getOrElse { it.userMessage() } }

    fun messageShown() { _message.value = null }
}

/** Pestaña Historial: el último capítulo leído de cada serie. */
class HistoryViewModel(private val db: HondanaDatabase, hidden: HiddenSeries) : ViewModel() {

    val state: StateFlow<List<ChapterWithSeries>?> =
        combine(db.chapterDao().observeHistory(), hidden.ids) { chapters, hidden -> chapters.filterNot { it.chapter.seriesId in hidden } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun forget(seriesId: Long) = viewModelScope.launch { db.chapterDao().forget(seriesId) }

    fun forgetAll() = viewModelScope.launch { db.chapterDao().clearAllHistory() }
}

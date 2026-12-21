package dev.hondana.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.LibraryFilter
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LibraryRepository
import dev.hondana.app.data.SettingsRepository
import dev.hondana.core.database.CategoryEntity
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.userMessage
import dev.hondana.app.data.SourceManager
import dev.hondana.app.data.nextToRead
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUi(
    val series: List<SeriesWithUnread> = emptyList(),
    val continueReading: List<SeriesEntity> = emptyList(),
    val prefs: LibraryPrefs = LibraryPrefs(),
    val categories: List<CategoryEntity> = emptyList(),
    /** Categoría elegida; null = todas. */
    val category: Long? = null,
    val query: String = "",
    val refreshing: Boolean = false,
    val noSources: Boolean = false,
    val errors: List<String> = emptyList(),
) {
    val filter: MediaKind? get() = prefs.kind
}

class LibraryViewModel(
    private val library: LibraryRepository,
    private val sources: SourceManager,
    private val db: HondanaDatabase,
    private val local: LocalLibrary,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val category = MutableStateFlow<Long?>(null)
    private val status = MutableStateFlow(Triple(false, false, emptyList<String>()))

    private val data = combine(
        library.observeLibrary(),
        library.observeContinueReading(),
        settings.library,
        db.categoryDao().observeAll(),
    ) { all, recent, prefs, categories -> Data(all, recent, prefs, categories) }

    private data class Data(
        val all: List<SeriesWithUnread>,
        val recent: List<SeriesEntity>,
        val prefs: LibraryPrefs,
        val categories: List<CategoryEntity>,
    )

    val state: StateFlow<LibraryUi> = combine(data, query, category, status) { d, q, cat, (refreshing, noSources, errors) ->
        // Si se borra la categoría elegida, se vuelve a "Todas".
        val selected = cat?.takeIf { id -> d.categories.any { it.id == id } }
        LibraryUi(
            series = LibraryFilter.apply(d.all, d.prefs, q, selected),
            continueReading = d.recent,
            prefs = d.prefs,
            categories = d.categories,
            category = selected,
            query = q,
            refreshing = refreshing,
            noSources = noSources && d.all.isEmpty(),
            errors = errors,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUi(refreshing = true))

    fun setFilter(kind: MediaKind?) = updatePrefs { it.copy(kind = kind) }
    fun setQuery(q: String) { query.value = q }
    fun setCategory(id: Long?) { category.value = id }

    fun updatePrefs(transform: (LibraryPrefs) -> LibraryPrefs) = viewModelScope.launch {
        settings.saveLibrary(transform(state.value.prefs))
    }

    init {
        refresh()
        // Refresca de nuevo si cambian los servidores configurados.
        viewModelScope.launch {
            sources.sources.map { list -> list.map { it.id } }.distinctUntilChanged().drop(1).collect { refresh() }
        }
    }


    fun refresh() = viewModelScope.launch {
        val noSources = sources.awaitSources().isEmpty()
        status.value = Triple(!noSources, noSources, emptyList())
        if (noSources) return@launch
        val errors = library.refresh()
        status.value = Triple(false, false, errors)
    }

    /**
     * Añade a la biblioteca archivos EPUB o CBZ del móvil. Devuelve un mensaje para el usuario y,
     * si se importó un único archivo, el id de su serie para abrirla.
     */
    suspend fun import(uris: List<android.net.Uri>): Pair<String, Long?> {
        val ids = ArrayList<Long>()
        val errors = ArrayList<String>()
        for (uri in uris) {
            runCatching { local.import(uri) }.onSuccess(ids::add).onFailure { errors += it.userMessage("No se pudo importar") }
        }
        val message = when {
            errors.isEmpty() && ids.size == 1 -> "Añadido a la biblioteca"
            errors.isEmpty() -> "${ids.size} archivos añadidos a la biblioteca"
            ids.isEmpty() -> errors.first()
            else -> "${ids.size} añadidos; ${errors.size} no se pudieron importar: ${errors.first()}"
        }
        return message to ids.singleOrNull()
    }

    /** Capítulo por el que continuar una serie de "Seguir leyendo". */
    suspend fun chapterToContinue(seriesId: Long): ChapterEntity? = db.chapterDao().forSeries(seriesId).nextToRead()
}

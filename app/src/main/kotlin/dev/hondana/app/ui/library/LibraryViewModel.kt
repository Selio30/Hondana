package dev.hondana.app.ui.library

import dev.hondana.app.data.AppMessages
import dev.hondana.core.model.runCatchingCancellable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.hondana.app.data.DownloadRepository
import dev.hondana.app.data.LibraryExplore
import dev.hondana.app.data.LibraryFilter
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.app.data.LibraryRepository
import dev.hondana.app.data.LocalLibrary
import dev.hondana.app.data.sourceLabel
import dev.hondana.app.data.SeriesRepository
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.data.nextToRead
import dev.hondana.app.data.userMessage
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesCategoryEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

data class LibraryUi(
    val allSeries: List<SeriesWithUnread> = emptyList(),
    val series: List<SeriesWithUnread> = emptyList(),
    val continueReading: List<SeriesEntity> = emptyList(),
    val prefs: LibraryPrefs = LibraryPrefs(),
    val categories: List<CategoryEntity> = emptyList(),
    /** Categoría elegida; null = todas. */
    val category: Long? = null,
    val query: String = "",
    val genre: String? = null,
    val explore: LibraryExplore = LibraryExplore.SERIES,
    val exploreGroup: String? = null,
    val sources: List<Pair<String, String>> = emptyList(),
    val refreshing: Boolean = false,
    val noSources: Boolean = false,
    val errors: List<String> = emptyList(),
    val randomSeed: Int = 0,
) {
    val filter: MediaKind? get() = prefs.kind

    fun forCategory(catId: Long?): List<SeriesWithUnread> =
        LibraryFilter.apply(allSeries, prefs, query, catId, genre, randomSeed)

    fun countForCategory(catId: Long?): Int =
        allSeries.count { (catId == null || catId in it.categories) && !LibraryFilter.hidden(it, prefs) }

    /** Las series que hay a la vista: al explorar por autor o formato, solo las del grupo elegido. */
    val shown: List<SeriesWithUnread> get() = exploreGroup?.let { filterByExploreGroup(series, explore, it) } ?: series

    /** Lo que se busca sí está en la biblioteca, pero algo no deja verlo: la categoría o el género que se miran, o los filtros. */
    val searchHidden: Hidden?
        get() = if (query.isBlank() || series.isNotEmpty()) null else Hidden.entries.firstOrNull { found(it).isNotEmpty() }

    /** La que tapa «Ocultar +18», si lo que se busca es solo ella: se puede abrir su ficha sin enseñar las demás. */
    val onlyAdult: SeriesEntity? get() = if (searchHidden == Hidden.ADULT) found(Hidden.ADULT).singleOrNull()?.series else null

    private fun found(hidden: Hidden) = LibraryFilter.apply(allSeries, hidden.seenWith(prefs), query, null)
}

/** Qué hay que quitar, como mínimo, para que se vea lo que se busca. */
enum class Hidden {
    PLACE, FILTERS, ADULT;

    fun seenWith(prefs: LibraryPrefs): LibraryPrefs = when (this) {
        PLACE -> prefs
        FILTERS -> prefs.withoutFilters()
        ADULT -> prefs.withoutFilters().copy(hideAdult = false)
    }
}

class LibraryViewModel(
    private val library: LibraryRepository,
    private val sources: SourceManager,
    private val db: HondanaDatabase,
    private val local: LocalLibrary,
    private val settings: SettingsRepository,
    private val seriesRepo: SeriesRepository,
    private val downloads: DownloadRepository,
    private val messages: AppMessages,
    private val appScope: CoroutineScope,
) : ViewModel() {

    /** Lo que se ha pedido se termina aunque se cambie de pantalla. */
    private fun work(block: suspend () -> Unit): Job = appScope.launch { block() }

    private val query = MutableStateFlow("")
    private val category = MutableStateFlow<Long?>(null)
    private val genre = MutableStateFlow<String?>(null)
    private val explore = MutableStateFlow(LibraryExplore.SERIES to (null as String?))
    private val randomSeed = MutableStateFlow(Random.nextInt())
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

    private val filters = combine(query, category, genre, explore, randomSeed) { q, cat, g, exp, seed ->
        Filters(q, cat, g, exp.first, exp.second, seed)
    }

    private data class Filters(
        val query: String,
        val category: Long?,
        val genre: String?,
        val explore: LibraryExplore,
        val exploreGroup: String?,
        val seed: Int,
    )

    val state: StateFlow<LibraryUi> = combine(data, filters, status) { d, f, (refreshing, noSources, errors) ->
        val selected = f.category?.takeIf { id -> d.categories.any { it.id == id } }
        val sourceIds = d.all.mapTo(sortedSetOf()) { it.series.sourceId }
        val prefs = d.prefs.forSources(sourceIds)
        val baseList = LibraryFilter.apply(d.all, prefs, f.query, selected, f.genre, f.seed)
        val hidden = d.all.filter { LibraryFilter.hidden(it, prefs) }.mapTo(HashSet()) { it.series.id }
        val availableSources = sourceIds.map { id -> id to sourceLabel(id) }
        LibraryUi(
            allSeries = d.all,
            series = baseList,
            continueReading = d.recent.filterNot { it.id in hidden },
            prefs = prefs,
            categories = d.categories,
            category = selected,
            query = f.query,
            genre = f.genre,
            explore = f.explore,
            exploreGroup = f.exploreGroup,
            sources = availableSources,
            refreshing = refreshing,
            noSources = noSources && d.all.isEmpty(),
            errors = errors,
            randomSeed = f.seed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUi(refreshing = true))

    fun setFilter(kind: MediaKind?) = updatePrefs { it.copy(kind = kind) }
    fun setQuery(q: String) { query.value = q }
    fun setCategory(id: Long?) { category.value = id }
    fun setGenre(value: String?) { genre.value = value?.takeIf { it.isNotBlank() } }
    fun setExplore(mode: LibraryExplore) {
        explore.value = mode to null
        // Al explorar no se ven las pestañas: se quedaría en una categoría sin que nada lo dijera.
        if (mode != LibraryExplore.SERIES) category.value = null
    }
    fun setExploreGroup(group: String?) { explore.value = explore.value.first to group }
    fun reshuffle() { randomSeed.value = Random.nextInt() }

    /** Quita lo justo para que se vea lo que se busca. «Ocultar +18» vale para toda la app: solo se quita si es lo que la tapa. */
    fun revealSearch() {
        val hidden = state.value.searchHidden ?: return
        category.value = null
        genre.value = null
        explore.value = LibraryExplore.SERIES to null
        if (hidden != Hidden.PLACE) updatePrefs(hidden::seenWith)
    }

    fun updatePrefs(transform: (LibraryPrefs) -> LibraryPrefs) = viewModelScope.launch {
        settings.saveLibrary(transform(state.value.prefs))
    }

    init {
        refresh()
        // Refresca de nuevo si cambian los servidores configurados.
        viewModelScope.launch {
            sources.sources.drop(1).collect { refresh() }
        }
    }

    /** [quiet]: se vuelve a probar sin que se note, con el aviso de que algo falla puesto hasta que conteste. */
    fun refresh(quiet: Boolean = false) = viewModelScope.launch {
        val noSources = sources.awaitSources().isEmpty()
        if (!quiet) status.value = Triple(!noSources, noSources, emptyList())
        if (noSources) return@launch
        var errors = library.refresh()
        // Un fallo puntual (red aún despertando, app recién actualizada) se reintenta una vez antes de mostrarlo.
        if (errors.isNotEmpty()) {
            delay(RETRY_DELAY_MS)
            errors = library.refresh()
        }
        status.value = Triple(false, false, errors)
        // Después, para no hacer esperar: la ficha de las recién añadidas, que dice si son +18 y qué capítulos tienen.
        seriesRepo.loadNew()
    }

    // ---- Acciones rápidas y selección múltiple ----

    fun toggleFavorite(seriesId: Long, current: Boolean) = work { db.seriesDao().setFavorite(seriesId, !current) }

    fun forget(seriesId: Long) = work { db.chapterDao().forget(seriesId) }

    fun createCategory(name: String, seriesIds: Collection<Long> = emptyList()) = work {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: return@work
        val id = db.categoryDao().insert(CategoryEntity(name = clean, position = state.value.categories.size))
        seriesIds.forEach { db.categoryDao().link(SeriesCategoryEntity(it, id)) }
    }

    fun deleteCategory(categoryId: Long) = work { db.categoryDao().remove(categoryId) }

    fun batchSetFavorite(ids: Collection<Long>, favorite: Boolean) = work {
        if (ids.isNotEmpty()) db.seriesDao().setFavoriteAll(ids.toList(), favorite)
    }

    fun batchSetStatus(ids: Collection<Long>, status: ReadingStatus?) = work {
        if (ids.isNotEmpty()) seriesRepo.setStatus(ids.toList(), status)
    }

    fun batchSetAdult(ids: Collection<Long>, adult: Boolean) = work {
        if (ids.isNotEmpty()) db.seriesDao().setAdult(ids.toList(), adult)
    }

    fun batchAssignCategory(ids: Collection<Long>, categoryId: Long, add: Boolean) = work {
        ids.forEach { sId ->
            if (add) db.categoryDao().link(SeriesCategoryEntity(sId, categoryId))
            else db.categoryDao().unlink(sId, categoryId)
        }
    }

    /** Los capítulos de varias series. Los de una que nunca se ha abierto aún no se conocen: se piden antes. */
    private suspend fun eachWithChapters(ids: Collection<Long>, block: suspend (List<ChapterEntity>) -> Unit) {
        var failed = 0
        for (id in ids) {
            if (db.chapterDao().forSeries(id).isEmpty() && runCatchingCancellable { seriesRepo.refresh(id) }.isFailure) { failed++; continue }
            block(db.chapterDao().forSeries(id))
        }
        if (failed > 0) messages.show(if (failed == 1) "No se pudieron cargar los capítulos de 1 serie" else "No se pudieron cargar los capítulos de $failed series")
    }

    fun batchMarkRead(ids: Collection<Long>, read: Boolean) = work {
        eachWithChapters(ids) { all ->
            val chapters = all.filter { it.isRead != read }
            if (chapters.isNotEmpty()) seriesRepo.setRead(chapters, read)
        }
    }

    fun batchDownloadUnread(ids: Collection<Long>) = work {
        eachWithChapters(ids) { all -> downloads.enqueue(all.filterNot { it.isRead }) }
        if (downloads.paused.first()) messages.show("En la cola, pero las descargas están en pausa: se reanudan en Más → Descargas")
    }

    /**
     * Añade a la biblioteca archivos EPUB, CBZ o PDF del móvil, aunque mientras tanto se cambie de pantalla. Si se importó un
     * único archivo, devuelve el id de su serie para abrirla.
     */
    fun import(uris: List<android.net.Uri>): Deferred<Long?> = appScope.async {
        messages.show("Importando…")
        val done = ArrayList<LocalLibrary.Imported>()
        val errors = ArrayList<String>()
        for (uri in uris) {
            runCatchingCancellable { local.import(uri) }.onSuccess(done::add).onFailure { errors += it.userMessage("No se pudo importar") }
        }
        val new = done.count { it.isNew }
        val repeated = done.size - new
        val message = listOfNotNull(
            when {
                new == 1 -> "Añadido a la biblioteca"
                new > 1 -> "$new archivos añadidos a la biblioteca"
                else -> null
            },
            when {
                repeated == 1 && done.size == 1 -> "Ya estaba en la biblioteca"
                repeated > 0 -> "$repeated ya estaban"
                else -> null
            },
            when {
                errors.size == 1 && uris.size == 1 -> errors.first()
                errors.isNotEmpty() -> "${errors.size} no se pudieron importar: ${errors.first()}"
                else -> null
            },
        ).joinToString("; ")
        messages.show(message)
        done.singleOrNull()?.seriesId
    }

    /** Capítulo por el que continuar una serie de "Seguir leyendo", contando con lo que se haya leído en la web del servidor. */
    suspend fun chapterToContinue(seriesId: Long): ChapterEntity? {
        seriesRepo.catchUp(seriesId)
        return db.chapterDao().forSeries(seriesId).nextToRead()
    }

    companion object {
        fun sourceShort(sourceId: String): String = when (sourceId) {
            LocalLibrary.SOURCE_ID -> "L"
            "kavita" -> "K"
            "suwayomi" -> "S"
            else -> sourceId.take(1).uppercase()
        }
    }
}

private const val RETRY_DELAY_MS = 3_000L

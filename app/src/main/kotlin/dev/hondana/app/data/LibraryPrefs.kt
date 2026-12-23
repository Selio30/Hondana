package dev.hondana.app.data

import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import kotlinx.serialization.Serializable
import dev.hondana.core.model.PublicationStatus

enum class LibraryDisplay { COMFORTABLE, COMPACT, COVER_ONLY, LIST }

enum class LibrarySort { TITLE, LAST_READ, UNREAD, ADDED, UPDATED, TRACKER_SCORE, TOTAL_CHAPTERS, RANDOM }

/** Modo de exploración en la biblioteca (estilo ReadEra). */
enum class LibraryExplore { SERIES, AUTHORS, FORMATS, COLLECTIONS }

/** Cómo se ve y se filtra la biblioteca. Se guarda en DataStore. */
@Serializable
data class LibraryPrefs(
    val display: LibraryDisplay = LibraryDisplay.COMFORTABLE,
    val sort: LibrarySort = LibrarySort.TITLE,
    val descending: Boolean = false,
    val badgeUnread: Boolean = true,
    val badgeDownloaded: Boolean = true,
    val badgeLocal: Boolean = true,
    /** Muestra una etiqueta discreta del servidor (Kavita / Suwayomi / Local). */
    val badgeSource: Boolean = true,
    val kind: MediaKind? = null,
    /** Filtrar por fuente ("kavita", "suwayomi", "local"); null = todas. */
    val sourceId: String? = null,
    val status: ReadingStatus? = null,
    val tracked: TriFilter = TriFilter.ALL,
    val onlyUnread: Boolean = false,
    val onlyDownloaded: Boolean = false,
    val onlyFavorites: Boolean = false,
    /** No enseña las series que ya se han terminado, salvo al buscarlas. */
    val hideCompleted: Boolean = false,
    /** No enseña las que son solo para adultos. */
    val hideAdult: Boolean = false,
    val showContinue: Boolean = true,
    /** Columnas en vertical (0 = automático). */
    val columnsPortrait: Int = 0,
    /** Columnas en horizontal (0 = automático). */
    val columnsLandscape: Int = 0,
    /** Mostrar categorías como pestañas deslizables arriba. */
    val categoryTabs: Boolean = true,
    /** Mostrar el número de series dentro de cada pestaña de categoría. */
    val showTabCount: Boolean = true,
    /** Series de Suwayomi en la biblioteca: por defecto ocultas, Kavita ya tiene las mismas. */
    val suwayomi: SuwayomiVisibility = SuwayomiVisibility.HIDDEN,
) {
    val hasFilters: Boolean
        get() = status != null || sourceId != null || tracked != TriFilter.ALL || onlyUnread || onlyDownloaded || onlyFavorites || hideCompleted || hideAdult

    /** «Ocultar +18» se queda: no es un filtro de paso, sino algo que se decide para toda la app. */
    fun withoutFilters(): LibraryPrefs = copy(
        kind = null, status = null, sourceId = null, tracked = TriFilter.ALL, onlyUnread = false, onlyDownloaded = false, onlyFavorites = false,
        hideCompleted = false,
    )

    /**
     * Sin el filtro por fuente si ya no queda ninguna serie de ella (p. ej. al quitar el último archivo
     * del móvil): su botón deja de verse y no habría forma de desactivarlo.
     */
    fun forSources(present: Set<String>): LibraryPrefs =
        if (sourceId == null || sourceId in present) this else copy(sourceId = null)
}

/** Comprobación de capítulos nuevos en segundo plano. */
@Serializable
data class UpdatePrefs(
    /** Cada cuántas horas; 0 = nunca. */
    val intervalHours: Int = 24,
    val onlyWifi: Boolean = true,
    val onlyCharging: Boolean = false,
    /** Solo comprobar series en las que ya se ha leído o empezado algo. */
    val onlyStarted: Boolean = false,
    /** No mira las series terminadas (por el servidor o marcadas como completadas). */
    val skipCompleted: Boolean = true,
    /** Categorías incluidas; vacío = todas. */
    val includedCategoryIds: Set<Long> = emptySet(),
)

object LibraryFilter {

    /** No leídos de una serie: los capítulos locales o, si aún no se han pedido, lo que dice el servidor. */
    fun unread(item: SeriesWithUnread): Int = if (item.chapterCount > 0) item.unreadCount else item.series.remoteUnread ?: 0

    /** Terminada: la has marcado tú, lo dice su seguimiento o está leída entera y la obra ya ha acabado. */
    fun completed(item: SeriesWithUnread): Boolean {
        val s = item.series
        val allRead = if (item.chapterCount > 0) item.unreadCount == 0 else s.remoteUnread == 0
        val ended = s.status == PublicationStatus.COMPLETED || s.status == PublicationStatus.CANCELLED
        // Un estado puesto a mano («Leyendo» al releerla) manda sobre el del seguimiento.
        return s.readingStatus == ReadingStatus.COMPLETED || s.readingStatus == null && item.trackCompleted || allRead && ended
    }

    /** Si la quitan de la vista «Ocultar completadas» u «Ocultar +18». */
    fun hidden(item: SeriesWithUnread, prefs: LibraryPrefs, searching: Boolean = false): Boolean =
        prefs.hideAdult && item.series.isAdult ||
            // Quien busca una serie por su nombre, o pide ver las completadas, quiere encontrarla.
            prefs.hideCompleted && !searching && prefs.status != ReadingStatus.COMPLETED && completed(item)

    /** Filtra y ordena. [category] null = todas. */
    fun apply(
        all: List<SeriesWithUnread>,
        prefs: LibraryPrefs,
        query: String,
        category: Long?,
        genre: String? = null,
        randomSeed: Int = 0,
    ): List<SeriesWithUnread> {
        val q = query.trim()
        val filtered = all.filter { item ->
            val s = item.series
            (category == null || category in item.categories) &&
                (prefs.kind == null || s.kind == prefs.kind) &&
                (prefs.sourceId == null || s.sourceId == prefs.sourceId) &&
                (prefs.status == null || s.readingStatus == prefs.status) &&
                prefs.tracked.matches(item.tracked) &&
                (!prefs.onlyUnread || unread(item) > 0) &&
                (!prefs.onlyDownloaded || item.downloadedCount > 0) &&
                (!prefs.onlyFavorites || s.favorite) &&
                !hidden(item, prefs, searching = q.isNotBlank()) &&
                (genre.isNullOrBlank() || s.genres.split(',').any { Genres.same(it, genre) }) &&
                (q.isBlank() || s.title.contains(q, ignoreCase = true) || s.authors.contains(q, ignoreCase = true) || s.genres.contains(q, ignoreCase = true) || Genres.of(s.genres).any { it.contains(q, ignoreCase = true) })
        }
        val byTitle = compareBy<SeriesWithUnread, String>(String.CASE_INSENSITIVE_ORDER) { it.series.title }
        val sorted = if (prefs.sort == LibrarySort.RANDOM) {
            filtered.sortedBy { (it.series.id.hashCode() xor randomSeed) * 2654435761L }
        } else {
            val comparator: Comparator<SeriesWithUnread> = when (prefs.sort) {
                LibrarySort.TITLE -> byTitle
                // Lo más reciente primero de forma natural; "descendente" lo invierte.
                LibrarySort.LAST_READ -> compareByDescending<SeriesWithUnread> { it.series.lastReadAtEpochMs ?: 0L }.then(byTitle)
                LibrarySort.UNREAD -> compareByDescending<SeriesWithUnread> { unread(it) }.then(byTitle)
                LibrarySort.ADDED -> compareByDescending<SeriesWithUnread> { it.series.addedAtEpochMs ?: 0L }.then(byTitle)
                LibrarySort.UPDATED -> compareByDescending<SeriesWithUnread> { it.latestFetchedAtEpochMs ?: 0L }.then(byTitle)
                LibrarySort.TRACKER_SCORE -> compareByDescending<SeriesWithUnread> { it.trackScore ?: 0 }.then(byTitle)
                LibrarySort.TOTAL_CHAPTERS -> compareByDescending<SeriesWithUnread> { it.chapterCount }.then(byTitle)
                LibrarySort.RANDOM -> byTitle
            }
            filtered.sortedWith(comparator)
        }
        return if (prefs.descending) sorted.reversed() else sorted
    }
}

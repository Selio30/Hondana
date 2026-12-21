package dev.hondana.app.data

import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import kotlinx.serialization.Serializable

enum class LibraryDisplay { COMFORTABLE, COMPACT, LIST }

enum class LibrarySort { TITLE, LAST_READ, UNREAD, ADDED, UPDATED }

/** Cómo se ve y se filtra la biblioteca. Se guarda en DataStore. */
@Serializable
data class LibraryPrefs(
    val display: LibraryDisplay = LibraryDisplay.COMFORTABLE,
    val sort: LibrarySort = LibrarySort.TITLE,
    val descending: Boolean = false,
    val badgeUnread: Boolean = true,
    val badgeDownloaded: Boolean = true,
    val badgeLocal: Boolean = true,
    val kind: MediaKind? = null,
    val status: ReadingStatus? = null,
    val onlyUnread: Boolean = false,
    val onlyDownloaded: Boolean = false,
    val onlyFavorites: Boolean = false,
    val showContinue: Boolean = true,
) {
    val hasFilters: Boolean get() = status != null || onlyUnread || onlyDownloaded || onlyFavorites
}

/** Comprobación de capítulos nuevos en segundo plano. */
@Serializable
data class UpdatePrefs(
    /** Cada cuántas horas; 0 = nunca. */
    val intervalHours: Int = 24,
    val onlyWifi: Boolean = true,
    /** No mira las series terminadas (por el servidor o marcadas como completadas). */
    val skipCompleted: Boolean = true,
)

object LibraryFilter {

    /** No leídos de una serie: los capítulos locales o, si aún no se han pedido, lo que dice el servidor. */
    fun unread(item: SeriesWithUnread): Int = if (item.chapterCount > 0) item.unreadCount else item.series.remoteUnread ?: 0

    /** Filtra y ordena. [category] null = todas. */
    fun apply(all: List<SeriesWithUnread>, prefs: LibraryPrefs, query: String, category: Long?): List<SeriesWithUnread> {
        val filtered = all.filter { item ->
            val s = item.series
            (category == null || category in item.categories) &&
                (prefs.kind == null || s.kind == prefs.kind) &&
                (prefs.status == null || s.readingStatus == prefs.status) &&
                (!prefs.onlyUnread || unread(item) > 0) &&
                (!prefs.onlyDownloaded || item.downloadedCount > 0) &&
                (!prefs.onlyFavorites || s.favorite) &&
                (query.isBlank() || s.title.contains(query.trim(), ignoreCase = true))
        }
        val byTitle = compareBy<SeriesWithUnread, String>(String.CASE_INSENSITIVE_ORDER) { it.series.title }
        val comparator: Comparator<SeriesWithUnread> = when (prefs.sort) {
            LibrarySort.TITLE -> byTitle
            // Lo más reciente primero de forma natural; "descendente" lo invierte.
            LibrarySort.LAST_READ -> compareByDescending<SeriesWithUnread> { it.series.lastReadAtEpochMs ?: 0L }.then(byTitle)
            LibrarySort.UNREAD -> compareByDescending<SeriesWithUnread> { unread(it) }.then(byTitle)
            LibrarySort.ADDED -> compareByDescending<SeriesWithUnread> { it.series.addedAtEpochMs ?: 0L }.then(byTitle)
            LibrarySort.UPDATED -> compareByDescending<SeriesWithUnread> { it.latestFetchedAtEpochMs ?: 0L }.then(byTitle)
        }
        val sorted = filtered.sortedWith(comparator)
        return if (prefs.descending) sorted.reversed() else sorted
    }
}

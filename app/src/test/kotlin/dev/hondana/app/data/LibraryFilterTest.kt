package dev.hondana.app.data

import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryFilterTest {

    private fun item(
        id: Long,
        title: String,
        unread: Int = 0,
        downloaded: Int = 0,
        categories: String? = null,
        status: ReadingStatus? = null,
        favorite: Boolean = false,
        lastRead: Long? = null,
        kind: MediaKind = MediaKind.MANGA,
        sourceId: String = "s",
        genres: String = "",
        chapterCount: Int = 10,
        tracked: Boolean = false,
        trackScore: Int? = null,
    ) = SeriesWithUnread(
        SeriesEntity(
            id = id, sourceId = sourceId, remoteId = "$id", title = title, kind = kind, coverUrl = null,
            genres = genres, readingStatus = status, favorite = favorite, lastReadAtEpochMs = lastRead,
        ),
        unreadCount = unread, chapterCount = chapterCount, downloadedCount = downloaded, categoryIds = categories,
        tracked = tracked, trackScore = trackScore,
    )

    private val all = listOf(
        item(1, "beta", unread = 3, categories = "1,2", status = ReadingStatus.READING, lastRead = 100, sourceId = "kavita", genres = "Acción, Fantasía", chapterCount = 20, tracked = true, trackScore = 7),
        item(2, "Alpha", downloaded = 2, favorite = true, lastRead = 300, sourceId = "suwayomi", genres = "Acción, Drama", chapterCount = 50, tracked = true, trackScore = 9),
        item(3, "gamma", unread = 1, categories = "2", status = ReadingStatus.COMPLETED, kind = MediaKind.LIGHT_NOVEL, sourceId = "kavita", genres = "Romance", chapterCount = 5),
    )

    private fun ids(prefs: LibraryPrefs, query: String = "", category: Long? = null, genre: String? = null) =
        LibraryFilter.apply(all, prefs, query, category, genre).map { it.series.id }

    @Test
    fun `el filtro por fuente se ignora si ya no queda ninguna serie de ella`() {
        val sources = all.map { it.series.sourceId }.toSet()
        assertEquals(emptyList<Long>(), ids(LibraryPrefs(sourceId = "local")))
        assertEquals(listOf(2L, 1L, 3L), ids(LibraryPrefs(sourceId = "local").forSources(sources)))
        assertEquals(false, LibraryPrefs(sourceId = "local").forSources(sources).hasFilters)
        assertEquals(listOf(1L, 3L), ids(LibraryPrefs(sourceId = "kavita").forSources(sources)))
    }

    @Test
    fun `ordena por título sin distinguir mayúsculas y puede invertirse`() {
        assertEquals(listOf(2L, 1L, 3L), ids(LibraryPrefs()))
        assertEquals(listOf(3L, 1L, 2L), ids(LibraryPrefs(descending = true)))
    }

    @Test
    fun `ordena por última lectura y por no leídos`() {
        assertEquals(listOf(2L, 1L, 3L), ids(LibraryPrefs(sort = LibrarySort.LAST_READ)))
        assertEquals(listOf(1L, 3L, 2L), ids(LibraryPrefs(sort = LibrarySort.UNREAD)))
    }

    @Test
    fun `filtra por categoría, estado, tipo y marcas`() {
        assertEquals(listOf(1L, 3L), ids(LibraryPrefs(), category = 2))
        assertEquals(listOf(1L), ids(LibraryPrefs(), category = 1))
        assertEquals(listOf(3L), ids(LibraryPrefs(status = ReadingStatus.COMPLETED)))
        assertEquals(listOf(3L), ids(LibraryPrefs(kind = MediaKind.LIGHT_NOVEL)))
        assertEquals(listOf(1L, 3L), ids(LibraryPrefs(onlyUnread = true)))
        assertEquals(listOf(2L), ids(LibraryPrefs(onlyDownloaded = true)))
        assertEquals(listOf(2L), ids(LibraryPrefs(onlyFavorites = true)))
        assertEquals(listOf(3L), ids(LibraryPrefs(), query = "GAM"))
    }

    @Test
    fun `filtra por fuente, seguimiento y género, y ordena por nota MAL y capítulos`() {
        assertEquals(listOf(1L, 3L), ids(LibraryPrefs(sourceId = "kavita")))
        assertEquals(listOf(2L), ids(LibraryPrefs(sourceId = "suwayomi")))
        assertEquals(listOf(2L, 1L), ids(LibraryPrefs(tracked = TriFilter.ONLY, sort = LibrarySort.TRACKER_SCORE)))
        assertEquals(listOf(3L), ids(LibraryPrefs(tracked = TriFilter.EXCLUDE)))
        assertEquals(listOf(2L, 1L), ids(LibraryPrefs(sort = LibrarySort.TOTAL_CHAPTERS), genre = "Acción"))
    }
}

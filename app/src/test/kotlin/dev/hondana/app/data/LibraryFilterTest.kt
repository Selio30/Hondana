package dev.hondana.app.data

import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import dev.hondana.core.model.PublicationStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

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
        trackCompleted: Boolean = false,
        publication: PublicationStatus = PublicationStatus.UNKNOWN,
        adult: Boolean? = null,
    ) = SeriesWithUnread(
        SeriesEntity(
            id = id, sourceId = sourceId, remoteId = "$id", title = title, kind = kind, coverUrl = null,
            genres = genres, readingStatus = status, favorite = favorite, lastReadAtEpochMs = lastRead, status = publication, adult = adult,
        ),
        unreadCount = unread, chapterCount = chapterCount, downloadedCount = downloaded, categoryIds = categories,
        tracked = tracked, trackScore = trackScore, trackCompleted = trackCompleted,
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

    private fun completed(item: SeriesWithUnread) = LibraryFilter.completed(item)

    @Test
    fun `una serie está completada si la marcas, si lo dice su seguimiento o si no le queda nada`() {
        assertTrue(completed(item(1, "a", unread = 5, status = ReadingStatus.COMPLETED)))
        assertTrue(completed(item(1, "a", unread = 5, trackCompleted = true)))
        assertTrue(completed(item(1, "a", publication = PublicationStatus.COMPLETED)))
        assertTrue(completed(item(1, "a", status = ReadingStatus.READING, publication = PublicationStatus.CANCELLED)))
    }

    @Test
    fun `estar al día de una que sigue saliendo no es completarla`() {
        assertFalse(completed(item(1, "a", publication = PublicationStatus.ONGOING)))
        assertFalse(completed(item(1, "a")))
        assertFalse(completed(item(1, "a", unread = 1, publication = PublicationStatus.COMPLETED)))
        assertFalse(completed(item(1, "a", chapterCount = 0, publication = PublicationStatus.COMPLETED)))
        // Se está releyendo: manda el estado que le has puesto.
        assertFalse(completed(item(1, "a", unread = 5, status = ReadingStatus.READING, trackCompleted = true)))
    }

    @Test
    fun `ocultar completadas las quita salvo al buscarlas o al pedir ese estado`() {
        val hide = LibraryPrefs(hideCompleted = true)
        assertTrue(hide.hasFilters)
        assertEquals(listOf(2L, 1L), ids(hide))
        assertEquals(listOf(3L), ids(hide, query = "gam"))
        assertEquals(listOf(3L), ids(hide.copy(status = ReadingStatus.COMPLETED)))
        assertEquals(listOf(2L, 1L, 3L), ids(hide.withoutFilters()))
    }

    @Test
    fun `ocultar +18 las quita por su género o por tu marca, también al buscar`() {
        val items = listOf(
            item(1, "uno", genres = "Comedia, Hentai"),
            item(2, "dos", genres = "Hentai", adult = false),
            item(3, "tres", genres = "Romance", adult = true),
            item(4, "cuatro", genres = "Ecchi, Seinen"),
        )
        fun shown(prefs: LibraryPrefs, query: String = "") = LibraryFilter.apply(items, prefs, query, null).map { it.series.id }.toSet()
        assertEquals(setOf(1L, 2L, 3L, 4L), shown(LibraryPrefs()))
        assertEquals(setOf(2L, 4L), shown(LibraryPrefs(hideAdult = true)))
        assertEquals(emptySet<Long>(), shown(LibraryPrefs(hideAdult = true), query = "tres"))
    }
}

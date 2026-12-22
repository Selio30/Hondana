package dev.hondana.app.ui.library

import dev.hondana.app.data.LibraryExplore
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.SeriesWithUnread
import dev.hondana.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Test

class ExploreGroupsTest {

    private fun series(id: Long, authors: String, genres: String = "") = SeriesWithUnread(
        SeriesEntity(id = id, sourceId = "s", remoteId = "$id", title = "T$id", kind = MediaKind.MANGA, coverUrl = null, authors = authors, genres = genres),
        unreadCount = 0, chapterCount = 1, downloadedCount = 0, categoryIds = null,
    )

    private val all = listOf(
        series(1, "Eiichirou Oda", "Acción"),
        series(2, "ODA Eiichiro", "acción, Aventura"),
        series(3, "Kentarou Miura, Studio Gaga"),
        series(4, "Miura, Kentaro"),
        series(5, ""),
    )

    @Test fun `junta las formas de escribir un mismo autor`() {
        val groups = exploreGroups(all.take(3), LibraryExplore.AUTHORS)
        assertEquals(listOf("Eiichirou Oda" to 2, "Kentarou Miura" to 1, "Studio Gaga" to 1), groups)
        assertEquals(listOf(1L, 2L), filterByExploreGroup(all, LibraryExplore.AUTHORS, "Eiichirou Oda").map { it.series.id })
    }

    @Test fun `los géneros solo ignoran las mayúsculas`() {
        assertEquals(listOf("Acción" to 2, "Aventura" to 1), exploreGroups(all.take(2), LibraryExplore.COLLECTIONS))
    }

    @Test fun `una serie cuenta una vez aunque repita autor`() {
        assertEquals(listOf("Eiichiro Oda" to 1), exploreGroups(listOf(series(9, "Eiichiro Oda, Oda Eiichirou")), LibraryExplore.AUTHORS))
    }

    @Test fun `sin autor van a su propio grupo`() {
        assertEquals(listOf("Autor desconocido" to 1), exploreGroups(listOf(all.last()), LibraryExplore.AUTHORS))
    }
}

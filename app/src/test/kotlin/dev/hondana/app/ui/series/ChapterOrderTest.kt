package dev.hondana.app.ui.series

import dev.hondana.app.data.ChapterPrefs
import dev.hondana.app.data.ChapterSort
import dev.hondana.core.database.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterOrderTest {

    private fun chapter(id: Long, volume: Float?, number: Float, title: String = "", read: Boolean = false) = ChapterEntity(
        id = id, seriesId = 1, sourceId = "kavita", remoteId = "$id", title = title, number = number, volume = volume,
        pageCount = 10, isRead = read, lastPageRead = 0,
    )

    /** Tal como llegan del servidor: el especial (tomo 100000) y el capítulo aún sin tomo, mezclados. */
    private val chapters = listOf(
        chapter(1, 100_000f, 0f, "Especial"),
        chapter(2, null, 3f, "Último"),
        chapter(3, 1f, 1f, "Primero", read = true),
        chapter(4, 1f, 2f, "Segundo"),
    )

    private fun order(prefs: ChapterPrefs, query: String = "") = SeriesViewModel.applyChapterPrefs(chapters, prefs, query).map { it.title }

    @Test fun `por número es el orden de lectura`() {
        assertEquals(listOf("Primero", "Segundo", "Último", "Especial"), order(ChapterPrefs(sort = ChapterSort.NUMBER, descending = false)))
        assertEquals(listOf("Especial", "Último", "Segundo", "Primero"), order(ChapterPrefs(sort = ChapterSort.NUMBER, descending = true)))
    }

    @Test fun `los demás órdenes no cambian`() {
        assertEquals(listOf("Especial", "Primero", "Segundo", "Último"), order(ChapterPrefs(sort = ChapterSort.TITLE, descending = false)))
        assertEquals(listOf("Especial", "Último", "Primero", "Segundo"), order(ChapterPrefs(sort = ChapterSort.SOURCE, descending = false)))
    }

    @Test fun `buscar respeta el orden de lectura`() {
        assertEquals(listOf("Primero", "Segundo", "Último"), order(ChapterPrefs(sort = ChapterSort.NUMBER, descending = false), query = "o"))
    }
}

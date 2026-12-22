package dev.hondana.app.ui.feed

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.ChapterWithSeries
import dev.hondana.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedRowsTest {

    private fun chapters(vararg series: Long) = series.mapIndexed { i, id ->
        val chapter = ChapterEntity(id = i + 1L, seriesId = id, sourceId = "x", remoteId = "$i", title = "Capítulo $i", number = i.toFloat(), volume = null, pageCount = null, isRead = false, lastPageRead = 0)
        ChapterWithSeries(chapter, "Serie $id", null, MediaKind.MANGA)
    }

    private fun List<FeedRow>.brief() = joinToString(" ") { row ->
        when (row) {
            is FeedRow.One -> if (row.repeated) "·" else "S${row.item.chapter.seriesId}"
            is FeedRow.More -> "+${row.count}"
        }
    }

    @Test fun `los seguidos de una serie van juntos y los sueltos no`() {
        assertEquals("S1 · S2 S1", feedRows(chapters(1, 1, 2, 1), emptyList()).brief())
    }

    @Test fun `de una tanda larga salen los primeros y cuántos faltan`() {
        assertEquals("S1 · · ·", feedRows(chapters(1, 1, 1, 1), emptyList()).brief())
        assertEquals("S1 · · +3 S2", feedRows(chapters(1, 1, 1, 1, 1, 1, 2), emptyList()).brief())
    }

    @Test fun `al pedir el resto salen todos los de esa tanda`() {
        assertEquals("S1 · · · · S2 · · +2", feedRows(chapters(1, 1, 1, 1, 1, 2, 2, 2, 2, 2), listOf(1L)).brief())
    }

    @Test fun `dos tandas largas de la misma serie en un día no se confunden`() {
        val rows = feedRows(chapters(1, 1, 1, 1, 1, 2, 1, 1, 1, 1, 1), emptyList())
        assertEquals("S1 · · +2 S2 S1 · · +2", rows.brief())
        assertEquals(listOf(1L, 7L), rows.filterIsInstance<FeedRow.More>().map { it.firstId })
    }
}

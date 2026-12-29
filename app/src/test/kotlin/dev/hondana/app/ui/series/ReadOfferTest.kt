package dev.hondana.app.ui.series

import dev.hondana.app.ui.series.ReadOffer.Kind
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Qué capítulo abre el botón de la ficha, y para qué. */
class ReadOfferTest {

    private fun series(status: PublicationStatus, reading: ReadingStatus? = null) =
        SeriesEntity(id = 1, sourceId = "kavita", remoteId = "1", title = "Serie", kind = MediaKind.MANGA, coverUrl = null, status = status, readingStatus = reading)

    /** Tres capítulos. [page]: por la que se va en el primero sin leer. */
    private fun chapters(read: Int, page: Int = 0) = (1..3).map {
        ChapterEntity(
            id = it.toLong(), seriesId = 1, sourceId = "kavita", remoteId = "$it", title = "$it", number = it.toFloat(), volume = null,
            pageCount = 20, isRead = it <= read, lastPageRead = if (it <= read) 20 else if (it == read + 1) page else 0,
        )
    }

    /** Un servicio que dice de cuántos capítulos es la obra. */
    private fun link(total: Int) = TrackLinkEntity(1, "mal", 7, "READING", chaptersRead = 3, volumesRead = 0, score = 0, lastSyncedEpochMs = 0, totalChapters = total)

    private fun offer(series: SeriesEntity, chapters: List<ChapterEntity>, vararg links: TrackLinkEntity) =
        ReadOffer.of(series, chapters, started = chapters.any { it.isRead || it.lastPageRead > 0 }, links.toList())?.run { kind to chapter.number.toInt() }

    @Test fun `mientras quede algo por leer se empieza o se continúa, aunque la obra haya terminado`() {
        val ended = series(PublicationStatus.COMPLETED)
        assertEquals(Kind.START to 1, offer(ended, chapters(read = 0)))
        assertEquals(Kind.CONTINUE to 1, offer(ended, chapters(read = 0, page = 5)))
        assertEquals(Kind.CONTINUE to 3, offer(ended, chapters(read = 2)))
        assertNull("aún no se conocen los capítulos", offer(ended, emptyList()))
    }

    @Test fun `una terminada y leída entera se vuelve a leer desde el primero`() {
        listOf(PublicationStatus.COMPLETED, PublicationStatus.CANCELLED).forEach { assertEquals(Kind.REREAD to 1, offer(series(it), chapters(read = 3))) }
        assertEquals("lo dice un servicio, que Kavita no lo sabe", Kind.REREAD to 1, offer(series(PublicationStatus.ONGOING), chapters(read = 3), link(total = 3)))
        assertEquals("se ha dado por completada", Kind.REREAD to 1, offer(series(PublicationStatus.ONGOING, ReadingStatus.COMPLETED), chapters(read = 3)))
    }

    @Test fun `si sigue saliendo, o aquí faltan capítulos, se está al día y se repite el último`() {
        listOf(PublicationStatus.ONGOING, PublicationStatus.HIATUS, PublicationStatus.UNKNOWN, PublicationStatus.ENDED)
            .forEach { assertEquals("$it", Kind.CAUGHT_UP to 3, offer(series(it, ReadingStatus.READING), chapters(read = 3))) }
        assertEquals("un servicio dice que son más", Kind.CAUGHT_UP to 3, offer(series(PublicationStatus.COMPLETED), chapters(read = 3), link(total = 50)))
    }
}

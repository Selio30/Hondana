package dev.hondana.app.ui.reader

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingDetailTest {

    private fun detail(series: String, volume: String, section: String?) = BookUi(
        series = SeriesEntity(sourceId = "x", remoteId = "1", title = series, kind = MediaKind.LIGHT_NOVEL, coverUrl = null),
        chapter = ChapterEntity(seriesId = 1, sourceId = "x", remoteId = "1", title = volume, number = 1f, volume = 1f, pageCount = null, isRead = false, lastPageRead = 0),
        sectionTitle = section,
    ).readingDetail()

    @Test fun `dice el volumen y la sección`() {
        assertEquals("Volumen 5 · La reina", detail("No Game No Life", "Volumen 5", "La reina"))
        assertEquals("Volumen 5", detail("No Game No Life", "Volumen 5", null))
    }

    @Test fun `no repite el nombre de la serie, que ya está encima`() {
        assertEquals("Vol. 5 · La reina", detail("No Game No Life", "No Game No Life, Vol. 5", "La reina"))
        assertEquals("La libreta azul", detail("Cuaderno de tormentas", "Cuaderno de tormentas", "La libreta azul"))
        assertEquals("", detail("Cuaderno de tormentas", "Cuaderno de tormentas", null))
    }
}

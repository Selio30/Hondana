package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterGapsTest {

    private fun ch(number: Float, volume: Float? = null) =
        ChapterEntity(seriesId = 1, sourceId = "s", remoteId = "$number", title = "$number", number = number, volume = volume, pageCount = 1, isRead = false, lastPageRead = 0)

    @Test fun `cuenta los capitulos que faltan`() {
        assertEquals(0, ChapterGaps.missingBetween(ch(10f), ch(11f)))
        assertEquals(2, ChapterGaps.missingBetween(ch(10f), ch(13f)))
        assertEquals(0, ChapterGaps.missingBetween(ch(10f), ch(10.5f)))
        assertEquals(0, ChapterGaps.missingBetween(ch(10.5f), ch(11f)))
    }

    @Test fun `sin numeros o con volumenes que reinician no avisa`() {
        assertEquals(0, ChapterGaps.missingBetween(ch(0f, 1f), ch(0f, 2f)))
        assertEquals(0, ChapterGaps.missingBetween(ch(12f, 1f), ch(1f, 2f)))
    }
}

package dev.hondana.core.database

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingOrderTest {

    private var nextId = 1L

    private fun chapter(number: Number, volume: Number? = null) = ChapterEntity(
        id = nextId++, seriesId = 1, sourceId = "kavita", remoteId = "$nextId", title = "", number = number.toFloat(),
        volume = volume?.toFloat(), pageCount = null, isRead = false, lastPageRead = 0,
    )

    private fun order(vararg chapters: ChapterEntity) =
        ReadingOrder.sort(chapters.toList()).map { (it.volume?.toInt()) to it.number.toInt() }

    @Test fun `los capítulos sin tomo van detrás de los tomos`() {
        // Tomos enteros (Kavita les pone el número -100000) y capítulos nuevos sin recopilar.
        assertEquals(
            listOf(1 to -100_000, 2 to -100_000, null to 11, null to 12),
            order(chapter(12), chapter(-100_000, 2), chapter(11), chapter(-100_000, 1)),
        )
    }

    @Test fun `con numeración corrida manda el número aunque falte el tomo`() {
        assertEquals(
            listOf(1 to 1, 1 to 2, null to 3, 2 to 4, null to 5),
            order(chapter(5), chapter(4, 2), chapter(3), chapter(2, 1), chapter(1, 1)),
        )
    }

    @Test fun `si cada tomo vuelve a empezar en el 1 mandan los tomos`() {
        assertEquals(
            listOf(1 to 1, 1 to 2, 2 to 1, 2 to 2, null to 1),
            order(chapter(1), chapter(2, 2), chapter(1, 2), chapter(2, 1), chapter(1, 1)),
        )
    }

    @Test fun `los especiales van al final`() {
        assertEquals(
            listOf(1 to 1, 2 to 5, null to 9, 100_000 to 0, 100_000 to 1),
            order(chapter(1, 100_000), chapter(9), chapter(0, 100_000), chapter(5, 2), chapter(1, 1)),
        )
    }

    @Test fun `sin tomos se ordena por número`() {
        assertEquals(listOf(null to 1, null to 2, null to 10), order(chapter(10), chapter(2), chapter(1)))
    }
}

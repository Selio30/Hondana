package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MappersTest {

    private fun chapter(id: Long, read: Boolean = false, page: Int = 0, pages: Int? = 20) = ChapterEntity(
        id = id, seriesId = 1, sourceId = "s", remoteId = "r$id", title = "Cap $id", number = id.toFloat(),
        volume = null, pageCount = pages, isRead = read, lastPageRead = page,
    )

    @Test fun `sin cambios pendientes gana el progreso mas avanzado`() {
        val merged = mergeChapter(chapter(1, page = 12), chapter(1, page = 5).copy(id = 0), hasPendingLocalChange = false)
        assertEquals(12, merged.lastPageRead)
        assertEquals(1L, merged.id)

        val fromOtherDevice = mergeChapter(chapter(1, page = 3), chapter(1, read = true, page = 20), false)
        assertTrue(fromOtherDevice.isRead)
        assertEquals(20, fromOtherDevice.lastPageRead)
    }

    @Test fun `con cambio pendiente manda el local aunque sea menor`() {
        val merged = mergeChapter(chapter(1, read = false, page = 0), chapter(1, read = true, page = 20), hasPendingLocalChange = true)
        assertFalse(merged.isRead)
        assertEquals(0, merged.lastPageRead)
    }

    @Test fun `se conservan los datos solo locales`() {
        val local = chapter(1).copy(downloadedPath = "/x", locator = "cfi", bookmarked = true)
        val merged = mergeChapter(local, chapter(1, pages = null), false)
        assertEquals("/x", merged.downloadedPath)
        assertEquals("cfi", merged.locator)
        assertTrue(merged.bookmarked)
        assertEquals(20, merged.pageCount)
    }

    @Test fun `si en el servidor hay otro archivo y consta sin leer, lo que se leyó era el de antes`() {
        val day = 24 * 60 * 60_000L
        val local = chapter(1, read = true, page = 20).copy(uploadedAtEpochMs = 10 * day, readAtEpochMs = 20 * day, bookmarked = true, locator = "x")
        val replaced = chapter(1).copy(uploadedAtEpochMs = 10 * day, fileSinceEpochMs = 30 * day)
        val merged = mergeChapter(local, replaced, false)
        assertEquals(false to 0, merged.isRead to merged.lastPageRead)
        assertNull(merged.readAtEpochMs)
        assertNull(merged.locator)
        assertTrue(merged.bookmarked)

        assertTrue("se leyó con el archivo de ahora", mergeChapter(local, replaced.copy(fileSinceEpochMs = 15 * day), false).isRead)
        assertTrue("ese archivo ya se había visto", mergeChapter(local.copy(fileSinceEpochMs = 30 * day), replaced, false).isRead)
        assertTrue("aún no se ha enviado", mergeChapter(local, replaced, hasPendingLocalChange = true).isRead)
        assertTrue("también leído allí", mergeChapter(local, replaced.copy(isRead = true), false).isRead)
        assertTrue("Kavita lo ha creado de nuevo y ha perdido lo leído", mergeChapter(local, replaced.copy(remoteId = "otro"), false).isRead)
        assertTrue("sin fecha no se sabe", mergeChapter(local, replaced.copy(fileSinceEpochMs = null), false).isRead)
    }

    @Test fun `continuar por el capitulo en curso o el primero sin leer`() {
        assertEquals(2L, listOf(chapter(1, read = true), chapter(2, page = 4), chapter(3)).nextToRead()?.id)
        assertEquals(3L, listOf(chapter(1, read = true), chapter(2, read = true), chapter(3)).nextToRead()?.id)
        assertEquals(2L, listOf(chapter(1, read = true), chapter(2, read = true)).nextToRead()?.id)
    }

    @Test fun `modo de lectura por defecto`() {
        val base = SeriesEntity(sourceId = "s", remoteId = "1", title = "T", kind = MediaKind.MANGA, coverUrl = null)
        assertEquals(ReadingMode.PAGED_RTL, base.effectiveReadingMode())
        assertEquals("el elegido en Ajustes", ReadingMode.PAGED_LTR, base.effectiveReadingMode(default = ReadingMode.PAGED_LTR))
        assertEquals("un webtoon no se pasa por páginas", ReadingMode.WEBTOON, base.copy(genres = "Webtoon").effectiveReadingMode(default = ReadingMode.PAGED_LTR))
        assertEquals("manda el de la serie", ReadingMode.VERTICAL, base.copy(readingMode = ReadingMode.VERTICAL).effectiveReadingMode(default = ReadingMode.PAGED_LTR))
        assertEquals(ReadingMode.WEBTOON, base.copy(genres = "Action, Manhwa").effectiveReadingMode())
        assertEquals(ReadingMode.VERTICAL, base.copy(kind = MediaKind.LIGHT_NOVEL).effectiveReadingMode())
        assertEquals(ReadingMode.PAGED_LTR, base.copy(readingMode = ReadingMode.PAGED_LTR).effectiveReadingMode())
    }

    @Test fun `una serie en la que se elige el modo que ya le tocaba sigue lo que se cambie en Ajustes`() {
        val base = SeriesEntity(sourceId = "s", remoteId = "1", title = "T", kind = MediaKind.MANGA, coverUrl = null)
        assertEquals("uno distinto se queda en ella", ReadingMode.PAGED_RTL, base.ownReadingMode(ReadingMode.PAGED_RTL, default = ReadingMode.PAGED_LTR))
        assertNull(base.ownReadingMode(ReadingMode.PAGED_LTR, default = ReadingMode.PAGED_LTR))
        assertNull("deja de tener el suyo", base.copy(readingMode = ReadingMode.VERTICAL).ownReadingMode(ReadingMode.PAGED_LTR, default = ReadingMode.PAGED_LTR))
        assertNull(base.copy(genres = "Webtoon").ownReadingMode(ReadingMode.WEBTOON, default = ReadingMode.PAGED_LTR))
    }

    @Test fun `manga deslizando a la izquierda solo cambia hacia dónde se avanza`() {
        val mode = ReadingMode.PAGED_RTL_LEFT
        assertTrue("de dos páginas va antes la derecha, como en cualquier manga", mode.paged && mode.rightToLeft)
        assertFalse("y la siguiente espera a la derecha", mode.nextOnLeft)
        assertEquals("tocar a la derecha también avanza", TapAction.NEXT, TapZones.actionAt(TapLayout.SIDES, TapInvert.NONE, 0.9f, 0.5f, mode.nextOnLeft, vertical = false))
        assertEquals("en el manga de siempre, al revés", TapAction.PREV, TapZones.actionAt(TapLayout.SIDES, TapInvert.NONE, 0.9f, 0.5f, ReadingMode.PAGED_RTL.nextOnLeft, vertical = false))
        assertFalse(ReadingMode.PAGED_LTR.rightToLeft || ReadingMode.PAGED_LTR.nextOnLeft)
    }
}

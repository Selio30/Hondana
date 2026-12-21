package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {

    private val chapter = ChapterEntity(
        id = 7, seriesId = 1, sourceId = "s", remoteId = "c1", title = "Cap 1", number = 1f, volume = null,
        pageCount = 20, isRead = false, lastPageRead = 5, readAtEpochMs = 100, locator = "local",
    )

    @Test
    fun `al restaurar gana lo más avanzado y no se pierde lo leído`() {
        val ahead = Backup.mergeChapter(chapter, BChapter("c1", "Cap 1", 1f, lastPageRead = 12, readAtEpochMs = 200, locator = "copia"))
        assertEquals(12, ahead.lastPageRead)
        assertEquals(200L, ahead.readAtEpochMs)
        assertEquals("copia", ahead.locator)
        assertEquals(7L, ahead.id)

        val behind = Backup.mergeChapter(chapter.copy(isRead = true), BChapter("c1", "Cap 1", 1f, isRead = false, lastPageRead = 2, locator = "copia"))
        assertTrue(behind.isRead)
        assertEquals(5, behind.lastPageRead)
        assertEquals("local", behind.locator)

        val bookmarked = Backup.mergeChapter(chapter, BChapter("c1", "Cap 1", 1f, bookmarked = true))
        assertTrue(bookmarked.bookmarked)
    }

    @Test
    fun `el formato JSON ignora campos desconocidos de versiones futuras`() {
        val json = """{"version":1,"createdAtEpochMs":0,"nuevo":true,"series":[{"sourceId":"k","remoteId":"1","title":"T","kind":"MANGA","otro":1}]}"""
        val file = Backup.JSON.decodeFromString(BackupFile.serializer(), json)
        assertEquals("T", file.series.single().title)
    }
}

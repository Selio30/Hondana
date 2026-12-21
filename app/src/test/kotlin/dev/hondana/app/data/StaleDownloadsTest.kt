package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class StaleDownloadsTest {

    private fun ch(id: Long, series: Long, read: Boolean, readAt: Long? = null, downloaded: Boolean = true) = ChapterEntity(
        id = id, seriesId = series, sourceId = "s", remoteId = "$id", title = "$id", number = id.toFloat(), volume = null,
        pageCount = 10, isRead = read, lastPageRead = if (read) 10 else 0, readAtEpochMs = readAt,
        downloadedPath = if (downloaded) "/d/$id" else null,
    )

    @Test fun `borra lo leido salvo lo ultimo leido de cada serie`() {
        val downloaded = listOf(ch(1, 1, true, 100), ch(2, 1, true, 200), ch(3, 1, false), ch(10, 2, true, 50))
        val read = downloaded.filter { it.isRead }
        assertEquals(listOf(1L), DownloadRepository.staleDownloads(downloaded, read).map { it.id })
    }

    @Test fun `lo ultimo leido puede no estar descargado`() {
        val downloaded = listOf(ch(1, 1, true, 100), ch(2, 1, true, 200))
        val read = downloaded + ch(5, 1, true, 900, downloaded = false)
        assertEquals(listOf(1L, 2L), DownloadRepository.staleDownloads(downloaded, read).map { it.id })
    }

    @Test fun `conserva los ultimos N leidos y protege marcadores`() {
        val downloaded = listOf(
            ch(1, 1, true, 100).copy(bookmarked = true),
            ch(2, 1, true, 200),
            ch(3, 1, true, 300),
            ch(4, 1, true, 400),
        )
        assertEquals(listOf(2L), DownloadRepository.staleDownloads(downloaded, downloaded, keepLast = 2, deleteBookmarked = false).map { it.id })
        assertEquals(listOf(1L, 2L), DownloadRepository.staleDownloads(downloaded, downloaded, keepLast = 2, deleteBookmarked = true).map { it.id })
    }
}

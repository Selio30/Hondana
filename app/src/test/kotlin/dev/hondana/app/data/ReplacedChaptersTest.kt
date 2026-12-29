package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** En el servidor se sustituyen o se quitan capítulos que ya se habían leído o descargado. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReplacedChaptersTest {

    @get:Rule val app = TestApp()

    private fun daysAgo(days: Long) = Instant.now().minus(days, ChronoUnit.DAYS)

    /** Como la escribe Kavita. */
    private fun date(days: Long) = daysAgo(days).toString().removeSuffix("Z")

    private fun manga(count: Int): SeriesEntity {
        val series = app.add(FakeKavita.Series(1, "One Punch-Man", (1..count).map { FakeKavita.Chapter(it, number = it.toFloat(), title = "Capítulo $it", pages = 3, created = date(30)) })).single()
        app.run { app.settings.setDownloadsPaused(true) } // que se queden en la cola
        return series
    }

    private fun server(change: (FakeKavita.Chapter) -> FakeKavita.Chapter?) = app.kavita.series.getValue(1).chapters.run {
        val now = mapNotNull(change)
        clear()
        addAll(now)
    }

    private fun refresh(series: SeriesEntity) = app.run { app.get<SeriesRepository>().refresh(series.id) }

    /** Descargado y leído hace [days] días. */
    private fun downloaded(chapter: ChapterEntity, days: Long) = File(app.context.filesDir, "Hondana/Descargas/Kavita/One Punch-Man/${chapter.title}").apply {
        mkdirs()
        File(this, "0001.jpg").writeText("x")
        assertTrue(setLastModified(daysAgo(days).toEpochMilli()))
        app.run { app.db.chapterDao().setDownloadedPath(chapter.id, path) }
    }

    private fun read(chapter: ChapterEntity, days: Long) = app.run { app.db.chapterDao().updateProgress(chapter.id, 3, completed = true, at = daysAgo(days).toEpochMilli()) }

    private fun queued() = app.run { app.db.downloadQueueDao().all().map { it.chapterId } }

    @Test fun `lo descargado del archivo de antes se vuelve a bajar, y lo leído se queda sin leer`() {
        val series = manga(3)
        val before = app.chapters(series)
        val folders = before.map { read(it, days = 10); downloaded(it, days = 10) }
        server { if (it.id == 1) it.copy(file = date(1)) else it.copy(read = 3) }
        refresh(series)

        val (one, two, three) = app.chapters(series)
        assertEquals(false to null, one.isRead to one.downloadedPath)
        assertEquals(listOf(false, true, true), folders.map { it.exists() })
        assertEquals(listOf(one.id), queued())
        assertTrue(two.isRead && three.isRead)
        assertEquals("el mismo de antes", before[0].id, one.id)

        read(one, days = 0)
        downloaded(one, days = 0)
        refresh(series)
        assertTrue("el de ahora ya se ha leído", app.chapters(series)[0].isRead)
        assertTrue(folders[0].exists())
    }

    @Test fun `si al archivo le cambian las páginas se vuelve a bajar, y lo leído sigue leído`() {
        val series = manga(2)
        val folders = app.chapters(series).map { read(it, days = 0); downloaded(it, days = 0) }
        server { if (it.id == 1) it.copy(pages = 2, read = 2) else it.copy(read = 3) } // venía con páginas de más y se las han quitado
        refresh(series)
        assertEquals(listOf(false, true), folders.map { it.exists() })
        assertEquals(listOf(app.chapters(series)[0].id), queued())
        assertTrue(app.chapters(series).all { it.isRead })
    }

    @Test fun `lo que se quedó a medias con el archivo de antes se empieza de nuevo`() {
        val series = manga(1)
        val half = File(app.context.filesDir, "Hondana/Descargas/Kavita/One Punch-Man/Capítulo 1.part").apply {
            mkdirs()
            File(this, "0001.jpg").writeText("la de antes")
            assertTrue(setLastModified(daysAgo(10).toEpochMilli()))
        }
        server { it.copy(file = date(1)) }
        refresh(series)
        val chapter = app.chapters(series).single()
        app.run { app.get<ChapterDownloader>().download(chapter.id) { } }
        assertFalse(half.exists())
        assertTrue(File(app.chapters(series).single().downloadedPath!!).listFiles()!!.none { it.readText() == "la de antes" })
    }

    @Test fun `lo que el servidor ya no tiene sale aparte, no se intenta enviar y se borra con las descargas`() {
        val series = manga(3)
        val last = app.chapters(series).last()
        val folder = downloaded(last, days = 0)
        app.run { app.get<ProgressRepository>().save(last, 2, completed = false) }
        server { it.takeIf { c -> c.id != 3 } }
        refresh(series)
        val repository = app.get<SeriesRepository>()
        assertEquals(listOf(1f, 2f), app.chapters(series).map { it.number })
        assertEquals(listOf(last.id), app.run { repository.observeLeftovers(series.id).first() }.map { it.id })

        app.kavita.requests.clear()
        assertTrue(app.run { app.get<ProgressSync>().send() })
        assertEquals("no hay a quién", 0, app.kavita.requests.count { it == "Reader/progress" })
        assertEquals(0, app.run { app.db.syncQueueDao().pending(100) }.size)

        app.run { app.get<DownloadRepository>().delete(repository.observeLeftovers(series.id).first()) }
        assertFalse(folder.exists())
        assertEquals(0, app.run { repository.observeLeftovers(series.id).first() }.size)
    }
}

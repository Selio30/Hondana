package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.ui.reader.sampleEpub
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class DownloadsFlowTest {

    @get:Rule val app = TestApp()
    @get:Rule val tmp = TemporaryFolder()

    private val downloads by lazy { app.get<DownloadRepository>() }
    private val files by lazy { app.get<ChapterDownloader>() }

    private fun manga(count: Int, read: (Int) -> Int = { 0 }) =
        app.add(FakeKavita.Series(1, "Berserk", (1..count).map { FakeKavita.Chapter(it, number = it.toFloat(), title = "Capítulo $it", pages = 20, read = read(it)) })).single()

    private fun novel() = app.add(
        FakeKavita.Series(2, "Cuaderno", listOf(FakeKavita.Chapter(9, volume = 1f, title = "Tomo 1", pages = 3, epub = sampleEpub(tmp.newFile("libro.epub"), chapters = 3, paragraphs = 200))), novel = true),
    ).single()

    private fun downloaded(chapter: ChapterEntity, kb: Int = 1): File = File(app.context.filesDir, "Hondana/Descargas/Kavita/Berserk/${chapter.title}").apply {
        mkdirs(); File(this, "0001.jpg").writeBytes(ByteArray(kb * 1024)); app.run { app.db.chapterDao().setDownloadedPath(chapter.id, path) }
    }

    private fun titles(series: SeriesEntity) = app.chapters(series).filter { it.downloadedPath != null }.map { it.title }

    private fun queued() = app.run { val ids = app.db.downloadQueueDao().all().map { it.chapterId }; ids.map { app.db.chapterDao().get(it)!!.title } }

    @Test fun `adelantar mantiene los N siguientes, no baja otros N en cada capítulo`() {
        val chapters = app.chapters(manga(10))
        app.run { app.settings.setDownloadsPaused(true); app.settings.saveDownloads(DownloadPrefs(downloadAhead = 3)) }
        chapters.subList(1, 4).forEach { downloaded(it) }
        app.run { downloads.downloadAhead(chapters[0].seriesId, chapters[0].id) }
        assertEquals("el 2, el 3 y el 4 ya están", emptyList<String>(), queued())
        app.run { downloads.downloadAhead(chapters[0].seriesId, chapters[1].id) }
        assertEquals(listOf("Capítulo 5"), queued())
    }

    @Test fun `lo que se borra desde un explorador deja de salir como descargado`() {
        val series = manga(3)
        val (one, two) = app.chapters(series).map { downloaded(it) }
        one.deleteRecursively()
        app.run { files.relink() }
        assertEquals(listOf("Capítulo 2", "Capítulo 3"), titles(series))
        assertTrue(two.exists())
    }

    @Test fun `el límite de espacio no borra lo que está por leer`() {
        val series = manga(4) { if (it <= 2) 20 else 0 }
        app.chapters(series).forEach { downloaded(it, kb = 600) }
        app.run { downloads.enforceCacheLimit(1) }
        assertEquals("solo se borra lo leído, aunque no baste", listOf("Capítulo 3", "Capítulo 4"), titles(series))
    }

    @Test fun `un capítulo que pasa a llamarse como otro no recibe sus páginas`() {
        val series = manga(2)
        val (one, two) = app.chapters(series)
        val path = downloaded(one)
        // En el servidor cambian los nombres: ahora el 2 se llama como se llamaba el 1.
        app.kavita.series.getValue(1).chapters.run { this[0] = this[0].copy(title = "Prólogo"); this[1] = this[1].copy(title = "Capítulo 1") }
        app.run { app.get<SeriesRepository>().refresh(series.id); files.download(two.id) { } }
        val now = app.chapters(series)
        assertEquals(path.path, now.first { it.id == one.id }.downloadedPath)
        assertNotEquals(path.path, now.first { it.id == two.id }.downloadedPath)
        assertEquals(20, File(now.first { it.id == two.id }.downloadedPath!!).list()!!.size)
    }

    @Test fun `abrir una novela mientras se descarga no la estropea, y se ve cuánto lleva`() {
        val series = novel()
        val volume = app.chapters(series).single()
        val books = app.get<BookRepository>()
        val seen = CopyOnWriteArrayList<Float>()
        val copies = app.run { coroutineScope { List(4) { async { books.file(series, volume) { seen += it } } }.awaitAll() } }
        assertEquals(1, copies.distinct().size)
        assertEquals("se baja una sola vez", 1, app.kavita.requests.count { it == "Download/chapter" })
        app.run { books.open(copies.first()).close() }
        assertEquals(1f, seen.last())
    }
}

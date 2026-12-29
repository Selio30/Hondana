package dev.hondana.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.ui.reader.sampleEpub
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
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

    /** Un CBZ en el que cada página lleva escrito su nombre. */
    private fun cbz(vararg names: String): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> (names.toList() + "ComicInfo.xml").forEach { zip.putNextEntry(ZipEntry(it)); zip.write(it.toByteArray()); zip.closeEntry() } }
    }.toByteArray()

    private fun packed(archive: ByteArray?, pages: Int) =
        app.chapters(app.add(FakeKavita.Series(1, "Berserk", listOf(FakeKavita.Chapter(1, number = 1f, title = "Capítulo 1", pages = pages, archive = archive)))).single()).single()

    /** Las páginas que han quedado en el móvil, con lo que lleva cada una. */
    private fun pages(chapter: ChapterEntity) =
        File(app.run { app.db.chapterDao().get(chapter.id) }!!.downloadedPath!!).listFiles()!!.sortedBy { it.name }.map { it.name to it.readText() }

    private fun pageRequests() = app.kavita.requests.count { it == "Reader/image" }

    private val inOrder = listOf("0001.jpg" to "1.jpg", "0002.jpg" to "2.jpeg", "0003.png" to "10.png")

    @Test fun `un capítulo se baja en un solo archivo, con sus páginas en orden`() {
        val chapter = packed(cbz("10.png", "2.jpeg", "1.jpg"), pages = 3)
        val seen = CopyOnWriteArrayList<Float>()
        app.run { files.download(chapter.id) { seen += it } }
        assertEquals(inOrder, pages(chapter))
        assertEquals("ni una página suelta", 0, pageRequests())
        assertEquals(1f, seen.last())
    }

    @Test fun `si el archivo no sirve se baja página a página`() {
        val cases = mapOf(
            "sin permiso para descargar" to null,
            "un CBR" to "Rar!\u001a\u0007 no es un ZIP".toByteArray(),
            "con otras páginas que las del servidor" to cbz("1.jpg", "2.jpg"),
            "repartido en carpetas" to cbz("a/1.jpg", "a/2.jpg", "b/1.jpg"),
        )
        for ((case, archive) in cases) {
            val chapter = packed(archive, pages = 3)
            app.kavita.requests.clear()
            app.run { files.download(chapter.id) { } }
            assertEquals(case, 3, pageRequests())
            assertEquals(case, listOf("0001.jpg", "0002.jpg", "0003.jpg"), pages(chapter).map { it.first })
            app.run { downloads.delete(listOf(app.db.chapterDao().get(chapter.id)!!)) }
        }
    }

    @Test fun `una descarga cortada sigue por donde iba, salvo que el archivo sea otro`() {
        val chapter = packed(cbz("10.png", "2.jpeg", "1.jpg"), pages = 3)
        fun cut() {
            app.kavita.cutAfter = 100
            assertThrows(IOException::class.java) { app.run { files.download(chapter.id) { } } }
            app.kavita.cutAfter = null
        }
        cut()
        app.run { files.download(chapter.id) { } }
        assertEquals(listOf(0L, 100L), app.kavita.downloads)
        assertEquals(inOrder, pages(chapter))

        app.run { downloads.delete(listOf(app.db.chapterDao().get(chapter.id)!!)) }
        app.kavita.downloads.clear()
        cut()
        app.kavita.fileDate = "Sat, 26 Dec 2026 08:00:00 GMT" // lo sustituyen mientras tanto
        app.run { files.download(chapter.id) { } }
        assertEquals("desde el principio", listOf(0L, 0L), app.kavita.downloads)
        assertEquals(inOrder, pages(chapter))
    }

    @Test fun `lo que se empezó página a página se termina así`() {
        val chapter = packed(cbz("1.jpg", "2.jpg", "3.jpg"), pages = 3)
        File(app.context.filesDir, "Hondana/Descargas/Kavita/Berserk/Capítulo 1.part").run { mkdirs(); File(this, "0001.jpg").writeText("de antes") }
        app.run { files.download(chapter.id) { } }
        assertEquals(2, pageRequests())
        assertEquals("0001.jpg" to "de antes", pages(chapter).first())
    }

    @Test fun `con el servidor caído no se pierde lo que ya se tenía`() {
        val chapter = packed(cbz("10.png", "2.jpeg", "1.jpg"), pages = 3)
        app.kavita.cutAfter = 100
        assertThrows(IOException::class.java) { app.run { files.download(chapter.id) { } } }
        app.kavita.cutAfter = null
        app.kavita.status = { path, _ -> if (path == "Download/chapter") 502 else 200 }
        val error = assertThrows(IOException::class.java) { app.run { files.download(chapter.id) { } } }
        assertTrue(error.isServerDown())
        app.kavita.status = { _, _ -> 200 }
        app.run { files.download(chapter.id) { } }
        assertEquals(listOf(0L, 100L), app.kavita.downloads)
        assertEquals(inOrder, pages(chapter))
    }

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

    @Test fun `lo descargado de una serie que se va de la biblioteca se puede borrar aparte`() {
        val gone = app.chapters(manga(3)).take(2).map { downloaded(it) }
        val stays = app.chapters(app.add(FakeKavita.Series(3, "Frieren", listOf(FakeKavita.Chapter(31, number = 1f, title = "El viaje")))).single()).single().let(::downloaded)
        assertEquals(emptyMap<String, Int>(), app.run { downloads.outsideLibrary() })
        app.kavita.series.remove(1)
        app.run { app.get<LibraryRepository>().refresh() }
        assertEquals(mapOf("Berserk" to 2), app.run { downloads.outsideLibrary() })
        app.run { downloads.deleteOutsideLibrary() }
        assertEquals(emptyMap<String, Int>(), app.run { downloads.outsideLibrary() })
        assertEquals(listOf(false, false, true), (gone + stays).map { it.exists() })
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

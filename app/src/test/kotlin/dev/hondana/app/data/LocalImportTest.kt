package dev.hondana.app.data

import android.app.Application
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.TestApp
import dev.hondana.app.ui.reader.sampleEpub
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.model.ReadingStatus
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Android repite el último archivo abierto con la app cuando esta se actualiza, y nada impide abrirlo dos veces: no se duplica. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class LocalImportTest {

    @get:Rule(order = 0) val folder = TemporaryFolder()
    @get:Rule(order = 1) val app = TestApp()

    private val local by lazy { app.get<LocalLibrary>() }

    private fun import(file: File) = app.run { local.import(Uri.fromFile(file)) }

    private fun chapters() = app.run { app.db.seriesDao().allForSource(LocalLibrary.SOURCE_ID).flatMap { app.db.chapterDao().forSeries(it.id) } }

    private fun cbz(name: String, page: String) = folder.newFile(name).apply {
        ZipOutputStream(outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("ComicInfo.xml"))
            zip.write("<ComicInfo><Series>Mareas</Series><Number>1</Number></ComicInfo>".toByteArray())
            zip.putNextEntry(ZipEntry("001.png"))
            zip.write(page.toByteArray())
        }
    }

    @Test fun `el mismo archivo no entra dos veces, aunque se llame de otra forma`() {
        val file = cbz("uno.cbz", "una página")
        val first = import(file)
        assertTrue(first.isNew)
        assertEquals(LocalLibrary.Imported(first.seriesId, isNew = false), import(file))
        assertEquals(LocalLibrary.Imported(first.seriesId, isNew = false), import(file.copyTo(File(folder.root, "copia.cbz"))))
        assertEquals(1, chapters().size)
        assertTrue("con otro contenido es otro", import(cbz("dos.cbz", "otra página")).isNew)
        assertEquals(2, chapters().size)
    }

    @Test fun `uno importado antes de que se apuntara su huella también se reconoce`() {
        val book = sampleEpub(folder.newFile("libro.epub"), chapters = 2)
        val first = import(book)
        val copy = File(chapters().single().downloadedPath!!)
        assertTrue(copy.resolveSibling("origen.txt").delete())
        assertEquals(LocalLibrary.Imported(first.seriesId, isNew = false), import(book))
        assertTrue(import(sampleEpub(folder.newFile("otro.epub"), chapters = 3)).isNew)
    }

    @Test fun `si se ha perdido la copia se vuelve a importar`() {
        val file = cbz("uno.cbz", "una página")
        val first = import(file)
        File(chapters().single().downloadedPath!!).parentFile!!.deleteRecursively()
        val again = import(file)
        assertTrue(again.isNew)
        assertEquals("a la misma serie", first.seriesId, again.seriesId)
        assertNotEquals(chapters().first().downloadedPath, chapters().last().downloadedPath)
    }

    @Test fun `en otro móvil, al importarlos otra vez y restaurar la copia vuelve lo leído y lo subrayado`() {
        val files = listOf(cbz("uno.cbz", "una página"), sampleEpub(folder.newFile("libro.epub"), chapters = 4))
        files.forEach(::import)
        val old = chapters()
        val backup = app.get<Backup>()
        val copy = app.run {
            app.get<SeriesRepository>().setRead(old, true)
            app.db.annotationDao().insert(AnnotationEntity(chapterId = old.last().id, kind = "highlight", locator = "{}", text = "una frase", createdAtEpochMs = 1))
            backup.snapshot()
        }
        app.run { app.db.clearAllTables() }
        assertEquals("los archivos no viajan en la copia", 2, app.run { backup.apply(copy) }.skippedLocal)

        import(files.last())
        assertEquals("falta el otro", 1, app.run { backup.apply(copy) }.skippedLocal)
        import(files.first())
        repeat(2) { assertEquals(0, app.run { backup.apply(copy) }.skippedLocal) }
        assertEquals(listOf(true, true), chapters().map { it.isRead })
        val quotes = chapters().flatMap { c -> app.run { app.db.annotationDao().observeForChapter(c.id).first() } }
        assertEquals(listOf("una frase"), quotes.map { it.text })
    }

    @Test fun `al importar otro capítulo de una serie leída entera deja de estar completada`() {
        val series = import(cbz("uno.cbz", "una página")).seriesId
        app.run { app.get<SeriesRepository>().setRead(app.db.chapterDao().forSeries(series), true) }
        fun status() = app.run { app.db.seriesDao().get(series)!! }.readingStatus
        assertEquals(ReadingStatus.COMPLETED, status())
        import(cbz("dos.cbz", "otra página"))
        assertEquals(ReadingStatus.READING, status())
    }
}

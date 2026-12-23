package dev.hondana.app.ui.reader

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.data.ProgressRepository
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ReadingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReaderViewModelTest {

    @get:Rule val app = TestApp()

    private fun manga(vararg chapters: FakeKavita.Chapter) = app.add(FakeKavita.Series(1, "Berserk", chapters.toList())).single()

    private fun chapter(id: Int, pages: Int = 20, read: Int = 0, pdf: Boolean = false) = FakeKavita.Chapter(id, number = id.toFloat(), pages = pages, read = read, pdf = pdf)

    private fun open(series: SeriesEntity, chapter: ChapterEntity): ReaderViewModel {
        val vm = GlobalContext.get().get<ReaderViewModel> { parametersOf(series.id, chapter.id) }
        app.waitFor("el capítulo") { !vm.state.value.loading }
        return vm
    }

    /** Lo que hace la pantalla: avisa de la página que se ve, también de la primera. */
    private fun ReaderViewModel.see(index: Int) { onPosition(index); app.settle() }

    private fun queued() = app.run { app.db.syncQueueDao().pending(1_000).filter { it.target == ProgressRepository.TARGET_SERVER }.map { it.page } }

    private fun now(chapter: ChapterEntity) = app.run { app.db.chapterDao().get(chapter.id)!! }

    @Test fun `se abre por donde se dejó en la web, y abrir no lo cambia`() {
        val series = manga(chapter(1, pages = 200, read = 50))
        app.kavita.read(1, 120)
        app.forgetSync(series)

        val vm = open(series, app.chapters(series).first())
        assertEquals("se abre por la página que toca", 120, vm.state.value.startIndex) // Kavita cuenta desde 0
        vm.see(120)
        assertEquals("abrir no es leer", emptyList<Int>(), queued())
        vm.see(121)
        assertEquals("pasar página, sí", listOf(122), queued())
    }

    @Test fun `sin servidor se abre con lo del móvil, y abrir no envía la página vieja`() {
        val series = manga(chapter(1, pages = 200, read = 50))
        app.kavita.offline = true
        app.forgetSync(series)
        val vm = open(series, app.chapters(series).first())
        assertEquals(50, vm.state.value.startIndex)
        vm.see(50)
        assertEquals(emptyList<Int>(), queued())
        assertEquals("ni sale en el historial", null, now(app.chapters(series).first()).readAtEpochMs)
    }

    @Test fun `al encadenar con uno a medias no se pierde por dónde iba`() {
        val series = manga(chapter(1, pages = 3), chapter(2, pages = 20, read = 10))
        val (first, second) = app.chapters(series)
        val vm = open(series, first)
        vm.see(2)
        app.waitFor("el siguiente") { vm.state.value.items.size > 4 }
        vm.see(4) // la primera página del segundo
        assertTrue(now(first).isRead)
        assertEquals("sigue por la 11", 11, now(second).lastPageRead)
        vm.see(4 + 11)
        assertEquals(12, now(second).lastPageRead)
    }

    @Test fun `un capítulo sin páginas da error y no se da por leído`() {
        val series = manga(chapter(1, pages = 0), chapter(2))
        val first = app.chapters(series).first()
        val vm = open(series, first)
        vm.see(0)
        assertFalse("no se ha leído nada", now(first).isRead)
        assertTrue("se dice qué pasa: ${vm.state.value.message}", vm.state.value.message.orEmpty().contains("páginas"))
    }

    @Test fun `si el siguiente no tiene páginas tampoco se salta como leído`() {
        val series = manga(chapter(1, pages = 3), chapter(2, pages = 0), chapter(3))
        val (first, second) = app.chapters(series)
        val vm = open(series, first)
        vm.see(2)
        vm.see(3)
        vm.see((vm.state.value.items.size - 1))
        assertTrue(now(first).isRead)
        assertFalse(now(second).isRead)
    }

    @Test fun `lo que se descarga mientras se lee se usa al pasar al siguiente`() {
        val series = manga(chapter(1, pages = 30), chapter(2, pages = 2))
        val (first, second) = app.chapters(series)
        val vm = open(series, first)
        vm.see(1)
        val folder = File(app.context.filesDir, "descargado").apply { mkdirs() }
        listOf("0001.jpg", "0002.jpg").forEach { File(folder, it).writeText("x") }
        app.run { app.db.chapterDao().setDownloadedPath(second.id, folder.absolutePath) }
        app.kavita.offline = true
        vm.see(29)
        app.waitFor("el siguiente") { vm.state.value.items.size > 31 }
        val page = vm.state.value.items[31] as ReaderItem.Page
        assertTrue("sale del móvil: ${page.ref.url}", page.ref.url.startsWith("file:"))
    }

    @Test fun `si el siguiente no carga se dice, y se puede reintentar`() {
        val series = manga(chapter(1, pages = 3), chapter(2, pages = 0))
        val vm = open(series, app.chapters(series).first())
        vm.see(2)
        app.waitFor("el fallo") { vm.state.value.nextError != null }
        assertEquals(4, vm.state.value.items.size)
        assertFalse(vm.state.value.loadingNext)

        app.kavita.series.getValue(1).chapters[1] = chapter(2, pages = 5)
        app.run { app.get<dev.hondana.app.data.SeriesRepository>().refresh(series.id) }
        vm.appendNextChapter()
        app.waitFor("el siguiente") { vm.state.value.items.size == 4 + 5 + 1 }
        assertEquals(null, vm.state.value.nextError)
    }

    @Test fun `en vertical un capítulo acaba al ver el final de su última página, no al empezarla`() {
        val series = manga(chapter(1, pages = 3))
        val first = app.chapters(series).first()
        app.run { app.db.seriesDao().setReadingMode(series.id, ReadingMode.WEBTOON) }
        val vm = open(series, first)
        vm.see(2)
        assertFalse("la última página puede ocupar varias pantallas", now(first).isRead)
        assertEquals("pero se vuelve a abrir por ella", 3, now(first).lastPageRead)
        assertEquals(2, open(series, now(first)).state.value.currentIndex)
        app.run { app.get<dev.hondana.app.data.ProgressSync>().send() }
        assertEquals("a Kavita le llega que va por la tercera, contando desde 0, y no que está leído", 1 to 2, app.kavita.sent.last())
        vm.onEndSeen(3)
        app.settle()
        assertTrue(now(first).isRead)
        assertEquals(3, now(first).lastPageRead)
    }

    @Test fun `si Android cierra la app se vuelve al capítulo que se leía`() {
        val series = manga(chapter(1, pages = 3), chapter(2, pages = 20))
        val (first, second) = app.chapters(series)
        val saved = SavedStateHandle()
        fun vm() = GlobalContext.get().get<ReaderViewModel> { parametersOf(series.id, first.id, saved) }.also { app.waitFor("el capítulo") { !it.state.value.loading } }
        val before = vm()
        before.see(2)
        app.waitFor("el siguiente") { before.state.value.items.size > 4 }
        before.see(4 + 9)
        val after = vm()
        assertEquals(second.id, after.state.value.currentChapter?.id)
        assertEquals("por la página 10", 9, after.state.value.startIndex)
    }

    @Test fun `saltar los leídos no los da por perdidos, y se puede cambiar leyendo`() {
        val series = manga(chapter(1, pages = 30), chapter(2, read = 20), chapter(3, read = 20), chapter(6))
        val vm = open(series, app.chapters(series).first())
        fun end() = vm.state.value.items.last() as ReaderItem.Transition
        assertEquals("Capítulo 2 a continuación", 2f, end().to?.number)
        vm.updateSettings { it.copy(skipReadChapters = true) }
        assertEquals(6f, end().to?.number)
        assertEquals("se saltan el 2 y el 3; faltan el 4 y el 5", 2 to 2, end().skipped to end().missing)
    }

    @Test fun `un PDF de Kavita se lee por páginas, sin descargarlo`() {
        val series = manga(chapter(1, pages = 7, pdf = true))
        val vm = open(series, app.chapters(series).first())
        assertEquals(null, vm.state.value.message)
        assertEquals(7, vm.state.value.items.count { it is ReaderItem.Page })
    }
}

package dev.hondana.app.ui.series

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.SeriesEntity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** La ficha de una serie por capítulos sueltos, agrupados por tomos. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h2400dp-mdpi")
class SeriesTomesTest {

    @get:Rule(order = 0) val app = TestApp()
    @get:Rule(order = 1) val screen = ComposeScreen()

    private lateinit var series: SeriesEntity
    private lateinit var vm: SeriesViewModel
    private val read = ArrayList<Long>()

    /** Doce capítulos en tres tomos, de los que se han leído seis. */
    private fun open() {
        series = app.add(FakeKavita.Series(1, "Berserk", (1..12).map { FakeKavita.Chapter(it, volume = ((it + 3) / 4).toFloat(), number = it.toFloat(), read = if (it <= 6) 20 else 0) })).single()
        show()
    }

    private fun show() {
        vm = GlobalContext.get().get<SeriesViewModel> { parametersOf(series.id) }
        screen.show { SeriesScreen(series.id, onBack = {}, onRead = { id, _ -> read += id }, vm = vm) }
        screen.framesUntil("los capítulos") { vm.state.value.groups.isNotEmpty() && !vm.state.value.refreshing }
        settle()
    }

    private fun settle() = repeat(30) { screen.frames(1); Thread.sleep(3) }

    /** Lo que sale en la lista: «T2» es la cabecera de un tomo. */
    private fun list() = screen.texts().map { it.first }.filter { ROW.matches(it) }.joinToString(" ") { it.replace("Tomo ", "T").replace("Capítulo ", "") }

    private fun tap(text: String) {
        screen.tap(screen.find(text))
        settle()
    }

    private fun hold(text: String) {
        val at = screen.find(text)
        screen.press(at)
        screen.frames(50)
        screen.release(at)
        settle()
    }

    private fun isThere(text: String) = screen.texts().any { it.first == text }

    @Test fun `solo sale abierto el tomo por el que se va, y al tocar otro salen los suyos`() {
        open()
        assertEquals("T3 T2 8 7 6 5 T1", list())
        assertTrue(isThere("12 capítulos · 3 tomos"))
        assertTrue(isThere("Cap. 5–8 · 2 de 4 leídos"))
        assertTrue("el acabado", isThere("Cap. 1–4 · Leído"))
        assertTrue("el que no se ha empezado", isThere("Cap. 9–12"))
        tap("Tomo 3")
        assertEquals("T3 12 11 10 9 T2 8 7 6 5 T1", list())
        tap("Tomo 2")
        assertEquals("T3 12 11 10 9 T2 T1", list())
        tap("Capítulo 9")
        assertEquals("tocar un capítulo lo abre", listOf(app.chapters(series).first { it.number == 9f }.id), read)
    }

    @Test fun `al acabar el tomo no se cierra de golpe, y al volver a entrar sale abierto el siguiente`() {
        open()
        vm.setReadBatch(vm.state.value.chapters.filter { it.number in 7f..8f }, true)
        screen.framesUntil("lo leído") { vm.state.value.readCount == 8 }
        settle()
        assertEquals("T3 T2 8 7 6 5 T1", list())
        assertTrue(isThere("Cap. 5–8 · Leído"))
        show()
        assertEquals("T3 12 11 10 9 T2 T1", list())
    }

    @Test fun `si se ha leído en otro sitio, sale abierto el tomo por el que se va allí`() {
        val server = FakeKavita.Series(1, "Berserk", (1..12).map { FakeKavita.Chapter(it, volume = ((it + 3) / 4).toFloat(), number = it.toFloat()) })
        series = app.add(server).single()
        server.chapters.replaceAll { if (it.id <= 9) it.copy(read = 20) else it }
        show()
        assertEquals("T3 12 11 10 9 T2 T1", list())
    }

    @Test fun `al mantener pulsado un tomo se seleccionan todos los suyos`() {
        open()
        hold("Tomo 3")
        assertTrue("los cuatro", isThere("4"))
        tap("Tomo 1")
        assertTrue("y los del otro que se toca", isThere("8"))
        assertEquals("sin abrirlos", "T3 T2 8 7 6 5 T1", list())
        tap("Tomo 3")
        tap("Tomo 1")
        assertEquals("al quitar el último se deja de seleccionar", listOf(false, false), listOf("4", "8").map(::isThere))
    }

    @Test fun `lo que ya no está en el servidor sale al final, se puede leer y se borra de una vez`() {
        series = app.add(FakeKavita.Series(1, "Berserk", (1..4).map { FakeKavita.Chapter(it, number = it.toFloat()) })).single()
        val gone = app.chapters(series).takeLast(2)
        val folders = gone.map { chapter ->
            File(app.context.filesDir, "Hondana/Descargas/Kavita/Berserk/${chapter.id}").apply { mkdirs(); File(this, "0001.jpg").writeText("x") }
                .also { app.run { app.db.chapterDao().setDownloadedPath(chapter.id, it.path) } }
        }
        app.kavita.series.getValue(1).chapters.removeIf { it.id > 2 }
        show()
        assertEquals("en el mismo orden que los demás", "2 1 4 3", list())
        assertEquals(listOf("Capítulo 1", LEFTOVERS, "Capítulo 4"), screen.texts().map { it.first }.filter { ROW.matches(it) || it == LEFTOVERS }.drop(1).dropLast(1))
        assertEquals(2, vm.state.value.chapters.size)
        tap("Capítulo 4")
        assertEquals(listOf(gone.last().id), read)

        vm.deleteLeftovers()
        screen.framesUntil("que se borren") { vm.state.value.leftovers.isEmpty() }
        settle()
        assertEquals("2 1", list())
        assertFalse(isThere(LEFTOVERS))
        assertTrue(folders.none { it.exists() })
    }

    @Test fun `lo que se busca sale seguido, y agrupar se puede quitar`() {
        open()
        vm.setChapterQuery("1")
        screen.framesUntil("la búsqueda") { vm.state.value.shown.size == 4 }
        settle()
        assertEquals("12 11 10 1", list())
        vm.setChapterQuery("")
        vm.updateChapterPrefs { it.copy(byVolume = false) }
        screen.framesUntil("el ajuste") { !vm.state.value.chapterPrefs.byVolume && vm.state.value.shown.size == 12 }
        settle()
        assertEquals("12 11 10 9 8 7 6 5 4 3 2 1", list())
    }

    private companion object {
        val ROW = Regex("(Tomo|Capítulo) \\d+")
        const val LEFTOVERS = "Ya no están en el servidor"
    }
}

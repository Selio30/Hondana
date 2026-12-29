package dev.hondana.app.ui.series

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.core.database.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** El botón de la ficha, y el que flota al bajar, cuando ya está todo leído. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h900dp-mdpi")
class SeriesReadButtonTest {

    @get:Rule(order = 0) val app = TestApp()
    @get:Rule(order = 1) val screen = ComposeScreen()
    @get:Rule val folder = TemporaryFolder()

    /** Lo que se ha abierto: el capítulo, y si es en voz alta. Aparte, lo que se vuelve a leer. */
    private val read = ArrayList<Pair<Long, Boolean>>()
    private val again = ArrayList<Pair<Long, Boolean>>()

    /** Abre la ficha y devuelve sus capítulos. [publication]: 0, sigue saliendo; 2, terminada. */
    private fun open(chapters: List<FakeKavita.Chapter>, publication: Int, novel: Boolean = false): List<ChapterEntity> {
        val series = app.add(FakeKavita.Series(1, "Berserk", chapters, novel = novel).also { it.publication = publication }).single()
        val vm = GlobalContext.get().get<SeriesViewModel> { parametersOf(series.id) }
        screen.show { SeriesScreen(series.id, onBack = {}, onRead = { id, speak -> read += id to speak }, onReadAgain = { id, speak -> again += id to speak }, vm = vm) }
        screen.framesUntil("los capítulos") { vm.state.value.chapters.isNotEmpty() && !vm.state.value.refreshing }
        screen.frames(5)
        return app.chapters(series)
    }

    private fun manga(read: Int) = (1..60).map { FakeKavita.Chapter(it, number = it.toFloat(), read = if (it <= read) 20 else 0) }

    private fun button() = screen.texts().map { it.first }.single { text -> BUTTONS.any { text.startsWith(it) } }

    /** Baja hasta que la cabecera deja de verse: entonces sale el botón que flota. */
    private fun scrollDown() {
        repeat(3) { screen.swipe(Offset(200f, 800f), Offset(200f, 200f)) }
        screen.frames(60)
    }

    @Test fun `si sigue saliendo dice que se está al día y abre el último`() {
        val last = open(manga(read = 60), publication = 0).last()
        assertEquals("Al día · Releer el último", button())
        screen.tap(screen.find(button()))
        scrollDown()
        assertEquals("Al día · Releer el último", button())
        screen.tap(screen.find(button()))
        assertEquals(listOf(last.id to false, last.id to false), again)
    }

    @Test fun `si la obra ha terminado se vuelve a leer desde el primero`() {
        val first = open(manga(read = 60), publication = 2).first()
        assertEquals("Volver a leer", button())
        screen.tap(screen.find(button()))
        scrollDown()
        assertEquals("Volver a leer", button())
        screen.tap(screen.find(button()))
        assertEquals(listOf(first.id to false, first.id to false), again)
    }

    @Test fun `mientras quede alguno se continúa por él, aunque la obra haya terminado`() {
        val last = open(manga(read = 59), publication = 2).last()
        assertEquals("Continuar · Capítulo 60", button())
        screen.tap(screen.find(button()))
        scrollDown()
        assertEquals("Continuar", button())
        screen.tap(screen.find(button()))
        assertEquals(listOf(last.id to false, last.id to false), read)
        assertEquals(emptyList<Pair<Long, Boolean>>(), again)
    }

    @Test fun `una novela leída entera también se escucha desde el principio`() {
        val epub = folder.newFile("tomo.epub")
        val first = open((1..3).map { FakeKavita.Chapter(it, volume = it.toFloat(), pages = 10, read = 10, epub = epub) }, publication = 2, novel = true).first()
        screen.tap(screen.find("Escuchar"))
        assertEquals(listOf(first.id to true), again)
    }

    private companion object {
        val BUTTONS = listOf("Continuar", "Empezar", "Volver a leer", "Al día")
    }
}

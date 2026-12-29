package dev.hondana.app.ui.library

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.data.LibraryPrefs
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Buscar en la biblioteca algo que tapa «Ocultar +18». */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h900dp-mdpi")
class HiddenSearchTest {

    @get:Rule(order = 0) val app = TestApp()
    @get:Rule(order = 1) val screen = ComposeScreen()

    private val opened = ArrayList<Long>()
    private val prefs = LibraryPrefs(hideAdult = true, onlyFavorites = true)

    private fun saved() = app.run { app.settings.library.first() }

    private fun search(vm: LibraryViewModel, text: String) {
        vm.setQuery(text)
        screen.framesUntil("la búsqueda de «$text»") { screen.texts().any { it.first.startsWith("«$text»") } }
    }

    /** Los botones que salen debajo del aviso. */
    private fun buttons() = screen.texts().map { it.first }.filter { it.startsWith("Abrir") || it.startsWith("Mostrar") }

    @Test fun `si es una sola serie se puede abrir sin cambiar nada, y si son varias solo enseñarlas`() {
        val chapter = { id: Int -> listOf(FakeKavita.Chapter(id, number = 1f)) }
        val (_, btooom) = app.add(FakeKavita.Series(1, "Berserk", chapter(1)), FakeKavita.Series(2, "BTOOOM!", chapter(2), ageRating = 13), FakeKavita.Series(3, "Prison School", chapter(3), ageRating = 13))
        app.run { app.settings.saveLibrary(prefs) }
        val vm = app.get<LibraryViewModel>()
        screen.show { LibraryScreen(onOpenSeries = { opened += it }, onContinue = { _, _ -> }, onFind = {}, vm = vm) }
        screen.framesUntil("la biblioteca") { vm.state.value.allSeries.size == 3 && !vm.state.value.refreshing }

        search(vm, "btooom")
        assertEquals(listOf("Abrir BTOOOM!", "Mostrar las +18"), buttons())
        screen.tap(screen.find("Abrir BTOOOM!"))
        app.settle()
        assertEquals(listOf(btooom.id), opened)
        assertEquals("ni «Ocultar +18» ni los filtros", prefs, saved())

        search(vm, "oo")
        assertEquals("están las dos", listOf("Mostrar las +18"), buttons())
        screen.tap(screen.find("Mostrar las +18"))
        app.settle()
        assertEquals(LibraryPrefs(), saved())
        assertEquals("no abre ninguna", listOf(btooom.id), opened)
    }
}

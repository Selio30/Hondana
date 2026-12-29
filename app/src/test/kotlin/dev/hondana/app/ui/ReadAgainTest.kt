package dev.hondana.app.ui

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ComposeScreen
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.ui.reader.BookReaderViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidApplication
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** De la ficha al lector de novelas, con la navegación de verdad. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w400dp-h900dp-mdpi")
class ReadAgainTest {

    /** Los volúmenes que abre el lector y hacia dónde se iba al llegar a ellos. */
    private val opened = ArrayList<Pair<Long, Int>>()

    @get:Rule(order = 0) val app = TestApp(
        module {
            viewModel { (seriesId: Long, chapterId: Long, annotationId: Long, direction: Int) ->
                opened += chapterId to direction
                BookReaderViewModel(seriesId, chapterId, annotationId, direction, get(), get(), get(), get(), get(), get(), get(), get(), get(), androidApplication())
            }
        },
    )
    @get:Rule(order = 1) val screen = ComposeScreen()
    @get:Rule val folder = TemporaryFolder()

    @Test fun `una novela terminada no se vuelve a abrir por el final, que es donde se quedó`() {
        val epub = folder.newFile("tomo.epub")
        val volumes = (1..2).map { FakeKavita.Chapter(it, volume = it.toFloat(), pages = 10, read = 10, epub = epub) }
        val series = app.add(FakeKavita.Series(1, "Cuaderno", volumes, novel = true).also { it.publication = 2 }).single()
        screen.show { HondanaNavHost() }
        OpenRequests.series.value = series.id
        screen.framesUntil("la ficha") { screen.texts().any { it.first == "Volver a leer" } }
        screen.frames(30) // lo que tarda en aparecer: hasta entonces no atiende
        screen.tap(screen.find("Volver a leer"))
        screen.framesUntil("el lector") { opened.isNotEmpty() }
        // Como al llegar pasando página: si se quedó por el final, empieza otra vez (ver BookReaderViewModelTest).
        assertEquals(listOf(app.chapters(series).first().id to 1), opened)
    }
}

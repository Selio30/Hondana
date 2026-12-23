package dev.hondana.app.ui.reader

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.data.ProgressRepository
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class BookReaderViewModelTest {

    @get:Rule val app = TestApp()
    @get:Rule val folder = TemporaryFolder()
    private val scope = MainScope()

    @After fun tearDown() = scope.cancel()

    /** Un volumen de 10 capítulos; en Kavita, 10 páginas. */
    private fun novel(read: Int = 0, toc: Map<Int, String> = emptyMap()): SeriesEntity = app.add(
        FakeKavita.Series(1, "Cuaderno", listOf(FakeKavita.Chapter(1, volume = 1f, pages = 10, read = read, epub = sampleEpub(folder.newFile("libro.epub"), chapters = 10, paragraphs = 4, toc))), novel = true),
    ).single()

    private fun volume(series: SeriesEntity) = app.chapters(series).single()

    private fun open(series: SeriesEntity, chapter: ChapterEntity = volume(series)): BookReaderViewModel {
        val vm = GlobalContext.get().get<BookReaderViewModel> { parametersOf(series.id, chapter.id, 0L) }
        app.waitFor("el libro") { !vm.state.value.loading }
        assertNull(vm.state.value.error)
        return vm
    }

    private fun BookReaderViewModel.at(chapter: Int, progression: Double = 0.0) = Locator(
        href = state.value.publication!!.readingOrder[chapter - 1].url(),
        mediaType = MediaType.XHTML,
        locations = Locator.Locations(progression = progression, totalProgression = (chapter - 1 + progression) / 10),
    )

    private fun BookReaderViewModel.see(at: Locator) { onLocator(at); app.settle() }

    private fun BookReaderViewModel.openedAt() = state.value.initialLocator?.href?.toString()

    private fun queued() = app.run { app.db.syncQueueDao().pending(1_000).filter { it.target == ProgressRepository.TARGET_SERVER }.map { it.page } }

    @Test fun `se abre por donde se dejó en la web, y abrir no lo cambia`() {
        val series = novel(read = 2)
        app.kavita.read(1, 6)
        app.forgetSync(series)
        val vm = open(series)
        assertEquals("OEBPS/c7.xhtml", vm.openedAt())
        vm.see(vm.at(7))
        assertEquals("abrir no es leer", emptyList<Int>(), queued())
        vm.see(vm.at(8, 0.5))
        assertEquals(listOf(7), queued())
    }

    @Test fun `sin servidor, abrir no envía la página vieja`() {
        val series = novel(read = 2)
        app.kavita.offline = false
        open(series) // el libro ya está en el móvil
        app.kavita.offline = true
        app.forgetSync(series)
        val vm = open(series)
        vm.see(vm.at(3))
        assertEquals(emptyList<Int>(), queued())
    }

    @Test fun `en incógnito no se mueve el punto de lectura`() {
        val series = novel()
        app.get<ProgressRepository>().incognito = true
        val vm = open(series)
        vm.see(vm.at(1))
        vm.see(vm.at(5, 0.5))
        assertNull(volume(series).locator)
        assertEquals(emptyList<Int>(), queued())
    }

    @Test fun `releer un volumen terminado sigue por donde se relee`() {
        val series = novel(read = 10)
        val vm = open(series)
        assertEquals("terminado y sin posición: desde el principio", null, vm.openedAt())
        vm.see(vm.at(1))
        vm.see(vm.at(3, 0.5))
        assertEquals("se vuelve a abrir por el tercero", "OEBPS/c3.xhtml", open(series).openedAt())
    }

    /** Como avisa Readium: el avance es el del principio de la posición, y nunca llega a 1. */
    private fun BookReaderViewModel.position(number: Int): Locator {
        val total = state.value.totalPages!!
        return at(number).run { copy(locations = locations.copy(position = number, totalProgression = (number - 1.0) / total)) }
    }

    @Test fun `un volumen corto se da por leído al llegar a la última posición, y marca el 100 por cien`() {
        val series = novel()
        val vm = open(series)
        assertEquals("una posición por capítulo", 10, vm.state.value.totalPages)
        vm.see(vm.position(9))
        assertEquals(false, volume(series).isRead)
        vm.see(vm.position(10))
        assertEquals(true, volume(series).isRead)
        assertEquals(1.0, vm.state.value.progression, 0.0)
    }

    @Test fun `el aviso de volumen terminado sale al pasar de la última página y se va al volver atrás`() {
        val vm = open(novel())
        vm.see(vm.at(10, 0.5))
        assertEquals("aún quedan páginas", false, vm.state.value.finished)
        val last = vm.at(10, 0.0).href
        vm.onPage(vm.at(9, 0.0).href, page = 0, pages = 1)
        assertEquals("lo que se sabe es aún del archivo anterior, que solo tenía una página", null, vm.onLastPage())
        vm.onPage(last, page = 2, pages = 4)
        assertEquals(false, vm.onLastPage())
        vm.onPage(last, page = 3, pages = 4)
        assertEquals(true, vm.onLastPage())
        vm.onReachedEnd()
        app.settle()
        assertEquals(true, vm.state.value.finished)
        vm.see(vm.at(9, 0.5))
        assertEquals(false, vm.state.value.finished)
    }

    @Test fun `un marcador vale para su página y no para la siguiente`() {
        val vm = open(novel())
        vm.annotations.launchIn(scope)
        vm.onPage(vm.at(5, 0.0).href, page = 3, pages = 10)
        // Las tres páginas están en la misma posición del libro: solo cambia el avance dentro del capítulo.
        fun page(n: Int) = vm.at(5, n / 10.0).run { copy(locations = locations.copy(totalProgression = 0.4)) }
        vm.see(page(3))
        vm.toggleBookmark(null)
        app.waitFor("el marcador") { vm.annotations.value.size == 1 }
        assertEquals(listOf(false, true, false), listOf(2, 3, 4).map { vm.bookmarkAt(page(it), vm.annotations.value) != null })
        vm.toggleBookmark(page(4))
        app.waitFor("el segundo") { vm.annotations.value.size == 2 }
    }

    @Test fun `un archivo que no sale en el índice es del capítulo anterior`() {
        val vm = open(novel(toc = mapOf(2 to "El faro", 5 to "La tormenta")))
        fun title(chapter: Int): String? { vm.onLocator(vm.at(chapter, 0.2)); return vm.state.value.sectionTitle }
        assertEquals(listOf(null, "El faro", "El faro", "La tormenta", "La tormenta"), listOf(1, 2, 4, 5, 9).map(::title))
        assertEquals("y al volver atrás no se queda con el de antes", null, title(1))
    }

    @Test fun `volver a descargar borra también lo descargado, que es lo que está estropeado`() {
        val series = novel()
        val id = volume(series).id
        val broken = java.io.File(app.context.filesDir, "Hondana/Descargas/Kavita/Cuaderno/1.epub").apply { parentFile!!.mkdirs(); writeText("esto no es un libro") }
        app.run { app.db.chapterDao().setDownloadedPath(id, broken.path) }
        val vm = GlobalContext.get().get<BookReaderViewModel> { parametersOf(series.id, id, 0L) }
        app.waitFor("el fallo") { vm.state.value.error != null }
        vm.retry(redownload = true)
        app.waitFor("el libro") { vm.state.value.publication != null }
        assertEquals(false, broken.exists())
    }

    @Test fun `el sitio se guarda con las primeras palabras de la página, para encontrarlo con otra letra`() {
        val series = novel()
        val vm = open(series)
        fun saved() = Locator.fromJSON(JSONObject(volume(series).locator!!))!!
        vm.see(vm.at(3, 0.5))
        vm.onPlace(vm.at(3, 0.5).copy(text = Locator.Text(before = "ayer. ", highlight = "Las huellas llegaban")))
        assertEquals("Las huellas llegaban", vm.readingPlace?.text?.highlight)
        vm.toggleBookmark(vm.at(3, 0.5))
        app.settle()
        val id = volume(series).id
        assertEquals("Las huellas llegaban", app.run { app.db.annotationDao().observeForChapter(id).first() }.single().text)
        vm.see(vm.at(3, 0.6))
        assertEquals("en otra página ya no valen", null, vm.readingPlace?.text?.highlight)
        assertEquals("pero se recuerdan, por si solo se ha girado el móvil", "Las huellas llegaban", vm.lastPlace?.text?.highlight)
        vm.onPlace(vm.at(3, 0.6).copy(text = Locator.Text(highlight = "y allí se acababan")))
        vm.see(vm.at(3, 0.6))
        vm.stayHere()
        app.settle()
        assertEquals("y allí se acababan", saved().text.highlight)
    }

    @Test fun `lo que contesta la página se entiende`() {
        val found = FirstWords.parse("""{"before":"ayer. ","highlight":"Las \"huellas\"","after":""}""")
        assertEquals(FirstWords.Found(Locator.Text(before = "ayer. ", highlight = "Las \"huellas\"", after = "")), found)
        assertEquals(FirstWords.None, FirstWords.parse("null"))
        assertEquals(FirstWords.Moving, FirstWords.parse("\"moving\""))
        assertEquals(null, FirstWords.parse(""))
    }

    @Test fun `lo encontrado al buscar no corta palabras por la mitad`() {
        val vm = open(novel())
        fun found(before: String, after: String) = snippet(vm.at(1).copy(text = Locator.Text(before = before, highlight = "faro", after = after))).text
        assertEquals("La luz del faro se apagó.", found("  La luz del ", " se apagó.  "))
        val words = "palabra ".repeat(20)
        val long = found(words, " $words")
        assertEquals("…" + "palabra ".repeat(7) + "faro" + " palabra".repeat(9) + "…", long)
    }
}

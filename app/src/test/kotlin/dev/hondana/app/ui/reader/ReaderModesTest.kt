package dev.hondana.app.ui.reader

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.intercept.Interceptor
import coil3.request.allowHardware
import coil3.imageDecoderEnabled
import dev.hondana.app.ComposeScreen
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.data.MangaSettings
import dev.hondana.app.data.WidePages
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.PageRef
import dev.hondana.core.model.ReadingMode
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Las dos formas de leer un manga, con páginas de verdad (descargadas) y la pantalla dibujada. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class ReaderModesTest {

    @get:Rule(order = 0) val app = TestApp()
    @get:Rule(order = 1) val screen = ComposeScreen()

    @Before fun setUp() = SingletonImageLoader.setUnsafe(ImageLoader.Builder(app.context).allowHardware(false).imageDecoderEnabled(false).build())

    @After fun tearDown() = SingletonImageLoader.reset()

    /** Un capítulo descargado, con páginas de estos tamaños. */
    private fun chapter(mode: ReadingMode, vararg pages: Pair<Int, Int>): Pair<SeriesEntity, ChapterEntity> {
        val series = app.add(FakeKavita.Series(1, "Berserk", listOf(FakeKavita.Chapter(1, number = 1f, pages = pages.size)))).single()
        val chapter = app.chapters(series).single()
        val folder = File(app.context.filesDir, "capitulo").apply { mkdirs() }
        pages.forEachIndexed { i, (width, height) ->
            File(folder, "%04d.png".format(i + 1)).outputStream().use { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        app.run { app.db.chapterDao().setDownloadedPath(chapter.id, folder.path); app.db.seriesDao().setReadingMode(series.id, mode) }
        return series to chapter
    }

    private fun open(series: SeriesEntity, chapter: ChapterEntity): ReaderViewModel {
        val vm = GlobalContext.get().get<ReaderViewModel> { parametersOf(series.id, chapter.id) }
        app.waitFor("el capítulo") { !vm.state.value.loading }
        screen.show {
            val state by vm.state.collectAsState()
            val actions = ReaderActions(onColor = null, onLongPress = {}, onToggleMenu = {})
            Box(Modifier.fillMaxSize()) {
                if (state.mode.paged) SidewaysPages(vm, state, PageLook.from(state.settings), Color.White, AutoAdvance(), actions)
                else VerticalPages(vm, state, PageLook.from(state.settings), Color.White, AutoAdvance(), showUi = true, actions)
            }
        }
        return vm
    }

    private fun isRead(series: SeriesEntity) = app.chapters(series).single().isRead

    private fun up() = screen.swipe(Offset(screen.width / 2, screen.height * 0.85f), Offset(screen.width / 2, screen.height * 0.25f))

    @Test fun `en vertical el último capítulo se da por leído al ver el final, aunque acabe en una tira corta`() {
        val (series, chapter) = chapter(ReadingMode.WEBTOON, 400 to 1600, 400 to 1600, 400 to 150)
        val vm = open(series, chapter)
        screen.framesUntil("las páginas") { vm.state.value.items.size == 4 }
        repeat(30) { screen.frames(1); Thread.sleep(5) }
        assertFalse("acaba de empezar", isRead(series))
        repeat(40) { if (!isRead(series)) { up(); screen.frames(20) } }
        app.settle()
        assertTrue(isRead(series))
    }

    @Test fun `cambiar de modo a mitad de capítulo sigue por la misma página`() {
        val (series, chapter) = chapter(ReadingMode.PAGED_LTR, *Array(12) { 400 to 600 })
        val vm = open(series, chapter)
        vm.onPosition(7)
        screen.frames(10)
        vm.setMode(ReadingMode.WEBTOON)
        repeat(20) { screen.frames(1); Thread.sleep(5) }
        assertEquals(7, vm.state.value.currentIndex)
        vm.setMode(ReadingMode.PAGED_LTR)
        repeat(20) { screen.frames(1); Thread.sleep(5) }
        assertEquals(7, vm.state.value.currentIndex)
    }

    @Test fun `al partir páginas dobles se ven las dos mitades, sin volver a la primera`() {
        app.run { app.settings.saveManga(MangaSettings(widePages = WidePages.SPLIT)) }
        val (series, chapter) = chapter(ReadingMode.PAGED_LTR, 900 to 600, 400 to 600, 900 to 600, 400 to 600, 900 to 600)
        val vm = open(series, chapter)
        repeat(40) { screen.frames(1); Thread.sleep(5) }
        val seen = ArrayList<Int>()
        repeat(8) {
            seen += vm.state.value.currentIndex
            screen.swipe(Offset(screen.width * 0.9f, screen.height / 2), Offset(screen.width * 0.1f, screen.height / 2))
            repeat(40) { screen.frames(1); Thread.sleep(3) }
        }
        assertEquals("cada doble, dos veces, y nunca hacia atrás", listOf(0, 0, 1, 2, 2, 3, 4, 4), seen)
    }

    @Test fun `al abrir por la mitad en vertical no se da por leído mientras cargan las páginas`() {
        val gate = CompletableDeferred<Unit>()
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(app.context).allowHardware(false).imageDecoderEnabled(false)
                // La primera que se ve tarda más que la última: ocupa aún poco, y el final asomaría.
                .components { add(Interceptor { chain -> if ("0002" in chain.request.data.toString()) gate.await(); chain.proceed() }) }
                .build(),
        )
        val (series, chapter) = chapter(ReadingMode.WEBTOON, 400 to 1600, 400 to 1600, 400 to 300)
        app.run { app.db.chapterDao().updateProgress(chapter.id, 2, false, 1) }
        val vm = open(series, chapter)
        repeat(30) { screen.frames(1); Thread.sleep(5) }
        app.settle()
        assertFalse("la segunda no ha cargado", isRead(series))
        gate.complete(Unit)
        repeat(30) { screen.frames(1); Thread.sleep(5) }
        app.settle()
        assertFalse(isRead(series))
        assertEquals(1, vm.state.value.currentIndex)
    }

    @Test fun `al abrir por la última página en vertical se abre por ella`() {
        val (series, chapter) = chapter(ReadingMode.WEBTOON, 400 to 1600, 400 to 1600, 400 to 1600)
        app.run { app.db.chapterDao().updateProgress(chapter.id, 3, false, 1) }
        val vm = open(series, chapter)
        repeat(30) { screen.frames(1); Thread.sleep(5) }
        assertEquals(2, vm.state.value.currentIndex)
    }

    @Test fun `el final de un capítulo solo cuenta con todo lo de encima cargado`() {
        val chapter = ChapterEntity(id = 1, seriesId = 1, sourceId = "s", remoteId = "1", title = "Uno", number = 1f, volume = null, pageCount = 3, isRead = false, lastPageRead = 0, format = ChapterFormat.IMAGES)
        val pages = List(3) { ReaderItem.Page(1, it, 3, PageRef(it, "p$it")) }
        val items = pages + ReaderItem.Transition(1, chapter, null, 0, 0)
        fun keys(vararg n: Int) = n.map { pages[it].key() }.toSet()
        assertEquals(listOf(3), endsSeen(listOf(1, 2, 3), items, keys(0, 1, 2)))
        assertEquals("falta la última", emptyList<Int>(), endsSeen(listOf(1, 2, 3), items, keys(0, 1)))
        assertEquals("falta la anterior, que también se ve", emptyList<Int>(), endsSeen(listOf(1, 2, 3), items, keys(2)))
        assertEquals("la que ya ha quedado atrás da igual", listOf(3), endsSeen(listOf(2, 3), items, keys(2)))
        assertEquals(emptyList<Int>(), endsSeen(listOf(1, 2), items, keys(0, 1, 2)))
    }
}

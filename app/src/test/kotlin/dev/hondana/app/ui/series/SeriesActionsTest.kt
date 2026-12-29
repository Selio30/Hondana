package dev.hondana.app.ui.series

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.data.TrackRepository
import dev.hondana.app.data.nextToRead
import dev.hondana.core.database.SeriesEntity
import dev.hondana.tracker.api.TrackSearchResult
import java.io.File
import java.net.UnknownHostException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.parameter.parametersOf
import org.robolectric.annotation.Config

/** Lo que se pide desde la ficha de una serie. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class SeriesActionsTest {

    @get:Rule val app = TestApp()
    private val scope = MainScope()

    @After fun tearDown() = scope.cancel()

    private fun manga(count: Int, read: (Int) -> Int = { 0 }) =
        app.add(FakeKavita.Series(1, "Berserk", (1..count).map { FakeKavita.Chapter(it, number = it.toFloat(), read = read(it)) })).single()

    private fun open(series: SeriesEntity): SeriesViewModel {
        val vm = GlobalContext.get().get<SeriesViewModel> { parametersOf(series.id) }
        vm.state.launchIn(scope)
        app.waitFor("la ficha") { vm.state.value.chapters.isNotEmpty() && !vm.state.value.refreshing }
        return vm
    }

    private fun link(series: SeriesEntity, vararg trackers: TestApp.FakeTracker) = trackers.forEach { t ->
        t.loggedIn = true
        t.list(7, chapters = 50)
        app.run { app.get<TrackRepository>().link(t.id, series.id, 7) }
    }

    @Test fun `borrar las descargas de la serie se termina aunque se salga de la ficha`() {
        val series = manga(20)
        val files = app.chapters(series).map { chapter ->
            File(app.context.filesDir, "Hondana/Descargas/Kavita/Berserk/${chapter.number}").apply { mkdirs(); File(this, "0001.jpg").writeText("x") }
                .also { app.run { app.db.chapterDao().setDownloadedPath(chapter.id, it.path) } }
        }
        val vm = open(series)
        app.waitFor("lo descargado") { vm.state.value.chapters.all { it.downloadedPath != null } }
        vm.deleteAllDownloads()
        vm.viewModelScope.cancel() // se sale de la ficha
        app.waitFor("que se borre todo") { app.chapters(series).none { it.downloadedPath != null } }
        assertTrue(files.none { it.exists() })
    }

    @Test fun `corregir hacia atrás lleva Continuar al sitio corregido`() {
        val series = manga(60) { if (it <= 50) 20 else if (it == 51) 7 else 0 }
        link(series, app.mal)
        val vm = open(series)
        assertEquals(51f, app.chapters(series).nextToRead()?.number)
        vm.setTrackProgress(chapters = 10, inApp = true)
        app.waitFor("la corrección") { app.chapters(series).nextToRead()?.number == 11f }
        assertEquals(10, app.mal.entries[7]!!.chaptersRead)
    }

    @Test fun `corregir al capítulo de antes no pierde la página del que está a medias`() {
        val series = manga(60) { if (it <= 51) 20 else if (it == 52) 2 else 0 } // Kavita cuenta las páginas desde la 0: va por la 3
        link(series, app.mal)
        val vm = open(series)
        fun next() = app.chapters(series).nextToRead()?.run { number to lastPageRead }
        vm.setTrackProgress(chapters = 51, inApp = true)
        app.waitFor("la corrección en el servicio") { vm.track.value.message == "Progreso corregido" }
        assertEquals(52f to 3, next())
        val own = vm.setOwnProgress(51)
        app.waitFor("la del seguimiento propio") { own.isCompleted }
        assertEquals(52f to 3, next())
        val started = app.chapters(series).first { it.number == 52f }.id
        assertTrue("al servidor no se le quita", app.run { app.db.syncQueueDao().pending(1_000) }.none { it.chapterId == started })
    }

    @Test fun `si un servicio falla se dice cuál y Hondana queda corregida igual`() {
        val series = manga(60) { if (it <= 50) 20 else 0 }
        link(series, app.mal, app.aniList)
        val vm = open(series)
        app.waitFor("los servicios") { vm.track.value.available.size == 2 }
        vm.selectTracker("anilist")
        app.mal.broken = UnknownHostException("sin red en las pruebas")
        vm.setTrackProgress(chapters = 10, inApp = true)
        app.waitFor("el aviso") { vm.track.value.message != null }
        assertEquals("MyAnimeList: Sin conexión con el servidor", vm.track.value.message)
        assertEquals(10, app.aniList.entries[7]!!.chaptersRead)
        assertEquals(10, app.chapters(series).count { it.isRead })
    }

    @Test fun `los resultados de un servicio no salen al vincular con otro`() {
        val series = manga(3)
        app.mal.loggedIn = true
        app.aniList.loggedIn = true
        val slow = CompletableDeferred<Unit>()
        fun result(id: Long) = listOf(TrackSearchResult(id, "Obra $id", null, null, null, null, null))
        app.mal.results = { slow.await(); result(1) }
        app.aniList.results = { result(2) }
        val vm = open(series)
        app.waitFor("los servicios") { vm.track.value.available.size == 2 }
        vm.selectTracker("mal")
        vm.openTrackSearch()
        vm.selectTracker("anilist")
        vm.openTrackSearch()
        app.waitFor("lo de AniList") { vm.track.value.results.isNotEmpty() }
        slow.complete(Unit)
        app.settle()
        assertEquals(listOf(2L), vm.track.value.results.map { it.remoteId })
    }

    @Test fun `marcar como no leído no se deshace si llega tarde una respuesta del servidor`() {
        val series = manga(2) { 20 }
        val vm = open(series)
        val first = app.chapters(series).first()
        // El servidor contesta con lo de antes, y mientras tanto se marca y se envía.
        var once = true
        app.kavita.before = { path ->
            if (path == "Series/volumes" && once) {
                once = false
                app.kavita.before = { }
                kotlinx.coroutines.runBlocking {
                    app.get<dev.hondana.app.data.SeriesRepository>().setRead(listOf(first), false)
                    app.get<dev.hondana.app.data.ProgressSync>().send()
                }
            }
        }
        vm.refresh()
        app.settle()
        app.waitFor("la ficha") { !vm.state.value.refreshing }
        assertFalse(app.chapters(series).first().isRead)
    }
}

package dev.hondana.app.ui.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.FakeKavita
import dev.hondana.app.TestApp
import dev.hondana.app.data.LibraryExplore
import dev.hondana.app.data.LibraryPrefs
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.database.SeriesCategoryEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.app.data.isAdult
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
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class LibraryViewModelTest {

    @get:Rule val app = TestApp()
    private val scope = MainScope()

    @After fun tearDown() = scope.cancel()

    private fun server(vararg series: FakeKavita.Series) = series.forEach { app.kavita.series[it.id] = it }

    private fun chapters(first: Int, count: Int) = (0 until count).map { FakeKavita.Chapter(first + it, number = it + 1f) }

    private fun open(): LibraryViewModel {
        val vm = app.get<LibraryViewModel>()
        vm.state.launchIn(scope)
        app.waitFor("la biblioteca") { vm.state.value.allSeries.size == app.kavita.series.size && !vm.state.value.refreshing }
        return vm
    }

    private fun LibraryViewModel.series(title: String): SeriesEntity = state.value.allSeries.first { it.series.title == title }.series

    private fun LibraryViewModel.titles() = state.value.series.map { it.series.title }.sorted()

    @Test fun `una serie más 18 recién añadida se oculta sin tener que abrirla`() {
        app.run { app.settings.saveLibrary(LibraryPrefs(hideAdult = true)) }
        server(FakeKavita.Series(1, "Normal", chapters(10, 2)), FakeKavita.Series(2, "Solo adultos", chapters(20, 2), ageRating = 13))
        val vm = open()
        app.waitFor("que se oculte") { vm.titles() == listOf("Normal") }
        assertTrue(vm.series("Solo adultos").isAdult)
    }

    @Test fun `bajar y marcar como leídas series que nunca se han abierto`() {
        app.kavita.status = { path, _ -> if (path == "Series/volumes") 500 else 200 } // al refrescar aún no se pueden cargar
        server(FakeKavita.Series(1, "Una", chapters(10, 3)), FakeKavita.Series(2, "Otra", chapters(20, 2)))
        val vm = open()
        app.settle()
        app.kavita.status = { _, _ -> 200 }
        app.run { app.settings.setDownloadsPaused(true) }

        vm.batchDownloadUnread(listOf(vm.series("Una").id))
        app.waitFor("la cola") { app.run { app.db.downloadQueueDao().all().size } == 3 }
        vm.batchMarkRead(listOf(vm.series("Otra").id), true)
        app.waitFor("lo leído") { app.chapters(vm.series("Otra")).let { it.size == 2 && it.all { c -> c.isRead } } }
    }

    @Test fun `lo que se busca y está en otra categoría se puede ver, sin tocar los filtros`() {
        server(FakeKavita.Series(1, "Berserk", chapters(10, 1)), FakeKavita.Series(2, "Isekai", chapters(20, 1)))
        val vm = open()
        val category = app.run {
            app.settings.saveLibrary(LibraryPrefs(hideAdult = true, hideCompleted = true))
            app.db.categoryDao().insert(CategoryEntity(name = "Otros mundos", position = 0)).also { app.db.categoryDao().link(SeriesCategoryEntity(vm.series("Isekai").id, it)) }
        }
        app.waitFor("la categoría") { vm.state.value.categories.isNotEmpty() }
        vm.setCategory(category)
        vm.setQuery("berserk")
        app.waitFor("la búsqueda") { vm.state.value.query == "berserk" && vm.titles().isEmpty() }
        assertEquals(Hidden.PLACE, vm.state.value.searchHidden)
        vm.revealSearch()
        app.waitFor("la serie") { vm.titles() == listOf("Berserk") }
        app.settle()
        assertTrue("los filtros siguen", vm.state.value.prefs.hideAdult && vm.state.value.prefs.hideCompleted)
    }

    @Test fun `quitar los filtros no enseña las más 18, salvo que sea lo que se busca`() {
        server(FakeKavita.Series(1, "Berserk", chapters(10, 1)), FakeKavita.Series(2, "Solo adultos", chapters(20, 1), ageRating = 13))
        val vm = open()
        app.waitFor("las fichas") { app.run { app.db.seriesDao().all().all { it.detailsSyncedAtEpochMs != null } } }
        app.run { app.settings.saveLibrary(LibraryPrefs(hideAdult = true, onlyFavorites = true)) }
        vm.setQuery("berserk")
        app.waitFor("la búsqueda") { vm.state.value.searchHidden == Hidden.FILTERS }
        vm.revealSearch()
        app.waitFor("la serie") { vm.titles() == listOf("Berserk") }
        assertTrue(vm.state.value.prefs.hideAdult)
        assertFalse(vm.state.value.prefs.onlyFavorites)

        vm.setQuery("adultos")
        app.waitFor("la otra") { vm.state.value.searchHidden == Hidden.ADULT }
        vm.revealSearch()
        app.waitFor("la otra serie") { vm.titles() == listOf("Solo adultos") }
        assertFalse(vm.state.value.prefs.hideAdult)
    }

    @Test fun `explorar cuenta toda la biblioteca y seleccionar todo, solo lo que se ve`() {
        server(FakeKavita.Series(1, "Una", chapters(10, 1)), FakeKavita.Series(2, "Dos", chapters(20, 1)), FakeKavita.Series(3, "Tres", chapters(30, 1), novel = true))
        val vm = open()
        val category = app.run { app.db.categoryDao().insert(CategoryEntity(name = "Vacía", position = 0)) }
        app.waitFor("la categoría") { vm.state.value.categories.isNotEmpty() }
        vm.setCategory(category)
        app.waitFor("la categoría vacía") { vm.titles().isEmpty() }
        vm.setExplore(LibraryExplore.FORMATS)
        app.waitFor("todas") { vm.titles().size == 3 }
        val (group, count) = exploreGroups(vm.state.value.series, LibraryExplore.FORMATS).last()
        vm.setExploreGroup(group)
        app.waitFor("el grupo") { vm.state.value.exploreGroup == group }
        assertEquals(count, vm.state.value.shown.size)
        assertTrue(count < 3)
    }
}

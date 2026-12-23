package dev.hondana.app.ui.feed

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.data.HiddenSeries
import dev.hondana.app.data.PlainCipher
import dev.hondana.app.data.SettingsRepository
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class HistoryViewModelTest {

    private lateinit var db: HondanaDatabase

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HondanaDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun addSeries(title: String, readAt: List<Long>): Long {
        val id = db.seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = title, title = title, kind = MediaKind.MANGA, coverUrl = null))
        db.chapterDao().insertAll(
            readAt.mapIndexed { i, at ->
                ChapterEntity(seriesId = id, sourceId = "kavita", remoteId = "$title-$i", title = "Cap. ${i + 1}", number = i + 1f,
                    volume = null, pageCount = 10, isRead = true, lastPageRead = 10, readAtEpochMs = at)
            },
        )
        return id
    }

    @Test fun `ultimo capitulo de cada serie, del mas reciente al mas antiguo, y olvidar`() = runTest {
        val frieren = addSeries("Frieren", listOf(1_000, 5_000))
        addSeries("Mashle", listOf(3_000))
        val vm = HistoryViewModel(db, HiddenSeries(db, SettingsRepository(ApplicationProvider.getApplicationContext(), PlainCipher())))
        val collector = backgroundScope.launch { vm.state.collect {} }

        val history = vm.state.filterNotNull().first { it.size == 2 }
        assertEquals(listOf("Frieren" to "Cap. 2", "Mashle" to "Cap. 1"), history.map { it.seriesTitle to it.chapter.title })

        vm.forget(frieren).join()
        assertEquals(listOf("Mashle"), vm.state.filterNotNull().first { it.size == 1 }.map { it.seriesTitle })
        collector.cancel()
    }
}

package dev.hondana.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.ui.feed.HistoryViewModel
import dev.hondana.app.ui.feed.QuotesViewModel
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.ReadingLogEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/** «Ocultar +18»: lo que es solo para adultos no se enseña en ninguna pantalla, aviso ni widget. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class HiddenSeriesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build()
    private val settings = SettingsRepository(context, PlainCipher())
    private val hidden = HiddenSeries(db, settings)
    private val library = LibraryRepository(db, SourceManager(settings, OkHttpClient()), settings)
    private var clock = 1_000L

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        hideAdult(true)
    }

    @After fun tearDown() {
        hideAdult(false)
        db.close()
        Dispatchers.resetMain()
    }

    private fun hideAdult(hide: Boolean) = runBlocking { settings.saveLibrary(LibraryPrefs(hideAdult = hide)) }

    /** Una serie con un capítulo leído y citado y otro nuevo por leer. */
    private suspend fun add(title: String, genres: String = "", adult: Boolean? = null): Long {
        val at = clock++
        val id = db.seriesDao().insert(
            SeriesEntity(sourceId = "kavita", remoteId = title, title = title, kind = MediaKind.MANGA, coverUrl = null, genres = genres, adult = adult),
        )
        fun chapter(n: Int, read: Boolean) = ChapterEntity(
            seriesId = id, sourceId = "kavita", remoteId = "$title-$n", title = "Capítulo $n", number = n.toFloat(), volume = null, pageCount = 20,
            isRead = read, lastPageRead = 0, readAtEpochMs = at.takeIf { read }, fetchedAtEpochMs = at.takeIf { !read },
        )
        db.chapterDao().insertAll(listOf(chapter(1, read = true), chapter(2, read = false)))
        db.annotationDao().insert(
            AnnotationEntity(chapterId = db.chapterDao().forSeries(id).first { it.isRead }.id, kind = "highlight", locator = "{}", text = "una cita", createdAtEpochMs = at),
        )
        db.seriesDao().touchRead(id, at)
        return id
    }

    private suspend fun everywhere(): Map<String, Set<String>> = mapOf(
        "seguir leyendo" to library.observeContinueReading().first().map { it.title },
        "novedades del widget" to library.observeNews(12).first().map { it.series.title },
        "historial" to HistoryViewModel(db, hidden).state.filterNotNull().first().map { it.seriesTitle },
        "citas" to QuotesViewModel(db, hidden).all.filterNotNull().first().map { it.seriesTitle },
    ).mapValues { it.value.toSet() }

    @Test fun `no salen en ningún sitio, y al quitar el filtro vuelven`() = runTest {
        add("Frieren")
        add("Berserk", genres = "Seinen, Mature")
        add("Por su género", genres = "Romance, Hentai")
        add("Marcada por mí", adult = true)
        add("Dicho que no lo es", genres = "Hentai", adult = false)

        everywhere().forEach { (where, titles) -> assertEquals(where, setOf("Frieren", "Berserk", "Dicho que no lo es"), titles) }

        hideAdult(false)
        everywhere().forEach { (where, titles) -> assertEquals(where, 5, titles.size) }
    }

    @Test fun `el hueco de una oculta lo ocupa la siguiente`() = runTest {
        add("Frieren")
        add("Mashle")
        add("Oculta", adult = true)
        assertEquals(listOf("Mashle", "Frieren"), library.observeContinueReading(limit = 2).first().map { it.title })
        assertEquals(listOf("Mashle", "Frieren"), library.observeNews(limit = 2).first().map { it.series.title })
    }

    @Test fun `en las estadísticas cuentan, pero no se nombran`() {
        val today = LocalDate.of(2026, 12, 23)
        val logs = listOf(ReadingLogEntity(today.toEpochDay(), 1, 60_000, 5), ReadingLogEntity(today.toEpochDay(), 2, 120_000, 9))
        val stats = ReadingStats.summarize(logs, today, hidden = setOf(2))
        assertEquals(listOf(1L to 60_000L), stats.topSeries)
        assertEquals(180_000L, stats.recent.last().second)
    }
}

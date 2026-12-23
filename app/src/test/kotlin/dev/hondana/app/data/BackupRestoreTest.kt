package dev.hondana.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.AnnotationEntity
import dev.hondana.core.database.CategoryEntity
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.ReadingLogEntity
import dev.hondana.core.database.SeriesCategoryEntity
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.ReadingStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Copia completa y restauración en un móvil «nuevo» (otra base de datos vacía). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class BackupRestoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var old: HondanaDatabase
    private lateinit var new: HondanaDatabase
    private lateinit var settings: SettingsRepository

    private val coverWithKey = "https://kavita.casa/api/Image/series-cover?seriesId=1&apiKey=$KEY"

    @Before fun setUp() {
        fun db() = Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build()
        old = db()
        new = db()
        settings = SettingsRepository(context, PlainCipher())
    }

    @After fun tearDown() {
        old.close()
        new.close()
        // DataStore es un único archivo por proceso: los demás tests esperan los ajustes por defecto.
        runBlocking { settings.saveBook(BookSettings()) }
    }

    private suspend fun seed(db: HondanaDatabase) {
        val id = db.seriesDao().insert(
            SeriesEntity(
                sourceId = "kavita", remoteId = "1/1", title = "No Game No Life", kind = MediaKind.LIGHT_NOVEL,
                coverUrl = coverWithKey, favorite = true, notes = "Mi nota", adult = false,
            ),
        )
        db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    seriesId = id, sourceId = "kavita", remoteId = "1/10", title = "Volumen 1", number = 1f, volume = 1f, pageCount = 20,
                    isRead = false, lastPageRead = 7, format = ChapterFormat.EPUB, locator = "{}", bookmarked = true,
                ),
            ),
        )
        val chapter = db.chapterDao().forSeries(id).single().id
        db.annotationDao().insert(AnnotationEntity(chapterId = chapter, kind = "highlight", locator = "{\"a\":1}", text = "Elfos", note = "Ojo", color = 5, createdAtEpochMs = 9))
        val category = db.categoryDao().insert(CategoryEntity(name = "Isekai", position = 0))
        db.categoryDao().link(SeriesCategoryEntity(id, category))
        db.readingLogDao().upsert(ReadingLogEntity(day = 20_000, seriesId = id, durationMs = 60_000, pages = 12))
    }

    private suspend fun export() =
        Backup.JSON.encodeToString(BackupFile.serializer(), Backup(context, old, settings).snapshot())

    @Test fun `la copia no contiene la API key de Kavita`() = runTest {
        seed(old)
        val json = export()
        assertFalse(json.contains(KEY))
        assertFalse(json.contains("apiKey", ignoreCase = true))
        assertTrue(json.contains("series-cover?seriesId=1"))
    }

    @Test fun `al restaurar en un movil nuevo vuelve todo`() = runTest {
        seed(old)
        settings.saveBook(BookSettings(theme = BookTheme.SEPIA))
        val json = export()
        settings.saveBook(BookSettings())

        val backup = Backup(context, new, settings)
        val report = backup.apply(Backup.JSON.decodeFromString(BackupFile.serializer(), json))
        // Restaurar dos veces la misma copia no duplica nada.
        backup.apply(Backup.JSON.decodeFromString(BackupFile.serializer(), json))

        assertEquals(1, report.series)
        val series = new.seriesDao().all().single()
        assertTrue(series.favorite)
        assertEquals("Mi nota", series.notes)
        assertEquals(false, series.adult)
        val chapter = new.chapterDao().forSeries(series.id).single()
        assertEquals(7, chapter.lastPageRead)
        assertTrue(chapter.bookmarked)
        val quote = new.annotationDao().all().single()
        assertEquals(chapter.id, quote.chapterId)
        assertEquals("Ojo", quote.note)
        assertEquals("Isekai", new.categoryDao().all().single().name)
        assertEquals(60_000L, new.readingLogDao().totalDuration(series.id))
        assertEquals(BookTheme.SEPIA, settings.book.first().theme)
    }

    @Test fun `una copia antigua con la clave dentro se restaura sin ella`() = runTest {
        val file = BackupFile(
            version = 2, createdAtEpochMs = 0,
            series = listOf(BSeries("kavita", "1/1", "No Game No Life", "LIGHT_NOVEL", coverUrl = coverWithKey)),
        )
        Backup(context, new, settings).apply(file)
        assertEquals("https://kavita.casa/api/Image/series-cover?seriesId=1", new.seriesDao().all().single().coverUrl)
    }

    @Test fun `una copia antigua no pisa lo que has elegido después`() = runTest {
        seed(new)
        val current = new.seriesDao().all().single()
        new.seriesDao().update(current.copy(readingStatus = ReadingStatus.READING, readingMode = ReadingMode.WEBTOON))
        val file = BackupFile(version = 2, createdAtEpochMs = 0, series = listOf(BSeries("kavita", "1/1", "No Game No Life", "LIGHT_NOVEL", readingStatus = "ON_HOLD", readingMode = "PAGED_LTR")))
        Backup(context, new, settings).apply(file)
        val after = new.seriesDao().all().single()
        assertEquals(ReadingStatus.READING to ReadingMode.WEBTOON, after.readingStatus to after.readingMode)
    }

    @Test fun `lo leído y las citas de una serie que ya no está en la biblioteca también van en la copia`() = runTest {
        seed(old)
        old.seriesDao().setInLibrary(old.seriesDao().all().map { it.id }, false)
        old.seriesDao().insert(SeriesEntity(sourceId = "suwayomi", remoteId = "5", title = "Sin tocar", kind = MediaKind.MANGA, coverUrl = null, inLibrary = false))
        Backup(context, new, settings).apply(Backup.JSON.decodeFromString(BackupFile.serializer(), export()))
        val series = new.seriesDao().all().single()
        assertFalse("sigue fuera de la biblioteca", series.inLibrary)
        assertEquals("Elfos", new.annotationDao().all().single().text)
        assertEquals(60_000L, new.readingLogDao().totalDuration(series.id))
    }

    @Test fun `las categorías en las que se buscan novedades se recuperan por su nombre`() = runTest {
        seed(old)
        settings.saveUpdates(UpdatePrefs(includedCategoryIds = setOf(old.categoryDao().all().single().id)))
        val json = export()
        new.categoryDao().insert(CategoryEntity(name = "Otra", position = 0)) // se queda con el número que tenía la otra
        Backup(context, new, settings).apply(Backup.JSON.decodeFromString(BackupFile.serializer(), json))
        assertEquals(setOf(new.categoryDao().all().first { it.name == "Isekai" }.id), settings.updates.first().includedCategoryIds)
        settings.saveUpdates(UpdatePrefs())
    }

    private companion object {
        const val KEY = "0123456789abcdef0123456789abcdef"
    }
}

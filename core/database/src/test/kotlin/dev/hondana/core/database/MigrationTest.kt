package dev.hondana.core.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Las migraciones automáticas 1→4 conservan los datos del usuario: una base creada con la
 * versión 1 (la de la primera release) se abre con la actual sin perder series, capítulos,
 * progreso ni vínculos con MAL, y las columnas nuevas toman sus valores por defecto.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class MigrationTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val dbFile by lazy { context.getDatabasePath("migracion-test.db").also { it.parentFile?.mkdirs(); it.delete() } }

    @get:Rule
    val helper by lazy {
        MigrationTestHelper(
            instrumentation = InstrumentationRegistry.getInstrumentation(),
            file = dbFile,
            driver = AndroidSQLiteDriver(),
            databaseClass = HondanaDatabase::class,
        )
    }

    @Test
    fun `de la version 1 a la actual sin perder datos`() = runTest {
        helper.createDatabase(1).apply {
            execSQL(
                """INSERT INTO series (id, sourceId, remoteId, title, kind, coverUrl, summary, authors, genres, status,
                   externalLinks, inLibrary, readingMode, lastReadAtEpochMs, detailsSyncedAtEpochMs, remoteUnread)
                   VALUES (1, 'kavita', '10', 'Frieren', 'MANGA', NULL, 'Sinopsis', 'Yamada', 'Fantasía', 'ONGOING',
                   '', 1, 'PAGED_RTL', 1000, NULL, NULL)""",
            )
            execSQL(
                """INSERT INTO chapter (id, seriesId, sourceId, remoteId, title, number, volume, pageCount, isRead,
                   lastPageRead, format, uploadedAtEpochMs, readAtEpochMs, locator, downloadedPath)
                   VALUES (5, 1, 'kavita', '100', 'Cap. 1', 1.0, NULL, 20, 0, 12, 'IMAGES', NULL, 2000, NULL, NULL)""",
            )
            execSQL(
                """INSERT INTO track_link (seriesId, tracker, remoteId, status, chaptersRead, volumesRead, score, lastSyncedEpochMs)
                   VALUES (1, 'mal', 126287, 'READING', 0, 0, 9, 0)""",
            )
            close()
        }

        val db = Room.databaseBuilder(context, HondanaDatabase::class.java, dbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        try {
            val series = db.seriesDao().get(1)
            assertNotNull(series)
            series!!
            assertEquals("Frieren", series.title)
            assertTrue(series.inLibrary)
            assertEquals(1000L, series.lastReadAtEpochMs)
            // Columnas añadidas en v3/v4/v5/v7/v8/v9/v10/v11 con sus valores por defecto.
            assertNull(series.revision)
            assertNull(series.identity)
            assertEquals(0, series.score)
            assertNull(series.startedOn)
            assertEquals(emptyList<RegistryQueueEntity>(), db.registryQueueDao().pending())
            assertNull(series.adult)
            assertNull(series.volumeCover)
            assertFalse(series.favorite)
            assertNull(series.notes)
            assertNull(series.readerProfile)

            val chapter = db.chapterDao().get(5)!!
            assertEquals(12, chapter.lastPageRead)
            assertFalse(chapter.bookmarked)
            assertNull(chapter.fetchedAtEpochMs)
            assertTrue(chapter.onServer)
            assertNull(chapter.fileSinceEpochMs)

            assertEquals(9 to false, db.trackLinkDao().get(1, "mal")!!.run { score to adopted })
            assertNull(db.seriesVolumesDao().get(1))
        } finally {
            db.close()
        }
    }

    @Test
    fun `cada esquema exportado valida contra el siguiente`() {
        helper.createDatabase(1).close()
        listOf(2, 3, 4, 5, 6, 7, 8, 9, 10, 11).forEach { version ->
            helper.runMigrationsAndValidate(version).close()
        }
    }
}

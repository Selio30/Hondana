package dev.hondana.app.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Lo que pasa al tocar una serie en el widget. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class OpenRequestsTest {

    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), HondanaDatabase::class.java)
        .allowMainThreadQueries().build()

    @After fun tearDown() {
        OpenRequests.reader.value = null
        db.close()
    }

    private suspend fun series(vararg read: Boolean): Long {
        val id = db.seriesDao().insert(SeriesEntity(sourceId = "kavita", remoteId = "1/1", title = "Berserk", kind = MediaKind.MANGA, coverUrl = null))
        db.chapterDao().insertAll(
            read.mapIndexed { i, isRead ->
                ChapterEntity(
                    seriesId = id, sourceId = "kavita", remoteId = "$i", title = "", number = i + 1f, volume = null,
                    pageCount = 10, isRead = isRead, lastPageRead = 0,
                )
            },
        )
        return id
    }

    @Test fun `abre el lector por el primer capítulo sin leer`() = runBlocking {
        val id = series(true, false, false)
        assertTrue(OpenRequests.continueSeries(db, id))
        assertEquals(id to db.chapterDao().forSeries(id)[1].id, OpenRequests.reader.value)
    }

    @Test fun `sin capítulos conocidos lo dice, para que se abra la ficha`() = runBlocking {
        assertFalse(OpenRequests.continueSeries(db, series()))
        assertEquals(null, OpenRequests.reader.value)
    }
}

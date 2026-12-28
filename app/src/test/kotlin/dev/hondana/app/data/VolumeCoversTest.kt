package dev.hondana.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class VolumeCoversTest {

    private lateinit var db: HondanaDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var covers: VolumeCovers
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, HondanaDatabase::class.java).allowMainThreadQueries().build()
        settings = SettingsRepository(context, PlainCipher())
        settings.save(ServerSettings(kavitaUrl = "https://kavita.casa", kavitaApiKey = "clave"))
        covers = VolumeCovers(db, SourceManager(settings, OkHttpClient()), { true }, work)
    }

    @After fun tearDown() {
        work.cancel()
        db.close()
        runBlocking { settings.save(ServerSettings()) }
    }

    /** Serie con un capítulo por elemento: tomo, número y si está leído. */
    private suspend fun series(vararg chapters: Triple<Float?, Float, Boolean>, format: ChapterFormat = ChapterFormat.IMAGES, source: String = "kavita"): Long {
        val id = db.seriesDao().insert(SeriesEntity(sourceId = source, remoteId = "1/1", title = "S", kind = MediaKind.MANGA, coverUrl = "serie"))
        db.chapterDao().insertAll(
            chapters.mapIndexed { i, (volume, number, read) ->
                ChapterEntity(
                    seriesId = id, sourceId = source, remoteId = "${i + 1}/${i + 101}", title = "", number = number, volume = volume,
                    pageCount = 10, isRead = read, lastPageRead = 0, format = format,
                )
            },
        )
        covers.refresh(id)
        return id
    }

    private suspend fun cover(id: Long): String? {
        work.coroutineContext.job.children.forEach { it.join() }
        return db.seriesDao().get(id)!!.volumeCover
    }

    private fun volume(id: Int) = "https://kavita.casa/api/Image/volume-cover?volumeId=$id"

    @Test fun `en una novela es la del volumen por el que se va y avanza al leer`() = runTest {
        val id = series(Triple(1f, 0f, true), Triple(2f, 0f, false), Triple(3f, 0f, false), format = ChapterFormat.EPUB)
        assertEquals(volume(2), cover(id))

        val second = db.chapterDao().forSeries(id)[1]
        db.chapterDao().setRead(listOf(second.id), true)
        covers.refresh(id)
        assertEquals(volume(3), cover(id))
    }

    @Test fun `en un manga solo cuenta si son tomos enteros`() = runTest {
        assertEquals(volume(1), cover(series(Triple(1f, -100_000f, false), Triple(2f, -100_000f, false))))
    }

    @Test fun `leyendo por capítulos se queda la portada de la serie`() = runTest {
        assertEquals(null, cover(series(Triple(1f, 1f, false), Triple(1f, 2f, false))))
    }

    @Test fun `ni los especiales ni lo que no tiene tomo cuentan`() = runTest {
        assertEquals(null, cover(series(Triple(100_000f, 0f, false), format = ChapterFormat.EPUB)))
    }

    @Test fun `un archivo del móvil conserva la suya`() = runTest {
        assertEquals(null, cover(series(Triple(1f, 0f, false), format = ChapterFormat.EPUB, source = LocalLibrary.SOURCE_ID)))
    }
}

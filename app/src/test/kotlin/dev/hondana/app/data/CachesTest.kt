package dev.hondana.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import dev.hondana.core.database.ChapterEntity
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@OptIn(DelicateCoilApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class CachesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val http = OkHttpClient()
    private val books = BookRepository(context, http, SourceManager(SettingsRepository(context, PlainCipher()), http))

    @After fun tearDown() = SingletonImageLoader.reset()

    @Test fun `limpiar la caché borra las imágenes y los libros que de verdad se guardan, y dice cuánto`() = runBlocking {
        SingletonImageLoader.setUnsafe(ImageLoader(context))
        val images = SingletonImageLoader.get(context).diskCache!!
        images.openEditor("https://servidor/portada.webp")!!.run {
            images.fileSystem.sink(data).buffer().use { it.write(ByteArray(3_000)) }
            images.fileSystem.sink(metadata).buffer().use { it.write(ByteArray(10)) }
            commit()
        }
        val chapter = ChapterEntity(
            seriesId = 1, sourceId = "kavita", remoteId = "5/9", title = "Volumen 1", number = 1f, volume = 1f, pageCount = 100, isRead = false, lastPageRead = 0,
        )
        val book = books.cachedFile(chapter).apply { writeBytes(ByteArray(2_000)) }
        val downloaded = File(context.filesDir, "downloads/libro.epub").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(500)) }

        assertEquals(5_010L, Caches(context, books).clear())

        assertNull("la portada sigue guardada", images.openSnapshot("https://servidor/portada.webp"))
        assertFalse("el libro sigue guardado", book.exists())
        assertTrue("lo descargado no es caché", downloaded.exists())
        assertEquals("ya no queda nada", 0L, Caches(context, books).clear())
    }
}

package dev.hondana.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.disk.DiskCache
import dev.hondana.core.database.ChapterEntity
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private var images = ImageCache(context)

    @After fun tearDown() {
        SingletonImageLoader.reset()
        images.clear()
        images.shutdown()
    }

    private fun save(key: String, bytes: Int = 3_000) = images.openEditor(key)!!.run {
        images.fileSystem.sink(data).buffer().use { it.write(ByteArray(bytes)) }
        images.fileSystem.sink(metadata).buffer().use { it.write(ByteArray(10)) }
        commit()
    }

    private fun isSaved(key: String) = images.openSnapshot(key)?.use { true } ?: false

    @Test fun `limpiar la caché borra las páginas y los libros que de verdad se guardan, y dice cuánto`() = runBlocking {
        SingletonImageLoader.setUnsafe(ImageLoader(context))
        val page = ImageCache.pageKey("https://servidor/pagina/1")
        save(page)
        save("https://servidor/portada.webp")
        val chapter = ChapterEntity(
            seriesId = 1, sourceId = "kavita", remoteId = "5/9", title = "Volumen 1", number = 1f, volume = 1f, pageCount = 100, isRead = false, lastPageRead = 0,
        )
        val book = books.cachedFile(chapter).apply { writeBytes(ByteArray(2_000)) }
        val downloaded = File(context.filesDir, "downloads/libro.epub").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(500)) }

        assertEquals(5_010L, Caches(context, books, images).clear())

        assertFalse("la página sigue guardada", isSaved(page))
        assertFalse("el libro sigue guardado", book.exists())
        assertTrue("lo descargado no es caché", downloaded.exists())
        assertTrue("las portadas se quedan", isSaved("https://servidor/portada.webp"))
        assertEquals("ya no queda nada", 0L, Caches(context, books, images).clear())
    }

    @Test fun `leer mucho sin descargar no echa las portadas`() {
        images.shutdown()
        images = ImageCache(context, pagesMax = 10_000)
        save("https://servidor/portada.webp")
        repeat(20) { save(ImageCache.pageKey("https://servidor/pagina/$it")); Thread.sleep(5) }
        val end = System.currentTimeMillis() + 5_000
        while (isSaved(ImageCache.pageKey("https://servidor/pagina/0")) && System.currentTimeMillis() < end) Thread.sleep(20) // las echa en otro hilo
        assertFalse("de las páginas quedan las últimas", isSaved(ImageCache.pageKey("https://servidor/pagina/0")))
        assertTrue(isSaved("https://servidor/portada.webp"))
    }

    @Test fun `las portadas guardadas cuando iban con las páginas siguen valiendo`() {
        images.shutdown()
        val before = DiskCache.Builder().directory(File(context.cacheDir, "coil3_disk_cache").toOkioPath()).maxSizeBytes(100_000).build()
        before.openEditor("https://servidor/portada.webp")!!.run {
            before.fileSystem.sink(data).buffer().use { it.write(ByteArray(3_000)) }
            before.fileSystem.sink(metadata).buffer().use { it.write(ByteArray(10)) }
            commit()
        }
        before.shutdown()
        images = ImageCache(context)
        assertTrue(isSaved("https://servidor/portada.webp"))
    }
}

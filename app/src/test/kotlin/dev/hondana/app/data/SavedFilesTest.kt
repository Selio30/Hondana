package dev.hondana.app.data

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.ImageLoader
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.imageDecoderEnabled
import dev.hondana.app.ui.reader.sampleEpub
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Lo descargado se guarda con el nombre de la serie y del capítulo: tiene que poder abrirse se llamen como se llamen. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class SavedFilesTest {

    @get:Rule val tmp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val titles = listOf("Capítulo 66", "#56.00 - Capítulo 56", "100% Ángel & Demonio + 1", "Zombie 100 ~¡Sí!~ [27_1900]", "葬送のフリーレン 第1話", "It's %20 raro; ¿no?=si@casa")
        .map(::fileName)

    @Test fun `las páginas se ven aunque el nombre lleve tildes, espacios o signos`() {
        val loader = ImageLoader.Builder(context).allowHardware(false).imageDecoderEnabled(false).build() // en el PC no hay ImageDecoder
        for (title in titles) {
            val page = File(tmp.root, "Hondana (pruebas)/Descargas/Kavita/Pokémon Adventures/$title/0001.png").apply { parentFile!!.mkdirs() }
            page.outputStream().use { Bitmap.createBitmap(8, 12, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
            var error: Throwable? = null
            var done = false
            loader.enqueue(
                ImageRequest.Builder(context).data(page.imageUrl())
                    .listener(onSuccess = { _, _: SuccessResult -> done = true }, onError = { _, result: ErrorResult -> error = result.throwable; done = true }).build(),
            )
            val end = System.currentTimeMillis() + 10_000
            while (!done && System.currentTimeMillis() < end) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
            }
            assertTrue("$title: ${error ?: "no terminó"}", done && error == null)
        }
    }

    @Test fun `las novelas se abren aunque el nombre lleve tildes, espacios o signos`() = runBlocking {
        val http = OkHttpClient()
        val books = BookRepository(context, http, SourceManager(SettingsRepository(context, PlainCipher()), http))
        for (title in titles) {
            val file = File(tmp.root, "Hondana/Descargas/Kavita/Shimoneta/$title.epub").apply { parentFile!!.mkdirs() }
            val book = books.open(sampleEpub(file, chapters = 2))
            assertEquals(title, 2, book.readingOrder.size)
            book.close()
        }
    }
}

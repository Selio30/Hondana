package dev.hondana.app.data

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.TestApp
import dev.hondana.app.ui.reader.sampleEpub
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.getOrElse
import org.robolectric.annotation.Config

/** La fuente importada se entrega a la página del lector como si fuera parte del libro. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class OwnFontTest {

    @get:Rule(order = 0) val folder = TemporaryFolder()
    @get:Rule(order = 1) val app = TestApp()

    @Test fun `la página encuentra la fuente importada, y nada más del móvil`() = app.run {
        val books = app.get<BookRepository>()
        val font = File(books.fontsDir, "propia-1.ttf").apply { writeText("una fuente") }
        val book = books.open(sampleEpub(folder.newFile("libro.epub")))
        suspend fun read(url: Url) = book.get(url)?.read()?.getOrElse { null }?.decodeToString()
        assertEquals("Readium la pide por su dirección completa", "una fuente", read(AbsoluteUrl(BookRepository.fontUrl(font))!!))
        assertEquals("una fuente", read(Url("hondana-fonts/propia-1.ttf")!!))
        assertNull(read(Url("hondana-fonts/otra.ttf")!!))
        File(app.context.filesDir, "secreto.txt").writeText("no")
        assertNull(read(AbsoluteUrl("https://readium_package/hondana-fonts/../secreto.txt")!!))
        book.close()
    }
}

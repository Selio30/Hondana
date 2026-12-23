package dev.hondana.app.ui.reader

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.data.BookRepository
import dev.hondana.app.data.PlainCipher
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.mediatype.MediaType
import org.robolectric.annotation.Config

/** [SpeechStart] con un EPUB de verdad: los párrafos son los que entrega Readium al motor de voz. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class SpeechStartBookTest {

    @get:Rule val folder = TemporaryFolder()

    private lateinit var book: Publication

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val http = OkHttpClient()
        val books = BookRepository(context, http, SourceManager(SettingsRepository(context, PlainCipher()), http))
        book = runBlocking { books.open(sampleEpub(folder.newFile("libro.epub"), chapters = 2, paragraphs = 6)) }
    }

    @After fun tearDown() = book.close()

    private fun at(chapter: Int, text: String? = null, progression: Double? = null) = Locator(
        href = book.readingOrder[chapter - 1].url(),
        mediaType = MediaType.XHTML,
        locations = Locator.Locations(progression = progression),
        text = Locator.Text(highlight = text),
    )

    private fun start(visible: Locator?, current: Locator?) = runBlocking { SpeechStart.find(book, visible, current) }

    /** Texto del párrafo, sin los saltos de línea del original. */
    private val Locator.paragraph get() = text.highlight.orEmpty().replace(Regex("\\s+"), " ")

    @Test fun `empieza en el párrafo que se ve y no al principio del capítulo`() {
        // El lector da el texto tal cual está en la página, con sus saltos de línea.
        val found = start(visible = at(2, "Capítulo 2,\n  párrafo 4."), current = at(2, progression = 0.0))!!
        assertEquals(book.readingOrder[1].url(), found.href)
        assertEquals("Capítulo 2, párrafo 4.", found.paragraph)
    }

    @Test fun `sin texto visible se guía por el avance en el capítulo`() {
        assertEquals("Capítulo 1, párrafo 4.", start(visible = null, current = at(1, progression = 0.5))!!.paragraph)
    }

    @Test fun `el avance de otro capítulo no cuenta`() {
        assertEquals("Capítulo 2, párrafo 1.", start(visible = at(2, "Esto no está"), current = at(1, progression = 0.9))!!.paragraph)
    }

    @Test fun `sin posición no hay por dónde empezar`() {
        assertEquals(null, start(visible = null, current = null))
    }
}

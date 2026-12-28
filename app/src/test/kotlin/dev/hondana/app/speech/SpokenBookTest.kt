package dev.hondana.app.speech

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.data.BookRepository
import dev.hondana.app.data.PlainCipher
import dev.hondana.app.data.SettingsRepository
import dev.hondana.app.data.SourceManager
import dev.hondana.app.ui.reader.sampleEpub
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.readium.navigator.media.tts.TtsNavigator
import org.readium.navigator.media.tts.TtsNavigatorFactory
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Language
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Collections
import kotlin.math.roundToInt

/** Un libro leído de principio a fin por [NaturalEngine] con el navegador de Readium de verdad. Solo la voz es de mentira. */
@OptIn(ExperimentalReadiumApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SpokenBookTest {

    @get:Rule val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var book: Publication

    private val made = Collections.synchronizedList(mutableListOf<String>())
    private val heard = Collections.synchronizedList(mutableListOf<String>())
    /** Lo que se sabía que venía detrás cada vez que se ha empezado una frase. */
    private val foreseen = Collections.synchronizedList(mutableListOf<Pair<String, List<Sentence>>>())

    @Before fun setUp() {
        val http = OkHttpClient()
        val books = BookRepository(context, http, SourceManager(SettingsRepository(context, PlainCipher()), http))
        book = runBlocking { books.open(sampleEpub(folder.newFile("libro.epub"), chapters = 3, paragraphs = PARAGRAPHS.size) { c, p -> PARAGRAPHS[p - 1].replace("#", "$c") }) }
    }

    @After fun tearDown() {
        scope.cancel()
        book.close()
    }

    /** Cada frase es un sonido con un volumen distinto, para saber cuál ha sonado. */
    private val synthesizer = LoadedSynthesizer(scope, open = {
        object : Synthesizer {
            override val sampleRate = 1000
            override fun generate(text: String, language: String, voice: Int, speed: Float): FloatArray {
                assertEquals("es", language)
                made += text
                return FloatArray(100) { (made.size + 9) / 1000f }
            }
            override fun close() = Unit
        }
    })

    private val output = object : SpeechOutput {
        override var stretch = 1f
        override suspend fun play(samples: ShortArray) { heard += made[(samples[50] * 1000f / Short.MAX_VALUE).roundToInt() - 10] }
        override fun silence() = Unit
        override fun close() = Unit
    }

    private fun navigator(): TtsNavigator<*, NaturalPreferences, *, *> {
        val tokenizer = { language: Language? -> SpeechTokenizer(language) }
        val upcoming = UpcomingSentences(book, Language("es"), tokenizer)
        lateinit var nav: TtsNavigator<*, NaturalPreferences, *, *>
        val provider = NaturalProvider(synthesizer) { rate, preferences ->
            val awake = object : Awake { override fun hold() = Unit; override fun release() = Unit }
            NaturalEngine(synthesizer, rate, output, { text ->
                upcoming.from(text, nav.location.value.utteranceLocator, NaturalEngine.COUNT).also { foreseen += text to it }
            }, "es", awake, preferences)
        }
        val listener = object : TtsNavigator.Listener { override fun onStopRequested() = Unit }
        val created = CompletableDeferred<TtsNavigator<*, NaturalPreferences, *, *>>()
        CoroutineScope(Dispatchers.Main).async { created.complete(TtsNavigatorFactory(context, book, provider, tokenizer)!!.createNavigator(listener, null, NaturalPreferences(0, 1.0)).getOrNull()!!) }
        waitFor("el navegador") { created.isCompleted }
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        nav = created.getCompleted()
        return nav
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 30_000
        while (!done()) {
            assertTrue("no llega $what; dicho: $heard", System.currentTimeMillis() < until)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    @Test fun `se dice todo, en orden, sin repetir, y siempre se sabe lo que viene`() {
        val nav = navigator()
        nav.play()
        waitFor("el final") { nav.playback.value.state is TtsNavigator.State.Ended }
        val rest = listOf(
            "La lluvia golpeaba los cristales de la posada mientras los viajeros cenaban.", "Nadie se atrevía a decir en voz alta lo que todos estaban pensando.",
            "¿Qué? preguntó Hana. No lo sé.", "Ayer por la tarde, al volver a casa desde la estación, me crucé con el señor Tanaka, que paseaba a su perro.",
        )
        assertEquals(listOf("uno", "dos", "tres").flatMap { listOf("Capítulo $it") + rest }, heard.toList())
        assertEquals("ninguna se hace dos veces, salvo las que se repiten en otro capítulo cuando ya se ha olvidado", heard.toSet(), made.toSet())
        // La última no tiene nada detrás; las demás, sí, y es justo la que se dice a continuación.
        val order = foreseen.toList()
        order.zipWithNext { (text, next), (following, _) ->
            assertEquals(text, next.first().text)
            assertEquals("detrás de «$text»", following, next[1].text)
        }
        assertEquals(1, order.last().second.size)
        nav.close()
    }

    @Test fun `al saltar adelante y atrás se dice la frase que toca y se vuelve a saber lo que viene`() {
        val nav = navigator()
        waitFor("la primera") { nav.location.value.utterance.isNotEmpty() }
        repeat(6) { nav.skipToNextUtterance(); shadowOf(Looper.getMainLooper()).idle() }
        waitFor("la séptima") { nav.location.value.href == book.readingOrder[1].url() && "lluvia" in nav.location.value.utterance }
        nav.play()
        waitFor("algo dicho") { heard.isNotEmpty() }
        nav.pause()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(heard.first().startsWith("La lluvia"))
        repeat(2) { nav.skipToPreviousUtterance(); shadowOf(Looper.getMainLooper()).idle() }
        nav.close()
    }

    /** Un libro de tres capítulos que en su ficha dice «es». */
    private fun languageOf(vararg chapters: String): String? {
        val other = runBlocking {
            val http = OkHttpClient()
            BookRepository(context, http, SourceManager(SettingsRepository(context, PlainCipher()), http)).open(sampleEpub(folder.newFile(), chapters = 3, paragraphs = 3) { c, _ -> chapters[c - 1] })
        }
        return try { runBlocking { SpeechLanguage.of(other, null) } } finally { other.close() }
    }

    @Test fun `el idioma de la ficha vale, salvo que todo el libro diga otra cosa`() {
        val spanish = "La lluvia golpeaba los cristales de la posada mientras los viajeros cenaban, y nadie decía una palabra de más."
        val english = "The rain was falling on the roof of the old inn, and the travellers ate their dinner in silence, for it was late."
        assertEquals("es", languageOf(spanish, spanish, spanish))
        assertEquals("créditos en inglés al principio", "es", languageOf(english, spanish, spanish))
        assertEquals("en", languageOf(english, english, english))
        assertEquals("sin texto que mirar", "es", languageOf("* * *", "1", "2"))
    }

    private companion object {
        val PARAGRAPHS = listOf(
            "Capítulo #",
            "La lluvia golpeaba los cristales de la posada mientras los viajeros cenaban. Nadie se atrevía a decir en voz alta lo que todos <em>estaban pensando</em>.",
            "* * *",
            "—¿Qué? —preguntó Hana—. No lo sé.",
            "Ayer por la tarde, al volver a casa desde la estación, me crucé con el Sr. Tanaka, que paseaba a su perro.",
        )
    }
}

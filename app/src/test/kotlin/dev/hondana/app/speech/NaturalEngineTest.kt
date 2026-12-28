package dev.hondana.app.speech

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.readium.navigator.media.tts.TtsEngine
import org.readium.r2.shared.ExperimentalReadiumApi
import java.io.IOException

/** El motor con un sintetizador de mentira: cada letra suena 60 ms y cuesta 15 de hacer, lo medido en el móvil. */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalReadiumApi::class)
class NaturalEngineTest {

    private val sentences = listOf(
        "La lluvia golpeaba los cristales de la posada.",
        "Nadie se atrevía a decir lo que todos pensaban.",
        "Al otro lado del puente, una luz se encendió.",
        "Ren dejó la taza en la mesa y se levantó despacio.",
    )

    private inner class Setup(private val scope: TestScope, private val book: List<String> = sentences, private val fails: Boolean = false) {
        val made = mutableListOf<Triple<String, Int, Float>>()
        val heard = mutableListOf<Pair<Long, Int>>()
        val events = mutableListOf<String>()
        var held = false
        var silences = 0
        private val dispatcher = StandardTestDispatcher(scope.testScheduler)

        private val synthesizer = object : Synthesizer {
            override val sampleRate = RATE
            override fun generate(text: String, language: String, voice: Int, speed: Float): FloatArray {
                if (fails) throw IOException("No puede")
                made += Triple(text, voice, speed)
                return FloatArray(text.length * MS_PER_LETTER) { 0.5f }
            }
            override fun close() = Unit
        }

        val output = object : SpeechOutput {
            override var stretch = 1f
            override suspend fun play(samples: ShortArray) {
                heard += scope.currentTime to samples.size
                delay((samples.size / stretch).toLong())
            }
            override fun silence() { silences++ }
            override fun close() = Unit
        }

        val engine = NaturalEngine(
            synthesizer = LoadedSynthesizer(scope.backgroundScope, { synthesizer }, thread = dispatcher),
            sampleRate = RATE,
            output = output,
            upcoming = { text -> book.dropWhile { it != text }.mapIndexed { i, s -> Sentence(s, null, endsParagraph = i == 1) } },
            language = "es",
            awake = object : Awake { override fun hold() { held = true }; override fun release() { held = false } },
            preferences = NaturalPreferences(voice = 3, speed = 1.0),
            main = dispatcher,
            background = dispatcher,
        ).apply {
            setListener(object : TtsEngine.Listener<NaturalError> {
                override fun onStart(requestId: TtsEngine.RequestId) { events += "empieza ${requestId.value}" }
                override fun onRange(requestId: TtsEngine.RequestId, range: IntRange) = Unit
                override fun onInterrupted(requestId: TtsEngine.RequestId) = Unit
                override fun onFlushed(requestId: TtsEngine.RequestId) = Unit
                override fun onDone(requestId: TtsEngine.RequestId) { events += "acaba ${requestId.value}" }
                override fun onError(requestId: TtsEngine.RequestId, error: NaturalError) { events += "falla ${requestId.value}: ${error.message}" }
            })
        }

        fun say(index: Int) = engine.speak(TtsEngine.RequestId("$index"), book[index], null)
        val texts get() = made.map { it.first }
    }

    @Test fun `lee la frase, avisa al acabar y va preparando las siguientes`() = runTest {
        val s = Setup(this)
        s.say(0)
        runCurrent()
        assertEquals(sentences, s.texts)
        assertEquals("la que hay que decir ya, y solo esa, está sonando", 1, s.heard.size)
        assertTrue("que no se duerma el móvil", s.held)
        advanceUntilIdle()
        assertEquals(listOf("empieza 0", "acaba 0"), s.events)
        s.say(1)
        runCurrent()
        assertEquals("ya estaba hecha: no se hace otra vez", sentences, s.texts)
        assertEquals(2, s.heard.size)
        s.engine.close()
    }

    @Test fun `entre frases hay una pausa, más larga al acabar el párrafo`() = runTest {
        val s = Setup(this)
        for (i in 0..1) { s.say(i); advanceUntilIdle() }
        fun voice(i: Int) = sentences[i].length * MS_PER_LETTER
        assertEquals(voice(0) + NaturalEngine.SENTENCE_MS, s.heard[0].second)
        assertEquals("la segunda cierra el párrafo", voice(1) + NaturalEngine.SENTENCE_MS, s.heard[1].second)
        s.engine.close()
    }

    @Test fun `la primera, si es larga, se parte para empezar antes, y las siguientes no`() = runTest {
        val start = "Cuando la guardiana levantó el farol,"
        val end = "vio que el puente había desaparecido y que en su lugar una escalera bajaba hacia el mar."
        val next = "Ren, que la seguía con la espada en la mano, no dijo nada, porque sabía que aquel camino solo se podía recorrer una vez."
        val s = Setup(this, listOf("$start $end", next))
        s.say(0)
        advanceUntilIdle()
        assertEquals(listOf(start, end, next), s.texts)
        assertEquals("los dos trozos, seguidos", 2, s.heard.size)
        assertEquals(start.length * MS_PER_LETTER + NaturalEngine.COMMA_MS, s.heard[0].second)
        s.engine.close()
    }

    @Test fun `al parar se calla, deja de preparar y suelta el móvil`() = runTest {
        val s = Setup(this)
        s.say(0)
        advanceTimeBy(500)
        s.engine.stop()
        assertEquals(1, s.silences)
        assertEquals(false, s.held)
        advanceUntilIdle()
        assertEquals("no avisa de que ha acabado, porque no ha acabado", listOf("empieza 0"), s.events)
        s.say(0)
        advanceUntilIdle()
        assertEquals("al seguir repite la frase sin volver a hacerla", 1, s.texts.count { it == sentences[0] })
        assertEquals(listOf("empieza 0", "empieza 0", "acaba 0"), s.events)
        s.engine.close()
    }

    @Test fun `la velocidad se nota al momento, y lo que se haga después ya sale a esa velocidad`() = runTest {
        val s = Setup(this, sentences + NAMES.take(12).map { "$it dijo que aquella noche la torre tenía más escalones que nunca." })
        s.say(0)
        advanceTimeBy(500)
        s.engine.submitPreferences(NaturalPreferences(speed = 2.0))
        assertEquals("lo que suena, el doble de rápido", 2f, s.output.stretch)
        val before = s.made.size
        advanceUntilIdle()
        s.say(1)
        runCurrent()
        assertEquals("la siguiente ya estaba hecha a la de antes", 2f, s.output.stretch)
        advanceUntilIdle()
        val after = s.made.drop(before)
        assertTrue(after.isNotEmpty())
        assertEquals("a la voz no se le pide más", setOf(NaturalEngine.FASTEST), after.map { it.third }.toSet())
        s.engine.close()
    }

    /** Como hace Readium con cualquier ajuste: para la frase y la pide otra vez. */
    @Test fun `al cambiar la velocidad la frase sigue por donde iba`() = runTest {
        val s = Setup(this)
        s.say(0)
        advanceTimeBy(500)
        s.engine.submitPreferences(NaturalPreferences(speed = 1.25))
        s.engine.stop()
        advanceTimeBy(10)
        s.engine.speak(TtsEngine.RequestId("otra vez"), sentences[0], null)
        advanceUntilIdle()
        assertEquals("ni se calla ni vuelve a empezar", 0 to 1, s.silences to s.heard.size)
        assertEquals("y avisa con el número nuevo, que es el que espera Readium", listOf("empieza 0", "acaba otra vez"), s.events)
        s.engine.close()
    }

    @Test fun `si se para justo al cambiar la velocidad, se para`() = runTest {
        val s = Setup(this)
        s.say(0)
        advanceTimeBy(500)
        s.engine.submitPreferences(NaturalPreferences(speed = 1.25))
        s.engine.stop()
        advanceUntilIdle()
        assertEquals(1, s.silences)
        assertEquals(false, s.held)
        assertEquals(listOf("empieza 0"), s.events)
        s.engine.submitPreferences(NaturalPreferences(speed = 1.5))
        s.say(0)
        advanceTimeBy(100)
        s.engine.stop()
        assertEquals("cambiarla en pausa no cuenta", 2, s.silences)
        s.engine.close()
    }

    @Test fun `al cambiar de voz se repite la frase con la nueva`() = runTest {
        val s = Setup(this)
        s.say(0)
        advanceTimeBy(500)
        s.engine.submitPreferences(NaturalPreferences(voice = 7))
        s.engine.stop()
        assertEquals(1, s.silences)
        s.say(0)
        runCurrent()
        assertEquals(listOf(3, 7), s.made.filter { it.first == sentences[0] }.map { it.second })
        s.engine.close()
    }

    @Test fun `si se salta a otra frase, lo que se iba a preparar ya no se prepara`() = runTest {
        val book = NAMES.map { "$it dijo que aquella noche la torre tenía más escalones que nunca." }
        val s = Setup(this, book)
        s.say(0)
        advanceUntilIdle()
        val prepared = s.made.size
        assertTrue("unos 25 segundos por delante, no el libro entero: $prepared", prepared in 5..9)
        s.engine.stop()
        s.say(20)
        advanceUntilIdle()
        assertEquals(book[20], s.texts[prepared])
        s.engine.close()
    }

    @Test fun `una frase sin nada que decir se pasa`() = runTest {
        val s = Setup(this, listOf("♪♪", sentences[0]))
        s.say(0)
        advanceUntilIdle()
        assertEquals(listOf("empieza 0", "acaba 0"), s.events)
        assertEquals(0, s.heard.size)
        s.engine.close()
    }

    @Test fun `si la voz falla lo dice en vez de quedarse callada`() = runTest {
        val s = Setup(this, fails = true)
        s.say(0)
        advanceUntilIdle()
        assertEquals(listOf("empieza 0", "falla 0: No puede"), s.events)
        s.engine.close()
    }

    private companion object {
        const val RATE = 1000
        const val MS_PER_LETTER = 60
        val NAMES = "Ana Blas Caro Dani Eva Flor Gael Hugo Iris Juan Kai Lola Mara Noa Olga Pau Quim Rosa Saúl Teo Uma Vera Xana Yago Zoe".split(' ')
    }
}

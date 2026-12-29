package dev.hondana.app.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class)
class VoiceSampleTest {

    private val made = mutableListOf<Triple<String, Int, Float>>()
    private val heard = mutableListOf<Float>()
    private var closed = 0
    private val failures = mutableListOf<String?>()

    private fun TestScope.sample(fails: Boolean = false): VoiceSample {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val synthesizer = object : Synthesizer {
            override val sampleRate = 1000
            override fun generate(text: String, language: String, voice: Int, speed: Float): FloatArray {
                if (fails) throw IOException("No puede")
                made += Triple(text, voice, speed)
                return FloatArray(1_000) { 0.5f }
            }
            override fun close() = Unit
        }
        val output = object : SpeechOutput {
            override var stretch = 1f
            override suspend fun play(samples: ShortArray) {
                heard += stretch
                delay(samples.size.toLong())
            }
            override fun silence() = Unit
            override fun close() { closed++ }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        return VoiceSample(context, LoadedSynthesizer(backgroundScope, { synthesizer }, thread = dispatcher), this, { output }, onFailed = { failures += it.message })
    }

    @Test fun `dice la muestra entera con la voz tocada, a la velocidad a la que se escucha`() = runTest {
        sample().play(6, 2.0)
        advanceUntilIdle()
        assertEquals(VoiceSample.SENTENCES.map { Triple(it, 6, NaturalEngine.FASTEST) }, made)
        assertEquals("a la voz no se le pide más de 1,5: el resto se acelera al sonar", List(2) { 2f / NaturalEngine.FASTEST }, heard)
        assertEquals("y suelta el sonido", 1, closed)
    }

    @Test fun `al tocar otra se calla la anterior`() = runTest {
        val sample = sample()
        sample.play(0, 1.0)
        advanceTimeBy(500)
        assertEquals("sonando la primera frase", 1, heard.size)
        sample.play(5, 1.0)
        advanceUntilIdle()
        assertEquals("la segunda frase de la voz 0 no llega a sonar", 3, heard.size)
        assertEquals(listOf(5, 5), made.takeLast(2).map { it.second })
        assertEquals(2, closed)
    }

    @Test fun `al cerrar la hoja se calla`() = runTest {
        val sample = sample()
        sample.play(0, 1.0)
        advanceTimeBy(500)
        sample.stop()
        advanceUntilIdle()
        assertEquals(1 to 1, heard.size to closed)
        assertEquals("callarse no es un fallo", emptyList<String?>(), failures)
    }

    @Test fun `si no puede sonar lo dice`() = runTest {
        sample(fails = true).play(0, 1.0)
        advanceUntilIdle()
        assertEquals(listOf<String?>("No puede"), failures)
    }
}

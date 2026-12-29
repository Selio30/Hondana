package dev.hondana.app.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Un par de frases de muestra, para elegir voz de oído sin tener que abrir un libro. */
internal class VoiceSample(
    private val context: Context,
    private val synthesizer: LoadedSynthesizer,
    private val scope: CoroutineScope,
    private val open: (Int) -> SpeechOutput = ::SpeakerOutput,
    private val onFailed: (Throwable) -> Unit = {},
) {
    private var playing: Job? = null
    private var phone: TextToSpeech? = null

    /** Las dice la voz natural [number] o, si es null, la del móvil, a la velocidad a la que se escucha. Calla a la anterior. */
    fun play(number: Int?, speed: Double) {
        stop()
        if (number == null) playPhone(speed.toFloat())
        else playing = scope.launch { runCatchingCancellable { playNatural(number, speed.toFloat()) }.onFailure(onFailed) }
    }

    fun stop() {
        playing?.cancel()
        playing = null
        phone?.shutdown()
        phone = null
    }

    private suspend fun playNatural(number: Int, speed: Float) = coroutineScope {
        val audio = context.getSystemService(AudioManager::class.java)
        val pace = speed.coerceIn(NaturalEngine.SLOWEST, NaturalEngine.FASTEST)
        try {
            val rate = synthesizer.load()
            // Todas pasan por el mismo hilo, así que se hacen en orden: mientras suena la primera se prepara la segunda.
            val sentences = SENTENCES.map { async { trimmed(synthesizer.generate(it, LANGUAGE, number, pace), rate) } }
            open(rate).use { output ->
                output.stretch = speed / pace
                val first = sentences.first().await()
                if (audio.requestAudioFocus(FOCUS) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return@coroutineScope // en una llamada, por ejemplo
                output.play(first + ShortArray(rate * NaturalEngine.SENTENCE_MS / 1000))
                sentences.drop(1).forEach { output.play(it.await() + ShortArray(rate * NaturalEngine.SENTENCE_MS / 1000)) }
            }
        } finally {
            audio.abandonAudioFocusRequest(FOCUS)
            synthesizer.rest()
        }
    }

    private fun playPhone(speed: Float) {
        phone = TextToSpeech(context) { status ->
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            phone?.setSpeechRate(speed)
            phone?.speak(SENTENCES.joinToString(" "), TextToSpeech.QUEUE_FLUSH, null, "muestra")
        }
    }

    internal companion object {
        /** Cortas, para que empiecen enseguida; con una pregunta, que es donde más se nota una voz. */
        val SENTENCES = listOf("Así sueno cuando te leo una novela.", "¿Seguimos por donde lo dejaste?")
        const val LANGUAGE = "es"

        /** La música baja un momento en vez de pararse. */
        private val FOCUS = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .build()
    }
}

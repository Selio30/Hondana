package dev.hondana.app.speech

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Convierte un texto en sonido. */
internal interface Synthesizer : AutoCloseable {
    /** Muestras por segundo de lo que devuelve [generate]. */
    val sampleRate: Int

    /** Lo que suena al decir [text], de -1 a 1; vacío si no hay nada que decir. [voice]: de 0 a 9. */
    fun generate(text: String, language: String, voice: Int, speed: Float): FloatArray
}

/** Supertonic 3 con sherpa-onnx, todo en el móvil. Medido en un Snapdragon 8 Elite Gen 5: unas cuatro veces y media más rápido de lo que suena. */
internal class SherpaSynthesizer(folder: File) : Synthesizer {

    private val tts = try {
        fun path(name: String) = File(folder, name).path
        val model = OfflineTtsSupertonicModelConfig(
            durationPredictor = path("duration_predictor.int8.onnx"),
            textEncoder = path("text_encoder.int8.onnx"),
            vectorEstimator = path("vector_estimator.int8.onnx"),
            vocoder = path("vocoder.int8.onnx"),
            ttsJson = path("tts.json"),
            unicodeIndexer = path("unicode_indexer.bin"),
            voiceStyle = path("voice.bin"),
        )
        OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(supertonic = model, numThreads = THREADS)))
    } catch (e: LinkageError) {
        throw IOException("Este móvil no puede con las voces naturales", e)
    }

    override val sampleRate: Int = tts.sampleRate()

    override fun generate(text: String, language: String, voice: Int, speed: Float): FloatArray =
        tts.generateWithConfig(text, GenerationConfig(sid = voice, numSteps = STEPS, speed = speed, extra = mapOf("lang" to language)))?.samples
            ?: throw IOException("La voz natural no ha podido con esta frase")

    override fun close() = tts.release()

    private companion object {
        /** Con cuatro tarda más: los núcleos rápidos son dos. */
        const val THREADS = 2

        /** Los pasos con los que se afina cada frase. Con cinco es un tercio más rápido, pero no hace falta. */
        const val STEPS = 8
    }
}

/**
 * El sintetizador con las voces cargadas. Ocupa unos 200 MB y tarda medio segundo en arrancar: se carga al ir a leer y se suelta un rato
 * después de acabar, para que saltar a otra parte del libro no lo cargue otra vez.
 *
 * Todo pasa en un hilo suyo, de uno en uno: soltarlo mientras genera cerraría la app.
 */
internal class LoadedSynthesizer(
    private val scope: CoroutineScope,
    private val open: () -> Synthesizer,
    private val keepMs: Long = 60_000,
    private val thread: CoroutineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "voz-natural").apply { isDaemon = true } }.asCoroutineDispatcher(),
) {
    private var loaded: Synthesizer? = null
    private var resting: Job? = null

    private fun get() = loaded ?: open().also { loaded = it }

    /** Lo deja listo y devuelve las muestras por segundo a las que habla. */
    suspend fun load(): Int {
        synchronized(this) { resting?.cancel() }
        return withContext(thread) { get().sampleRate }
    }

    suspend fun generate(text: String, language: String, voice: Int, speed: Float): FloatArray = withContext(thread) { get().generate(text, language, voice, speed) }

    /** Ya no se está leyendo. */
    fun rest() = synchronized(this) {
        resting?.cancel()
        resting = scope.launch {
            delay(keepMs)
            withContext(thread) {
                loaded?.close()
                loaded = null
            }
        }
    }
}

package dev.hondana.app.speech

import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Un trozo de texto y cómo hay que decirlo. */
internal data class Piece(val text: String, val language: String, val voice: Int)

/** Cómo suena un trozo dicho a [speed]. */
internal class Clip(val samples: ShortArray, val speed: Float)

/**
 * Hace la voz de los trozos en el orden en que van a sonar y la guarda un rato. Al saltar a otra frase cambia lo que se pide ([want]) y lo de
 * antes ya no se hace; lo que esté a medias se termina, porque no se puede cortar.
 *
 * Todo en el mismo hilo, el de [scope]; lo que tarda va dentro de [make].
 */
internal class SpeechClips(private val scope: CoroutineScope, private val make: suspend (Piece) -> Clip) {

    private val made = LinkedHashMap<Piece, Result<Clip>>()
    private val changes = MutableStateFlow(0)
    private var wanted: List<Piece> = emptyList()
    private var making: Piece? = null
    private var work: Job? = null

    fun want(pieces: List<Piece>) {
        wanted = pieces
        if (work?.isActive != true) work = scope.launch { run() }
    }

    private suspend fun run() {
        while (true) {
            val piece = wanted.firstOrNull { it !in made } ?: return
            making = piece
            made[piece] = runCatchingCancellable { make(piece) }
            making = null
            tidy()
            changes.value++
        }
    }

    /** ¿Está hecho o a punto? */
    fun isComing(piece: Piece): Boolean = piece == making || made[piece]?.isSuccess == true

    /** Espera a que esté. Tiene que haberse pedido con [want]. */
    suspend fun get(piece: Piece): Clip {
        changes.first { piece in made }
        return made.getValue(piece).onFailure { made -= piece }.getOrThrow()
    }

    /** Se guarda lo que viene y lo último que ha sonado, por si se vuelve a la frase anterior. */
    private fun tidy() {
        val old = made.keys.filter { it !in wanted }
        old.take((old.size - KEPT).coerceAtLeast(0)).forEach { made -= it }
    }

    private companion object {
        const val KEPT = 8
    }
}

/** Quita el silencio de los lados, más de medio segundo en cada uno, para poner después la pausa que toque. Los bordes se suavizan para que no chasqueen. */
internal fun trimmed(samples: FloatArray, sampleRate: Int): ShortArray {
    val first = samples.indexOfFirst { abs(it) > SILENCE }
    if (first < 0) return ShortArray(0)
    val margin = sampleRate * MARGIN_MS / 1000
    val from = (first - margin).coerceAtLeast(0)
    val to = (samples.indexOfLast { abs(it) > SILENCE } + margin).coerceAtMost(samples.lastIndex)
    val fade = (sampleRate * FADE_MS / 1000).coerceAtMost((to - from) / 2).coerceAtLeast(1)
    return ShortArray(to - from + 1) { i ->
        val edge = minOf(i, to - from - i)
        val volume = if (edge < fade) edge.toFloat() / fade else 1f
        (samples[from + i] * volume * Short.MAX_VALUE).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
}

private const val SILENCE = 0.004f
private const val MARGIN_MS = 30
private const val FADE_MS = 10

package dev.hondana.app.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Por donde suena la voz. */
internal interface SpeechOutput : AutoCloseable {
    /** Cuánto se acelera el sonido, sin cambiar el tono. También lo que ya está sonando. */
    var stretch: Float

    /** Lo dice detrás de lo anterior y vuelve cuando ha terminado de sonar. */
    suspend fun play(samples: ShortArray)

    /** Se calla ya. */
    fun silence()
}

/** El altavoz, los cascos o lo que tenga puesto el móvil. */
internal class SpeakerOutput(private val sampleRate: Int) : SpeechOutput {

    private var track: AudioTrack? = null

    /** Cambia cada vez que se calla: lo que quedaba por escribir de antes ya no se escribe. */
    private var turn = 0

    /** Muestras escritas desde que se empezó. */
    private var written = 0L

    override var stretch: Float = 1f
        set(value) {
            synchronized(this) {
                if (field != value) track?.stretch(value)
                field = value
            }
        }

    override suspend fun play(samples: ShortArray) = withContext(Dispatchers.Default) {
        val mine = synchronized(this@SpeakerOutput) { turn }
        var at = 0
        while (at < samples.size) {
            at += write(mine, samples, at) ?: return@withContext
            if (at < samples.size) delay(FULL_MS)
        }
        var before = 0L
        var still = 0L
        while (true) {
            val left = left(mine) ?: return@withContext
            // Las últimas muestras se pueden quedar dentro si no viene nada detrás: son del silencio del final.
            still = if (left == before) still + SLACK_MS else 0
            if (still > STUCK_MS) return@withContext
            before = left
            delay(left.coerceIn(1, SLACK_MS))
        }
    }

    /** Escribe lo que quepa y dice cuánto ha sido; null si ya se ha callado. */
    private fun write(mine: Int, samples: ShortArray, at: Int): Int? = synchronized(this) {
        if (mine != turn) return null
        val done = track().write(samples, at, samples.size - at, AudioTrack.WRITE_NON_BLOCKING)
        when {
            done >= 0 -> done.also { written += it }
            // El sonido del móvil se ha reiniciado o ha cambiado de salida: se abre otra vez y se sigue por aquí.
            done == AudioTrack.ERROR_DEAD_OBJECT -> 0.also { drop() }
            else -> throw IOException("El móvil no deja sonar la voz ($done)")
        }
    }

    /** Milisegundos que faltan para que acabe lo escrito; null si ya ha acabado o se ha callado. */
    private fun left(mine: Int): Long? = synchronized(this) {
        val track = track
        if (mine != turn || track == null) return null
        val played = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        val samples = written - played
        if (samples <= 0) null else (samples * 1000 / (sampleRate * stretch)).roundToLong()
    }

    override fun silence() = synchronized(this) {
        turn++
        written = 0
        track?.run { pause(); flush() }
        Unit
    }

    override fun close() = synchronized(this) {
        turn++
        drop()
    }

    private fun drop() {
        track?.release()
        track = null
        written = 0
    }

    private fun track(): AudioTrack {
        val track = track ?: open().also { track = it }
        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) track.play()
        return track
    }

    private fun open(): AudioTrack {
        val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val least = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(least, sampleRate * BYTES * BUFFER_MS / 1000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .apply {
                // Si no, no empezaría hasta tener lleno el búfer, y una frase muy corta no lo llena.
                startThresholdInFrames = (sampleRate * START_MS / 1000f).roundToInt()
                stretch(stretch)
            }
    }

    private fun AudioTrack.stretch(by: Float) {
        if (by != 1f || playbackParams.speed != 1f) playbackParams = PlaybackParams().setSpeed(by).setPitch(1f)
    }

    private companion object {
        const val BYTES = 2
        const val BUFFER_MS = 500
        const val START_MS = 40
        const val FULL_MS = 100L

        /** Cada cuánto se comprueba, por si la velocidad cambia a mitad. */
        const val SLACK_MS = 250L

        /** Unos cascos por Bluetooth tardan en arrancar, así que no se da por acabado enseguida. */
        const val STUCK_MS = 2_000L
    }
}

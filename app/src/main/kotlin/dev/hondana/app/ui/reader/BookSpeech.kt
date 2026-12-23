package dev.hondana.app.ui.reader

import android.app.Application
import android.media.AudioManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.readium.navigator.media.tts.TtsNavigator
import org.readium.navigator.media.tts.TtsNavigatorFactory
import org.readium.navigator.media.tts.android.AndroidTtsEngine
import org.readium.navigator.media.tts.android.AndroidTtsPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Language
import java.util.Locale

/** Opciones del temporizador de apagado automático para lectura en voz alta. */
enum class SleepTimer(val minutes: Int?, val label: String) {
    OFF(null, "No"),
    MIN_15(15, "15 min"),
    MIN_30(30, "30 min"),
    MIN_45(45, "45 min"),
    MIN_60(60, "60 min"),
    END_OF_CHAPTER(null, "Fin de cap."),
}

/** Estado de la lectura en voz alta para la pantalla. */
data class SpeechUi(
    val playing: Boolean,
    val speed: Double,
    val sleepTimer: SleepTimer = SleepTimer.OFF,
    val sleepRemainingSec: Int? = null,
    /** Voces que se pueden elegir para este libro y la elegida (null = la predeterminada del móvil). */
    val voices: List<SpeechVoice> = emptyList(),
    val voice: String? = null,
)

/**
 * Lectura en voz alta de un EPUB con el motor de voz del sistema (Readium TTS).
 * Incluye temporizador de apagado automático y parada al fin de capítulo.
 */
@OptIn(ExperimentalReadiumApi::class)
class BookSpeech(
    private val app: Application,
    private val scope: CoroutineScope,
    /** Avisos para el usuario mientras lee. */
    private val onNotice: (String) -> Unit = {},
    /** Ha leído el libro hasta el final. */
    private val onEnd: () -> Unit = {},
) {

    private val _ui = MutableStateFlow<SpeechUi?>(null)
    val ui: StateFlow<SpeechUi?> = _ui

    private val _utterance = MutableStateFlow<Locator?>(null)
    /** Frase que se está leyendo, o null si no hay lectura en curso. */
    val utterance: StateFlow<Locator?> = _utterance

    private var navigator: TtsNavigator<*, AndroidTtsPreferences, *, AndroidTtsEngine.Voice>? = null
    private var jobs: List<Job> = emptyList()
    private var timerJob: Job? = null
    private var chapter: Any? = null
    private val starting = Mutex()
    private var pausedByCall = false

    /** En una llamada se calla, y al colgar sigue: Readium solo se para si otra app se queda con el sonido para siempre. */
    private val calls = AudioManager.OnModeChangedListener { mode ->
        val nav = navigator ?: return@OnModeChangedListener
        if (mode != AudioManager.MODE_NORMAL) {
            if (nav.playback.value.playWhenReady) { pausedByCall = true; nav.pause() }
        } else if (pausedByCall) {
            pausedByCall = false
            nav.play()
        }
    }

    /** Se va a leer desde otro sitio: se calla ya y deja de llevar la página a donde iba. */
    fun hold() {
        navigator?.pause()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        _utterance.value = null
    }

    /**
     * Empieza a leer desde [from] (o el principio), con la voz [voice] si el móvil la tiene. [chapterOf] dice en qué capítulo está un
     * punto del libro. Devuelve un mensaje de error si no es posible.
     *
     * Una detrás de otra: el motor tarda en arrancar, y al pedirlo dos veces hablarían dos voces y solo una se podría parar.
     */
    suspend fun start(publication: Publication, from: Locator?, speed: Double, voice: String?, chapterOf: (Locator) -> Any?): String? = starting.withLock {
        val timer = _ui.value?.sleepTimer
        val left = _ui.value?.sleepRemainingSec
        stop()
        val factory = TtsNavigatorFactory(app, publication) ?: return@withLock "Este libro no se puede leer en voz alta"
        val listener = object : TtsNavigator.Listener {
            override fun onStopRequested() = stop()
        }
        val nav = factory.createNavigator(listener, from, AndroidTtsPreferences(speed = speed)).getOrNull()
            ?: return@withLock "No se ha podido empezar a leer: o el móvil no tiene motor de voz o no queda texto en esta parte"
        navigator = nav
        chapter = from?.let(chapterOf)
        app.getSystemService(AudioManager::class.java).addOnModeChangedListener(ContextCompat.getMainExecutor(app), calls)
        SpeechService.start(app, nav.asMedia3Player())
        // También las del idioma del móvil, por si el libro dice estar en otro.
        val voices = speechVoices(nav.voices, setOf(speechLanguage(publication), Locale.getDefault().language))
        _ui.value = SpeechUi(playing = true, speed = speed, voices = voices, voice = voices.firstOrNull { it.id == voice }?.id)
        nav.submitPreferences(preferences())
        jobs = listOf(
            scope.launch {
                nav.location.collect { loc ->
                    // Un capítulo puede ir en varios archivos, por ejemplo si lleva una ilustración en medio.
                    val current = chapterOf(loc.utteranceLocator)
                    if (_ui.value?.sleepTimer == SleepTimer.END_OF_CHAPTER && chapter != null && current != chapter) {
                        nav.pause()
                        _ui.value = _ui.value?.copy(playing = false, sleepTimer = SleepTimer.OFF, sleepRemainingSec = null)
                    } else {
                        chapter = current
                        _utterance.value = loc.utteranceLocator
                    }
                }
            },
            scope.launch {
                nav.playback.collect { playback ->
                    when (playback.state) {
                        is TtsNavigator.State.Ended -> { stop(); onEnd() }
                        is TtsNavigator.State.Failure -> recover()
                        else -> _ui.value = _ui.value?.copy(playing = playback.playWhenReady)
                    }
                }
            },
        )
        if (timer != null && timer != SleepTimer.OFF) setSleepTimer(timer, left) // al saltar a otra parte, el temporizador sigue por donde iba
        nav.play()
        null
    }

    fun setSleepTimer(timer: SleepTimer, seconds: Int? = null) {
        timerJob?.cancel()
        timerJob = null
        val cur = _ui.value ?: return
        val minutes = timer.minutes
        if (minutes == null) {
            _ui.value = cur.copy(sleepTimer = timer, sleepRemainingSec = null)
            return
        }
        var remaining = seconds ?: (minutes * 60)
        _ui.value = cur.copy(sleepTimer = timer, sleepRemainingSec = remaining)
        timerJob = scope.launch {
            while (remaining > 0) {
                delay(1_000L)
                if (_ui.value?.playing == false) continue // en pausa no cuenta
                remaining--
                _ui.value = _ui.value?.copy(sleepRemainingSec = remaining)
            }
            navigator?.pause()
            _ui.value = _ui.value?.copy(playing = false, sleepTimer = SleepTimer.OFF, sleepRemainingSec = null)
        }
    }

    fun toggle() {
        val nav = navigator ?: return
        if (nav.playback.value.playWhenReady) nav.pause() else nav.play()
    }

    fun previous() { navigator?.skipToPreviousUtterance() }

    fun next() { navigator?.skipToNextUtterance() }

    fun setSpeed(speed: Double) {
        _ui.value = _ui.value?.copy(speed = speed)
        navigator?.submitPreferences(preferences())
    }

    /** Cambia de voz y repite con ella la frase actual. null = la predeterminada del móvil. */
    fun setVoice(id: String?) {
        _ui.value = _ui.value?.copy(voice = id)
        val nav = navigator ?: return
        nav.submitPreferences(preferences())
        nav.play()
    }

    private fun preferences(): AndroidTtsPreferences {
        val ui = _ui.value
        val voice = ui?.voices?.firstOrNull { it.id == ui.voice } ?: return AndroidTtsPreferences(speed = ui?.speed)
        val language = Language(voice.language)
        return AndroidTtsPreferences(language = language, speed = ui.speed, voices = mapOf(language to AndroidTtsEngine.Voice.Id(voice.id)))
    }

    /** Si la voz elegida falla (sin internet, sin descargar), se sigue con la del móvil; si falla esa, se para. */
    private fun recover() {
        if (_ui.value?.voice != null) {
            onNotice("Esa voz no está disponible ahora: sigo con la del móvil")
            setVoice(null)
        } else {
            onNotice("El móvil no ha podido leer en voz alta")
            stop()
        }
    }

    fun stop() {
        timerJob?.cancel()
        timerJob = null
        SpeechService.stop()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        if (navigator != null) app.getSystemService(AudioManager::class.java).removeOnModeChangedListener(calls)
        navigator?.close()
        navigator = null
        pausedByCall = false
        chapter = null
        _ui.value = null
        _utterance.value = null
    }

    companion object {
        val SPEEDS = listOf(0.8, 1.0, 1.25, 1.5, 2.0)
        fun nextSpeed(current: Double): Double = SPEEDS.firstOrNull { it > current + 0.01 } ?: SPEEDS.first()
    }
}

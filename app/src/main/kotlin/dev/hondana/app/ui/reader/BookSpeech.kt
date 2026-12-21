package dev.hondana.app.ui.reader

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.readium.navigator.media.tts.TtsNavigator
import org.readium.navigator.media.tts.TtsNavigatorFactory
import org.readium.navigator.media.tts.android.AndroidTtsPreferences
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication

/** Estado de la lectura en voz alta para la pantalla. */
data class SpeechUi(val playing: Boolean, val speed: Double)

/**
 * Lectura en voz alta de un EPUB con el motor de voz del sistema (Readium TTS).
 * Expone la frase que se está leyendo para que el lector la resalte y la siga.
 */
@OptIn(ExperimentalReadiumApi::class)
class BookSpeech(private val app: Application, private val scope: CoroutineScope) {

    private val _ui = MutableStateFlow<SpeechUi?>(null)
    val ui: StateFlow<SpeechUi?> = _ui

    private val _utterance = MutableStateFlow<Locator?>(null)
    /** Frase que se está leyendo, o null si no hay lectura en curso. */
    val utterance: StateFlow<Locator?> = _utterance

    private var navigator: TtsNavigator<*, AndroidTtsPreferences, *, *>? = null
    private var jobs: List<Job> = emptyList()

    /** Empieza a leer desde [from] (o el principio). Devuelve un mensaje de error si no es posible. */
    suspend fun start(publication: Publication, from: Locator?, speed: Double): String? {
        stop()
        val factory = TtsNavigatorFactory(app, publication) ?: return "Este libro no se puede leer en voz alta"
        val listener = object : TtsNavigator.Listener {
            override fun onStopRequested() = stop()
        }
        val nav = factory.createNavigator(listener, from, AndroidTtsPreferences(speed = speed)).getOrNull()
            ?: return "No hay motor de voz disponible en el móvil"
        navigator = nav
        // Servicio en primer plano: sigue leyendo con la pantalla apagada y muestra los controles.
        SpeechService.start(app, nav.asMedia3Player())
        _ui.value = SpeechUi(playing = true, speed = speed)
        jobs = listOf(
            scope.launch { nav.location.collect { _utterance.value = it.utteranceLocator } },
            scope.launch {
                nav.playback.collect { playback ->
                    if (playback.state is TtsNavigator.State.Ended) stop()
                    else _ui.value = _ui.value?.copy(playing = playback.playWhenReady)
                }
            },
        )
        nav.play()
        return null
    }

    fun toggle() {
        val nav = navigator ?: return
        if (nav.playback.value.playWhenReady) nav.pause() else nav.play()
    }

    fun previous() { navigator?.skipToPreviousUtterance() }

    fun next() { navigator?.skipToNextUtterance() }

    fun setSpeed(speed: Double) {
        val nav = navigator ?: return
        nav.submitPreferences(AndroidTtsPreferences(speed = speed))
        _ui.value = _ui.value?.copy(speed = speed)
    }

    fun stop() {
        SpeechService.stop()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        navigator?.close()
        navigator = null
        _ui.value = null
        _utterance.value = null
    }

    companion object {
        /** Velocidades que se recorren con el botón de velocidad. */
        val SPEEDS = listOf(0.8, 1.0, 1.25, 1.5, 2.0)

        fun nextSpeed(current: Double): Double = SPEEDS.firstOrNull { it > current + 0.01 } ?: SPEEDS.first()
    }
}

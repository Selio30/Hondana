package dev.hondana.app.ui.reader

import android.app.Application
import android.media.AudioManager
import androidx.core.content.ContextCompat
import dev.hondana.app.data.NaturalVoices
import dev.hondana.app.speech.NaturalEngine
import dev.hondana.app.speech.NaturalPreferences
import dev.hondana.app.speech.NaturalProvider
import dev.hondana.app.speech.PhoneAwake
import dev.hondana.app.speech.SpeakerOutput
import dev.hondana.app.speech.SpeechLanguage
import dev.hondana.app.speech.SpeechTokenizer
import dev.hondana.app.speech.UpcomingSentences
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
    /** Voces del móvil que se pueden elegir para este libro. */
    val voices: List<SpeechVoice> = emptyList(),
    /** La que lee: una del móvil, una natural ([naturalNumber]) o null, la predeterminada del móvil. */
    val voice: String? = null,
)

/** Quien lee: el motor de voz del móvil o una voz natural. Readium los maneja igual; solo cambia cómo se les dice la voz y la velocidad. */
@OptIn(ExperimentalReadiumApi::class)
private class Reader(val nav: TtsNavigator<*, *, *, *>, val natural: Boolean, val obey: (SpeechUi) -> Unit)

/**
 * Lectura en voz alta de un EPUB (Readium TTS), con el motor de voz del móvil o con una voz natural.
 * Incluye temporizador de apagado automático y parada al fin de capítulo.
 */
@OptIn(ExperimentalReadiumApi::class)
class BookSpeech(
    private val app: Application,
    private val scope: CoroutineScope,
    private val natural: NaturalVoices,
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

    private var reader: Reader? = null
    private var book: Publication? = null
    private var chapterOf: (Locator) -> Any? = { null }
    private var jobs: List<Job> = emptyList()
    private var timerJob: Job? = null
    private var chapter: Any? = null
    private val starting = Mutex()
    private var pausedByCall = false

    /** En una llamada se calla, y al colgar sigue: Readium solo se para si otra app se queda con el sonido para siempre. */
    private val calls = AudioManager.OnModeChangedListener { mode ->
        val nav = reader?.nav ?: return@OnModeChangedListener
        if (mode != AudioManager.MODE_NORMAL) {
            if (nav.playback.value.playWhenReady) { pausedByCall = true; nav.pause() }
        } else if (pausedByCall) {
            pausedByCall = false
            nav.play()
        }
    }

    /** Se va a leer desde otro sitio: se calla ya y deja de llevar la página a donde iba. */
    fun hold() {
        reader?.nav?.pause()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        _utterance.value = null
    }

    /**
     * Empieza a leer desde [from] (o el principio), con la voz [voice] si se puede. [chapterOf] dice en qué capítulo está un
     * punto del libro. Devuelve un mensaje de error si no es posible.
     *
     * Una detrás de otra: el motor tarda en arrancar, y al pedirlo dos veces hablarían dos voces y solo una se podría parar.
     */
    suspend fun start(publication: Publication, from: Locator?, speed: Double, voice: String?, chapterOf: (Locator) -> Any?): String? = starting.withLock {
        val timer = _ui.value?.sleepTimer
        val left = _ui.value?.sleepRemainingSec
        stop()
        if (TtsNavigatorFactory(app, publication) == null) return@withLock "Este libro no se puede leer en voz alta"
        book = publication
        this.chapterOf = chapterOf
        val opened = open(from, SpeechUi(playing = true, speed = speed, voice = voice))
            ?: return@withLock "No se ha podido empezar a leer: o el móvil no tiene motor de voz o no queda texto en esta parte"
        listen(opened, from)
        if (timer != null && timer != SleepTimer.OFF) setSleepTimer(timer, left) // al saltar a otra parte, el temporizador sigue por donde iba
        null
    }

    /** Prepara la voz de [ui] para leer desde [from]. Si es natural y no se puede, la del móvil. */
    private suspend fun open(from: Locator?, ui: SpeechUi): Pair<Reader, SpeechUi>? {
        val book = book ?: return null
        val number = naturalNumber(ui.voice) ?: return openPhone(book, from, ui)
        openNatural(book, from, ui, number)?.let { return it }
        return openPhone(book, from, ui.copy(voice = null))
    }

    private val listener = object : TtsNavigator.Listener {
        override fun onStopRequested() = stop()
    }

    /** Las del idioma del libro y las del idioma del móvil, por si el libro dice estar en otro. */
    private fun choices(voices: Collection<AndroidTtsEngine.Voice>): List<SpeechVoice> =
        speechVoices(voices, setOfNotNull(book?.let(::speechLanguage), Locale.getDefault().language))

    private suspend fun openPhone(book: Publication, from: Locator?, ui: SpeechUi): Pair<Reader, SpeechUi>? {
        val nav = TtsNavigatorFactory(app, book)?.createNavigator(listener, from, AndroidTtsPreferences(speed = ui.speed))?.getOrNull() ?: return null
        val voices = choices(nav.voices)
        val reader = Reader(nav, natural = false) { nav.submitPreferences(phonePreferences(it)) }
        return reader to ui.copy(voices = voices, voice = voices.firstOrNull { it.id == ui.voice }?.id)
    }

    private suspend fun openNatural(book: Publication, from: Locator?, ui: SpeechUi, voice: Int): Pair<Reader, SpeechUi>? {
        if (natural.folder == null) return null.also { onNotice("Las voces naturales no están descargadas: sigo con la del móvil") }
        val language = SpeechLanguage.of(book, from) ?: return null.also { onNotice("Las voces naturales no saben este idioma: sigo con la del móvil") }
        val tokenizer = { of: Language? -> SpeechTokenizer(of) }
        val upcoming = UpcomingSentences(book, Language(language), tokenizer)
        var nav: TtsNavigator<*, NaturalPreferences, *, *>? = null
        var engine: NaturalEngine? = null
        val provider = NaturalProvider(natural.synthesizer) { rate, preferences ->
            NaturalEngine(
                synthesizer = natural.synthesizer,
                sampleRate = rate,
                output = SpeakerOutput(rate),
                upcoming = { upcoming.from(it, nav?.location?.value?.utteranceLocator, NaturalEngine.COUNT) },
                language = language,
                awake = PhoneAwake(app),
                preferences = preferences,
            ).also { engine = it }
        }
        try {
            val created = TtsNavigatorFactory(app, book, provider, tokenizer)?.createNavigator(listener, from, NaturalPreferences(voice, ui.speed))?.getOrNull()
                ?: return null.also { onNotice("La voz natural no ha podido arrancar: sigo con la del móvil") }
            nav = created
            return Reader(created, natural = true) { created.submitPreferences(NaturalPreferences(naturalNumber(it.voice), it.speed)) } to ui
        } finally {
            // Si no ha arrancado, o se ha cerrado el libro mientras tanto, que no se queden las voces cargadas.
            if (nav == null) engine?.close() ?: natural.synthesizer.rest()
        }
    }

    /** Pone a leer lo que ha preparado [open]; con [play] a false, lo deja en pausa. */
    private fun listen(opened: Pair<Reader, SpeechUi>, from: Locator?, play: Boolean = true) {
        val (reader, ui) = opened
        val nav = reader.nav
        this.reader = reader
        if (chapter == null) chapter = from?.let(chapterOf)
        app.getSystemService(AudioManager::class.java).addOnModeChangedListener(ContextCompat.getMainExecutor(app), calls)
        SpeechService.start(app, nav.asMedia3Player())
        _ui.value = ui
        reader.obey(ui)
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
        if (play) nav.play()
    }

    /** Busca las voces del móvil para la lista. Cuando lee una natural, el motor no las trae. */
    fun listVoices() {
        if (reader?.natural != true || _ui.value?.voices?.isNotEmpty() == true) return
        scope.launch {
            val voices = choices(phoneVoices(app))
            _ui.value = _ui.value?.copy(voices = voices)
        }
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
            reader?.nav?.pause()
            _ui.value = _ui.value?.copy(playing = false, sleepTimer = SleepTimer.OFF, sleepRemainingSec = null)
        }
    }

    fun toggle() {
        val nav = reader?.nav ?: return
        if (nav.playback.value.playWhenReady) nav.pause() else nav.play()
    }

    fun previous() { reader?.nav?.skipToPreviousUtterance() }

    fun next() { reader?.nav?.skipToNextUtterance() }

    fun setSpeed(speed: Double) {
        val ui = _ui.value?.copy(speed = speed) ?: return
        _ui.value = ui
        reader?.obey(ui)
    }

    /** Cambia de voz y repite con ella la frase actual. null = la predeterminada del móvil. Con [play] a false, si estaba en pausa se queda. */
    fun setVoice(id: String?, play: Boolean = true) {
        val ui = _ui.value?.copy(voice = id) ?: return
        _ui.value = ui
        val reader = reader ?: return
        if (reader.natural == (naturalNumber(id) != null)) {
            reader.obey(ui)
            if (play) reader.nav.play()
        } else {
            scope.launch { change(play || ui.playing) }
        }
    }

    /** De una voz del móvil a una natural, o al revés: es otro motor, que empieza por el párrafo en el que iba el de antes. */
    private suspend fun change(play: Boolean) = starting.withLock {
        val from = _utterance.value
        release()
        val asked = _ui.value ?: return@withLock
        val opened = open(from, asked)
        val now = _ui.value // mientras arrancaba se puede haber parado, o cambiado la velocidad o el temporizador
        when {
            now == null -> opened?.first?.nav?.close()
            opened == null -> { onNotice("El móvil no ha podido leer en voz alta"); stop() }
            else -> {
                val (reader, ui) = opened
                listen(reader to now.copy(playing = play, voice = ui.voice, voices = ui.voices), from, play)
                if (now.voice != asked.voice) setVoice(now.voice, play)
            }
        }
    }

    private fun phonePreferences(ui: SpeechUi): AndroidTtsPreferences {
        val voice = ui.voices.firstOrNull { it.id == ui.voice } ?: return AndroidTtsPreferences(speed = ui.speed)
        val language = Language(voice.language)
        return AndroidTtsPreferences(language = language, speed = ui.speed, voices = mapOf(language to AndroidTtsEngine.Voice.Id(voice.id)))
    }

    /** Si la voz elegida falla (sin internet, sin descargar), se sigue con la del móvil; si falla esa, se para. */
    private fun recover() {
        if (_ui.value?.voice != null) {
            onNotice(if (reader?.natural == true) "La voz natural ha fallado: sigo con la del móvil" else "Esa voz no está disponible ahora: sigo con la del móvil")
            setVoice(null)
        } else {
            onNotice("El móvil no ha podido leer en voz alta")
            stop()
        }
    }

    fun stop() {
        timerJob?.cancel()
        timerJob = null
        release()
        chapter = null
        _ui.value = null
        _utterance.value = null
    }

    /** Calla a quien lee y lo suelta. */
    private fun release() {
        SpeechService.stop()
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        if (reader != null) app.getSystemService(AudioManager::class.java).removeOnModeChangedListener(calls)
        reader?.nav?.close()
        reader = null
        pausedByCall = false
    }

    companion object {
        val SPEEDS = listOf(0.8, 1.0, 1.25, 1.5, 2.0)
        fun nextSpeed(current: Double): Double = SPEEDS.firstOrNull { it > current + 0.01 } ?: SPEEDS.first()
    }
}

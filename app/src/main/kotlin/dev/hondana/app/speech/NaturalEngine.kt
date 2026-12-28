package dev.hondana.app.speech

import android.content.Context
import android.os.PowerManager
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.readium.navigator.media.tts.TtsEngine
import org.readium.navigator.media.tts.TtsEngineProvider
import org.readium.r2.navigator.preferences.PreferencesEditor
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.Error
import org.readium.r2.shared.util.Language
import org.readium.r2.shared.util.Try

/** Lo que se le puede pedir a una voz natural. [voice]: de 0 a 9. */
@OptIn(ExperimentalReadiumApi::class)
internal data class NaturalPreferences(val voice: Int? = null, val speed: Double? = null) : TtsEngine.Preferences<NaturalPreferences> {
    /** El idioma sale del texto: ver [SpeechLanguage]. */
    override val language: Language? get() = null
    override fun plus(other: NaturalPreferences) = NaturalPreferences(other.voice ?: voice, other.speed ?: speed)
}

@OptIn(ExperimentalReadiumApi::class)
internal data class NaturalSettings(override val language: Language, val voice: Int, val speed: Float) : TtsEngine.Settings {
    override val overrideContentLanguage: Boolean get() = false
}

@OptIn(ExperimentalReadiumApi::class)
internal data class NaturalVoice(val number: Int, override val language: Language) : TtsEngine.Voice

@OptIn(ExperimentalReadiumApi::class)
internal class NaturalError(val exception: Exception) : TtsEngine.Error {
    override val message: String = exception.message ?: "La voz natural ha fallado"
    override val cause: Error? get() = null
}

/**
 * Lee con una voz natural lo que le va pidiendo Readium. Hacer la voz de una frase tarda un segundo o dos, así que mientras suena una se van
 * haciendo las siguientes ([UpcomingSentences]); solo se espera al empezar o al saltar a otro sitio, y para que sea poco, esa primera frase se
 * parte.
 */
@OptIn(ExperimentalReadiumApi::class)
internal class NaturalEngine(
    private val synthesizer: LoadedSynthesizer,
    private val sampleRate: Int,
    private val output: SpeechOutput,
    private val upcoming: suspend (String) -> List<Sentence>,
    private val language: String,
    private val awake: Awake,
    preferences: NaturalPreferences,
    main: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val background: CoroutineDispatcher = Dispatchers.Default,
) : TtsEngine<NaturalSettings, NaturalPreferences, NaturalError, NaturalVoice> {

    private val scope = CoroutineScope(SupervisorJob() + main)
    private val clips = SpeechClips(scope, ::make)
    private val _settings = MutableStateFlow(NaturalSettings(Language(language), preferences.voice ?: 0, preferences.speed?.toFloat() ?: 1f))
    private var listener: TtsEngine.Listener<NaturalError>? = null
    private var turn: Job? = null
    private var playing: Clip? = null

    /** La frase que se está diciendo y con qué número la ha pedido Readium. */
    private var saying: String? = null
    private var request: TtsEngine.RequestId? = null

    /** Se acaba de cambiar la velocidad. Readium para la frase y la pide otra vez desde el principio: ver [stop] y [speak]. */
    private var speeding = false
    private var givingUp: Job? = null

    override val settings: StateFlow<NaturalSettings> = _settings.asStateFlow()
    override val voices: Set<NaturalVoice> = List(VOICES) { NaturalVoice(it, Language(language)) }.toSet()

    override fun setListener(listener: TtsEngine.Listener<NaturalError>?) {
        this.listener = listener
    }

    /** La velocidad se nota ya, en lo que está sonando. */
    override fun submitPreferences(preferences: NaturalPreferences) {
        val before = _settings.value
        val now = before.copy(voice = preferences.voice ?: before.voice, speed = preferences.speed?.toFloat() ?: before.speed)
        _settings.value = now
        playing?.let(::adjust)
        speeding = now.speed != before.speed && now.voice == before.voice && turn?.isActive == true
    }

    override fun speak(requestId: TtsEngine.RequestId, text: String, language: Language?) {
        val sameSentence = givingUp?.isActive == true && turn?.isActive == true && text == saying
        givingUp?.cancel()
        request = requestId
        if (sameSentence) return // sigue sonando por donde iba
        turn?.cancel()
        awake.hold()
        saying = text
        turn = scope.launch {
            try {
                listener?.onStart(requestId)
                say(text, language)
                request?.let { listener?.onDone(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                request?.let { listener?.onError(it, NaturalError(e)) }
            }
        }
    }

    override fun stop() {
        if (!speeding) return halt()
        speeding = false
        // Si no la vuelve a pedir enseguida, es que se ha parado de verdad.
        givingUp = scope.launch {
            delay(RESTART_MS)
            halt()
        }
    }

    /** Se calla y deja de preparar lo que viene. Lo que ya está hecho se guarda, por si se sigue. */
    private fun halt() {
        givingUp?.cancel()
        speeding = false
        turn?.cancel()
        clips.want(emptyList())
        output.silence()
        playing = null
        awake.release()
    }

    override fun close() {
        halt()
        listener = null
        scope.cancel()
        output.close()
        synthesizer.rest()
    }

    private suspend fun say(text: String, language: Language?) = coroutineScope {
        val now = hurried(pieces(text, language))
        clips.want(now)
        val around = async { runCatchingCancellable { upcoming(text) }.getOrDefault(emptyList()) }
        launch { clips.want(now + ahead(around.await().drop(1))) }
        now.forEachIndexed { i, piece ->
            val clip = clips.get(piece)
            val ends = i == now.lastIndex
            val pause = if (ends && around.await().firstOrNull()?.endsParagraph == true) PARAGRAPH_MS else pause(piece.text, ends)
            playing = clip
            adjust(clip)
            output.play(clip.samples + ShortArray((sampleRate * pause / 1000 / clip.speed).toInt()))
        }
    }

    private fun adjust(clip: Clip) {
        output.stretch = _settings.value.speed / clip.speed
    }

    private fun pieces(text: String, tagged: Language?, max: Int = LONG): List<Piece> {
        val spoken = SpeechLanguage.of(text, tagged?.removeRegion()?.code, language)
        return SpeechText.pieces(SpeechText.clean(text, spoken), max).map { Piece(it, spoken, _settings.value.voice) }
    }

    /** Si no hay nada preparado, el primer trozo se parte otra vez para que empiece a sonar antes. */
    private fun hurried(pieces: List<Piece>): List<Piece> {
        val first = pieces.firstOrNull() ?: return pieces
        if (clips.isComing(first)) return pieces
        val (start, end) = SpeechText.start(first.text, FIRST) ?: return pieces
        return listOf(first.copy(text = start), first.copy(text = end)) + pieces.drop(1)
    }

    /** Los trozos de las frases que vienen, hasta tener bastante por delante: un «No.» no da tiempo a hacer la siguiente. */
    private fun ahead(next: List<Sentence>): List<Piece> = buildList {
        var letters = 0
        for (sentence in next) {
            if (letters >= AHEAD) break
            pieces(sentence.text, sentence.language).forEach { add(it); letters += it.text.length }
        }
    }

    private suspend fun make(piece: Piece): Clip {
        // A la voz no se le pide más de lo que se ha probado: lo que falte se acelera al sonar.
        val pace = _settings.value.speed.coerceIn(SLOWEST, FASTEST)
        val samples = synthesizer.generate(piece.text, piece.language, piece.voice, pace)
        return withContext(background) { Clip(trimmed(samples, sampleRate), pace) }
    }

    /** Lo que se calla entre un trozo y otro de la misma frase, o entre dos frases. */
    private fun pause(text: String, ends: Boolean): Int = when {
        ends || text.last() in ".!?" -> SENTENCE_MS
        text.last() in ";:" -> SEMICOLON_MS
        text.last() == ',' -> COMMA_MS
        else -> 0
    }

    internal companion object {
        const val VOICES = 10

        /** Las primeras son de mujer y el resto de hombre: por el tono, de 163 a 199 Hz unas y de 92 a 132 las otras. */
        const val WOMEN = 5

        /** Letras de un trozo. Con el doble tardaría el doble, y no se puede dejar a medias si se salta a otra frase. */
        const val LONG = 160
        const val FIRST = 80

        /** Letras preparadas por delante: unos 25 segundos. */
        const val AHEAD = 400
        const val COUNT = 14
        const val SLOWEST = 0.8f
        const val FASTEST = 1.5f
        const val PARAGRAPH_MS = 600
        const val SENTENCE_MS = 330
        const val SEMICOLON_MS = 220
        const val COMMA_MS = 130
        private const val RESTART_MS = 300L
    }
}

/** Que el móvil no se duerma mientras lee: con la pantalla apagada se pararía entre frase y frase, que es cuando no suena nada. */
internal interface Awake {
    fun hold()
    fun release()
}

internal class PhoneAwake(context: Context) : Awake {
    private val lock = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hondana:voz").apply { setReferenceCounted(false) }

    /** Se renueva con cada frase; si algo fallara, se suelta solo. */
    override fun hold() = lock.acquire(HOLD_MS)
    override fun release() { if (lock.isHeld) lock.release() }

    private companion object {
        const val HOLD_MS = 5 * 60_000L
    }
}

@OptIn(ExperimentalReadiumApi::class)
internal class NaturalEditor(override var preferences: NaturalPreferences) : PreferencesEditor<NaturalPreferences> {
    override fun clear() { preferences = NaturalPreferences() }
}

@OptIn(ExperimentalReadiumApi::class)
internal class NaturalProvider(
    private val synthesizer: LoadedSynthesizer,
    private val create: (sampleRate: Int, NaturalPreferences) -> NaturalEngine,
) : TtsEngineProvider<NaturalSettings, NaturalPreferences, NaturalEditor, NaturalError, NaturalVoice> {

    override suspend fun createEngine(publication: Publication, initialPreferences: NaturalPreferences): Try<NaturalEngine, NaturalError> =
        try {
            Try.success(create(synthesizer.load(), initialPreferences))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Try.failure(NaturalError(e))
        }

    override fun createPreferencesEditor(publication: Publication, initialPreferences: NaturalPreferences) = NaturalEditor(initialPreferences)
    override fun createEmptyPreferences() = NaturalPreferences()
    override fun getPlaybackParameters(settings: NaturalSettings) = PlaybackParameters(settings.speed)
    override fun updatePlaybackParameters(previousPreferences: NaturalPreferences, playbackParameters: PlaybackParameters) =
        previousPreferences.copy(speed = playbackParameters.speed.toDouble())

    @androidx.annotation.OptIn(UnstableApi::class)
    override fun mapEngineError(error: NaturalError) = PlaybackException(error.message, error.exception, PlaybackException.ERROR_CODE_UNSPECIFIED)
}

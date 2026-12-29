package dev.hondana.app.data

import android.content.Context
import android.net.ConnectivityManager
import dev.hondana.app.speech.LoadedSynthesizer
import dev.hondana.app.speech.SherpaSynthesizer
import dev.hondana.app.speech.VoiceSample
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Un archivo de las voces naturales. [sha256]: para saber que ha llegado entero y que es el que toca. */
internal data class VoiceFile(val name: String, val size: Long, val sha256: String)

/** Cómo están las voces naturales en este móvil. */
sealed interface VoicesState {
    /** [missing]: lo que falta por bajar, que es menos si se quedó a medias. */
    data class Absent(val missing: Long) : VoicesState
    data class Downloading(val progress: Float) : VoicesState
    data object Ready : VoicesState
    data class Failed(val message: String) : VoicesState
}

/**
 * Las voces naturales de la lectura en voz alta (Supertonic 3). No van dentro de la app porque ocupan diez veces más que ella: se bajan una
 * vez, de donde las publican sus autores, y desde entonces funcionan sin internet.
 *
 * La descarga sigue aunque se salga de la pantalla, y si se corta continúa por donde iba.
 */
class NaturalVoices internal constructor(
    private val context: Context,
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val files: List<VoiceFile>,
    private val endpoint: String,
    private val retryMs: Long = 3_000,
    /** Lo que se hace al terminar de bajarlas: ponerlas a leer. */
    private val onReady: suspend () -> Unit = {},
    /** No se han podido bajar. Puede que ya no se esté mirando la hoja que lo dice. */
    private val onFailed: (String) -> Unit = {},
) {
    constructor(context: Context, client: OkHttpClient, scope: CoroutineScope, onReady: suspend () -> Unit, onFailed: (String) -> Unit) :
        this(context, client, scope, SUPERTONIC, SUPERTONIC_URL, onReady = onReady, onFailed = onFailed)

    private val home = File(context.filesDir, "voces")
    private val dir = File(home, "supertonic-3")
    private val _state = MutableStateFlow(current())
    val state: StateFlow<VoicesState> = _state.asStateFlow()
    private var job: Job? = null
    private var call: Call? = null
    private val one = Mutex()

    /** Dónde están, o null si no están todas. */
    val folder: File? get() = dir.takeIf { missing() == 0L }

    /** El motor que habla con ellas. */
    internal val synthesizer = LoadedSynthesizer(scope, open = { SherpaSynthesizer(folder ?: throw IOException("Faltan las voces naturales")) })

    /** Para oírlas sin abrir un libro. */
    internal val sample = VoiceSample(context, synthesizer, scope, onFailed = { onFailed(it.userMessage("No han podido sonar")) })

    /** Lo que ocupan todas. */
    val size: Long = files.sumOf { it.size }

    /** ¿Bajarlas ahora gastaría datos? */
    val onMobileData: Boolean get() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    fun download() {
        // Por el estado y no por el trabajo: el de una descarga que acaba de fallar puede estar todavía cerrándose, y no haría caso.
        if (_state.value is VoicesState.Downloading || _state.value == VoicesState.Ready) return
        _state.value = VoicesState.Downloading(progress())
        job = scope.launch {
            // Una que se acaba de cancelar puede estar terminando: dos a la vez escribirían en el mismo archivo.
            runCatchingCancellable { one.withLock { withContext(Dispatchers.IO) { files.forEach { fetch(it) } } } }
                .onSuccess {
                    runCatchingCancellable { onReady() }
                    show(VoicesState.Ready)
                }
                .onFailure {
                    val why = it.userMessage("No se han podido bajar las voces")
                    onFailed(why)
                    show(VoicesState.Failed(why))
                }
        }
    }

    /** Lo ya bajado se queda para seguir por ahí. */
    fun cancel() {
        job?.cancel()
        call?.cancel() // sin esto esperaría a que llegara algo
        synchronized(this) { _state.value = current() }
    }

    fun delete() {
        cancel()
        scope.launch {
            one.withLock { withContext(Dispatchers.IO) { home.deleteRecursively() } }
            _state.value = current()
        }
    }

    /** Cómo va la descarga, salvo que se acabe de cancelar. */
    private suspend fun show(state: VoicesState) {
        val active = coroutineContext.job
        synchronized(this) { if (active.isActive) _state.value = state }
    }

    private fun current() = missing().let { if (it == 0L) VoicesState.Ready else VoicesState.Absent(it) }

    private fun File.part() = File(parentFile, "$name.part")

    private fun missing(): Long = files.sumOf { file ->
        val target = File(dir, file.name)
        if (target.length() == file.size) 0 else file.size - target.part().length().coerceAtMost(file.size - 1)
    }

    private fun progress() = 1f - missing().toFloat() / size

    private suspend fun fetch(file: VoiceFile) {
        val target = File(dir, file.name)
        if (target.length() == file.size) return
        dir.mkdirs()
        val part = target.part()
        var failures = 0
        while (part.length() < file.size) {
            val before = part.length()
            try {
                append(file, part)
                if (part.length() == before) throw IOException("Las voces no llegan: prueba dentro de un rato")
            } catch (e: IOException) {
                // Un corte de la red: se sigue por donde iba. Solo se deja si varias veces seguidas no llega nada.
                failures = if (part.length() > before) 0 else failures + 1
                if (failures >= TRIES) throw e
                delay(retryMs)
            }
        }
        if (part.length() != file.size || sha256(part) != file.sha256) {
            part.delete()
            throw IOException("Las voces han llegado dañadas: prueba otra vez")
        }
        if (!part.renameTo(target)) throw IOException("No se han podido guardar las voces")
    }

    private suspend fun append(file: VoiceFile, part: File) {
        val have = part.length()
        val request = Request.Builder().url("$endpoint/${file.name}").apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        client.newCall(request).also { call = it }.execute().use { response ->
            if (!response.isSuccessful) throw IOException("El servidor de las voces no las da (HTTP ${response.code})")
            // Sin 206 el servidor la manda entera otra vez.
            FileOutputStream(part, response.code == HTTP_PARTIAL).use { out ->
                val input = response.body.byteStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    coroutineContext.ensureActive()
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    show(VoicesState.Downloading(progress()))
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                sha.update(buffer, 0, read)
            }
        }
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TRIES = 4
        const val HTTP_PARTIAL = 206

        /** Una versión concreta: lo que se baja es siempre lo que se ha probado. */
        const val SUPERTONIC_URL =
            "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4"
        val SUPERTONIC = listOf(
            VoiceFile("tts.json", 8_253, "42078d3aef1cd43ab43021f3c54f47d2d75ceb4e75f627f118890128b06a0d09"),
            VoiceFile("unicode_indexer.bin", 262_144, "8402ca48e5189a8950138580b0fff64db6f072f24ac07cd54ba8b2fbb9883b30"),
            VoiceFile("voice.bin", 517_168, "67d5209b0ee8ce6c74105ffbe12fe6a7628aea3b4ba2fcb308a4a67938a93ce8"),
            VoiceFile("duration_predictor.int8.onnx", 3_700_147, "c3eb91414d5ff8a7a239b7fe9e34e7e2bf8a8140d8375ffb14718b1c639325db"),
            VoiceFile("vocoder.int8.onnx", 25_991_073, "e923d60f53f95eb1ce235f1dc33ec56d9c057823c96fa6f8acf98f32b0da6152"),
            VoiceFile("text_encoder.int8.onnx", 36_416_150, "c7befd5ea8c3119769e8a6c1486c4edc6a3bc8365c67621c881bbb774b9902ff"),
            VoiceFile("vector_estimator.int8.onnx", 78_400_833, "20cd86fa5c6effedfda0e7cffe5b0569ca401c440a0c3a1d72bf39286c0db3fd"),
        )
    }
}

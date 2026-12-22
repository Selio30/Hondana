package dev.hondana.app.data

import dev.hondana.core.database.DownloadQueueDao
import dev.hondana.core.database.PendingDownload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Baja lo que hay en la cola hasta vaciarla, varios capítulos a la vez. Lo que se interrumpe se queda en la
 * cola: se puede parar en cualquier momento y seguir después.
 *
 * Si un capítulo falla varias veces se pregunta al servidor ([isServerDown]): si está caído, los suyos no se dan
 * por fallidos sino que esperan a la próxima vez; si responde, es cosa de ese capítulo y se sigue con los demás.
 */
class DownloadRunner(
    private val queue: DownloadQueueDao,
    private val maxConcurrent: suspend () -> Int,
    private val isPaused: suspend () -> Boolean = { false },
    private val isServerDown: suspend (sourceId: String) -> Boolean = { false },
    private val retryDelayMs: Long = 5_000,
    private val download: suspend (chapterId: Long, onProgress: (Float) -> Unit) -> Unit,
) {
    enum class Result {
        DONE,

        /** Quedan capítulos de un servidor que no responde. */
        RETRY_LATER,
    }

    /** Lo que lleva esta tanda. [progress]: de 0 a 1, por id, de los capítulos que se están bajando. */
    data class State(val progress: Map<Long, Float> = emptyMap(), val done: Int = 0, val failed: Int = 0)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Hay una tanda en marcha: recogerá sola lo que se añada a la cola. */
    @Volatile
    var active = false
        private set

    private val oneAtATime = Mutex()
    private val running = ConcurrentHashMap<Long, Job>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Avisa de que la cola ha cambiado. */
    fun wake() {
        wake.trySend(Unit)
    }

    /** Deja de bajar un capítulo. Quitarlo antes de la cola, o volvería a empezar. */
    suspend fun cancel(chapterId: Long) {
        running[chapterId]?.cancelAndJoin()
    }

    suspend fun cancelAll() = running.keys.toList().forEach { cancel(it) }

    suspend fun run(): Result = oneAtATime.withLock {
        _state.value = State()
        val unreachable = ConcurrentHashMap.newKeySet<String>()
        active = true
        try {
            coroutineScope {
                while (!isPaused()) {
                    val next = queue.pending().firstOrNull { !running.containsKey(it.chapterId) && it.sourceId !in unreachable }
                    if (next != null && running.size < maxConcurrent().coerceAtLeast(1)) {
                        start(next, unreachable)
                    } else if (running.isNotEmpty()) {
                        // Hasta que acabe alguno, cambie la cola o se toque el límite en Ajustes.
                        withTimeoutOrNull(RECHECK_MS) { wake.receive() }
                    } else {
                        // Se mira otra vez ya sin estar activo: lo que se añada desde aquí arranca su propia tanda.
                        active = false
                        val left = queue.pending()
                        if (left.all { it.sourceId in unreachable }) {
                            return@coroutineScope if (left.isEmpty()) Result.DONE else Result.RETRY_LATER
                        }
                        active = true
                    }
                }
                running.values.forEach { it.cancel() }
                Result.DONE
            }
        } finally {
            active = false
            _state.update { it.copy(progress = emptyMap()) }
        }
    }

    private fun CoroutineScope.start(item: PendingDownload, unreachable: MutableSet<String>) {
        val id = item.chapterId
        val job = launch(start = CoroutineStart.LAZY) {
            for (attempt in 1..MAX_ATTEMPTS) {
                try {
                    report(id, 0f)
                    download(id) { report(id, it) }
                    queue.remove(id)
                    _state.update { it.copy(done = it.done + 1) }
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    when {
                        attempt < MAX_ATTEMPTS -> delay(retryDelayMs * attempt)
                        isServerDown(item.sourceId) -> unreachable += item.sourceId
                        else -> {
                            queue.setError(id, e.userMessage("No se pudo descargar"))
                            _state.update { it.copy(failed = it.failed + 1) }
                        }
                    }
                }
            }
        }
        running[id] = job
        job.invokeOnCompletion {
            running.remove(id)
            _state.update { it.copy(progress = it.progress - id) }
            wake()
        }
        job.start()
    }

    private fun report(chapterId: Long, progress: Float) = _state.update { it.copy(progress = it.progress + (chapterId to progress)) }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val RECHECK_MS = 2_000L
    }
}

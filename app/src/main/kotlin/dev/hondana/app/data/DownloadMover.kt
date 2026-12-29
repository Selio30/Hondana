package dev.hondana.app.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import java.io.File
import java.io.IOException

/**
 * Pasa a la carpeta «Hondana» lo que se descargó antes de tenerla. Cada capítulo se copia, se compara y solo entonces se
 * empieza a leer de la copia. Lo antiguo se borra la próxima vez que se abra la app ([start]), después de compararlo otra
 * vez: así no desaparece nada que un lector tenga abierto, y si algo se corta por el camino se sigue leyendo de donde estaba.
 */
class DownloadMover(
    private val db: HondanaDatabase,
    private val folder: HondanaFolder,
    private val files: ChapterDownloader,
    private val freeBytes: () -> Long = { folder.root.usableSpace },
    private val enqueue: () -> Unit,
) {
    /** Capítulos pasados de [total] (0: no se está pasando nada). [missingBytes]: espacio que falta para poder empezar. */
    data class State(val done: Int = 0, val total: Int = 0, val missingBytes: Long = 0)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Al abrir la app y al dar el permiso. */
    suspend fun start() = withContext(Dispatchers.IO) {
        if (!folder.allowed) return@withContext
        // Se enseña desde el principio lo que falta, aunque Android tarde en ponerse a ello.
        if (_state.value.total == 0) _state.value = State(total = pending().size)
        folder.prepare()
        files.relink()
        files.deleteOldCopies()
        deleteMoved()
        if (pending().isNotEmpty()) enqueue() else _state.value = State()
    }

    private suspend fun pending() = db.chapterDao().downloaded().filter { File(it.downloadedPath!!).startsWith(folder.privateDownloads) }

    suspend fun run() = withContext(Dispatchers.IO) {
        val pending = pending()
        if (!folder.allowed || pending.isEmpty()) return@withContext
        // Si Android lo había cortado, se sigue contando desde donde iba.
        val total = maxOf(_state.value.total, pending.size)
        _state.value = State(total - pending.size, total)
        val missing = pending.sumOf { size(File(it.downloadedPath!!)) } + MARGIN_BYTES - freeBytes()
        if (missing > 0) {
            _state.update { it.copy(missingBytes = missing) }
            return@withContext
        }
        try {
            val atOnce = Semaphore(PARALLEL)
            for ((seriesId, chapters) in pending.groupBy { it.seriesId }) {
                val series = db.seriesDao().get(seriesId) ?: continue
                val targets = files.targets(series)
                coroutineScope {
                    chapters.forEach { chapter ->
                        launch {
                            atOnce.withPermit {
                                // Uno que falle se queda donde estaba, y se vuelve a intentar la próxima vez.
                                runCatchingCancellable { targets[chapter.remoteId]?.let { move(chapter, it) } }
                                _state.update { it.copy(done = it.done + 1) }
                            }
                        }
                    }
                }
            }
        } finally {
            if (isActive) _state.value = State() // si no, lo ha cortado Android: no ha terminado, y sigue solo en un rato
        }
    }

    private suspend fun move(chapter: ChapterEntity, target: File) {
        val path = chapter.downloadedPath!!
        val from = File(path)
        if (!from.exists()) {
            db.chapterDao().moveDownload(chapter.id, path, null)
            return
        }
        val tmp = files.partial(target)
        tmp.deleteRecursively()
        copy(from, tmp)
        if (!sameFiles(from, tmp)) {
            files.delete(tmp)
            throw IOException("La copia de «${chapter.title}» no es igual")
        }
        target.deleteRecursively()
        if (!tmp.renameTo(target)) throw IOException("No se pudo guardar «${chapter.title}»")
        if (db.chapterDao().moveDownload(chapter.id, path, target.path) == 0) files.delete(target) // lo han borrado mientras se copiaba
    }

    private suspend fun copy(from: File, to: File) = coroutineScope {
        if (from.isDirectory) {
            to.mkdirs()
            from.listFiles().orEmpty().filter { it.isFile }.forEach {
                ensureActive()
                it.copyTo(File(to, it.name))
            }
        } else {
            to.parentFile?.mkdirs()
            from.copyTo(to, overwrite = true)
        }
    }

    /** Borra de la carpeta privada lo que ya está en la compartida. Si la copia no fuera igual, se vuelve a lo de antes. */
    private suspend fun deleteMoved() {
        if (!folder.privateDownloads.isDirectory) return
        val series = db.seriesDao().all().associateBy { it.id }
        for (chapter in db.chapterDao().downloaded()) {
            val now = File(chapter.downloadedPath!!)
            if (!now.startsWith(folder.sharedDownloads)) continue
            val before = places(series[chapter.seriesId]?.remoteId ?: continue, chapter, now).firstOrNull { it.exists() } ?: continue
            if (sameFiles(before, now)) files.delete(before) else db.chapterDao().moveDownload(chapter.id, chapter.downloadedPath!!, before.path)
        }
        if (pending().isEmpty()) files.deleteLeftovers()
    }

    /** Dónde podía estar en la carpeta privada: hasta la 0.9.1 las carpetas eran los ids del servidor; después, los nombres. */
    private fun places(seriesRemoteId: String, chapter: ChapterEntity, now: File): List<File> {
        val byId = listOf(chapter.sourceId, seriesRemoteId, chapter.remoteId).fold(folder.privateDownloads) { dir, id -> File(dir, DownloadRepository.safe(id)) }
        return listOf(if (now.isDirectory) byId else File(byId, "book.epub"), File(folder.privateDownloads, now.relativeTo(folder.sharedDownloads).path))
    }

    private companion object {
        const val PARALLEL = 4
        const val MARGIN_BYTES = 1024L * 1024 * 1024

        fun size(file: File): Long = file.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

        /** Los mismos archivos y del mismo tamaño. De un EPUB no cuenta el nombre, que cambia al pasarlo. */
        fun sameFiles(a: File, b: File): Boolean =
            if (a.isDirectory) b.isDirectory && lengths(a) == lengths(b) else b.isFile && a.length() == b.length()

        fun lengths(dir: File) = dir.listFiles().orEmpty().filter { it.isFile }.associate { it.name to it.length() }
    }
}

/** Android puede cortarlo a los diez minutos: vuelve a empezar solo y sigue por donde iba. */
class MoveDownloadsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    override suspend fun doWork(): Result {
        get<DownloadMover>().run()
        return Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            WorkManager.getInstance(context)
                .enqueueUniqueWork("move-downloads", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<MoveDownloadsWorker>().build())
        }
    }
}

package dev.hondana.app.data

import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SyncQueueEntity
import dev.hondana.core.database.isDetached
import dev.hondana.core.model.ReadingProgress
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.source.api.SourceAuthException

/**
 * Envía lo leído, que espera en una cola: primero al servidor, después a MyAnimeList, AniList y MangaUpdates, y al final al registro del homelab.
 *
 * Lo que no se puede enviar se queda en la cola y no estorba a lo demás: un servidor apagado, uno quitado de Ajustes o un servicio en el
 * que se ha cerrado la sesión. Solo se tira lo que el servidor lleva días rechazando (un capítulo que ya no existe).
 */
class ProgressSync(
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val tracks: TrackRepository,
    private val registry: Registry? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val queue get() = db.syncQueueDao()

    /** Devuelve false si algo ha fallado y conviene volver a intentarlo dentro de un rato. */
    suspend fun send(): Boolean {
        val (server, trackers) = queue.pending(limit = Int.MAX_VALUE).partition { it.target == ProgressRepository.TARGET_SERVER }
        return sendToServers(server) and sendToTrackers(trackers) and (registry?.send() ?: true)
    }

    private suspend fun sendToServers(items: List<SyncQueueEntity>): Boolean {
        var ok = true
        val down = HashSet<String>()
        val alive = HashSet<String>()
        for (item in items) {
            val chapter = db.chapterDao().get(item.chapterId)
            val series = chapter?.let { db.seriesDao().get(it.seriesId) }
            if (chapter == null || !chapter.onServer || series == null || series.sourceId == LocalLibrary.SOURCE_ID) {
                queue.remove(item.id) // ya no existe, aquí o en el servidor, o es un archivo del móvil
                continue
            }
            if (series.sourceId in down) continue
            val source = sources.await(series.sourceId) ?: continue // quitado de Ajustes: se enviará si vuelve
            if (chapter.isDetached) continue // se enviará cuando se sepa cuál es en el servidor de ahora
            runCatchingCancellable {
                sources.awaitSame(series)
                val model = chapter.toModel(series)
                source.updateProgress(model, ReadingProgress(model.key, item.page, item.completed))
            }
                .onSuccess { queue.remove(item.id) }
                .onFailure { e ->
                    ok = false
                    // Con el certificado caducado, o si contesta por él otro, tampoco está: solo rechaza el capítulo si responde a lo demás.
                    if (e.isServerDown() || e is SourceAuthException || e is OtherServerException || series.sourceId !in alive && source.ping().isFailure) {
                        down += series.sourceId
                    } else {
                        alive += series.sourceId
                        rejected(item)
                    }
                }
        }
        return ok
    }

    /** Los servicios de seguimiento guardan el progreso por serie: se envía una vez por serie, no por capítulo. */
    private suspend fun sendToTrackers(items: List<SyncQueueEntity>): Boolean {
        var ok = true
        for ((tracker, changes) in items.groupBy { it.target }) {
            var down = false
            for ((seriesId, group) in changes.groupBy { db.chapterDao().get(it.chapterId)?.seriesId }) {
                if (seriesId == null || !tracks.isLinked(tracker, seriesId)) {
                    group.forEach { queue.remove(it.id) } // no está vinculada: no hay a quién enviar
                    continue
                }
                if (down || !tracks.isLoggedIn(tracker)) continue // sin sesión se queda esperando a que se vuelva a entrar
                runCatchingCancellable { tracks.sync(tracker, seriesId) }
                    .onSuccess { group.forEach { queue.remove(it.id) } }
                    .onFailure { e ->
                        ok = false
                        if (e.isServerDown()) down = true else group.forEach { rejected(it) }
                    }
            }
        }
        return ok
    }

    /** El servidor contesta, pero no lo quiere. Puede ser cosa de un momento: solo se tira si lleva días así. */
    private suspend fun rejected(item: SyncQueueEntity) {
        if (item.attempts >= MIN_ATTEMPTS && now() - item.createdAtEpochMs > GIVE_UP_MS) queue.remove(item.id) else queue.markAttempt(item.id)
    }

    private companion object {
        const val MIN_ATTEMPTS = 5
        const val GIVE_UP_MS = 3 * 24 * 60 * 60_000L
    }
}

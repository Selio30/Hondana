package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.advancedBy
import dev.hondana.tracker.mal.MalTracker
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/**
 * Vincula series con su entrada de MyAnimeList y le envía el progreso.
 *
 * Regla de oro: MAL solo avanza. Se compara lo leído en local con lo que dice MAL y se envía el
 * máximo; nunca se baja el número de capítulos o volúmenes aunque en local se desmarque algo.
 */
class TrackRepository(private val db: HondanaDatabase, private val mal: MalTracker) {

    suspend fun isLoggedIn(): Boolean = mal.isLoggedIn()

    fun observeLink(seriesId: Long): Flow<TrackLinkEntity?> = db.trackLinkDao().observe(seriesId, MAL)

    suspend fun search(query: String): List<TrackSearchResult> = mal.search(query)

    /** Ficha de MAL de un id concreto, para proponerlo como sugerencia (p. ej. el enlace de Kavita). */
    suspend fun lookup(remoteId: Long): TrackSearchResult? = runCatchingCancellable { mal.getEntry(remoteId) }.getOrNull()?.let {
        TrackSearchResult(it.remoteId, it.title, null, null, it.totalChapters, it.totalVolumes, null)
    }

    /** Vincula la serie y sube lo que se haya leído en local si va por delante de MAL. */
    suspend fun link(seriesId: Long, remoteId: Long): TrackLinkEntity {
        save(seriesId, mal.getEntry(remoteId))
        return sync(seriesId) ?: requireNotNull(db.trackLinkDao().get(seriesId, MAL))
    }

    suspend fun unlink(seriesId: Long) = db.trackLinkDao().delete(seriesId, MAL)

    /** Trae de MAL el estado actual (por si se cambió desde la web o desde otra app). */
    suspend fun refresh(seriesId: Long): TrackLinkEntity? {
        val link = db.trackLinkDao().get(seriesId, MAL) ?: return null
        return save(seriesId, mal.getEntry(link.remoteId))
    }

    /**
     * Envía el progreso local de la serie. Devuelve el enlace actualizado, o null si la serie no
     * está vinculada. Si MAL ya va igual o por delante no se envía nada, solo se refresca el enlace.
     */
    suspend fun sync(seriesId: Long): TrackLinkEntity? {
        val link = db.trackLinkDao().get(seriesId, MAL) ?: return null
        val remote = mal.getEntry(link.remoteId)
        val read = TrackProgress.from(db.chapterDao().forSeries(seriesId))
        val updated = remote.advancedBy(read.chapters, read.volumes, today())?.let { mal.update(it, force = true) }
        return save(seriesId, updated ?: remote)
    }

    suspend fun setStatus(seriesId: Long, status: TrackStatus) = edit(seriesId) { entry ->
        entry.copy(
            status = status,
            startDate = entry.startDate ?: today().takeIf { status == TrackStatus.READING },
            finishDate = entry.finishDate ?: today().takeIf { status == TrackStatus.COMPLETED },
        )
    }

    suspend fun setScore(seriesId: Long, score: Int) = edit(seriesId) { it.copy(score = score.coerceIn(0, 10)) }

    private suspend fun edit(seriesId: Long, transform: (TrackEntry) -> TrackEntry): TrackLinkEntity? {
        val link = db.trackLinkDao().get(seriesId, MAL) ?: return null
        var entry = mal.getEntry(link.remoteId)
        // Si aún no está en la lista, se añade como "leyendo" para poder puntuarla.
        if (entry.status == TrackStatus.NOT_IN_LIST) entry = entry.copy(status = TrackStatus.READING)
        return save(seriesId, mal.update(transform(entry), force = true))
    }

    private suspend fun save(seriesId: Long, entry: TrackEntry): TrackLinkEntity {
        val link = TrackLinkEntity(
            seriesId = seriesId,
            tracker = MAL,
            remoteId = entry.remoteId,
            status = entry.status.name,
            chaptersRead = entry.chaptersRead,
            volumesRead = entry.volumesRead,
            score = entry.score,
            lastSyncedEpochMs = System.currentTimeMillis(),
            title = entry.title,
            totalChapters = entry.totalChapters,
            totalVolumes = entry.totalVolumes,
        )
        db.trackLinkDao().upsert(link)
        return link
    }

    companion object {
        const val MAL = "mal"
        private fun today(): String = LocalDate.now().toString()
    }
}

fun TrackLinkEntity.trackStatus(): TrackStatus =
    TrackStatus.entries.firstOrNull { it.name == status } ?: TrackStatus.NOT_IN_LIST

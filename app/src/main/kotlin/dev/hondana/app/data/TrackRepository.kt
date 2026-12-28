package dev.hondana.app.data

import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackSearchResult
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.Tracker
import dev.hondana.tracker.api.advancedBy
import dev.hondana.tracker.api.at
import dev.hondana.tracker.api.with
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import kotlinx.coroutines.flow.map

/**
 * Vincula series con su entrada en los trackers (MyAnimeList, AniList y MangaUpdates) y les envía el progreso.
 *
 * Regla de oro: el tracker solo avanza. Se compara lo leído en local con lo que dice el tracker y se
 * envía el máximo; nunca se baja el número de capítulos o volúmenes aunque en local se desmarque algo.
 *
 * Lo que diga cada tracker pasa también al seguimiento propio: ver [TrackAdoption].
 */
class TrackRepository(private val db: HondanaDatabase, trackers: List<Tracker>, private val adoption: TrackAdoption? = null) {

    private val byId = trackers.associateBy { it.id }

    /** Trackers disponibles, en el orden en que se muestran. */
    val all: List<Tracker> = trackers

    fun tracker(id: String): Tracker = requireNotNull(byId[id]) { "Tracker desconocido: $id" }

    fun nameOf(id: String): String = byId[id]?.name ?: id

    /** Ids de los trackers con sesión iniciada. */
    suspend fun loggedIn(): List<String> = all.filter { it.isLoggedIn() }.map { it.id }

    suspend fun isLoggedIn(id: String): Boolean = byId[id]?.isLoggedIn() == true

    suspend fun isLinked(tracker: String, seriesId: Long): Boolean = db.trackLinkDao().get(seriesId, tracker) != null

    fun observeLink(seriesId: Long, tracker: String): Flow<TrackLinkEntity?> = db.trackLinkDao().observe(seriesId, tracker)

    /** Los vínculos de una serie: tracker → enlace. */
    fun observeLinks(seriesId: Long): Flow<Map<String, TrackLinkEntity>> = db.trackLinkDao().observe(seriesId).map { links -> links.associateBy { it.tracker } }

    suspend fun search(tracker: String, query: String): List<TrackSearchResult> = tracker(tracker).search(query)

    /** Ficha de un id concreto, para proponerlo como sugerencia (p. ej. el enlace de Kavita). */
    suspend fun lookup(tracker: String, remoteId: Long): TrackSearchResult? =
        runCatchingCancellable { tracker(tracker).find(remoteId) }.getOrNull()

    /** Vincula la serie y sube lo que se haya leído en local si va por delante del tracker. */
    suspend fun link(tracker: String, seriesId: Long, remoteId: Long): TrackLinkEntity =
        push(tracker, seriesId, tracker(tracker).entry(remoteId), linking = true)

    suspend fun unlink(tracker: String, seriesId: Long) = db.trackLinkDao().delete(seriesId, tracker)

    /** Trae el estado actual (por si se cambió desde la web o desde otra app). */
    suspend fun refresh(tracker: String, seriesId: Long): TrackLinkEntity? {
        val link = db.trackLinkDao().get(seriesId, tracker) ?: return null
        return save(tracker, seriesId, tracker(tracker).entry(link.remoteId))
    }

    /**
     * Mira las vinculadas de las que el seguimiento propio aún no ha cogido nada: las que ya lo estaban al actualizar la app, o las que aún
     * no tenían capítulos. Las que fallen se quedan para la próxima vez.
     */
    suspend fun adoptPending() {
        for ((id, links) in db.trackLinkDao().all().filterNot { it.adopted }.groupBy { it.tracker }) {
            if (!isLoggedIn(id)) continue
            for (link in links) {
                if (db.chapterDao().unsorted(link.seriesId).isEmpty()) continue
                if (runCatchingCancellable { refresh(id, link.seriesId) }.exceptionOrNull()?.isServerDown() == true) break
            }
        }
    }

    /**
     * Envía el progreso local de la serie a un tracker. Devuelve el enlace actualizado, o null si la
     * serie no está vinculada. Si el tracker ya va igual o por delante no se envía nada.
     */
    suspend fun sync(tracker: String, seriesId: Long): TrackLinkEntity? {
        val link = db.trackLinkDao().get(seriesId, tracker) ?: return null
        return push(tracker, seriesId, tracker(tracker).entry(link.remoteId))
    }

    /** Guarda el enlace y, si lo leído en local va por delante de [remote], lo envía. */
    private suspend fun push(tracker: String, seriesId: Long, remote: TrackEntry, linking: Boolean = false): TrackLinkEntity {
        val chapters = db.chapterDao().forSeries(seriesId)
        val read = TrackProgress.from(chapters)
        val ended = db.seriesDao().get(seriesId)?.let { OwnTracking.isFinished(it, chapters, db.trackLinkDao().forSeries(seriesId)) } == true
        // Se guarda antes de enviar: si el envío falla, la serie ya queda vinculada y se reintenta.
        val link = save(tracker, seriesId, remote)
        val ahead = remote.advancedBy(read.chapters, read.volumes, today(), linking, ended) ?: return link
        return save(tracker, seriesId, tracker(tracker).update(ahead, force = true))
    }

    suspend fun setStatus(tracker: String, seriesId: Long, status: TrackStatus) = edit(tracker, seriesId) { it.with(status, today()) }

    /**
     * Corrige por dónde se va, también hacia atrás, en todos los trackers en los que esté la serie. Lo que sea null no cambia.
     * Si alguno falla, los demás quedan corregidos y se lanza [TrackersFailedException].
     */
    suspend fun setProgress(seriesId: Long, chapters: Int?, volumes: Int?) {
        val errors = loggedIn().mapNotNull { id ->
            runCatchingCancellable { edit(id, seriesId) { it.at(chapters ?: it.chaptersRead, volumes ?: it.volumesRead, today()) } }
                .exceptionOrNull()?.let { nameOf(id) to it }
        }
        if (errors.isNotEmpty()) throw TrackersFailedException(errors.map { it.first }, errors.first().second)
    }

    suspend fun setScore(tracker: String, seriesId: Long, score: Int) = edit(tracker, seriesId) { it.copy(score = score.coerceIn(0, 10)) }

    private suspend fun edit(tracker: String, seriesId: Long, transform: (TrackEntry) -> TrackEntry): TrackLinkEntity? {
        val link = db.trackLinkDao().get(seriesId, tracker) ?: return null
        val t = tracker(tracker)
        val entry = transform(t.entry(link.remoteId))
        // Si aún no está en la lista, se añade como "leyendo" para poder puntuarla.
        return save(tracker, seriesId, t.update(if (entry.status == TrackStatus.NOT_IN_LIST) entry.copy(status = TrackStatus.READING) else entry, force = true))
    }

    private suspend fun save(tracker: String, seriesId: Long, entry: TrackEntry): TrackLinkEntity {
        val before = db.trackLinkDao().get(seriesId, tracker)?.takeIf { it.adopted && it.remoteId == entry.remoteId }
        val adopted = adoption?.adopt(seriesId, tracker, entry, before) ?: false
        val link = TrackLinkEntity(
            seriesId = seriesId,
            tracker = tracker,
            remoteId = entry.remoteId,
            status = entry.status.name,
            chaptersRead = entry.chaptersRead,
            volumesRead = entry.volumesRead,
            score = entry.score,
            lastSyncedEpochMs = System.currentTimeMillis(),
            title = entry.title,
            totalChapters = entry.totalChapters,
            totalVolumes = entry.totalVolumes,
            adopted = adopted,
        )
        db.trackLinkDao().upsert(link)
        return link
    }

    private suspend fun Tracker.entry(remoteId: Long): TrackEntry =
        getEntry(remoteId) ?: throw java.io.IOException("$name no encuentra la entrada #$remoteId")

    companion object {
        const val MAL = "mal"
        const val ANILIST = "anilist"
        const val MANGAUPDATES = "mangaupdates"
        private fun today(): String = LocalDate.now().toString()
    }
}

/** No se pudo cambiar en estos servicios. */
class TrackersFailedException(val names: List<String>, cause: Throwable) : java.io.IOException(cause.message, cause)

fun TrackLinkEntity.trackStatus(): TrackStatus =
    TrackStatus.entries.firstOrNull { it.name == status } ?: TrackStatus.NOT_IN_LIST

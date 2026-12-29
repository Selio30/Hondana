package dev.hondana.tracker.api

/** Contrato común de servicios de seguimiento (MyAnimeList, AniList, MangaUpdates…). */
interface Tracker {
    val id: String
    val name: String

    suspend fun isLoggedIn(): Boolean

    suspend fun search(query: String): List<TrackSearchResult>

    suspend fun getEntry(remoteId: Long): TrackEntry?

    /** La obra que tiene ese id, para enseñarla antes de vincularla. */
    suspend fun find(remoteId: Long): TrackSearchResult? =
        getEntry(remoteId)?.let { TrackSearchResult(it.remoteId, it.title, null, null, it.totalChapters, it.totalVolumes, null) }

    /** Actualiza la entrada. Las implementaciones nunca deben reducir el progreso salvo que [force]. */
    suspend fun update(entry: TrackEntry, force: Boolean = false): TrackEntry

    suspend fun logout()
}

data class TrackSearchResult(
    val remoteId: Long,
    val title: String,
    val mediaType: String?,
    val coverUrl: String?,
    val totalChapters: Int?,
    val totalVolumes: Int?,
    val startYear: Int?,
)

data class TrackEntry(
    val remoteId: Long,
    val title: String,
    val status: TrackStatus,
    val chaptersRead: Int,
    val volumesRead: Int,
    val score: Int,
    val totalChapters: Int?,
    val totalVolumes: Int?,
    val startDate: String? = null,
    val finishDate: String? = null,
    /** Nota tal como la guarda el servicio, si es más fina que [score] (AniList: de 0 a 100). */
    val exactScore: Int? = null,
    /** Se está releyendo: los capítulos leídos son los de esta vuelta, y no se tocan solos. */
    val rereading: Boolean = false,
)

enum class TrackStatus { READING, COMPLETED, ON_HOLD, DROPPED, PLAN_TO_READ, NOT_IN_LIST }

/** Aún no se ha empezado: si se lee algo ahora, la fecha de inicio es la de hoy. */
private val TrackEntry.unread
    get() = status == TrackStatus.PLAN_TO_READ || status == TrackStatus.NOT_IN_LIST || chaptersRead == 0 && volumesRead == 0

/**
 * Regla de sincronización: el tracker solo avanza.
 * Devuelve la entrada a enviar, o null si no hay nada que actualizar.
 *
 * [linking]: se acaba de vincular, así que lo leído puede ser de hace años. No se sabe cuándo se empezó ni cuándo se acabó: mejor sin
 * fecha que con la de hoy.
 * [ended]: la obra ha terminado y está leída entera. Si el servicio dice unos pocos capítulos más, es que cuenta los extras: se apuntan
 * todos, que es como él la da por completada. Si dice muchos más, manda él.
 *
 * Por tomos solo se completa con los leídos aquí ([volumesRead]): MangaUpdates apunta uno en cuanto se avanza de capítulo.
 *
 * Si se dio por completada en un capítulo y se lee otro de después, es que no lo estaba: vuelve a «leyendo». Tampoco si el servicio sabe
 * de cuántos es.
 */
fun TrackEntry.advancedBy(chaptersRead: Int, volumesRead: Int, today: String, linking: Boolean = false, ended: Boolean = false): TrackEntry? {
    if (rereading) return null
    val withExtras = totalChapters?.takeIf { ended && nearly(maxOf(this.chaptersRead, chaptersRead), it) }
    val newChapters = maxOf(this.chaptersRead, chaptersRead, withExtras ?: 0)
    val newVolumes = maxOf(this.volumesRead, volumesRead)
    if (newChapters == this.chaptersRead && newVolumes == this.volumesRead) return null
    val undated = linking && (newChapters > 1 || newVolumes > 1)

    val finished = ended && totalChapters == null || (totalChapters != null && totalChapters > 0 && newChapters >= totalChapters) ||
        (totalVolumes != null && totalVolumes > 0 && volumesRead >= totalVolumes)

    val resumed = status == TrackStatus.COMPLETED && totalChapters == null && !finished && this.chaptersRead in 1 until newChapters

    val newStatus = when {
        finished -> TrackStatus.COMPLETED
        resumed -> TrackStatus.READING
        status == TrackStatus.PLAN_TO_READ || status == TrackStatus.NOT_IN_LIST || status == TrackStatus.ON_HOLD ->
            TrackStatus.READING
        else -> status
    }
    return copy(
        chaptersRead = newChapters,
        volumesRead = newVolumes,
        status = newStatus,
        startDate = startDate ?: today.takeIf { unread && !undated },
        finishDate = if (newStatus == TrackStatus.COMPLETED) finishDate ?: today.takeUnless { undated } else finishDate.takeUnless { resumed },
    )
}

/** ¿Es [last] casi el final de una obra de [total] capítulos? */
fun nearly(last: Int, total: Int): Boolean = last >= total * NEARLY_ALL

private const val NEARLY_ALL = 0.9

/** La entrada con otro estado, elegido a mano. Solo se le pone la fecha de hoy si de verdad empieza o termina ahora. */
fun TrackEntry.with(status: TrackStatus, today: String): TrackEntry = copy(
    status = status,
    startDate = startDate ?: today.takeIf { status == TrackStatus.READING && unread },
    finishDate = finishDate ?: today.takeIf { status == TrackStatus.COMPLETED },
    rereading = false,
)

/**
 * La entrada con el progreso que se le diga, aunque sea menor. Si estaba completada y ya no llega al final, vuelve a «leyendo»;
 * si estaba pendiente y ya se ha empezado, también.
 */
fun TrackEntry.at(chaptersRead: Int, volumesRead: Int, today: String): TrackEntry {
    val begun = chaptersRead > 0 || volumesRead > 0
    val short = if ((totalChapters ?: 0) > 0) chaptersRead < totalChapters!! else volumesRead < (totalVolumes ?: 0)
    val reading = status == TrackStatus.COMPLETED && short || status == TrackStatus.PLAN_TO_READ && begun
    return copy(
        chaptersRead = chaptersRead,
        volumesRead = volumesRead,
        status = if (reading) TrackStatus.READING else status,
        startDate = startDate ?: today.takeIf { unread && begun && chaptersRead <= 1 && volumesRead <= 1 },
        finishDate = finishDate.takeUnless { reading },
    )
}

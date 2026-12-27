package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.ReadingStatus
import dev.hondana.tracker.api.TrackEntry
import dev.hondana.tracker.api.TrackStatus

/**
 * Lo que dice un servicio vinculado pasa al seguimiento propio: por dónde se va, estado, nota y fechas.
 *
 * La primera vez se coge todo. Después, solo lo que haya cambiado allí desde la última vez que se miró: así, lo que se corrija en la fila de
 * Hondana se queda como se ha dejado aunque el servicio siga diciendo otra cosa. Y como con los servicios, lo leído solo avanza.
 */
class TrackAdoption(private val db: HondanaDatabase, private val own: OwnTracking, private val markRead: suspend (List<ChapterEntity>) -> Unit) {

    /** [before]: lo que decía la última vez que se cogió; null si es la primera. Devuelve false si aún no se puede, porque no están los capítulos. */
    suspend fun adopt(seriesId: Long, tracker: String, entry: TrackEntry, before: TrackLinkEntity?): Boolean {
        val chapters = db.chapterDao().forSeries(seriesId)
        val series = db.seriesDao().get(seriesId)
        if (series == null || chapters.isEmpty()) return before != null
        // Al releer, los capítulos son los de esta vuelta.
        if (entry.status == TrackStatus.NOT_IN_LIST || entry.rereading) return true

        val byVolumes = TrackProgress.byVolumes(chapters)
        fun position(read: Int, tomes: Int) = if (!byVolumes) read else tomes.takeUnless { tracker == TrackRepository.MANGAUPDATES && it <= 1 } ?: 0 // el primer tomo lo pone él solo
        val here = TrackProgress.from(chapters).let { if (byVolumes) it.volumes else it.chapters }
        val there = position(entry.chaptersRead, entry.volumesRead)

        // Se ha avanzado allí, y aquí no se ha llegado.
        val advanced = there > here && (before == null || there > position(before.chaptersRead, before.volumesRead))
        val after = merged(series, entry, before, behind = there < here, advanced)
        val missing = if (advanced && after.readingStatus != ReadingStatus.PLAN_TO_READ) TrackProgress.changes(chapters, there).missing else emptyList()
        if (missing.isNotEmpty()) markRead(missing)
        // Después de marcar, que pasa a «Leyendo» lo que esté en pausa. Si con eso se ha terminado la obra, terminada se queda.
        if (after != series || missing.isNotEmpty()) own.adopt(seriesId) { now ->
            val ended = now.readingStatus == ReadingStatus.COMPLETED && series.readingStatus != ReadingStatus.COMPLETED
            now.copy(readingStatus = if (ended) now.readingStatus else after.readingStatus, score = after.score, startedOn = after.startedOn, finishedOn = after.finishedOn ?: now.finishedOn)
        }
        return true
    }

    internal companion object {
        /** [behind]: allí se va por detrás de lo leído aquí. [advanced]: allí se ha avanzado más que aquí. */
        fun merged(series: SeriesEntity, entry: TrackEntry, before: TrackLinkEntity?, behind: Boolean, advanced: Boolean): SeriesEntity {
            val was = before?.trackStatus()
            if (before != null && was == entry.status && before.score == entry.score && before.chaptersRead == entry.chaptersRead && before.volumesRead == entry.volumesRead) return series
            val mine = series.readingStatus
            val theirs = ReadingStatus.entries.firstOrNull { it.name == entry.status.name }
            val status = when {
                // Lo leído aquí ya dice que no está por leer.
                theirs == null || theirs == ReadingStatus.PLAN_TO_READ && behind -> mine
                mine == null -> theirs
                // Una terminada solo se reabre si se ha reabierto allí.
                mine == ReadingStatus.COMPLETED && was != TrackStatus.COMPLETED -> mine
                before == null -> if (behind) mine else theirs
                mine == ReadingStatus.PLAN_TO_READ && advanced -> theirs
                was == entry.status -> mine
                else -> theirs
            }
            return series.copy(
                readingStatus = status,
                score = if (before == null) entry.score.takeIf { it > 0 } ?: series.score else if (before.score != entry.score) entry.score else series.score,
                startedOn = if (status == ReadingStatus.PLAN_TO_READ) series.startedOn else entry.startDate.full() ?: series.startedOn,
                finishedOn = if (status == ReadingStatus.COMPLETED) entry.finishDate.full() ?: series.finishedOn else series.finishedOn,
            )
        }

        /** Los servicios admiten fechas a medias, como «2024-03». */
        private fun String?.full(): String? = takeIf { it != null && FULL_DATE.matches(it) }
        private val FULL_DATE = Regex("""\d{4}-\d{2}-\d{2}""")
    }
}

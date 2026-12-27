package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingStatus
import dev.hondana.tracker.api.TrackStatus
import java.time.LocalDate

/**
 * Seguimiento propio de Hondana: estado, nota y fechas de cada serie, esté o no en MyAnimeList, AniList o MangaUpdates. No necesita
 * cuenta. El estado es el de siempre ([SeriesEntity.readingStatus]): al leer avanza solo, y nunca deshace lo que se haya elegido a mano.
 */
class OwnTracking(
    private val db: HondanaDatabase,
    private val registry: Registry,
    private val scheduler: SyncScheduler,
    private val today: () -> String = { LocalDate.now().toString() },
) {
    /**
     * Se acaban de leer (enteros o en parte) los capítulos [read]. [dated]: se han leído ahora; si se marcan muchos de golpe no se sabe
     * cuándo se leyeron, y mejor sin fecha que con la de hoy.
     */
    suspend fun afterReading(seriesId: Long, read: Set<Long>, dated: Boolean) {
        val chapters = db.chapterDao().unsorted(seriesId)
        val elsewhere = db.trackLinkDao().forSeries(seriesId).any { it.status == TrackStatus.COMPLETED.name }
        val before = db.seriesDao().get(seriesId) ?: return
        if (advance(before, chapters, read, today(), dated, elsewhere) == before) return // al pasar de página casi nunca cambia nada
        db.seriesDao().edit(seriesId) { advance(it, chapters, read, today(), dated, elsewhere) }
    }

    suspend fun setStatus(seriesIds: List<Long>, status: ReadingStatus?) {
        for (id in seriesIds) {
            val chapters = db.chapterDao().unsorted(id)
            db.seriesDao().edit(id) { choose(it, chapters, status, today(), dated = seriesIds.size == 1) }
        }
        changed(seriesIds)
    }

    /** Se ha corregido a mano por dónde se va: una completada a la que ahora le falta algo vuelve a «Leyendo». */
    suspend fun corrected(seriesId: Long) {
        val short = db.chapterDao().unsorted(seriesId).any { !it.isRead }
        db.seriesDao().edit(seriesId) { if (short && it.readingStatus == ReadingStatus.COMPLETED) it.copy(readingStatus = ReadingStatus.READING, finishedOn = null) else it }
        changed(listOf(seriesId))
    }

    suspend fun setScore(seriesId: Long, score: Int) {
        db.seriesDao().edit(seriesId) { it.copy(score = score.coerceIn(0, 10)) }
        changed(listOf(seriesId))
    }

    suspend fun setDates(seriesId: Long, startedOn: String?, finishedOn: String?) {
        db.seriesDao().edit(seriesId) { it.copy(startedOn = startedOn, finishedOn = finishedOn) }
        changed(listOf(seriesId))
    }

    /** Lo que se coge de un servicio: ver [TrackAdoption]. */
    suspend fun adopt(seriesId: Long, change: (SeriesEntity) -> SeriesEntity) {
        val before = db.seriesDao().get(seriesId) ?: return
        if (change(before) == before) return
        db.seriesDao().edit(seriesId, change)
        changed(listOf(seriesId))
    }

    private suspend fun changed(seriesIds: List<Long>) {
        if (registry.mark(seriesIds)) scheduler.schedule()
    }

    companion object {
        /** La obra ha terminado y no falta nada por leer. Estar al día de una que sigue saliendo no cuenta. */
        fun isFinished(series: SeriesEntity, chapters: List<ChapterEntity>): Boolean =
            chapters.isNotEmpty() && chapters.all { it.isRead } &&
                // De un archivo del móvil nadie dice si la obra sigue: lo que hay es lo que hay.
                (series.status == PublicationStatus.COMPLETED || series.status == PublicationStatus.CANCELLED || series.sourceId == LocalLibrary.SOURCE_ID)

        internal fun advance(series: SeriesEntity, chapters: List<ChapterEntity>, read: Set<Long>, today: String, dated: Boolean, completedElsewhere: Boolean): SeriesEntity {
            if (series.readingStatus == ReadingStatus.COMPLETED) return series
            val fresh = series.readingStatus == null || series.readingStatus == ReadingStatus.PLAN_TO_READ
            val first = chapters.none { it.id !in read && (it.isRead || it.lastPageRead > 0) }
            val finished = isFinished(series, chapters)
            return series.copy(
                readingStatus = when {
                    finished -> ReadingStatus.COMPLETED
                    // Ya la da por completada un servicio: «Leyendo» mandaría sobre él, y volvería a salir en la biblioteca.
                    series.readingStatus == null && completedElsewhere -> null
                    fresh || series.readingStatus == ReadingStatus.ON_HOLD -> ReadingStatus.READING
                    else -> series.readingStatus
                },
                startedOn = series.startedOn ?: today.takeIf { dated && fresh && first },
                finishedOn = if (finished) series.finishedOn ?: today.takeIf { dated } else series.finishedOn,
            )
        }

        internal fun choose(series: SeriesEntity, chapters: List<ChapterEntity>, status: ReadingStatus?, today: String, dated: Boolean): SeriesEntity {
            if (status == ReadingStatus.PLAN_TO_READ) return series.copy(readingStatus = status, startedOn = null, finishedOn = null)
            val unread = chapters.none { it.isRead || it.lastPageRead > 0 }
            // Al volver a leerla se conserva cuándo se terminó; si es que no se había terminado, no.
            val undone = series.readingStatus == ReadingStatus.COMPLETED && status != ReadingStatus.COMPLETED && chapters.any { !it.isRead }
            return series.copy(
                readingStatus = status,
                startedOn = series.startedOn ?: today.takeIf { dated && status == ReadingStatus.READING && unread },
                finishedOn = if (undone) null else series.finishedOn ?: today.takeIf { dated && status == ReadingStatus.COMPLETED && series.readingStatus != ReadingStatus.COMPLETED },
            )
        }
    }
}

package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.TrackLinkEntity
import dev.hondana.core.model.PublicationStatus
import dev.hondana.core.model.ReadingStatus
import dev.hondana.tracker.api.TrackStatus
import dev.hondana.tracker.api.nearly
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
        val links = db.trackLinkDao().forSeries(seriesId)
        val before = db.seriesDao().get(seriesId) ?: return
        if (advance(before, chapters, read, today(), dated, links) == before) return // al pasar de página casi nunca cambia nada
        db.seriesDao().edit(seriesId) { advance(it, chapters, read, today(), dated, links) }
    }

    /**
     * Han llegado capítulos a la biblioteca. [before]: los que había. Una completada que se había leído entera deja de estarlo: la obra ya
     * había terminado, pero aquí aún se estaba bajando. Si se dio por completada sin leerlo todo, o ya se terminó en un servicio, se queda.
     */
    suspend fun arrived(seriesId: Long, before: List<ChapterEntity>) {
        if (before.isEmpty() || before.any { !it.isRead } || db.seriesDao().get(seriesId)?.readingStatus != ReadingStatus.COMPLETED) return
        val chapters = db.chapterDao().unsorted(seriesId)
        val known = before.mapTo(HashSet()) { it.id }
        if (chapters.none { it.id !in known && !it.isRead } || db.trackLinkDao().forSeries(seriesId).any { it.covers(chapters) }) return
        db.seriesDao().edit(seriesId) { if (it.readingStatus == ReadingStatus.COMPLETED) it.copy(readingStatus = ReadingStatus.READING, finishedOn = null) else it }
        changed(listOf(seriesId))
    }

    /**
     * La serie se ha actualizado con lo que dice el servidor. [was] y [before]: cómo estaba y los capítulos que había. El registro guarda
     * cuántos son y por dónde va cada uno de los empezados: si algo de eso ha cambiado, se le dice sin esperar a que se lea el siguiente.
     */
    suspend fun refreshed(was: SeriesEntity, before: List<ChapterEntity>) {
        val seriesId = was.id
        arrived(seriesId, before)
        ended(was, before)
        fun started(chapters: List<ChapterEntity>) = chapters.filter { it.isRead || it.lastPageRead > 0 }.associate { it.remoteId to (it.isRead to it.lastPageRead) }
        val now = db.chapterDao().unsorted(seriesId)
        val (was, isNow) = started(before) to started(now)
        if (was != isNow || now.size != before.size && isNow.isNotEmpty()) changed(listOf(seriesId))
    }

    /** El servidor dice ahora que la obra ha terminado, y aquí ya estaba leída entera. Si se sabía antes, manda lo que se haya elegido. */
    private suspend fun ended(was: SeriesEntity, before: List<ChapterEntity>) {
        val series = db.seriesDao().get(was.id) ?: return
        val links = db.trackLinkDao().forSeries(was.id)
        if (series.readingStatus != ReadingStatus.READING || isFinished(was, before, links) || !isFinished(series, db.chapterDao().unsorted(was.id), links)) return
        db.seriesDao().edit(was.id) { if (it.readingStatus == ReadingStatus.READING) it.copy(readingStatus = ReadingStatus.COMPLETED) else it }
        changed(listOf(was.id))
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
        /**
         * La obra ha terminado y no falta nada por leer. Estar al día de una que sigue saliendo no cuenta, ni de una de la que aún faltan
         * capítulos en la biblioteca. Que ha terminado y cuántos son lo dicen el servidor y los servicios ([links]).
         */
        fun isFinished(series: SeriesEntity, chapters: List<ChapterEntity>, links: List<TrackLinkEntity>): Boolean {
            if (chapters.isEmpty() || chapters.any { !it.isRead }) return false
            val volumes = TrackProgress.byVolumes(chapters)
            // El del servicio que menos diga: con llegar a él ya la da por completada.
            val total = links.mapNotNull { it.total(volumes) }.minOrNull()
            // Kavita da por abierta la obra de la que no sabe nada, y los servicios no dicen de cuántos capítulos es hasta que acaba. De un
            // archivo del móvil nadie dice si sigue: lo que hay es lo que hay.
            val ended = series.status == PublicationStatus.COMPLETED || series.status == PublicationStatus.CANCELLED || series.sourceId == LocalLibrary.SOURCE_ID || total != null
            return ended && !(total != null && incomplete(chapters, total, allHere = series.status == PublicationStatus.COMPLETED))
        }

        /**
         * ¿Faltan capítulos de los [total] que dice un servicio? Los hay que cuentan también los extras (207 en Demon Slayer, que acaba en el
         * 205): si se llega casi al final, vale con tener tantos, sueltos incluidos, o con que el servidor diga que están todos ([allHere]).
         */
        private fun incomplete(chapters: List<ChapterEntity>, total: Int, allHere: Boolean): Boolean {
            val last = TrackProgress.last(chapters)
            return last in 1 until total && !(chapters.size >= total && nearly(last, total)) && !(allHere && total - last <= maxOf(1, total * EXTRAS_PERCENT / 100))
        }

        private const val EXTRAS_PERCENT = 3

        private fun TrackLinkEntity.total(volumes: Boolean): Int? = (if (volumes) totalVolumes else totalChapters)?.takeIf { it > 0 }

        /** Allí está completada de verdad: se sabe de cuántos es, no se dice por dónde se iba o ya se había pasado de lo que hay en la biblioteca. */
        private fun TrackLinkEntity.covers(chapters: List<ChapterEntity>): Boolean {
            val volumes = TrackProgress.byVolumes(chapters)
            val read = if (volumes) volumesRead else chaptersRead
            return status == TrackStatus.COMPLETED.name && (total(volumes) != null || read == 0 || read >= TrackProgress.last(chapters))
        }

        internal fun advance(series: SeriesEntity, chapters: List<ChapterEntity>, read: Set<Long>, today: String, dated: Boolean, links: List<TrackLinkEntity>): SeriesEntity {
            if (series.readingStatus == ReadingStatus.COMPLETED) return series
            val fresh = series.readingStatus == null || series.readingStatus == ReadingStatus.PLAN_TO_READ
            val first = chapters.none { it.id !in read && (it.isRead || it.lastPageRead > 0) }
            val finished = isFinished(series, chapters, links)
            return series.copy(
                readingStatus = when {
                    // Ya la da por completada un servicio: «Leyendo» mandaría sobre él, y volvería a salir en la biblioteca.
                    series.readingStatus == null && links.any { it.status == TrackStatus.COMPLETED.name } -> null
                    finished -> ReadingStatus.COMPLETED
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

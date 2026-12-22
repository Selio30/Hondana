package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.RemoteKey

/**
 * Portada del volumen que se está leyendo: en «Seguir leyendo» y en la biblioteca se ve el tomo por el que
 * se va y no siempre el primero. Solo si lo que se lee son volúmenes enteros; en una serie por capítulos
 * se queda la portada de la serie.
 */
class VolumeCovers(private val db: HondanaDatabase, private val sources: SourceManager) {

    /** Recalcula la portada de una serie. Llamar cuando cambian sus capítulos o lo leído. */
    suspend fun refresh(seriesId: Long) {
        val volume = db.chapterDao().forSeries(seriesId).nextToRead()?.takeIf(::isWholeVolume)
        val url = volume?.let { sources.await(it.sourceId)?.volumeCoverUrl(RemoteKey(it.sourceId, it.remoteId)) }
        db.seriesDao().setVolumeCover(seriesId, url)
    }

    suspend fun refreshAll() = db.seriesDao().library().forEach { refresh(it.id) }

    companion object {
        /** Por encima, Kavita guarda los especiales. */
        private const val MAX_VOLUME = 10_000f

        /** Un EPUB o un tomo sin capítulos sueltos (Kavita le pone un número de capítulo negativo). */
        fun isWholeVolume(chapter: ChapterEntity): Boolean {
            val volume = chapter.volume ?: return false
            return volume > 0f && volume < MAX_VOLUME && (chapter.format == ChapterFormat.EPUB || chapter.number < 0f)
        }
    }
}

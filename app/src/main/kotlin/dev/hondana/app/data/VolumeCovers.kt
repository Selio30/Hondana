package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.keepingVersion
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.RemoteKey

/**
 * Portada del volumen que se está leyendo: en «Seguir leyendo» y en la biblioteca se ve el tomo por el que
 * se va y no siempre el primero. Si lo que se lee son volúmenes enteros, la da el servidor; en una serie por
 * capítulos es la del tomo en el que está el capítulo, si se sabe ([VolumeCatalog]). Hasta que se empieza, la de la serie.
 */
class VolumeCovers(private val db: HondanaDatabase, private val sources: SourceManager) {

    /** Recalcula la portada de una serie. Llamar cuando cambian sus capítulos o lo leído. */
    suspend fun refresh(seriesId: Long) {
        val chapters = db.chapterDao().forSeries(seriesId)
        val next = chapters.nextToRead()
        val url = when {
            next != null && isWholeVolume(next) -> sources.await(next.sourceId)?.volumeCoverUrl(RemoteKey(next.sourceId, next.remoteId))
            else -> looseChapter(chapters)?.let { chapter ->
                db.seriesVolumesDao().get(seriesId)?.let(VolumeCatalog::read)?.coverFor(chapter.number, chapters.filter(::isNumbered).maxOf { it.number })
            }
        }
        db.seriesDao().setVolumeCover(seriesId, url.keepingVersion(db.seriesDao().get(seriesId)?.volumeCover))
    }

    suspend fun refreshAll() = db.seriesDao().library().forEach { refresh(it.id) }

    companion object {
        /** Por encima, Kavita guarda los especiales. */
        private const val MAX_VOLUME = 10_000f

        /** También el 0, que suele ser el prólogo. */
        private fun isNumbered(chapter: ChapterEntity) = chapter.format != ChapterFormat.EPUB && chapter.number >= 0f && chapter.number < MAX_VOLUME

        /**
         * Por dónde se va en una serie por capítulos sueltos: el que sigue al más avanzado de los leídos, aunque otro de antes se haya quedado
         * a medias. null si aún no se ha empezado, o si lo que toca es un volumen entero.
         */
        fun looseChapter(chapters: List<ChapterEntity>): ChapterEntity? {
            if (chapters.nextToRead()?.let(::isWholeVolume) != false) return null
            val loose = chapters.filter { isNumbered(it) && it.sourceId != LocalLibrary.SOURCE_ID }
            val last = loose.filter { it.isRead || it.lastPageRead > 0 }.maxByOrNull { it.number } ?: return null
            return if (last.isRead) loose.filter { it.number > last.number }.minByOrNull { it.number } ?: last else last
        }

        /** Un EPUB o un tomo sin capítulos sueltos (Kavita le pone un número de capítulo negativo). */
        fun isWholeVolume(chapter: ChapterEntity): Boolean {
            val volume = chapter.volume ?: return false
            return volume > 0f && volume < MAX_VOLUME && (chapter.format == ChapterFormat.EPUB || chapter.number < 0f)
        }
    }
}

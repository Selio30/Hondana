package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity

/**
 * Traduce los capítulos leídos en local a lo que entiende un tracker como MyAnimeList:
 * número de capítulos y de volúmenes leídos.
 *
 * - Capítulos: el número más alto entre los leídos (MAL no lleva huecos, solo "hasta dónde").
 * - Volúmenes: el más alto cuyos capítulos están todos leídos. En las novelas ligeras de Kavita
 *   cada volumen es un único EPUB, así que equivale a "volúmenes terminados".
 *
 * Los números ≤ 0 o desorbitados se ignoran: Kavita usa números especiales para los volúmenes
 * sin capítulos (capítulo -100000) y para los extras (volumen 100000).
 */
object TrackProgress {

    data class Read(val chapters: Int, val volumes: Int)

    /** Por qué se cuenta una serie: las novelas de Kavita solo tienen volúmenes. */
    fun byVolumes(chapters: List<ChapterEntity>): Boolean = chapters.none { it.number > 0f && it.number < MAX_REAL_NUMBER } && chapters.any { isRealVolume(it.volume) }

    /**
     * Lo que hay que cambiar para que lo leído llegue justo hasta [upTo]: los capítulos (o volúmenes) que faltan por marcar y los
     * que sobran. Las partes de un capítulo (305.1, 305.2) van con él, y el prólogo (0) con el primero.
     */
    fun changes(chapters: List<ChapterEntity>, upTo: Int): Changes {
        val volumes = byVolumes(chapters)
        val (read, unread) = chapters.mapNotNull { c -> (if (volumes) c.volume else c.number)?.takeIf { it >= 0f && it < MAX_REAL_NUMBER }?.let { it.toInt() to c } }
            .partition { (_, chapter) -> chapter.isRead }
        return Changes(
            missing = unread.filter { (position, _) -> upTo > 0 && position <= upTo }.map { it.second },
            extra = read.filter { (position, _) -> position > upTo }.map { it.second },
        )
    }

    data class Changes(val missing: List<ChapterEntity>, val extra: List<ChapterEntity>)

    private const val MAX_REAL_NUMBER = 10_000f

    fun isRealVolume(volume: Float?): Boolean = volume != null && volume > 0f && volume < MAX_REAL_NUMBER

    fun from(chapters: List<ChapterEntity>): Read {
        val chapterCount = chapters
            .filter { it.isRead && it.number > 0f && it.number < MAX_REAL_NUMBER }
            .maxOfOrNull { it.number.toInt() } ?: 0

        val volumeCount = chapters
            .filter { isRealVolume(it.volume) }
            .groupBy { it.volume!!.toInt() }
            .filterValues { group -> group.all { it.isRead } }
            .keys.maxOrNull() ?: 0

        return Read(chapterCount, volumeCount)
    }
}

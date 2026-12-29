package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.model.ChapterFormat

/**
 * Traduce los capítulos leídos en local a lo que entiende un tracker como MyAnimeList:
 * número de capítulos y de volúmenes leídos.
 *
 * - Capítulos: el número más alto entre los leídos (MAL no lleva huecos, solo "hasta dónde"). Un extra suelto muy por delante, como el
 *   113.5 yendo por el 51, se ha marcado de paso con los demás y no dice por dónde se va.
 * - Volúmenes: el más alto cuyos capítulos están todos leídos. En las novelas ligeras de Kavita
 *   cada volumen es un único EPUB, así que equivale a "volúmenes terminados".
 *
 * Los números ≤ 0 o desorbitados se ignoran: Kavita usa números especiales para los volúmenes
 * sin capítulos (capítulo -100000) y para los extras (volumen 100000).
 */
object TrackProgress {

    data class Read(val chapters: Int, val volumes: Int)

    /** Un EPUB es un tomo entero: los que se importan del móvil llevan su número como si fuera el de un capítulo. */
    private val ChapterEntity.tome: Float? get() = volume ?: number.takeIf { format == ChapterFormat.EPUB && it > 0f }
    private val ChapterEntity.chapter: Float get() = if (volume == null && format == ChapterFormat.EPUB) 0f else number

    /** Por qué se cuenta una serie: las novelas de Kavita solo tienen volúmenes. */
    fun byVolumes(chapters: List<ChapterEntity>): Boolean = chapters.none { it.chapter > 0f && it.chapter < MAX_REAL_NUMBER } && chapters.any { isRealVolume(it.tome) }

    /**
     * Lo que hay que cambiar para que lo leído llegue justo hasta [upTo]: los capítulos (o volúmenes) que faltan por marcar y los
     * que sobran, también los que están a medias, que si no «Continuar» seguiría yendo a ellos. Las partes de un capítulo (305.1,
     * 305.2) van con él, y el prólogo (0) con el primero. A 0 no queda nada leído, tampoco lo que no lleva número.
     */
    fun changes(chapters: List<ChapterEntity>, upTo: Int): Changes {
        if (upTo <= 0) return Changes(missing = emptyList(), extra = chapters.filter { it.isRead || it.lastPageRead > 0 })
        val volumes = byVolumes(chapters)
        val (read, unread) = chapters.mapNotNull { c -> c.position(volumes)?.let { it to c } }.partition { (_, chapter) -> chapter.isRead }
        return Changes(
            missing = unread.filter { (position, _) -> position <= upTo }.map { it.second },
            extra = (read + unread.filter { (_, chapter) -> chapter.lastPageRead > 0 }).filter { (position, _) -> position > upTo }.map { it.second },
        )
    }

    /** Hasta dónde llega lo que hay en la biblioteca: el último capítulo o, en una novela, el último tomo. 0 si no van numerados. */
    fun last(chapters: List<ChapterEntity>): Int = byVolumes(chapters).let { volumes -> chapters.mapNotNull { it.position(volumes) }.maxOrNull() ?: 0 }

    private fun ChapterEntity.position(volumes: Boolean): Int? = (if (volumes) tome else chapter)?.takeIf { it >= 0f && it < MAX_REAL_NUMBER }?.toInt()

    data class Changes(val missing: List<ChapterEntity>, val extra: List<ChapterEntity>)

    private const val MAX_REAL_NUMBER = 10_000f
    private const val MAX_EXTRA_JUMP = 10f

    fun isRealVolume(volume: Float?): Boolean = volume != null && volume > 0f && volume < MAX_REAL_NUMBER

    fun from(chapters: List<ChapterEntity>): Read {
        // Una obra de un solo tomo, que Kavita guarda sin número.
        chapters.singleOrNull()?.takeIf { it.isRead && it.volume == null && it.number <= 0f }?.let {
            return if (it.format == ChapterFormat.EPUB) Read(chapters = 0, volumes = 1) else Read(chapters = 1, volumes = 0)
        }
        val read = chapters.filter { it.isRead && it.chapter > 0f && it.chapter < MAX_REAL_NUMBER }.map { it.chapter }
        val whole = read.filter { it % 1 == 0f }.maxOrNull()
        val chapterCount = read.filter { whole == null || it - whole <= MAX_EXTRA_JUMP }.maxOfOrNull { it.toInt() } ?: 0

        val volumeCount = chapters
            .filter { isRealVolume(it.tome) }
            .groupBy { it.tome!! } // el 4 y el 4.5 son dos
            .filterValues { group -> group.all { it.isRead } }
            .keys.maxOrNull()?.toInt() ?: 0

        return Read(chapterCount, volumeCount)
    }
}

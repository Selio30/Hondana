package dev.hondana.core.database

/**
 * Orden de lectura de los capítulos de una serie.
 *
 * - Los especiales de Kavita (los guarda en el tomo 100000) van al final.
 * - Los capítulos sin tomo suelen ser los últimos, aún sin recopilar: van detrás de los que lo tienen.
 * - Si solo algunos llevan tomo pero la numeración es corrida (el capítulo 12 está en un único tomo), manda
 *   el número: así un capítulo suelto de en medio queda en su sitio.
 */
object ReadingOrder {

    /** Tomo con el que Kavita marca los especiales. */
    const val SPECIALS_VOLUME = 100_000f

    fun sort(chapters: List<ChapterEntity>): List<ChapterEntity> {
        val (specials, regular) = chapters.partition { (it.volume ?: 0f) >= SPECIALS_VOLUME }
        val order: Comparator<ChapterEntity> = if (isNumberedThrough(regular)) {
            compareBy({ it.number }, { it.volume ?: 0f }, { it.id })
        } else {
            compareBy({ it.volume ?: Float.MAX_VALUE }, { it.number }, { it.id })
        }
        return regular.sortedWith(order) + specials.sortedWith(compareBy({ it.number }, { it.id }))
    }

    /** Hay capítulos con y sin tomo, y casi ningún número se repite de un tomo a otro. */
    private fun isNumberedThrough(chapters: List<ChapterEntity>): Boolean {
        val inVolume = chapters.filter { it.volume != null }
        if (inVolume.isEmpty() || inVolume.size == chapters.size) return false
        val volumesByNumber = inVolume.groupBy({ it.number }, { it.volume })
        return volumesByNumber.values.count { it.distinct().size > 1 } * 2 < volumesByNumber.size
    }
}

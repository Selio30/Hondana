package dev.hondana.app.ui.series

import dev.hondana.app.data.LooseVolumes
import dev.hondana.app.data.TrackProgress
import dev.hondana.app.data.VolumeCatalog
import dev.hondana.app.data.VolumeCovers
import dev.hondana.app.data.WorkVolumes
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesVolumesEntity

// La lista de capítulos de la ficha, por tomos.

/** El tomo de cada capítulo suelto de una serie, por su id, y la portada de cada tomo. */
data class Tomes(val byChapter: Map<Long, WorkVolumes.Tome> = emptyMap(), val covers: Map<Int, String> = emptyMap()) {

    /** En cuántos tomos están [chapters], también los que son un tomo entero. */
    fun count(chapters: List<ChapterEntity>): Int =
        chapters.mapNotNullTo(HashSet()) { c -> byChapter[c.id]?.volume ?: c.volume?.takeIf(TrackProgress::isRealVolume)?.toInt() }.size

    companion object {
        /** [chapters]: todos los de la serie, en orden de lectura. */
        fun of(chapters: List<ChapterEntity>, saved: SeriesVolumesEntity?): Tomes {
            val work = saved?.let(VolumeCatalog::read) ?: WorkVolumes()
            val loose = chapters.filter(VolumeCovers::isNumbered)
            val volumes = LooseVolumes(loose, work)
            return Tomes(loose.mapNotNull { c -> volumes.tomeOf(c)?.let { c.id to it } }.toMap(), work.covers)
        }
    }
}

/** Lo que cuenta la cabecera de un tomo. Es de todos sus capítulos, aunque el filtro esconda alguno. */
data class TomeHeader(
    /** [NONE]: los que aún no están en ninguno. */
    val volume: Int,
    val cover: String?,
    /** Que alguno de sus capítulos es de él no se sabe, se ha calculado. */
    val isApproximate: Boolean,
    val first: Float,
    val last: Float,
    val read: Int,
    val total: Int,
) {
    companion object {
        const val NONE = 0
    }
}

/** Capítulos que van juntos en la lista. No llevan [tome] los tomos enteros, los extras ni, si no se agrupa, ninguno. */
data class ChapterGroup(val chapters: List<ChapterEntity>, val tome: TomeHeader? = null)

/** De media, los capítulos que tiene que llevar un tomo calculado: con uno o dos, en una serie corta, solo se adivina y estorba. */
private const val FEW = 3

/** Parte por tomos [shown], los capítulos que se ven y en su orden. [all]: todos los de la serie. Un solo grupo si no merece la pena. */
internal fun groupByTome(shown: List<ChapterEntity>, all: List<ChapterEntity>, tomes: Tomes): List<ChapterGroup> {
    fun tomeOf(chapter: ChapterEntity): Int? = if (VolumeCovers.isNumbered(chapter)) tomes.byChapter[chapter.id]?.volume ?: TomeHeader.NONE else null
    val members = all.groupBy(::tomeOf) - null
    if (members.size < 2) return listOf(ChapterGroup(shown))
    val headers = members.map { (volume, chapters) ->
        volume to TomeHeader(
            volume = volume!!, cover = tomes.covers[volume], isApproximate = chapters.any { tomes.byChapter[it.id]?.isExact == false },
            first = chapters.minOf { it.number }, last = chapters.maxOf { it.number }, read = chapters.count { it.isRead }, total = chapters.size,
        )
    }.toMap()
    if (headers.values.any { it.isApproximate } && headers.values.sumOf { it.total } < headers.size * FEW) return listOf(ChapterGroup(shown))
    // Lo que no va por tomos se queda donde estaba: cada tramo seguido es un grupo, con un número que no es de ningún tomo.
    val groups = LinkedHashMap<Int, MutableList<ChapterEntity>>()
    var key = 0
    for (chapter in shown) {
        key = tomeOf(chapter) ?: if (key < 0) key else -1 - groups.size
        groups.getOrPut(key) { mutableListOf() } += chapter
    }
    return groups.map { (volume, chapters) -> ChapterGroup(chapters, headers[volume]) }
}

/** Una fila de la lista: un capítulo o, si no lo hay, la cabecera del tomo de [group]. [index] de [count]: su puesto entre las que van pegadas. */
internal class ChapterListRow(val group: ChapterGroup, val chapter: ChapterEntity?, val open: Boolean, val index: Int, val count: Int) {
    val key: Any get() = chapter?.id ?: "tomo-${group.tome?.volume}"
}

/** Las filas que se ven. Un tomo abierto va aparte, con los suyos; los cerrados que se siguen, pegados. */
internal fun List<ChapterGroup>.rows(isOpen: (TomeHeader) -> Boolean): List<ChapterListRow> {
    val blocks = ArrayList<MutableList<Triple<ChapterGroup, ChapterEntity?, Boolean>>>()
    var afterClosed = false
    for (group in this) {
        val open = group.tome == null || isOpen(group.tome)
        if (open || !afterClosed) blocks += ArrayList<Triple<ChapterGroup, ChapterEntity?, Boolean>>()
        val block = blocks.last()
        if (group.tome != null) block += Triple(group, null, open)
        if (open) group.chapters.forEach { block += Triple(group, it, true) }
        afterClosed = !open
    }
    return blocks.flatMap { block -> block.mapIndexed { i, (group, chapter, open) -> ChapterListRow(group, chapter, open, i, block.size) } }
}

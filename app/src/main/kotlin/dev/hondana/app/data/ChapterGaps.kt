package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import kotlin.math.floor

/** Capítulos que faltan entre dos seguidos (por su número), como avisa Mihon en la transición. */
object ChapterGaps {

    /** 0 si no falta ninguno o si los números no permiten saberlo (volúmenes sin número, extras…). */
    fun missingBetween(from: ChapterEntity, to: ChapterEntity): Int {
        if (from.number <= 0f || to.number <= 0f) return 0
        if (from.volume != null && to.volume != null && from.volume != to.volume && to.number <= from.number) return 0
        val gap = floor(to.number).toInt() - floor(from.number).toInt() - 1
        return gap.coerceAtLeast(0)
    }
}

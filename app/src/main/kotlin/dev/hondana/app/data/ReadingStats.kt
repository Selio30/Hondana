package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.database.ReadingLogEntity
import dev.hondana.core.database.ReadingLogDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Cuenta el tiempo de lectura de una sesión. Solo suma mientras hay actividad: si pasan más de
 * [idleMs] sin pasar página ni tocar, ese hueco no cuenta (el móvil olvidado encima de la mesa).
 */
class ReadingClock(private val idleMs: Long = 5 * 60_000L) {
    private var last: Long? = null
    var pendingMs: Long = 0
        private set
    var pendingPages: Int = 0
        private set

    fun resume(now: Long) { last = now }

    fun activity(now: Long, page: Boolean = false) {
        last?.let { pendingMs += (now - it).coerceIn(0, idleMs) }
        last = now
        if (page) pendingPages++
    }

    fun pause(now: Long) {
        if (last != null) activity(now)
        last = null
    }

    /** Devuelve lo acumulado y lo pone a cero. */
    fun drain(): Pair<Long, Int> = (pendingMs to pendingPages).also { pendingMs = 0; pendingPages = 0 }
}

/** Guarda el tiempo y las páginas en el registro diario. */
class ReadingTracker(private val dao: ReadingLogDao, private val scope: CoroutineScope) {
    fun flush(seriesId: Long, clock: ReadingClock, zone: ZoneId = ZoneId.systemDefault()) {
        val (ms, pages) = clock.drain()
        if (ms < 1_000 && pages == 0) return
        val day = LocalDate.now(zone).toEpochDay()
        scope.launch { runCatchingCancellable { dao.add(day, seriesId, ms, pages) } }
    }
}

data class StatsSummary(
    val totalMs: Long,
    val totalPages: Int,
    val daysRead: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    /** Últimos [days] días, del más antiguo a hoy: (día, ms). */
    val recent: List<Pair<LocalDate, Long>>,
    /** Series con más tiempo: (id, ms), de más a menos. */
    val topSeries: List<Pair<Long, Long>>,
    val averagePerDayMs: Long,
)

object ReadingStats {

    /** [hidden]: series que cuentan en el total pero no se nombran. */
    fun summarize(logs: List<ReadingLogEntity>, today: LocalDate, days: Int = 14, top: Int = 5, hidden: Set<Long> = emptySet()): StatsSummary {
        val byDay = logs.groupBy { it.day }.mapValues { (_, l) -> l.sumOf { it.durationMs } }.filterValues { it > 0 }
        val activeDays = byDay.keys.sorted()
        var longest = 0
        var run = 0
        var previous: Long? = null
        for (d in activeDays) {
            run = if (previous != null && d == previous + 1) run + 1 else 1
            longest = maxOf(longest, run)
            previous = d
        }
        // La racha actual sigue viva si hoy aún no se ha leído pero ayer sí.
        val todayDay = today.toEpochDay()
        var cursor = if (todayDay in byDay) todayDay else todayDay - 1
        var current = 0
        while (cursor in byDay) { current++; cursor-- }
        val total = logs.sumOf { it.durationMs }
        return StatsSummary(
            totalMs = total,
            totalPages = logs.sumOf { it.pages },
            daysRead = byDay.size,
            currentStreak = current,
            longestStreak = longest,
            recent = (days - 1 downTo 0).map { back -> today.minusDays(back.toLong()).let { it to (byDay[it.toEpochDay()] ?: 0L) } },
            topSeries = logs.filterNot { it.seriesId in hidden }.groupBy { it.seriesId }.mapValues { (_, l) -> l.sumOf { it.durationMs } }
                .entries.sortedByDescending { it.value }.take(top).map { it.key to it.value },
            averagePerDayMs = if (byDay.isEmpty()) 0 else total / byDay.size,
        )
    }

    /** "2 h 5 min", "12 min", "menos de 1 min". */
    fun duration(ms: Long): String {
        val minutes = ms / 60_000
        return when {
            minutes < 1 -> "menos de 1 min"
            minutes < 60 -> "$minutes min"
            else -> "${minutes / 60} h" + (minutes % 60).takeIf { it > 0 }?.let { " $it min" }.orEmpty()
        }
    }
}

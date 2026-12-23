package dev.hondana.app.data

import dev.hondana.core.database.ReadingLogEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ReadingStatsTest {

    @Test
    fun `el reloj no cuenta los huecos largos sin actividad`() {
        val clock = ReadingClock(idleMs = 60_000)
        clock.resume(0)
        clock.activity(30_000, page = true)
        clock.activity(600_000, page = true) // 9,5 min sin tocar: solo cuenta 1 min
        clock.pause(610_000)
        assertEquals(30_000L + 60_000L + 10_000L to 2, clock.drain())
        assertEquals(0L to 0, clock.drain())
    }

    @Test
    fun `el móvil olvidado encima de la mesa no suma, y escuchando con la pantalla apagada sí`() {
        val clock = ReadingClock(idleMs = 5 * 60_000)
        clock.resume(0)
        clock.pause(3 * 60 * 60_000L) // tres horas abierto sin pasar página
        assertEquals(5 * 60_000L, clock.drain().first)
        clock.pause(4 * 60 * 60_000L)
        assertEquals("cerrado no cuenta nada", 0L, clock.drain().first)
        repeat(11) { minute -> clock.activity(5 * 60 * 60_000L + minute * 60_000L) } // cada minuto, mientras habla
        assertEquals(10 * 60_000L, clock.drain().first)
    }

    @Test
    fun `rachas, totales y series más leídas`() {
        val today = LocalDate.of(2026, 12, 21)
        val d = today.toEpochDay()
        val logs = listOf(
            ReadingLogEntity(d - 10, 1, 60_000, 5),
            ReadingLogEntity(d - 9, 1, 60_000, 5),
            ReadingLogEntity(d - 8, 2, 60_000, 5),
            ReadingLogEntity(d - 2, 2, 120_000, 10),
            ReadingLogEntity(d - 1, 1, 30_000, 2),
            ReadingLogEntity(d - 1, 2, 30_000, 2),
        )
        val s = ReadingStats.summarize(logs, today, days = 3)
        assertEquals(360_000L, s.totalMs)
        assertEquals(29, s.totalPages)
        assertEquals(5, s.daysRead)
        assertEquals(2, s.currentStreak) // ayer y anteayer; hoy aún no
        assertEquals(3, s.longestStreak)
        assertEquals(listOf(120_000L, 60_000L, 0L), s.recent.map { it.second })
        assertEquals(listOf(2L to 210_000L, 1L to 150_000L), s.topSeries)
    }

    @Test
    fun `formato de duración`() {
        assertEquals("menos de 1 min", ReadingStats.duration(30_000))
        assertEquals("12 min", ReadingStats.duration(12 * 60_000L))
        assertEquals("2 h 5 min", ReadingStats.duration(125 * 60_000L))
        assertEquals("1 h", ReadingStats.duration(60 * 60_000L))
    }
}

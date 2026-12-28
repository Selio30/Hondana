package dev.hondana.app.ui.series

import dev.hondana.app.data.ChapterPrefs
import dev.hondana.app.data.TriFilter
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesVolumesEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La lista de capítulos de la ficha, por tomos. */
class ChapterGroupsTest {

    private fun chapter(number: Float, volume: Float? = null, title: String = "Capítulo $number", read: Boolean = false) =
        ChapterEntity(id = (number * 10).toLong() + (volume ?: 0f).toLong() * 100_000, seriesId = 1, sourceId = "kavita", remoteId = "$number-$volume", title = title, number = number, volume = volume, pageCount = 20, isRead = read, lastPageRead = 0)

    /** Un tomo en un solo archivo, como lo da Kavita. */
    private fun whole(volume: Int) = chapter(-100_000f, volume.toFloat(), "Volumen $volume")

    private fun chapters(range: IntRange, read: Int = 0) = range.map { chapter(it.toFloat(), read = it <= read) }

    /** Lo que se sabe de los tomos: el primer capítulo y el último de cada uno. */
    private fun saved(vararg tomes: IntRange, covers: Int = tomes.size) = SeriesVolumesEntity(
        1,
        """{"covers":{${(1..covers).joinToString { "\"$it\":\"https://md/$it\"" }}},"chapters":[${tomes.withIndex().joinToString { (i, r) -> listOf(r.first, r.last).distinct().joinToString { """{"chapter":$it.0,"volume":${i + 1}}""" } }}],"last":0.0}""",
        0,
    )

    private fun group(all: List<ChapterEntity>, saved: SeriesVolumesEntity?, prefs: ChapterPrefs = ChapterPrefs(descending = false)) =
        groupByTome(SeriesViewModel.applyChapterPrefs(all, prefs, ""), all, Tomes.of(all, saved))

    private fun ChapterGroup.text() = (tome?.let { "T${it.volume}" } ?: "-") + chapters.joinToString(",", ":") { if (it.number < 0) "v${it.volume!!.toInt()}" else "${it.number.toInt()}" }

    @Test fun `cada capítulo va en su tomo, y al final los que aún no están en ninguno`() {
        val groups = group(chapters(1..9, read = 5), saved(1..4, 5..7))
        assertEquals(listOf("T1:1,2,3,4", "T2:5,6,7", "T0:8,9"), groups.map { it.text() })
        assertEquals(TomeHeader(2, "https://md/2", isApproximate = false, first = 5f, last = 7f, read = 1, total = 3), groups[1].tome)
        assertEquals("los de ninguno, sin portada", TomeHeader(TomeHeader.NONE, null, isApproximate = false, first = 8f, last = 9f, read = 0, total = 2), groups[2].tome)
    }

    @Test fun `del último al primero, los tomos también`() {
        assertEquals(listOf("T0:9,8", "T2:7,6,5", "T1:4,3,2,1"), group(chapters(1..9), saved(1..4, 5..7), ChapterPrefs(descending = true)).map { it.text() })
    }

    @Test fun `se avisa de los tomos que se han calculado`() {
        // Del 2 se sabe solo dónde acaba, y de los de en medio, si son del 1 o del 2, no.
        val groups = group(chapters(1..12), SeriesVolumesEntity(1, """{"covers":{"1":"a","2":"b","3":"c"},"chapters":[{"chapter":1.0,"volume":1},{"chapter":2.0,"volume":1},{"chapter":8.0,"volume":2},{"chapter":9.0,"volume":3},{"chapter":12.0,"volume":3}]}""", 0))
        assertEquals(listOf(true, true, false), groups.map { it.tome!!.isApproximate })
        assertEquals("están todos y en orden", (1..12).toList(), groups.flatMap { g -> g.chapters.map { it.number.toInt() } })
    }

    @Test fun `los tomos enteros y los extras se quedan sueltos en su sitio`() {
        val extra = chapter(0f, 100_000f, "Especial")
        val all = listOf(whole(1), whole(2)) + (20..25).map { chapter(it.toFloat(), volume = if (it < 23) 3f else 4f) } + extra
        assertEquals(listOf("-:v1,v2", "T3:20,21,22", "T4:23,24,25", "-:0"), group(all, null).map { it.text() })
        assertEquals("son cuatro tomos; el extra no cuenta", 4, Tomes.of(all, null).count(all))
    }

    @Test fun `si la cuenta empieza de cero en cada tomo, cada uno con los suyos`() {
        val all = (1..2).flatMap { v -> (1..3).map { chapter(it.toFloat(), volume = v.toFloat()) } }
        assertEquals(listOf("T1:1,2,3", "T2:1,2,3"), group(all, null).map { it.text() })
    }

    @Test fun `si solo lo dicen el primer capítulo y el último de cada tomo, los de en medio también se saben`() {
        val names = mapOf(1 to "Capítulo 1 (Arco 1) Volumen 1", 4 to "Capítulo 4 - Final del Volumen 1", 5 to "Volumen 2", 8 to "Volumen 2", 9 to "Volumen 3", 12 to "Volumen 3")
        val all = (1..12).map { chapter(it.toFloat(), title = names[it] ?: "Capítulo $it") }
        val groups = group(all, null)
        assertEquals(listOf("T1:1,2,3,4", "T2:5,6,7,8", "T3:9,10,11,12"), groups.map { it.text() })
        assertTrue(groups.none { it.tome!!.isApproximate })
        assertEquals("con una temporada suelta no basta", 1, group((1..30).map { chapter(it.toFloat(), volume = if (it == 20) 3f else null) }, null).size)
    }

    @Test fun `con uno o dos capítulos por tomo, si solo se ha calculado, la lista de siempre`() {
        fun covers(count: Int) = SeriesVolumesEntity(1, """{"covers":{${(1..count).joinToString { "\"$it\":\"https://md/$it\"" }}},"chapters":[],"last":0.0}""", 0)
        assertEquals("once capítulos en seis tomos", 1, group(chapters(1..11), covers(6)).size)
        assertEquals("doce en cuatro ya sí", 4, group(chapters(1..12), covers(4)).size)
        assertEquals("y si se sabe de qué tomo son, también", listOf("T1:1,2", "T2:3,4", "T3:5"), group(chapters(1..5), saved(1..2, 3..4, 5..5)).map { it.text() })
    }

    @Test fun `sin tomos, o si es uno solo, la lista de siempre`() {
        assertEquals(listOf("-:1,2,3"), group(chapters(1..3), null).map { it.text() })
        assertEquals(listOf("-:1,2,3"), group(chapters(1..3), saved(1..3)).map { it.text() })
        assertEquals(listOf("-:v1,v2"), group(listOf(whole(1), whole(2)), saved(1..3, 4..6)).map { it.text() })
        assertEquals("tampoco si no hay capítulos", listOf("-:"), group(emptyList(), saved(1..3)).map { it.text() })
    }

    @Test fun `al filtrar, la cabecera sigue contando el tomo entero`() {
        val groups = group(chapters(1..7, read = 5), saved(1..4, 5..7), ChapterPrefs(descending = false, unread = TriFilter.ONLY))
        assertEquals(listOf("T2:6,7"), groups.map { it.text() })
        assertEquals(TomeHeader(2, "https://md/2", isApproximate = false, first = 5f, last = 7f, read = 1, total = 3), groups.single().tome)
    }

    @Test fun `el abierto va aparte con los suyos, y los cerrados, juntos`() {
        val all = listOf(whole(1)) + (5..12).map { chapter(it.toFloat(), volume = ((it + 3) / 2).toFloat()) }
        val rows = group(all, null).rows { it.volume == 6 }
        assertEquals(
            listOf("Volumen 1 0/1", "T4 0/2", "T5 1/2", "T6 0/3", "Capítulo 9.0 1/3", "Capítulo 10.0 2/3", "T7 0/1"),
            rows.map { "${it.chapter?.title ?: "T${it.group.tome!!.volume}"} ${it.index}/${it.count}" },
        )
        assertEquals("cada fila con su clave", rows.size, rows.map { it.key }.toSet().size)
        assertTrue(rows[3].open)
        assertFalse(rows[1].open)
        assertNull(rows[0].group.tome)
    }
}

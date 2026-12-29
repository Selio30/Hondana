package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.model.ChapterFormat
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackProgressTest {

    private var nextId = 1L

    private fun ch(number: Float, volume: Float? = null, read: Boolean, page: Int = 0, format: ChapterFormat = ChapterFormat.IMAGES) = ChapterEntity(
        id = nextId,
        seriesId = 1,
        sourceId = "s",
        remoteId = "${nextId++}",
        title = "",
        number = number,
        volume = volume,
        pageCount = 10,
        isRead = read,
        lastPageRead = page,
        format = format,
    )

    @Test fun `sin nada leido no hay progreso`() {
        assertEquals(TrackProgress.Read(0, 0), TrackProgress.from(listOf(ch(1f, read = false), ch(2f, read = false))))
        assertEquals(TrackProgress.Read(0, 0), TrackProgress.from(emptyList()))
    }

    @Test fun `manga por capitulos cuenta el mas alto leido`() {
        val chapters = listOf(ch(1f, read = true), ch(2f, read = true), ch(3f, read = false), ch(10.5f, read = true))
        assertEquals(TrackProgress.Read(chapters = 10, volumes = 0), TrackProgress.from(chapters))
    }

    @Test fun `un extra suelto muy por delante no dice por dónde se va`() {
        val upTo51 = (1..51).map { ch(it.toFloat(), read = true) }
        assertEquals(51, TrackProgress.from(upTo51 + ch(113.5f, read = true)).chapters)
        assertEquals("el siguiente sí", 51, TrackProgress.from(upTo51 + ch(51.5f, read = true)).chapters)
        assertEquals("un entero siempre", 113, TrackProgress.from(upTo51 + ch(113f, read = true)).chapters)
        assertEquals("si todo va por partes, la última", 30, TrackProgress.from(listOf(ch(1.1f, read = true), ch(30.2f, read = true))).chapters)
    }

    @Test fun `ni estando ya cerca, mientras no se lea su capítulo`() {
        fun reached(last: Int) = TrackProgress.from((1..125).map { ch(it.toFloat(), read = it <= last) } + ch(113.5f, read = true)).chapters
        listOf(51, 104, 112, 113, 120).forEach { assertEquals(it, reached(it)) }
    }

    @Test fun `los capítulos que van por partes cuentan todos`() {
        val parts = (21..40).flatMap { listOf(it + 0.1f, it + 0.2f) }
        assertEquals(40, TrackProgress.from((1..20).map { ch(it.toFloat(), read = true) } + parts.map { ch(it, read = true) }).chapters)
    }

    @Test fun `novela ligera por volumenes cuenta los volumenes terminados`() {
        // Kavita: un EPUB por volumen, con número de capítulo especial.
        val chapters = listOf(
            ch(-100000f, volume = 1f, read = true),
            ch(-100000f, volume = 2f, read = true),
            ch(-100000f, volume = 3f, read = false),
        )
        assertEquals(TrackProgress.Read(chapters = 0, volumes = 2), TrackProgress.from(chapters))
    }

    @Test fun `un volumen solo cuenta si todos sus capitulos estan leidos`() {
        val chapters = listOf(
            ch(1f, volume = 1f, read = true),
            ch(2f, volume = 1f, read = true),
            ch(3f, volume = 2f, read = true),
            ch(4f, volume = 2f, read = false),
        )
        assertEquals(TrackProgress.Read(chapters = 3, volumes = 1), TrackProgress.from(chapters))
    }

    @Test fun `el volumen de extras de Kavita no cuenta`() {
        val chapters = listOf(ch(-100000f, volume = 1f, read = true), ch(-100000f, volume = 100000f, read = true))
        assertEquals(TrackProgress.Read(chapters = 0, volumes = 1), TrackProgress.from(chapters))
    }

    @Test fun `se ignoran los numeros especiales y los extras`() {
        val chapters = listOf(ch(0f, read = true), ch(-1f, read = true), ch(100001f, read = true), ch(5f, read = true))
        assertEquals(TrackProgress.Read(chapters = 5, volumes = 0), TrackProgress.from(chapters))
    }

    @Test fun `llevar lo leído justo hasta un capítulo, con sus partes y el prólogo`() {
        val chapters = listOf(ch(0f, read = false), ch(1f, read = true), ch(2f, read = false), ch(3.1f, read = false), ch(3.2f, read = true), ch(4f, read = true), ch(5f, read = false))
        val changes = TrackProgress.changes(chapters, upTo = 3)
        assertEquals(listOf(0f, 2f, 3.1f), changes.missing.map { it.number })
        assertEquals(listOf(4f), changes.extra.map { it.number })
    }

    @Test fun `llevarlo a cero lo deja sin empezar`() {
        val changes = TrackProgress.changes(listOf(ch(0f, read = false), ch(1f, read = true), ch(2f, read = true)), upTo = 0)
        assertEquals(emptyList<Float>(), changes.missing.map { it.number })
        assertEquals(listOf(1f, 2f), changes.extra.map { it.number })
    }

    @Test fun `a cero también se quita lo que no lleva número, el prólogo y lo que está a medias`() {
        val chapters = listOf(ch(0f, read = true), ch(1f, read = true), ch(2f, read = false, page = 7), ch(3f, read = false), ch(-100000f, volume = 100000f, read = true))
        assertEquals(listOf(0f, 1f, 2f, -100000f), TrackProgress.changes(chapters, upTo = 0).extra.map { it.number })
        assertEquals(3, TrackProgress.last(chapters))
        assertEquals(0, TrackProgress.last(listOf(ch(-100000f, read = true))))
    }

    @Test fun `en una novela se cuentan volúmenes, y los extras no se tocan`() {
        val chapters = listOf(ch(-100000f, volume = 1f, read = true), ch(-100000f, volume = 2f, read = true), ch(-100000f, volume = 3f, read = true), ch(-100000f, volume = 100000f, read = true))
        assertEquals(true, TrackProgress.byVolumes(chapters))
        assertEquals(listOf(3f), TrackProgress.changes(chapters, upTo = 2).extra.map { it.volume })
        assertEquals(false, TrackProgress.byVolumes(listOf(ch(1f, volume = 1f, read = true))))
    }

    @Test fun `corregir hacia atrás también quita lo que está a medias más adelante`() {
        val changes = TrackProgress.changes(listOf(ch(1f, read = true), ch(2f, read = true), ch(3f, read = false, page = 7), ch(4f, read = false)), upTo = 1)
        assertEquals(listOf(2f, 3f), changes.extra.map { it.number })
    }

    @Test fun `el que sigue, si está a medias, conserva su página`() {
        val upTo51 = (1..51).map { ch(it.toFloat(), read = true) }
        fun extra(vararg after: ChapterEntity) = TrackProgress.changes(upTo51 + after, upTo = 51).extra.map { it.number }
        assertEquals(emptyList<Float>(), extra(ch(52f, read = false, page = 3), ch(53f, read = false)))
        assertEquals("aunque en la biblioteca falte el 52", emptyList<Float>(), extra(ch(53f, read = false, page = 3)))
        assertEquals("los de más adelante, no", listOf(53f, 113.5f), extra(ch(52f, read = false, page = 3), ch(53f, read = false, page = 7), ch(113.5f, read = true)))
        assertEquals("el 53 no sigue al 51", listOf(53f), extra(ch(52f, read = false), ch(53f, read = false, page = 7)))
        assertEquals("ni con el 52 leído, que deja de estarlo", listOf(52f, 53f), extra(ch(52f, read = true), ch(53f, read = false, page = 7)))
        assertEquals("por partes, solo la primera", listOf(52.2f), extra(ch(52.1f, read = false, page = 3), ch(52.2f, read = false, page = 7)))
    }

    @Test fun `en una novela la conserva el volumen que sigue, y a cero no la conserva ninguno`() {
        val chapters = listOf(ch(-100000f, volume = 1f, read = true), ch(-100000f, volume = 2f, read = false, page = 4), ch(-100000f, volume = 3f, read = false, page = 2))
        assertEquals(listOf(3f), TrackProgress.changes(chapters, upTo = 1).extra.map { it.volume })
        assertEquals(listOf(2f, 3f), TrackProgress.changes(chapters.drop(1), upTo = 0).extra.map { it.volume })
    }

    @Test fun `una obra de un solo tomo sin número cuenta al terminarla`() {
        assertEquals(TrackProgress.Read(0, 1), TrackProgress.from(listOf(ch(-100000f, read = true, format = ChapterFormat.EPUB))))
        assertEquals(TrackProgress.Read(1, 0), TrackProgress.from(listOf(ch(0f, read = true))))
        assertEquals(TrackProgress.Read(0, 0), TrackProgress.from(listOf(ch(-100000f, read = false, format = ChapterFormat.EPUB))))
    }

    @Test fun `el tomo 4 cuenta aunque falte el 4 y medio`() {
        assertEquals(TrackProgress.Read(0, 4), TrackProgress.from(listOf(ch(-100000f, volume = 4f, read = true), ch(-100000f, volume = 4.5f, read = false))))
    }
}

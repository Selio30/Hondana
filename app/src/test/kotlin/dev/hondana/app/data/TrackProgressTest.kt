package dev.hondana.app.data

import dev.hondana.core.database.ChapterEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackProgressTest {

    private var nextId = 1L

    private fun ch(number: Float, volume: Float? = null, read: Boolean) = ChapterEntity(
        id = nextId,
        seriesId = 1,
        sourceId = "s",
        remoteId = "${nextId++}",
        title = "",
        number = number,
        volume = volume,
        pageCount = 10,
        isRead = read,
        lastPageRead = 0,
    )

    @Test fun `sin nada leido no hay progreso`() {
        assertEquals(TrackProgress.Read(0, 0), TrackProgress.from(listOf(ch(1f, read = false), ch(2f, read = false))))
        assertEquals(TrackProgress.Read(0, 0), TrackProgress.from(emptyList()))
    }

    @Test fun `manga por capitulos cuenta el mas alto leido`() {
        val chapters = listOf(ch(1f, read = true), ch(2f, read = true), ch(3f, read = false), ch(10.5f, read = true))
        assertEquals(TrackProgress.Read(chapters = 10, volumes = 0), TrackProgress.from(chapters))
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
}

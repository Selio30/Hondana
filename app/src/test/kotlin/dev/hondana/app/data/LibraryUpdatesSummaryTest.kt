package dev.hondana.app.data

import dev.hondana.app.data.LibraryUpdates.Summary
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryUpdatesSummaryTest {

    @Test fun `cuenta el resultado de buscar capítulos nuevos`() {
        assertEquals("No hay series de servidor que comprobar", Summary(0, 0, 0).message())
        assertEquals("No se pudo comprobar ninguna serie: revisa la conexión", Summary(0, 32, 32).message())
        assertEquals("Sin capítulos nuevos en 32 series", Summary(0, 0, 32).message())
        assertEquals("Sin capítulos nuevos (3 de 32 series fallaron)", Summary(0, 3, 32).message())
        assertEquals("1 capítulo nuevo", Summary(1, 0, 32).message())
        assertEquals("7 capítulos nuevos", Summary(7, 0, 32).message())
        assertEquals("7 capítulos nuevos (3 series fallaron)", Summary(7, 3, 32).message())
    }
}

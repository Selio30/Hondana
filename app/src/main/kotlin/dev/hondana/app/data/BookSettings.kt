package dev.hondana.app.data

import kotlinx.serialization.Serializable

enum class BookTheme { LIGHT, SEPIA, DARK, BLACK }

enum class BookFont { ORIGINAL, SERIF, SANS }

/** Ajustes del lector de novela. Son globales: se aplican a todos los libros. */
@Serializable
data class BookSettings(
    val theme: BookTheme = BookTheme.SEPIA,
    /** Escala del texto (1.0 = tamaño del libro). */
    val fontSize: Double = 1.0,
    val font: BookFont = BookFont.ORIGINAL,
    val lineHeight: Double = 1.5,
    /** Factor de márgenes laterales de Readium (1.0 = por defecto). */
    val margins: Double = 1.0,
    val justify: Boolean = true,
    /** Desplazamiento vertical continuo en lugar de páginas. */
    val scroll: Boolean = false,
    /** Velocidad de la lectura en voz alta (1.0 = normal). */
    val ttsSpeed: Double = 1.0,
) {
    fun withFontSize(value: Double) = copy(fontSize = value.coerceIn(MIN_FONT, MAX_FONT).round2())
    fun withLineHeight(value: Double) = copy(lineHeight = value.coerceIn(1.0, 2.2).round2())
    fun withMargins(value: Double) = copy(margins = value.coerceIn(0.0, 3.0).round2())

    companion object {
        const val MIN_FONT = 0.6
        const val MAX_FONT = 2.5
        const val FONT_STEP = 0.1
    }
}

private fun Double.round2(): Double = Math.round(this * 100) / 100.0

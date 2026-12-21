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
    /** Brillo propio del lector (0–1, por debajo de 0,2 oscurece más que el mínimo del sistema); null = el del sistema. */
    val brightness: Float? = null,
    /** Deslizar por el borde izquierdo cambia el brillo. */
    val brightnessEdge: Boolean = true,
    /** Tema al que vuelve el toque en la esquina superior derecha (día ↔ noche). */
    val previousTheme: BookTheme? = null,
    /**
     * Respeta los colores del propio libro (p. ej. nombres de personajes en colores). Readium los
     * pisa en los temas sepia y oscuros; con esto se usa su tema base y solo se cambian fondo y color
     * por defecto del texto.
     */
    val keepBookColors: Boolean = true,
) {
    /** Cambio rápido día/noche: de un tema claro a oscuro y vuelta al anterior. */
    fun toggleNight(): BookSettings {
        val dark = theme == BookTheme.DARK || theme == BookTheme.BLACK
        val target = previousTheme?.takeIf { (it == BookTheme.DARK || it == BookTheme.BLACK) != dark }
            ?: if (dark) BookTheme.SEPIA else BookTheme.DARK
        return copy(theme = target, previousTheme = theme)
    }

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

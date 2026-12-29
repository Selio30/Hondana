package dev.hondana.app.data

import kotlinx.serialization.Serializable

/** 8 temas de lectura inspirados en ReadEra. */
enum class BookTheme {
    LIGHT,
    SEPIA,
    SEPIA_CONTRAST,
    DARK,
    DARK_CONTRAST,
    TWILIGHT,
    CONSOLE,
    BLACK,
    ;

    val isDark: Boolean
        get() = this == DARK || this == DARK_CONTRAST || this == TWILIGHT || this == CONSOLE || this == BLACK
}

/** Fuentes disponibles en el lector EPUB (las de Google Fonts van incluidas en assets/fonts). */
enum class BookFont {
    ORIGINAL,
    MERRIWEATHER,
    NOTO_SERIF,
    ALICE,
    COMFORTAA,
    ROBOTO,
    OPEN_DYSLEXIC,
    SERIF,
    SANS,
    CUSTOM,
}

/** Alineación del texto EPUB. */
enum class BookTextAlign { ORIGINAL, START, JUSTIFY, CENTER }

/** Proveedor de diccionario / búsqueda / traducción al seleccionar texto. */
enum class DictionaryProvider { AUTO, RAE, WIKTIONARY, GOOGLE_TRANSLATE, DEEPL, WEB }

/** Ajustes del lector de novela. Son globales: se aplican a todos los libros. */
@Serializable
data class BookSettings(
    val theme: BookTheme = BookTheme.SEPIA,
    /** Par de temas que alterna el toque rápido en la esquina superior derecha. */
    val dayTheme: BookTheme = BookTheme.SEPIA,
    val nightTheme: BookTheme = BookTheme.DARK,
    /** Escala del texto (1.0 = tamaño del libro). */
    val fontSize: Double = 1.0,
    val font: BookFont = BookFont.MERRIWEATHER,
    val customFontPath: String? = null,
    val customFontName: String? = null,
    /** Grosor de la fuente (0.5..2.0; 1.0 = normal). */
    val fontWeight: Double = 1.0,
    val lineHeight: Double = 1.5,
    /** Factor de márgenes laterales de Readium (1.0 = por defecto). */
    val margins: Double = 1.0,
    val textAlign: BookTextAlign = BookTextAlign.JUSTIFY,
    val hyphens: Boolean = true,
    val paragraphIndent: Double = 0.0,
    val paragraphSpacing: Double = 0.5,
    /** Compatibilidad con copias v1. */
    val justify: Boolean = true,
    /** Desplazamiento vertical continuo en lugar de páginas. */
    val scroll: Boolean = false,
    /** Dos columnas cuando el móvil está en horizontal y no se usa scroll. */
    val twoColumnsLandscape: Boolean = true,
    val orientation: ReaderOrientation = ReaderOrientation.FREE,
    /** Pie de página persistente con progreso, páginas, tiempo restante, hora y batería. */
    val showFooter: Boolean = true,
    val pageTurnAnimation: Boolean = true,
    /** Tocar la esquina superior izquierda añade o quita marcador. */
    val cornerBookmarkTap: Boolean = true,
    val tapLayout: TapLayout = TapLayout.SIDES,
    /** Panel de ajustes flotante (deja ver el texto a la izquierda). */
    val floatingSettings: Boolean = true,
    val dictionaryProvider: DictionaryProvider = DictionaryProvider.AUTO,
    /** Velocidad de la lectura en voz alta (1.0 = normal). */
    val ttsSpeed: Double = 1.0,
    /** Voz elegida para leer en voz alta en cada idioma («es» → id de la voz), mientras se escuchaba un libro. */
    val ttsVoices: Map<String, String> = emptyMap(),
    /** La de los demás, elegida en los ajustes. null = la primera de las naturales, si están en el móvil. */
    val ttsVoice: String? = null,
    /** Brillo propio del lector (0–1, <0.2 oscurece más que el mínimo); null = sistema. */
    val brightness: Float? = null,
    /** Deslizar por el borde izquierdo cambia el brillo. */
    val brightnessEdge: Boolean = true,
    /** Tema al que vuelve el toque en la esquina superior derecha (día ↔ noche). */
    val previousTheme: BookTheme? = null,
    /** Respeta los colores del propio libro (p. ej. nombres de personajes). */
    val keepBookColors: Boolean = true,
) {
    /** Cambio rápido día/noche usando el par configurado. */
    fun toggleNight(): BookSettings {
        val target = if (theme.isDark) dayTheme else nightTheme
        return copy(theme = target, previousTheme = theme)
    }

    fun withFontSize(value: Double) = copy(fontSize = value.coerceIn(MIN_FONT, MAX_FONT).round2())
    fun withFontWeight(value: Double) = copy(fontWeight = value.coerceIn(0.5, 2.0).round2())
    fun withLineHeight(value: Double) = copy(lineHeight = value.coerceIn(1.0, 2.2).round2())
    fun withMargins(value: Double) = copy(margins = value.coerceIn(0.0, 3.0).round2())
    fun withParagraphIndent(value: Double) = copy(paragraphIndent = value.coerceIn(0.0, 2.0).round2())
    fun withParagraphSpacing(value: Double) = copy(paragraphSpacing = value.coerceIn(0.0, 2.0).round2())

    companion object {
        const val MIN_FONT = 0.6
        const val MAX_FONT = 2.5
        const val FONT_STEP = 0.1
    }
}

private fun Double.round2(): Double = Math.round(this * 100) / 100.0

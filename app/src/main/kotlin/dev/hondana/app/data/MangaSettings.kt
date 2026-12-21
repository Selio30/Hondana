package dev.hondana.app.data

import kotlinx.serialization.Serializable

/** Cómo se ajusta cada página a la pantalla en los modos paginados. */
enum class PageScale { FIT_SCREEN, FIT_WIDTH, FIT_HEIGHT }

/** Doble página: nunca, solo con el móvil en horizontal o siempre. */
enum class DoublePage { OFF, LANDSCAPE, ALWAYS }

/** Páginas apaisadas en modo de una página: tal cual, partidas en dos o giradas. */
enum class WidePages { KEEP, SPLIT, ROTATE }

/** Mezcla del filtro de color con la página. */
enum class TintMode { NORMAL, MULTIPLY, SCREEN, OVERLAY, LIGHTEN, DARKEN }

/** Ajustes del lector de manga. Son globales; el modo de lectura sigue siendo por serie. */
@Serializable
data class MangaSettings(
    val scale: PageScale = PageScale.FIT_SCREEN,
    val doublePage: DoublePage = DoublePage.LANDSCAPE,
    /** En doble página, la primera página de cada capítulo (la portada) va sola. */
    val coverAlone: Boolean = true,
    /** Recorta los bordes blancos o negros de cada página. */
    val cropBorders: Boolean = false,
    val grayscale: Boolean = false,
    val invert: Boolean = false,
    /** Oscurecimiento sobre el brillo del sistema: 0 = nada, 0.8 = máximo. */
    val dim: Float = 0f,
    /** Pantallas e-ink: sin animaciones y fondo blanco. */
    val eink: Boolean = false,
    val tapLayout: TapLayout = TapLayout.AUTO,
    val tapInvert: TapInvert = TapInvert.NONE,
    val widePages: WidePages = WidePages.KEEP,
    /** Filtro de color sobre las páginas (p. ej. tono cálido para leer de noche). 0 = apagado. */
    val tintAlpha: Float = 0f,
    val tintColor: Long = 0xFFFF9800,
    val tintMode: TintMode = TintMode.MULTIPLY,
    /** Destello negro o blanco al pasar página, para limpiar el fantasma de las pantallas e-ink. */
    val flash: Boolean = false,
    val flashWhite: Boolean = false,
    /** Cada cuántas páginas destella. */
    val flashEvery: Int = 1,
) {
    fun withDim(value: Float) = copy(dim = value.coerceIn(0f, MAX_DIM))

    companion object {
        const val MAX_DIM = 0.8f
    }
}

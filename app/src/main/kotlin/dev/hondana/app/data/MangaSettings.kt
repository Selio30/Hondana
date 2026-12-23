package dev.hondana.app.data

import dev.hondana.core.model.ReadingMode
import kotlinx.serialization.Serializable

/** Cómo se ajusta cada página a la pantalla en los modos paginados. */
enum class PageScale { FIT_SCREEN, FIT_WIDTH, FIT_HEIGHT }

/** Doble página: nunca, solo con el móvil en horizontal o siempre. */
enum class DoublePage { OFF, LANDSCAPE, ALWAYS }

/** Páginas apaisadas en modo de una página: tal cual, partidas en dos o giradas. */
enum class WidePages { KEEP, SPLIT, ROTATE }

/** Mezcla del filtro de color con la página. */
enum class TintMode { NORMAL, MULTIPLY, SCREEN, OVERLAY, LIGHTEN, DARKEN }

/** Bloqueo de orientación del lector (compartido entre manga y EPUB). */
enum class ReaderOrientation { FREE, PORTRAIT, LANDSCAPE, LOCKED_PORTRAIT, LOCKED_LANDSCAPE, REVERSE_PORTRAIT }

/** Color de fondo del lector de manga. */
enum class ReaderBackground { BLACK, GRAY, WHITE, AUTO }

/** Posición del navegador vertical rápido en modo webtoon/vertical. */
enum class VerticalNavPosition { OFF, RIGHT, LEFT }

/** Velocidad de la animación de zoom por doble toque. */
enum class AnimSpeed { NONE, FAST, NORMAL }

/** Por dónde se empieza a ver una página que no cabe a lo ancho. [AUTO]: por donde se empieza a leer. */
enum class ZoomStart {
    AUTO, LEFT, RIGHT, CENTER;

    /** De 0, la izquierda, a 1, la derecha. */
    fun position(rightToLeft: Boolean): Float = when (this) {
        AUTO -> if (rightToLeft) 1f else 0f
        LEFT -> 0f
        CENTER -> 0.5f
        RIGHT -> 1f
    }
}

/** Ajustes del lector que se pueden fijar por serie (null = usar ajuste global). */
@Serializable
data class SeriesReaderProfile(
    val orientation: ReaderOrientation? = null,
    val scale: PageScale? = null,
    val cropBorders: Boolean? = null,
    val doublePage: DoublePage? = null,
)

/** Ajustes del lector de manga. Son globales; el modo y [SeriesReaderProfile] son por serie. */
@Serializable
data class MangaSettings(
    /** Para el manga sin un modo elegido en su serie. Los webtoon van siempre hacia abajo. */
    val defaultMode: ReadingMode = ReadingMode.PAGED_RTL,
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
    val orientation: ReaderOrientation = ReaderOrientation.FREE,
    val background: ReaderBackground = ReaderBackground.BLACK,
    /** Mostrar el número de página discreto aunque las barras estén ocultas. */
    val showPageNumber: Boolean = true,
    /** Extender el contenido en la zona del notch/cámara. */
    val cutoutShort: Boolean = true,
    /** Margen lateral en modo webtoon/vertical (porcentaje 0–25 %). */
    val webtoonSidePadding: Int = 0,
    /** Navegador vertical rápido en el borde izquierdo o derecho. */
    val verticalNavigator: VerticalNavPosition = VerticalNavPosition.OFF,
    /** Saltar capítulos ya leídos al avanzar automáticamente. */
    val skipReadChapters: Boolean = false,
    /** Invertir botones de volumen (subir = siguiente, bajar = anterior). */
    val invertVolumeKeys: Boolean = false,
    /** Velocidad de animación al hacer doble toque para zoom. */
    val doubleTapAnimSpeed: AnimSpeed = AnimSpeed.NORMAL,
    /** Solo cuenta con [PageScale.FIT_HEIGHT]: con los demás la página cabe a lo ancho. */
    val zoomStart: ZoomStart = ZoomStart.AUTO,
    /** Al tocar Siguiente/Anterior con zoom activo, desplaza la página antes de cambiar. */
    val navigatePan: Boolean = true,
) {
    fun withDim(value: Float) = copy(dim = value.coerceIn(0f, MAX_DIM))

    /** Aplica las anulaciones específicas de la serie sobre los ajustes globales. */
    fun mergedWith(profile: SeriesReaderProfile?): MangaSettings {
        if (profile == null) return this
        return copy(
            orientation = profile.orientation ?: orientation,
            scale = profile.scale ?: scale,
            cropBorders = profile.cropBorders ?: cropBorders,
            doublePage = profile.doublePage ?: doublePage,
        )
    }

    companion object {
        const val MAX_DIM = 0.8f
    }
}

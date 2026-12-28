package dev.hondana.app.data

import kotlinx.serialization.Serializable

/** Modo de tema de la aplicación. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Paletas de color de la aplicación. */
enum class AppPalette { DYNAMIC, INDIGO, TACHIYOMI, MIDNIGHT_DUSK, STRAWBERRY, GREEN_APPLE }

/** Acción al deslizar un capítulo en la ficha de serie. */
enum class SwipeAction { OFF, BOOKMARK, MARK_READ, DOWNLOAD }

/** Orden de la lista de capítulos en la ficha de serie. */
enum class ChapterSort { NUMBER, UPLOAD_DATE, SOURCE, TITLE }

/** Cómo mostrar cada fila de capítulo. */
enum class ChapterDisplay { TITLE, NUMBER }

/** Filtro de tres estados (todos / solo los que cumplen / excluir los que cumplen). */
enum class TriFilter {
    ALL, ONLY, EXCLUDE;

    fun next(): TriFilter = when (this) {
        ALL -> ONLY
        ONLY -> EXCLUDE
        EXCLUDE -> ALL
    }

    fun matches(flag: Boolean): Boolean = when (this) {
        ALL -> true
        ONLY -> flag
        EXCLUDE -> !flag
    }
}

/** Preferencias de filtro, orden y vista de capítulos (global por defecto o por serie). */
@Serializable
data class ChapterPrefs(
    val unread: TriFilter = TriFilter.ALL,
    val downloaded: TriFilter = TriFilter.ALL,
    val bookmarked: TriFilter = TriFilter.ALL,
    val sort: ChapterSort = ChapterSort.NUMBER,
    val descending: Boolean = true,
    val display: ChapterDisplay = ChapterDisplay.TITLE,
    /** Agrupar por tomos los capítulos sueltos, cuando se sabe de cuál es cada uno. */
    val byVolume: Boolean = true,
) {
    val hasFilters: Boolean get() = unread != TriFilter.ALL || downloaded != TriFilter.ALL || bookmarked != TriFilter.ALL
}

/** Preferencias generales y de apariencia de la aplicación. */
@Serializable
data class AppPrefs(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Negro puro (#000000) en modo oscuro para pantallas AMOLED. */
    val amoled: Boolean = false,
    val palette: AppPalette = AppPalette.DYNAMIC,
    /** Extraer un color de acento de la portada en la ficha de serie. */
    val dynamicCoverColor: Boolean = true,
    /** Abrir el último libro o capítulo leído al arrancar la app. */
    val openLastOnStart: Boolean = false,
    /** Modo incógnito: no guarda historial, estadísticas ni sincroniza progreso. */
    val incognito: Boolean = false,
    val chapterSwipeStart: SwipeAction = SwipeAction.BOOKMARK,
    val chapterSwipeEnd: SwipeAction = SwipeAction.MARK_READ,
    val defaultChapterPrefs: ChapterPrefs = ChapterPrefs(),
)

/** Preferencias avanzadas de descargas y gestión de espacio. */
@Serializable
data class DownloadPrefs(
    val onlyWifi: Boolean = true,
    val deleteAfterRead: Boolean = false,
    /** Cuántos capítulos ya leídos se conservan por serie al auto-borrar. */
    val keepLastReadCount: Int = 1,
    /** Si el borrado automático también elimina capítulos con marcador. */
    val deleteBookmarked: Boolean = false,
    /** Descargar automáticamente los capítulos nuevos encontrados al refrescar. */
    val autoDownloadNew: Boolean = false,
    /** Capítulos siguientes que se descargan automáticamente mientras lees (0 = desactivado). */
    val downloadAhead: Int = 0,
    /** Máximo de descargas simultáneas (1–4). */
    val maxConcurrent: Int = 2,
    /** Límite de espacio para descargas en MB (0 = ilimitado). */
    val maxCacheMb: Int = 0,
)

/** Copias de seguridad automáticas programadas. */
@Serializable
data class AutoBackupPrefs(
    /** Cada cuántas horas; 0 = desactivadas. */
    val intervalHours: Int = 24,
    /** Carpeta elegida con el selector de Android; null = «Hondana/Copias». */
    val folderUri: String? = null,
    val maxBackups: Int = 5,
    val lastBackupEpochMs: Long? = null,
    /** Por qué no se pudo guardar la última automática en la carpeta elegida; null = se guardó. */
    val lastError: String? = null,
)

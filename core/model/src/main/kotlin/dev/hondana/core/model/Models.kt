package dev.hondana.core.model

/** Tipo de servidor/fuente del que procede el contenido. */
enum class SourceType { KAVITA, SUWAYOMI, LOCAL }

/** Cómo se lee el contenido: imágenes (manga/manhwa) o texto reflowable (novela ligera). */
enum class MediaKind { MANGA, LIGHT_NOVEL }

/** Modo del lector de imágenes. [PAGED_RTL_LEFT] es manga, como [PAGED_RTL], pero se avanza deslizando a la izquierda. */
enum class ReadingMode {
    PAGED_RTL, PAGED_RTL_LEFT, PAGED_LTR, VERTICAL, WEBTOON;

    /** Página a página, sin desplazarse. */
    val paged: Boolean get() = this != VERTICAL && this != WEBTOON

    /** Se lee de derecha a izquierda: de dos páginas juntas va antes la de la derecha. */
    val rightToLeft: Boolean get() = this == PAGED_RTL || this == PAGED_RTL_LEFT

    /** La página siguiente queda a la izquierda: se llega deslizando a la derecha o tocando a la izquierda. */
    val nextOnLeft: Boolean get() = this == PAGED_RTL
}

/** Identifica de forma única un elemento remoto: fuente + id dentro de esa fuente. */
data class RemoteKey(val sourceId: String, val remoteId: String)

data class Library(
    val key: RemoteKey,
    val name: String,
    val kind: MediaKind,
)

data class Series(
    val key: RemoteKey,
    val title: String,
    val kind: MediaKind,
    val coverUrl: String?,
    val summary: String? = null,
    val authors: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val status: PublicationStatus = PublicationStatus.UNKNOWN,
    val unreadCount: Int? = null,
    /** Enlaces externos conocidos (p. ej. https://myanimelist.net/manga/123). */
    val externalLinks: List<String> = emptyList(),
    /** Cambia cuando en el servidor cambian sus capítulos o lo leído. Solo sirve para comparar; null = el servidor no lo dice. */
    val revision: String? = null,
    /**
     * La distingue de cualquier otra que haya tenido su número: si cambia, ese número es ahora de otra serie, porque el servidor no es el mismo o se ha
     * instalado de cero. Solo sirve para comparar; null = el servidor no lo dice.
     */
    val identity: String? = null,
)

/** Estado de lectura que pone el usuario a una serie (como las listas de ReadEra o MAL). */
enum class ReadingStatus { READING, PLAN_TO_READ, COMPLETED, ON_HOLD, DROPPED }

enum class PublicationStatus {
    ONGOING,
    COMPLETED,
    HIATUS,
    CANCELLED,

    /** Ha terminado, pero en el servidor no están todos sus capítulos. */
    ENDED,
    UNKNOWN,
}

data class Chapter(
    val key: RemoteKey,
    val seriesKey: RemoteKey,
    val title: String,
    /** Número de capítulo; para volúmenes de LN puede ser 0 y usarse [volume]. */
    val number: Float,
    val volume: Float? = null,
    val pageCount: Int? = null,
    val isRead: Boolean = false,
    /** Páginas leídas, base 1: 0 = sin empezar, N = leída hasta la página N. Igual en todas las fuentes. */
    val lastPageRead: Int = 0,
    val uploadedAtEpochMs: Long? = null,
    /** Formato del archivo cuando se puede leer completo (EPUB, CBZ…). */
    val format: ChapterFormat = ChapterFormat.IMAGES,
    /** Cuándo llegó al servidor el archivo que tiene ahora, si lo dice. Se puede sustituir por otro sin que deje de ser el mismo capítulo. */
    val fileSinceEpochMs: Long? = null,
)

enum class ChapterFormat { IMAGES, EPUB, PDF }

/** Una página de imagen lista para cargar con Coil (URL + cabeceras de autenticación). */
data class PageRef(
    val index: Int,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

data class ReadingProgress(
    val chapterKey: RemoteKey,
    /** Páginas leídas, base 1 (misma convención que [Chapter.lastPageRead]). */
    val page: Int,
    val completed: Boolean,
    /** Posición fina dentro del libro (CFI de EPUB/Readium locator), si aplica. */
    val locator: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

/** Página de resultados genérica. */
data class Paged<T>(val items: List<T>, val hasNextPage: Boolean)

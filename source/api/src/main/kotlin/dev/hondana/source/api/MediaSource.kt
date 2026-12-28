package dev.hondana.source.api

import dev.hondana.core.model.Chapter
import dev.hondana.core.model.Library
import dev.hondana.core.model.PageRef
import dev.hondana.core.model.Paged
import dev.hondana.core.model.ReadingProgress
import dev.hondana.core.model.RemoteKey
import dev.hondana.core.model.Series
import dev.hondana.core.model.SourceType
import java.io.IOException

/**
 * Contrato común de cualquier fuente de contenido (Kavita, Suwayomi, archivos locales…).
 * La UI y los repositorios solo conocen esta interfaz.
 */
interface MediaSource {
    /** Id estable de esta instancia (un mismo tipo puede tener varios servidores). */
    val id: String
    val name: String
    val type: SourceType
    val capabilities: Set<SourceCapability>

    /** Comprueba conexión y credenciales. */
    suspend fun ping(): Result<Unit>

    suspend fun getLibraries(): List<Library>

    suspend fun getSeries(library: Library?, page: Int, query: String? = null): Paged<Series>

    suspend fun getSeriesDetail(key: RemoteKey): Series

    suspend fun getChapters(seriesKey: RemoteKey): List<Chapter>

    /** Páginas de imagen de un capítulo (manga). */
    suspend fun getPages(chapter: Chapter): List<PageRef>

    /** URL + cabeceras para descargar el archivo completo (EPUB/CBZ), si la fuente lo permite. */
    suspend fun getDownload(chapter: Chapter): PageRef? = null

    suspend fun getProgress(chapter: Chapter): ReadingProgress?

    suspend fun updateProgress(chapter: Chapter, progress: ReadingProgress)

    /** Portada del volumen al que pertenece un capítulo, si la fuente la tiene. Sin credenciales (ver [authorizeImageUrl]). */
    fun volumeCoverUrl(chapterKey: RemoteKey): String? = null

    /** La del propio capítulo, para los que llevan una distinta de la de su volumen. */
    fun chapterCoverUrl(chapterKey: RemoteKey): String? = null

    /** Cabeceras que Coil debe enviar para portadas y páginas de esta fuente. */
    fun imageHeaders(): Map<String, String> = emptyMap()

    /**
     * Dirección con la que pedir una portada. La que se guarda (base de datos, copias de seguridad…)
     * no lleva credenciales; si el servidor las quiere en la URL, se añaden aquí, justo al pedirla.
     */
    fun authorizeImageUrl(url: String): String = url
}

enum class SourceCapability {
    /** Puede devolver el archivo original para leer offline. */
    DOWNLOAD_FILE,
    /** El servidor puede descargar capítulos por su cuenta (Suwayomi). */
    SERVER_DOWNLOADS,
    /** El servidor puede buscar capítulos nuevos en su origen. */
    FETCH_UPDATES,
    /** Sirve libros reflowables (EPUB). */
    BOOKS,
}

/** Error de autenticación: la UI debe pedir credenciales de nuevo. */
class SourceAuthException(message: String, cause: Throwable? = null) : IOException(message, cause)

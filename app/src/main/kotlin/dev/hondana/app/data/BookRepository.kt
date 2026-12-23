package dev.hondana.app.data

import android.content.Context
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.SeriesEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Libros EPUB: los descarga del servidor a almacenamiento interno y los abre con Readium.
 * Un volumen se descarga una sola vez; las siguientes aperturas leen el archivo local.
 */
class BookRepository(
    private val context: Context,
    private val http: OkHttpClient,
    private val sources: SourceManager,
) {
    private val readiumHttp = DefaultHttpClient()
    private val assetRetriever = AssetRetriever(context.contentResolver, readiumHttp)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(context, readiumHttp, assetRetriever, pdfFactory = null),
    )

    private val dir: File get() = File(context.filesDir, "books").apply { mkdirs() }

    fun cachedFile(chapter: ChapterEntity): File =
        File(dir, "${chapter.sourceId}_${chapter.remoteId.replace(Regex("[^A-Za-z0-9._-]"), "_")}.epub")

    /** Archivo EPUB local del capítulo, descargándolo si aún no está. */
    suspend fun file(series: SeriesEntity, chapter: ChapterEntity): File = withContext(Dispatchers.IO) {
        // Descargado para leer sin conexión: se usa tal cual.
        chapter.downloadedPath?.let(::File)?.takeIf { it.isFile && it.length() > 0 }?.let { return@withContext it }
        val target = cachedFile(chapter)
        if (target.isFile && target.length() > 0) return@withContext target

        val source = sources.await(series.sourceId) ?: throw IOException("Servidor ${series.sourceId} no configurado")
        val ref = source.getDownload(chapter.toModel(series)) ?: throw IOException("${source.name} no permite descargar este libro")
        val request = Request.Builder().url(ref.url).apply { ref.headers.forEach { (k, v) -> header(k, v) } }.build()

        val tmp = File(dir, "${target.name}.part")
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Error ${response.code} al descargar el libro")
            val body = response.body ?: throw IOException("Respuesta vacía al descargar el libro")
            tmp.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        unwrapEpub(tmp, target)
        target
    }

    /**
     * Kavita devuelve el EPUB tal cual, pero si el volumen tiene varios archivos los empaqueta en un ZIP.
     * En ese caso se extrae el primer `.epub`.
     */
    private fun unwrapEpub(downloaded: File, target: File) {
        val isEpub = ZipFile(downloaded).use { zip -> zip.getEntry("mimetype") != null || zip.getEntry("META-INF/container.xml") != null }
        if (isEpub) {
            if (!downloaded.renameTo(target)) throw IOException("No se pudo guardar el libro")
            return
        }
        ZipFile(downloaded).use { zip ->
            val entry = zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".epub", ignoreCase = true) }
                .sortedBy { it.name }
                .firstOrNull() ?: throw IOException("La descarga no contiene ningún EPUB")
            zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
        }
        downloaded.delete()
    }

    suspend fun open(file: File): Publication {
        val asset = assetRetriever.retrieve(file).getOrElse { throw IOException("No se pudo leer el libro: ${it.message}") }
        return opener.open(asset, allowUserInteraction = false).getOrElse {
            asset.close()
            throw IOException("No se pudo abrir el libro: ${it.message}")
        }
    }

    /** Borra los libros abiertos sin descargarlos. Devuelve lo que ocupaban. */
    fun clearCache(): Long = dir.listFiles().orEmpty().sumOf { file -> file.length().takeIf { file.delete() } ?: 0L }

    /** Borra la copia local (p. ej. si estaba corrupta) para volver a descargarla. */
    fun evict(chapter: ChapterEntity) {
        cachedFile(chapter).delete()
    }
}

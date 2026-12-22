package dev.hondana.app.data

import android.content.Context
import dev.hondana.app.data.DownloadRepository.Companion.extensionFor
import dev.hondana.app.data.DownloadRepository.Companion.pageName
import dev.hondana.app.data.DownloadRepository.Companion.safe
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Baja un capítulo al móvil.
 *
 * - Manga: cada página como imagen en una carpeta por capítulo (`0001.jpg`, `0002.png`…).
 * - Novela ligera: el EPUB original de Kavita.
 *
 * Mientras se baja está en una carpeta `.part`: si se corta, la próxima vez solo se piden las páginas que faltan.
 */
class ChapterDownloader(
    private val context: Context,
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val books: BookRepository,
    private val http: OkHttpClient,
) {
    val root: File get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads")

    private fun target(series: SeriesEntity, chapter: ChapterEntity): File {
        val base = File(File(File(root, safe(series.sourceId)), safe(series.remoteId)), safe(chapter.remoteId))
        return if (chapter.format == ChapterFormat.EPUB) File(base, "book.epub") else base
    }

    private fun partial(target: File) = File(target.path + PARTIAL)

    /** [onProgress] recibe valores de 0 a 1. */
    suspend fun download(chapterId: Long, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val chapter = db.chapterDao().get(chapterId) ?: return@withContext
        if (chapter.downloadedPath?.let { File(it).exists() } == true) return@withContext
        val series = db.seriesDao().get(chapter.seriesId) ?: return@withContext
        val target = target(series, chapter)

        if (chapter.format == ChapterFormat.EPUB) {
            val cached = books.file(series, chapter)
            target.parentFile?.mkdirs()
            cached.copyTo(target, overwrite = true)
            books.evict(chapter)
        } else {
            val source = sources.await(series.sourceId) ?: throw IOException("Servidor ${series.sourceId} no configurado")
            val pages = source.getPages(chapter.toModel(series))
            if (pages.isEmpty()) throw IOException("El capítulo no tiene páginas")
            val baseHeaders = source.imageHeaders()
            val tmp = partial(target).apply { mkdirs() }
            pages.forEachIndexed { i, page ->
                ensureActive()
                val existing = tmp.listFiles()?.firstOrNull { it.nameWithoutExtension == pageName(i) }
                if (existing == null || existing.length() == 0L) {
                    val request = Request.Builder().url(page.url)
                        .apply { (baseHeaders + page.headers).forEach { (k, v) -> header(k, v) } }
                        .build()
                    savePage(request, tmp, i)
                }
                onProgress((i + 1f) / pages.size)
            }
            target.deleteRecursively()
            if (!tmp.renameTo(target)) throw IOException("No se pudo guardar el capítulo")
            db.chapterDao().setPageCountIfUnknown(chapter.id, pages.size)
        }
        db.chapterDao().setDownloadedPath(chapter.id, target.path)
    }

    /** Se escribe con otro nombre y se renombra al acabar: una página cortada a medias no cuenta como bajada. */
    private fun savePage(request: Request, dir: File, index: Int) {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} en la página ${index + 1}")
            val body = response.body
            val unfinished = File(dir, UNFINISHED_PAGE + index)
            unfinished.outputStream().use { body.byteStream().copyTo(it) }
            if (!unfinished.renameTo(File(dir, "${pageName(index)}.${extensionFor(body.contentType()?.subtype)}"))) {
                throw IOException("No se pudo guardar la página ${index + 1}")
            }
        }
    }

    suspend fun deletePartial(chapter: ChapterEntity) = withContext(Dispatchers.IO) {
        val series = db.seriesDao().get(chapter.seriesId) ?: return@withContext
        partial(target(series, chapter)).deleteRecursively()
        Unit
    }

    suspend fun deletePartials() = withContext(Dispatchers.IO) {
        root.walkBottomUp().filter { it.isDirectory && it.name.endsWith(PARTIAL) }.toList().forEach { it.deleteRecursively() }
    }

    private companion object {
        const val PARTIAL = ".part"
        const val UNFINISHED_PAGE = "tmp-"
    }
}

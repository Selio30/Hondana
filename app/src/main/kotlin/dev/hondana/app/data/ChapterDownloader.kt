package dev.hondana.app.data

import dev.hondana.app.data.DownloadRepository.Companion.extensionFor
import dev.hondana.app.data.DownloadRepository.Companion.localPages
import dev.hondana.app.data.DownloadRepository.Companion.pageName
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
 * Baja un capítulo al móvil, a `Descargas/{servidor}/{serie}/{capítulo}` de [HondanaFolder].
 *
 * - Manga: cada página como imagen en una carpeta por capítulo (`0001.jpg`, `0002.png`…).
 * - Novela ligera: el EPUB original de Kavita.
 *
 * Mientras se baja lleva `.part`: si se corta, la próxima vez solo se piden las páginas que faltan.
 */
class ChapterDownloader(
    private val folder: HondanaFolder,
    private val db: HondanaDatabase,
    private val sources: SourceManager,
    private val books: BookRepository,
    private val http: OkHttpClient,
) {
    private val roots get() = listOf(folder.sharedDownloads, folder.privateDownloads)

    /** Dónde va cada capítulo de una serie, por su id en el servidor. Los nombres son los que se ven en la app. */
    internal suspend fun targets(series: SeriesEntity): Map<String, File> {
        val sameServer = db.seriesDao().all().filter { it.sourceId == series.sourceId }
        return targets(series, folderNames(sameServer))
    }

    private suspend fun targets(series: SeriesEntity, folders: Map<String, String>): Map<String, File> {
        val base = seriesFolder(series, folders)
        val chapters = db.chapterDao().forSeries(series.id)
        val epubs = chapters.filter { it.format == ChapterFormat.EPUB }.mapTo(HashSet()) { it.remoteId }
        return fileNames(chapters, { it.remoteId }, { it.title }).mapValues { (id, name) -> File(base, if (id in epubs) "$name.epub" else name) }
    }

    private fun seriesFolder(series: SeriesEntity, folders: Map<String, String>) =
        File(File(folder.downloads, fileName(sourceLabel(series.sourceId))), folders.getValue(series.remoteId))

    private fun folderNames(sameServer: List<SeriesEntity>) = fileNames(sameServer, { it.remoteId }, { it.title })

    internal fun partial(target: File) = File(target.path + PARTIAL)

    /** Lo que está a medias lleva otro nombre, así que si existe está entero. */
    private fun isComplete(file: File) = if (file.isDirectory) localPages(file).isNotEmpty() else file.length() > 0

    /** [onProgress] recibe valores de 0 a 1. */
    suspend fun download(chapterId: Long, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val chapter = db.chapterDao().get(chapterId) ?: return@withContext
        if (chapter.downloadedPath?.let { File(it).exists() } == true) return@withContext
        val series = db.seriesDao().get(chapter.seriesId) ?: return@withContext
        folder.prepare()
        val target = targets(series).getValue(chapter.remoteId).let {
            // Ahí puede estar otro que antes se llamaba así: sin esto se darían por buenas sus páginas.
            if (db.chapterDao().ownerOf(it.path, except = chapterId) == null) it
            else File(it.parentFile, it.nameWithoutExtension + " [${DownloadRepository.safe(chapter.remoteId)}]" + if (it.extension == "epub") ".epub" else "")
        }
        if (!isComplete(target)) {
            val tmp = partial(target)
            if (chapter.format == ChapterFormat.EPUB) {
                val cached = books.file(series, chapter, onProgress)
                target.parentFile?.mkdirs()
                cached.copyTo(tmp, overwrite = true)
            } else {
                downloadPages(series, chapter, tmp, onProgress)
            }
            target.deleteRecursively()
            if (!tmp.renameTo(target)) throw IOException("No se pudo guardar el capítulo")
            books.evict(chapter)
        }
        db.chapterDao().setDownloadedPath(chapter.id, target.path)
    }

    private suspend fun downloadPages(series: SeriesEntity, chapter: ChapterEntity, dir: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val source = sources.await(series.sourceId) ?: throw IOException("Servidor ${series.sourceId} no configurado")
        val pages = source.getPages(chapter.toModel(series))
        if (pages.isEmpty()) throw IOException("El capítulo no tiene páginas")
        val baseHeaders = source.imageHeaders()
        dir.mkdirs()
        pages.forEachIndexed { i, page ->
            ensureActive()
            val existing = dir.listFiles()?.firstOrNull { it.nameWithoutExtension == pageName(i) }
            if (existing == null || existing.length() == 0L) {
                val request = Request.Builder().url(page.url)
                    .apply { (baseHeaders + page.headers).forEach { (k, v) -> header(k, v) } }
                    .build()
                savePage(request, dir, i)
            }
            onProgress((i + 1f) / pages.size)
        }
        db.chapterDao().setPageCountIfUnknown(chapter.id, pages.size)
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

    /**
     * Apunta como descargado lo que ya está en la carpeta aunque la app no lo sepa: tras reinstalarla y recuperar una copia no
     * hay que volver a bajarlo. Devuelve cuántos capítulos ha reconocido.
     */
    suspend fun relink(): Int = withContext(Dispatchers.IO) {
        forgetMissing()
        var found = 0
        for ((_, sameServer) in db.seriesDao().all().filter { it.sourceId != LocalLibrary.SOURCE_ID }.groupBy { it.sourceId }) {
            val folders = folderNames(sameServer)
            for (series in sameServer) {
                val present = seriesFolder(series, folders).list()?.mapTo(HashSet()) { it.lowercase() } ?: continue
                val targets = targets(series, folders)
                for (chapter in db.chapterDao().forSeries(series.id).filter { it.downloadedPath == null }) {
                    val target = targets[chapter.remoteId]?.takeIf { it.name.lowercase() in present && isComplete(it) } ?: continue
                    db.chapterDao().setDownloadedPath(chapter.id, target.path)
                    found++
                }
            }
        }
        found
    }

    /** Lo que se haya borrado desde un explorador de archivos deja de salir como descargado, y así se puede volver a bajar. */
    private suspend fun forgetMissing() {
        for (chapter in db.chapterDao().downloaded()) {
            val path = chapter.downloadedPath ?: continue
            if (chapter.sourceId != LocalLibrary.SOURCE_ID && !File(path).exists()) db.chapterDao().moveDownload(chapter.id, path, null)
        }
    }

    /** Borra un capítulo y las carpetas que se queden vacías encima. */
    fun delete(file: File) {
        file.deleteRecursively()
        val root = roots.firstOrNull { file.startsWith(it) } ?: return
        var parent = file.parentFile
        while (parent != null && parent != root && parent.delete()) parent = parent.parentFile // con algo dentro no se deja borrar
    }

    suspend fun deletePartials(chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        for ((seriesId, group) in chapters.groupBy { it.seriesId }) {
            val targets = targets(db.seriesDao().get(seriesId) ?: continue)
            group.forEach { chapter -> targets[chapter.remoteId]?.let { delete(partial(it)) } }
        }
    }

    suspend fun deletePartials() = withContext(Dispatchers.IO) {
        roots.forEach { root -> root.walkBottomUp().filter { it.name.endsWith(PARTIAL) }.toList().forEach(::delete) }
    }

    /** Lo que quede sin apuntar en la carpeta privada. En la compartida puede haber cosas que no son de la app: no se tocan. */
    suspend fun deleteLeftovers() = withContext(Dispatchers.IO) { folder.privateDownloads.deleteRecursively() }

    suspend fun usedBytes(): Long = withContext(Dispatchers.IO) { roots.sumOf { root -> root.walkBottomUp().filter { it.isFile }.sumOf { it.length() } } }

    private companion object {
        const val PARTIAL = ".part"
        const val UNFINISHED_PAGE = "tmp-"
    }
}

package dev.hondana.app.data

import dev.hondana.app.data.DownloadRepository.Companion.extensionFor
import dev.hondana.app.data.DownloadRepository.Companion.localPages
import dev.hondana.app.data.DownloadRepository.Companion.pageName
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.PageRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Date
import java.util.zip.ZipException
import java.util.zip.ZipFile

/**
 * Baja un capítulo al móvil, a `Descargas/{servidor}/{serie}/{capítulo}` de [HondanaFolder].
 *
 * - Manga: cada página como imagen en una carpeta por capítulo (`0001.jpg`, `0002.png`…).
 * - Novela ligera: el EPUB original de Kavita.
 *
 * Un capítulo de manga se pide entero, en un solo archivo, y se saca aquí ([downloadArchive]). Si el servidor no lo da así, página a página.
 *
 * Mientras se baja lleva `.part`: si se corta, la próxima vez solo se pide lo que falta.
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

    /** ¿Está ahí el capítulo entero, y es el que tiene ahora el servidor? */
    private fun holds(file: File, chapter: ChapterEntity) = isComplete(file) && !isStale(file, chapter)

    /** ¿Es de un archivo que el servidor ya no tiene? Se guardó antes de que llegara el de ahora, o no son las mismas páginas. */
    private fun isStale(file: File, chapter: ChapterEntity): Boolean {
        val pages = chapter.pageCount?.takeIf { it > 0 && chapter.fileSinceEpochMs != null && file.isDirectory }
        return isOutdated(file, chapter.fileSinceEpochMs) || pages != null && localPages(file).size != pages
    }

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
        if (!holds(target, chapter)) {
            val tmp = partial(target)
            if (isOutdated(tmp, chapter.fileSinceEpochMs)) tmp.deleteRecursively() // se quedó a medias con el archivo que había antes
            if (chapter.format == ChapterFormat.EPUB) {
                val cached = books.file(series, chapter, onProgress)
                target.parentFile?.mkdirs()
                cached.copyTo(tmp, overwrite = true)
            } else if (!downloadArchive(series, chapter, tmp, onProgress)) {
                downloadPages(series, chapter, tmp, onProgress)
            }
            target.deleteRecursively()
            if (!tmp.renameTo(target)) throw IOException("No se pudo guardar el capítulo")
            books.evict(chapter)
        }
        db.chapterDao().setDownloadedPath(chapter.id, target.path)
        deleteOldCopies(target.parentFile!!, listOf(chapter.copy(downloadedPath = target.path)))
    }

    /**
     * El capítulo en un solo archivo (un CBZ), en vez de una petición por página. Devuelve false, sin dejar nada, si hay que pedirlo página
     * a página: el servidor no lo da así, el usuario no tiene permiso para descargar o el archivo no cuadra.
     */
    private suspend fun downloadArchive(series: SeriesEntity, chapter: ChapterEntity, dir: File, onProgress: (Float) -> Unit): Boolean {
        val archive = File(dir, ARCHIVE)
        if (!archive.exists() && localPages(dir).isNotEmpty()) return false // se empezó página a página: se sigue con las que faltan
        val pages = chapter.pageCount ?: 0
        val ref = if (chapter.format == ChapterFormat.IMAGES && pages > 0) sources.await(series.sourceId)?.getDownload(chapter.toModel(series)) else null
        dir.mkdirs()
        val done = ref != null && fetchArchive(ref, archive, onProgress) && extractPages(archive, dir, pages)
        if (done) archive.delete() else dir.listFiles()?.forEach { it.delete() }
        return done
    }

    /** Si ya hay una parte se pide el resto, siempre que en el servidor siga siendo el mismo archivo: su fecha se guarda en la del nuestro. */
    private suspend fun fetchArchive(ref: PageRef, file: File, onProgress: (Float) -> Unit): Boolean {
        val have = file.length()
        val headers = Headers.Builder().apply {
            ref.headers.forEach { (k, v) -> set(k, v) }
            set("Accept-Encoding", "identity") // comprimido, los bytes que ya se tienen no serían los que cuenta el servidor
            if (have > 0) set("Range", "bytes=$have-").set("If-Range", Date(file.lastModified()))
        }.build()
        http.newCall(Request.Builder().url(ref.url).headers(headers).build()).execute().use { response ->
            when {
                response.code == ALREADY_WHOLE -> return true
                response.code in SERVER_DOWN -> throw IOException("HTTP ${response.code} al descargar el capítulo")
                !response.isSuccessful -> return false
            }
            val already = if (response.code == PARTIAL_CONTENT) have else 0
            try {
                FileOutputStream(file, already > 0).use { response.body.saveTo(it, already, onProgress) }
            } finally {
                response.headers.getDate("Last-Modified")?.let { file.setLastModified(it.time) }
            }
            return true
        }
    }

    /** Saca las páginas con los nombres de siempre. Devuelve false si no es un ZIP o no están justo las que dice el servidor. */
    private suspend fun extractPages(archive: File, dir: File, expected: Int): Boolean {
        try {
            ZipFile(archive).use { zip ->
                val pages = zip.entries().asSequence().filter { !it.isDirectory && LocalLibrary.isImage(it.name) && !it.name.startsWith("__MACOSX") }.toList()
                // Repartidas en carpetas, el orden que les da Kavita puede no ser este.
                if (pages.size != expected || pages.distinctBy { it.name.substringBeforeLast('/', "") }.size > 1) return false
                pages.sortedWith { a, b -> LocalLibrary.naturalCompare(a.name, b.name) }.forEachIndexed { i, page ->
                    currentCoroutineContext().ensureActive()
                    val unfinished = File(dir, UNFINISHED_PAGE + i)
                    zip.getInputStream(page).use { input -> unfinished.outputStream().use { input.copyTo(it) } }
                    keepPage(unfinished, dir, i, page.name.substringAfterLast('.'))
                }
            }
            return true
        } catch (_: ZipException) {
            return false
        } catch (_: EOFException) { // una página dañada: reintentarlo daría lo mismo
            return false
        }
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
            keepPage(unfinished, dir, index, body.contentType()?.subtype)
        }
    }

    private fun keepPage(unfinished: File, dir: File, index: Int, type: String?) {
        if (!unfinished.renameTo(File(dir, "${pageName(index)}.${extensionFor(type)}"))) throw IOException("No se pudo guardar la página ${index + 1}")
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
                    val target = targets[chapter.remoteId]?.takeIf { it.name.lowercase() in present && holds(it, chapter) } ?: continue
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

    /** ¿Se guardó [file] antes de que llegara al servidor el archivo que hay ahora ([since])? */
    fun isOutdated(file: File, since: Long?): Boolean {
        val saved = file.lastModified().takeIf { it > 0 } ?: return false
        return since != null && since - saved > CLOCK_MARGIN_MS
    }

    /** Los libros que se guardan al abrirlos, si en el servidor hay otro archivo desde entonces. */
    fun evictOutdatedBooks(chapters: List<ChapterEntity>) =
        chapters.filter { it.format == ChapterFormat.EPUB && isOutdated(books.cachedFile(it), it.fileSinceEpochMs) }.forEach(books::evict)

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

    /** Lo que quede de un archivo que el servidor ya no tiene, si estos capítulos ya no se van a volver a bajar. */
    suspend fun deleteStale(chapters: List<ChapterEntity>) = withContext(Dispatchers.IO) {
        for ((seriesId, group) in chapters.groupBy { it.seriesId }) {
            val targets = targets(db.seriesDao().get(seriesId) ?: continue)
            for (chapter in group) {
                val target = targets[chapter.remoteId]?.takeIf { it.exists() && isStale(it, chapter) } ?: continue
                if (db.chapterDao().ownerOf(target.path, except = 0) == null) delete(target)
            }
            targets.values.firstOrNull()?.let { deleteOldCopies(it.parentFile!!, group) }
        }
    }

    /** Las copias de antes que se quedaron en la carpeta: de cuando la app no las borraba, o porque se cortó justo antes de hacerlo. */
    suspend fun deleteOldCopies() = withContext(Dispatchers.IO) {
        db.chapterDao().downloaded().filter { it.sourceId != LocalLibrary.SOURCE_ID }.groupBy { File(it.downloadedPath!!).parentFile!! }
            .forEach { (dir, chapters) -> deleteOldCopies(dir, chapters) }
    }

    /**
     * Si en el servidor un capítulo cambia de archivo y también de nombre, lo de ahora va a otra carpeta de [dir] y la de antes ya no la usa nadie. Como
     * ahí puede haber cosas que no son de la app, solo se borra lo que es seguro que es eso: lleva el número de uno de estos capítulos, es más antigua
     * que la que se usa y dentro solo hay páginas con los nombres que les pone la app.
     */
    private suspend fun deleteOldCopies(dir: File, chapters: List<ChapterEntity>) {
        val byNumber = chapters.groupBy { it.number }
        val old = dir.listFiles().orEmpty().filter { file ->
            val number = ComicInfo.numberFromName(file.name.substringBeforeLast(" [") + ".") // sin el id que se pone a los repetidos
            !file.name.endsWith(PARTIAL) && byNumber[number].orEmpty().any { isOutdated(file, current(it)) } && hasOnlyPages(file)
        }
        if (old.isEmpty()) return
        val used = db.chapterDao().downloaded().mapTo(HashSet()) { it.downloadedPath!!.lowercase() }
        old.filter { it.path.lowercase() !in used }.forEach(::delete)
    }

    /** De cuándo es la copia que se usa o, si no hay ninguna, el archivo del servidor. Este no basta: al volver atrás, el de ahora es el más antiguo. */
    private fun current(chapter: ChapterEntity): Long? = chapter.downloadedPath?.let { File(it).lastModified() } ?: chapter.fileSinceEpochMs

    private fun hasOnlyPages(dir: File): Boolean {
        val files = dir.listFiles()?.sortedBy { it.name }.orEmpty()
        return files.isNotEmpty() && files.withIndex().all { (i, file) -> file.isFile && file.nameWithoutExtension == pageName(i) }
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

        /** El capítulo entero, dentro de su carpeta `.part`, hasta que se sacan las páginas. */
        const val ARCHIVE = "capitulo.zip"
        const val PARTIAL_CONTENT = 206

        /** Se pide lo que sigue al final: ya estaba entero. */
        const val ALREADY_WHOLE = 416
        val SERVER_DOWN = 502..504
    }
}

/** Guarda lo que llega, según llega; al pausar o cancelar se corta aquí. [already]: lo que ya se tenía. [onProgress]: de 0 a 1, si se sabe cuánto ocupa. */
internal suspend fun ResponseBody.saveTo(out: OutputStream, already: Long = 0, onProgress: (Float) -> Unit) {
    val size = contentLength()
    val input = byteStream()
    val buffer = ByteArray(64 * 1024)
    var done = already
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
        done += read
        if (size > 0) onProgress(done.toFloat() / (already + size))
    }
}

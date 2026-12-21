package dev.hondana.app.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.model.ChapterFormat
import dev.hondana.core.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.readium.r2.shared.publication.services.cover
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Libros y cómics guardados en el móvil (EPUB y CBZ). Se copian dentro de la app y se añaden a la
 * biblioteca como una fuente más, "local": se leen igual que una descarga y su progreso no se envía
 * a ningún servidor (sí a MyAnimeList si se vinculan).
 */
class LocalLibrary(
    private val context: Context,
    private val db: HondanaDatabase,
    private val books: BookRepository,
) {
    private val root = File(context.filesDir, "local")

    /** Importa un archivo elegido por el usuario. Devuelve el id de la serie creada. */
    suspend fun import(uri: Uri): Long = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: "Archivo"
        val type = typeOf(name, context.contentResolver.getType(uri))
            ?: throw IOException("Formato no compatible: solo EPUB y CBZ")
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        try {
            when (type) {
                Type.EPUB -> importEpub(uri, name, id, dir)
                Type.CBZ -> importCbz(uri, name, id, dir)
            }
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    private suspend fun importEpub(uri: Uri, name: String, id: String, dir: File): Long {
        val file = File(dir, "book.epub")
        copy(uri, file)
        val publication = books.open(file)
        val coverFile = File(dir, "cover.jpg")
        val title: String
        val authors: String
        val summary: String?
        try {
            publication.cover()?.let { bitmap -> coverFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
            title = publication.metadata.title?.takeIf { it.isNotBlank() } ?: titleFrom(name)
            authors = publication.metadata.authors.joinToString(", ") { it.name }
            summary = publication.metadata.description
        } finally {
            publication.close()
        }
        return insert(
            id, title, MediaKind.LIGHT_NOVEL, ChapterFormat.EPUB, file,
            cover = coverFile.takeIf { it.exists() }, authors = authors, summary = summary, pages = null,
        )
    }

    private suspend fun importCbz(uri: Uri, name: String, id: String, dir: File): Long {
        val pages = File(dir, "pages").apply { mkdirs() }
        val entries = ArrayList<String>()
        // Primero se extraen con su nombre original; luego se renumeran en orden natural.
        val extracted = File(dir, "raw").apply { mkdirs() }
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val entryName = entry.name
                    if (!entry.isDirectory && isImage(entryName) && !entryName.startsWith("__MACOSX")) {
                        val target = File(extracted, entries.size.toString())
                        target.outputStream().use { zip.copyTo(it) }
                        entries += entryName
                    }
                    entry = zip.nextEntry
                }
            }
        } ?: throw IOException("No se pudo abrir el archivo")
        if (entries.isEmpty()) throw IOException("El CBZ no contiene imágenes")
        val order = entries.indices.sortedWith { a, b -> naturalCompare(entries[a], entries[b]) }
        order.forEachIndexed { page, index ->
            val ext = entries[index].substringAfterLast('.', "jpg").lowercase()
            File(extracted, index.toString()).renameTo(File(pages, "%04d.%s".format(page + 1, ext)))
        }
        extracted.deleteRecursively()
        val first = DownloadRepository.localPages(pages).firstOrNull()
        return insert(id, titleFrom(name), MediaKind.MANGA, ChapterFormat.IMAGES, pages, cover = first, authors = "", summary = null, pages = entries.size)
    }

    private suspend fun insert(
        id: String,
        title: String,
        kind: MediaKind,
        format: ChapterFormat,
        content: File,
        cover: File?,
        authors: String,
        summary: String?,
        pages: Int?,
    ): Long {
        val seriesId = db.seriesDao().insert(
            SeriesEntity(
                sourceId = SOURCE_ID, remoteId = id, title = title, kind = kind,
                coverUrl = cover?.toURI()?.toString(), summary = summary, authors = authors,
            ),
        )
        db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    seriesId = seriesId, sourceId = SOURCE_ID, remoteId = id, title = title, number = 1f, volume = null,
                    pageCount = pages, isRead = false, lastPageRead = 0, format = format,
                    uploadedAtEpochMs = System.currentTimeMillis(), downloadedPath = content.absolutePath,
                ),
            ),
        )
        return seriesId
    }

    /** Quita un libro local de la biblioteca y borra su copia. */
    suspend fun remove(seriesId: Long) = withContext(Dispatchers.IO) {
        val series = db.seriesDao().get(seriesId)?.takeIf { it.sourceId == SOURCE_ID } ?: return@withContext
        val chapters = db.chapterDao().forSeries(seriesId)
        db.chapterDao().deleteAll(chapters.map { it.id })
        db.seriesDao().delete(seriesId)
        File(root, series.remoteId).deleteRecursively()
    }

    private fun copy(uri: Uri, target: File) {
        context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            ?: throw IOException("No se pudo abrir el archivo")
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment

    enum class Type { EPUB, CBZ }

    companion object {
        const val SOURCE_ID = "local"

        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")

        fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

        /** Tipo del archivo por su extensión o, si no la tiene, por su tipo MIME. */
        fun typeOf(name: String, mime: String?): Type? = when (name.substringAfterLast('.', "").lowercase()) {
            "epub" -> Type.EPUB
            "cbz", "zip" -> Type.CBZ
            else -> when (mime) {
                "application/epub+zip" -> Type.EPUB
                "application/x-cbz", "application/vnd.comicbook+zip", "application/zip" -> Type.CBZ
                else -> null
            }
        }

        /** Título a partir del nombre del archivo: sin extensión y con espacios en vez de _. */
        fun titleFrom(fileName: String): String =
            fileName.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "Sin título" }

        /** Orden natural: "pag2" va antes que "pag10". */
        fun naturalCompare(a: String, b: String): Int {
            val chunk = Regex("\\d+|\\D+")
            val x = chunk.findAll(a.lowercase()).map { it.value }.toList()
            val y = chunk.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(x.size, y.size)) {
                val p = x[i]
                val q = y[i]
                val cmp = if (p[0].isDigit() && q[0].isDigit()) {
                    p.trimStart('0').length.compareTo(q.trimStart('0').length).takeIf { it != 0 }
                        ?: p.trimStart('0').compareTo(q.trimStart('0'))
                } else {
                    p.compareTo(q)
                }
                if (cmp != 0) return cmp
            }
            return x.size.compareTo(y.size)
        }
    }
}

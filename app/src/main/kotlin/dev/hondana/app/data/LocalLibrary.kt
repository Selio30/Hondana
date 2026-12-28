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
import dev.hondana.core.model.ReadingMode
import dev.hondana.core.model.withoutHtml
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val settings: SettingsRepository? = null,
    private val own: OwnTracking? = null,
    private val covers: VolumeCovers? = null,
) {
    private val root = File(context.filesDir, "local")

    /** Lo importado: su serie y si es nuevo. */
    data class Imported(val seriesId: Long, val isNew: Boolean)

    /** De uno en uno: el mismo archivo abierto dos veces seguidas entraría dos veces. */
    private val importing = Mutex()

    /**
     * Importa un archivo elegido por el usuario. Si el archivo dice a qué serie pertenece (ComicInfo.xml,
     * metadatos del EPUB) o viene de una carpeta con nombre de serie ([seriesHint]), se añade como
     * capítulo/volumen a la serie local con ese título. Uno que ya estaba no se añade otra vez: además de poder
     * abrirse dos veces, Android repite el último que se abrió con la app cuando esta se actualiza.
     */
    suspend fun import(uri: Uri, seriesHint: String? = null): Imported = importing.withLock { withContext(Dispatchers.IO) { importNew(uri, seriesHint) } }

    private suspend fun importNew(uri: Uri, seriesHint: String?): Imported {
        val name = displayName(uri) ?: "Archivo"
        val type = typeOf(name, context.contentResolver.getType(uri))
            ?: throw IOException("Formato no compatible: solo EPUB, CBZ y PDF")
        val mark = mark(uri)
        seriesWith(mark)?.let { return Imported(it, isNew = false) }
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        try {
            File(dir, MARK).writeText(mark)
            val series = when (type) {
                Type.EPUB -> importEpub(uri, name, id, dir, seriesHint)
                Type.CBZ -> importCbz(uri, name, id, dir, seriesHint)
                Type.PDF -> importPdf(uri, name, id, dir, seriesHint)
            }
            return Imported(series, isNew = true)
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** La serie en la que ya está ese archivo, si se conserva su copia. */
    private suspend fun seriesWith(mark: String): Long? =
        db.seriesDao().allForSource(SOURCE_ID).flatMap { db.chapterDao().forSeries(it.id) }.firstOrNull { chapter ->
            val content = chapter.downloadedPath?.let(::File)?.takeIf { it.exists() } ?: return@firstOrNull false
            val saved = File(content.parentFile, MARK)
            when {
                saved.exists() -> saved.readText() == mark
                // Importado antes de que se apuntara: de un EPUB o un PDF queda el propio archivo.
                else -> content.isFile && content.length() == mark.substringBefore(' ').toLong() && content.inputStream().use(::mark) == mark
            }
        }?.seriesId

    /** Tamaño y huella de un archivo: lo reconocen aunque se llame de otra forma o venga de otro sitio. */
    private fun mark(uri: Uri): String = context.contentResolver.openInputStream(uri)?.use(::mark) ?: throw IOException("No se pudo abrir el archivo")

    private fun mark(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        var size = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
            size += read
        }
        return "$size ${digest.digest().toHexString()}"
    }

    private suspend fun importPdf(uri: Uri, name: String, id: String, dir: File, seriesHint: String?): Long {
        val file = File(dir, "book.pdf")
        copy(uri, file)
        val count = PdfPageFetcher.pageCount(file)
        if (count <= 0) throw IOException("El PDF no contiene páginas")
        val coverFile = File(dir, COVER)
        PdfPageFetcher.renderPage(file, 0, maxWidth = 600)?.let { bitmap ->
            coverFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            bitmap.recycle()
        }
        val title = titleFrom(name)
        val number = if (seriesHint != null) ComicInfo.numberFromName(name) else null
        return insert(
            id, title, MediaKind.MANGA, ChapterFormat.PDF, file,
            cover = coverFile.takeIf { it.exists() }, authors = "", summary = null, pages = count,
            group = seriesHint, number = number,
        )
    }

    /** Re-vincula un archivo local desaparecido sin perder progreso, marcadores ni citas. */
    suspend fun relink(chapterId: Long, uri: Uri) = withContext(Dispatchers.IO) {
        val chapter = db.chapterDao().get(chapterId) ?: throw IOException("Capítulo no encontrado")
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        try {
            File(dir, MARK).writeText(mark(uri))
            val target = when (chapter.format) {
                ChapterFormat.EPUB -> File(dir, "book.epub").also { copy(uri, it) }
                ChapterFormat.PDF -> File(dir, "book.pdf").also { copy(uri, it) }
                ChapterFormat.IMAGES -> {
                    val pages = File(dir, "pages").apply { mkdirs() }
                    val extracted = File(dir, "raw").apply { mkdirs() }
                    val entries = ArrayList<String>()
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        ZipInputStream(input.buffered()).use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                if (!entry.isDirectory && isImage(entry.name) && !entry.name.startsWith("__MACOSX")) {
                                    File(extracted, entries.size.toString()).outputStream().use { zip.copyTo(it) }
                                    entries += entry.name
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
                    pages
                }
            }
            db.chapterDao().setDownloadedPath(chapterId, target.absolutePath)
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    private suspend fun importEpub(uri: Uri, name: String, id: String, dir: File, seriesHint: String?): Long {
        val file = File(dir, "book.epub")
        copy(uri, file)
        val publication = books.open(file)
        val coverFile = File(dir, COVER)
        val title: String
        val authors: String
        val summary: String?
        val group: String?
        val position: Float?
        try {
            publication.cover()?.let { bitmap -> coverFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
            title = publication.metadata.title?.takeIf { it.isNotBlank() } ?: titleFrom(name)
            authors = publication.metadata.authors.joinToString(", ") { it.name }
            summary = publication.metadata.description?.withoutHtml()?.ifEmpty { null }
            val collection = publication.metadata.belongsToSeries.firstOrNull()
            group = collection?.name?.takeIf { it.isNotBlank() } ?: seriesHint
            position = collection?.position?.toFloat() ?: if (group != null) ComicInfo.numberFromName(name) else null
        } finally {
            publication.close()
        }
        return insert(
            id, title, MediaKind.LIGHT_NOVEL, ChapterFormat.EPUB, file,
            cover = coverFile.takeIf { it.exists() }, authors = authors, summary = summary, pages = null,
            group = group, number = position,
        )
    }

    private suspend fun importCbz(uri: Uri, name: String, id: String, dir: File, seriesHint: String?): Long {
        var info: ComicInfo? = null
        val pages = File(dir, "pages").apply { mkdirs() }
        val entries = ArrayList<String>()
        // Primero se extraen con su nombre original; luego se renumeran en orden natural.
        val extracted = File(dir, "raw").apply { mkdirs() }
        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val entryName = entry.name
                    if (!entry.isDirectory && entryName.substringAfterLast('/').equals(ComicInfo.FILE_NAME, ignoreCase = true)) {
                        info = ComicInfo.parse(zip.readBytes().inputStream())
                    } else if (!entry.isDirectory && isImage(entryName) && !entryName.startsWith("__MACOSX")) {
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
        val meta = info
        val group = meta?.series ?: seriesHint
        val number = meta?.number ?: ComicInfo.numberFromName(name)
        val title = meta?.title?.let { t -> number?.let { "${chapterLabel(it)}: $t" } ?: t }
            ?: if (group != null && number != null) chapterLabel(number) else titleFrom(name)
        return insert(
            id, title, MediaKind.MANGA, ChapterFormat.IMAGES, pages, cover = first,
            authors = meta?.writer.orEmpty(), summary = meta?.summary, pages = entries.size,
            group = group, number = number, volume = meta?.volume, genres = meta?.genres.orEmpty(),
            // Si en Ajustes ya se lee de derecha a izquierda no hace falta decirlo: así sigue también el gesto elegido allí.
            readingMode = ReadingMode.PAGED_RTL.takeIf { meta?.rightToLeft == true && settings?.manga?.first()?.defaultMode?.rightToLeft != true },
        )
    }

    private fun chapterLabel(number: Float) = "Capítulo " + if (number % 1f == 0f) number.toInt().toString() else number.toString()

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
        group: String? = null,
        number: Float? = null,
        volume: Int? = null,
        genres: List<String> = emptyList(),
        readingMode: ReadingMode? = null,
    ): Long {
        // Capítulo de una serie que ya está en el móvil: se añade a ella.
        val existing = group?.let { g ->
            db.seriesDao().all().firstOrNull { it.sourceId == SOURCE_ID && it.kind == kind && it.title.equals(g.trim(), ignoreCase = true) }
        }
        val seriesId = existing?.id ?: db.seriesDao().insert(
            SeriesEntity(
                sourceId = SOURCE_ID, remoteId = id, title = group?.trim() ?: title, kind = kind,
                coverUrl = cover?.imageUrl(), summary = summary, authors = authors,
                genres = genres.joinToString(", "), readingMode = readingMode,
                addedAtEpochMs = System.currentTimeMillis(),
            ),
        )
        // El primer capítulo importado puede no traer el sentido de lectura: lo fija el primero que lo diga.
        if (existing != null && existing.readingMode == null && readingMode != null) {
            db.seriesDao().setReadingMode(existing.id, readingMode)
        }
        val before = db.chapterDao().unsorted(seriesId)
        val chapterNumber = number ?: ((before.maxOfOrNull { it.number } ?: 0f) + 1f)
        db.chapterDao().insertAll(
            listOf(
                ChapterEntity(
                    seriesId = seriesId, sourceId = SOURCE_ID, remoteId = id, title = title, number = chapterNumber, volume = volume?.toFloat(),
                    pageCount = pages, isRead = false, lastPageRead = 0, format = format,
                    uploadedAtEpochMs = System.currentTimeMillis(), downloadedPath = content.absolutePath,
                ),
            ),
        )
        own?.arrived(seriesId, before)
        covers?.refresh(seriesId)
        return seriesId
    }

    /** Quita un libro local de la biblioteca y borra su copia. */
    suspend fun remove(seriesId: Long) = withContext(Dispatchers.IO) {
        val series = db.seriesDao().get(seriesId)?.takeIf { it.sourceId == SOURCE_ID } ?: return@withContext
        val chapters = db.chapterDao().forSeries(seriesId)
        db.chapterDao().deleteAll(chapters.map { it.id })
        db.seriesDao().delete(seriesId)
        // Cada capítulo importado tiene su carpeta (la del primero coincide con la de la serie).
        (chapters.map { it.remoteId } + series.remoteId).distinct().forEach { File(root, it).deleteRecursively() }
    }

    private fun copy(uri: Uri, target: File) {
        context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            ?: throw IOException("No se pudo abrir el archivo")
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment

    enum class Type { EPUB, CBZ, PDF }

    companion object {
        const val SOURCE_ID = "local"

        /** La portada de un libro, junto a él. */
        const val COVER = "cover.jpg"

        /** Dentro de la carpeta de cada archivo importado, su tamaño y su huella. */
        private const val MARK = "origen.txt"

        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif")

        fun isImage(name: String) = name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS

        /** Tipo del archivo por su extensión o, si no la tiene, por su tipo MIME. */
        fun typeOf(name: String, mime: String?): Type? = when (name.substringAfterLast('.', "").lowercase()) {
            "epub" -> Type.EPUB
            "cbz", "zip" -> Type.CBZ
            "pdf" -> Type.PDF
            else -> when (mime) {
                "application/epub+zip" -> Type.EPUB
                "application/x-cbz", "application/vnd.comicbook+zip", "application/zip" -> Type.CBZ
                "application/pdf" -> Type.PDF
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

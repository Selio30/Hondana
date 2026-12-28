package dev.hondana.app.data

import android.content.Context
import coil3.disk.DiskCache
import java.io.File
import okio.Path.Companion.toOkioPath

/**
 * Las imágenes que se guardan para no volver a pedirlas. Las portadas van aparte de las páginas que se leen sin descargar: juntas, unos cuantos
 * capítulos las echaban, y las de los tomos no se pueden pedir desde cualquier red. Tampoco están entre lo que Android borra si falta sitio.
 */
class ImageCache(context: Context, pagesMax: Long = PAGES_MAX) : DiskCache {

    private val covers = DiskCache.Builder().directory(File(context.filesDir, "portadas").toOkioPath()).maxSizeBytes(COVERS_MAX).build()
    private val pages = DiskCache.Builder().directory(File(context.cacheDir, "coil3_disk_cache").toOkioPath()).maxSizeBytes(pagesMax).build()

    private fun of(key: String) = if (key.startsWith(PAGE)) pages else covers

    /** Hasta la 0.12.4 iban todas juntas: las portadas que siguen donde las páginas también valen. */
    override fun openSnapshot(key: String): DiskCache.Snapshot? = of(key).openSnapshot(key) ?: pages.openSnapshot(key)
    override fun openEditor(key: String): DiskCache.Editor? = of(key).openEditor(key)
    override fun remove(key: String): Boolean = covers.remove(key) or pages.remove(key)

    override val size: Long get() = covers.size + pages.size
    override val maxSize: Long get() = covers.maxSize + pages.maxSize
    override val directory get() = covers.directory
    override val fileSystem get() = covers.fileSystem

    override fun clear() {
        covers.clear()
        pages.clear()
    }

    override fun shutdown() {
        covers.shutdown()
        pages.shutdown()
    }

    /** Solo las páginas. Devuelve cuántos bytes ha liberado. */
    fun clearPages(): Long = pages.size.also { pages.clear() }

    companion object {
        private const val PAGE = "pagina:"
        private const val COVERS_MAX = 1024L * 1024 * 1024
        private const val PAGES_MAX = 250L * 1024 * 1024

        /** Con qué clave se guarda una página. Las demás imágenes, con su dirección. */
        fun pageKey(url: String): String = PAGE + url
    }
}

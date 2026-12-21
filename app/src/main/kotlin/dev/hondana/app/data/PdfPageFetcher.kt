package dev.hondana.app.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fetcher de Coil para páginas PDF locales (`hondana-pdf://<encoded-abs-path>?page=0`).
 * Usa el [PdfRenderer] nativo de Android serializado con un [Mutex] (solo admite una página abierta).
 */
class PdfPageFetcher(private val uri: Uri) : Fetcher {

    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        val rawPath = uri.schemeSpecificPart.substringBefore('?').removePrefix("//")
        val path = Uri.decode(rawPath)
        val pageIndex = uri.getQueryParameter("page")?.toIntOrNull() ?: return@withContext null
        val file = File(path)
        if (!file.exists()) return@withContext null
        val bitmap = renderPage(file, pageIndex, maxWidth = 1800) ?: return@withContext null
        ImageFetchResult(image = bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<coil3.Uri> {
        override fun create(data: coil3.Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != SCHEME) return null
            return PdfPageFetcher(Uri.parse(data.toString()))
        }
    }

    companion object {
        const val SCHEME = "hondana-pdf"
        private val lock = Mutex()

        suspend fun pageCount(file: File): Int = withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext 0
            lock.withLock {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { it.pageCount }
                }
            }
        }

        suspend fun renderPage(file: File, index: Int, maxWidth: Int = 1800): Bitmap? = withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            lock.withLock {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (index !in 0 until renderer.pageCount) return@use null
                        renderer.openPage(index).use { page ->
                            val scale = (maxWidth.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.5f, 3f)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bitmap.eraseColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmap
                        }
                    }
                }
            }
        }
    }
}

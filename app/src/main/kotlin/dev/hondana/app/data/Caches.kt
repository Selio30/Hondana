package dev.hondana.app.data

import android.content.Context
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lo que se guarda para no volver a pedirlo al servidor: las imágenes vistas y los libros abiertos sin descargarlos. */
class Caches(private val context: Context, private val books: BookRepository) {

    /** Lo borra todo y devuelve cuántos bytes ha liberado. Las descargas no se tocan. */
    suspend fun clear(): Long = withContext(Dispatchers.IO) {
        val images = SingletonImageLoader.get(context)
        val freed = (images.diskCache?.size ?: 0) + books.clearCache()
        images.memoryCache?.clear()
        images.diskCache?.clear()
        freed
    }
}

package dev.hondana.app.data

import android.content.Context
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lo que se guarda para no volver a pedirlo al servidor: las páginas y los libros que se leen sin descargarlos. */
class Caches(private val context: Context, private val books: BookRepository, private val images: ImageCache) {

    /** Lo borra y devuelve cuántos bytes ha liberado. Las descargas y las portadas no se tocan. */
    suspend fun clear(): Long = withContext(Dispatchers.IO) {
        SingletonImageLoader.get(context).memoryCache?.clear()
        images.clearPages() + books.clearCache()
    }
}

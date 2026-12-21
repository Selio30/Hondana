package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.content.Context
import android.graphics.Bitmap
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Portadas elegidas por el usuario (una página del lector). Se guardan en la app, no en el servidor. */
class Covers(context: Context, private val db: HondanaDatabase) {

    private val dir = File(context.filesDir, "covers")

    suspend fun set(seriesId: Long, bitmap: Bitmap) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        // Nombre con la hora: así Coil no reutiliza la portada anterior de su caché.
        val file = File(dir, "$seriesId-${System.currentTimeMillis()}.jpg")
        val scaled = if (bitmap.width > MAX_WIDTH) {
            Bitmap.createScaledBitmap(bitmap, MAX_WIDTH, bitmap.height * MAX_WIDTH / bitmap.width, true)
        } else {
            bitmap
        }
        file.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val previous = db.seriesDao().get(seriesId)?.customCover
        db.seriesDao().setCustomCover(seriesId, file.toURI().toString())
        previous?.let(::deleteFile)
    }

    /** Vuelve a la portada del servidor. */
    suspend fun reset(seriesId: Long) = withContext(Dispatchers.IO) {
        val previous = db.seriesDao().get(seriesId)?.customCover ?: return@withContext
        db.seriesDao().setCustomCover(seriesId, null)
        deleteFile(previous)
    }

    private fun deleteFile(uri: String) {
        runCatchingCancellable { File(java.net.URI(uri)).takeIf { it.parentFile == dir }?.delete() }
    }

    private companion object {
        const val MAX_WIDTH = 900
    }
}

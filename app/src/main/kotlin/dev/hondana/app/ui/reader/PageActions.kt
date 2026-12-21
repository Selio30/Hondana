package dev.hondana.app.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Acciones de la pulsación larga sobre una página: guardar, compartir y copiar la imagen. */
object PageActions {

    /** La página a tamaño completo (de la caché de Coil si ya se ha visto). */
    suspend fun bitmap(context: Context, url: String): Bitmap {
        val request = ImageRequest.Builder(context).data(url).size(Size.ORIGINAL).allowHardware(false).build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
            ?: throw IOException("No se pudo cargar la página")
        return result.image.toBitmap()
    }

    /** Guarda en Imágenes/Hondana. Devuelve dónde ha quedado, para decírselo al usuario. */
    suspend fun save(context: Context, bitmap: Bitmap, name: String): String = withContext(Dispatchers.IO) {
        val fileName = "${name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)}.jpg"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Hondana")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("No se pudo crear la imagen")
            context.contentResolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            "Imágenes/Hondana"
        } else {
            // Android 8 y 9: sin permiso de almacenamiento, en la carpeta de imágenes de la app.
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Hondana").apply { mkdirs() }
            File(dir, fileName).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            dir.absolutePath
        }
    }

    /** Copia temporal compartible con otras apps (se sobrescribe cada vez). */
    suspend fun shareableUri(context: Context, bitmap: Bitmap): Uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "pagina.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    fun share(context: Context, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copy(context: Context, uri: Uri) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newUri(context.contentResolver, "Página", uri))
    }
}

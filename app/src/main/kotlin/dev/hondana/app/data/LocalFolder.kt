package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Carpeta del móvil vigilada: los EPUB y CBZ nuevos que aparezcan en ella (o en sus subcarpetas) se
 * añaden solos a la biblioteca. Una subcarpeta con el nombre de una serie agrupa sus archivos.
 */
class LocalFolder(private val context: Context, private val local: LocalLibrary) {

    data class Result(val imported: Int, val failed: List<String>)

    private val store get() = context.settingsStore
    private val lock = Mutex()

    val folder: Flow<Uri?> = store.data.map { p -> p[FOLDER]?.let(Uri::parse) }

    /** Guarda la carpeta elegida con el selector del sistema y conserva el permiso de lectura. */
    suspend fun set(tree: Uri?) {
        val previous = folder.first()
        if (previous != null && previous != tree) {
            runCatchingCancellable { context.contentResolver.releasePersistableUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        if (tree != null) context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        store.edit { p ->
            if (tree == null) p.remove(FOLDER) else p[FOLDER] = tree.toString()
            // Los archivos ya presentes en una carpeta nueva también se importan.
            p.remove(SEEN)
        }
    }

    /** Busca archivos nuevos e importa los que no se habían visto. */
    suspend fun scan(): Result = lock.withLock {
        val tree = folder.first() ?: return Result(0, emptyList())
        val seen = store.data.first()[SEEN].orEmpty()
        val files = withContext(Dispatchers.IO) { list(tree) }
        // Vacía de repente: es más fácil que la tarjeta no esté puesta que haberlo borrado todo. Olvidarlo lo importaría otra vez al volver.
        if (files.isEmpty()) return Result(0, emptyList())
        var imported = 0
        val failed = ArrayList<String>()
        val nowSeen = HashSet<String>()
        for (file in files) {
            val key = "${file.documentId}|${file.size}"
            nowSeen += key
            if (key in seen) continue
            runCatchingCancellable { local.import(file.uri, seriesHint = file.parentName) }
                .onSuccess { if (it.isNew) imported++ }
                .onFailure { failed += file.name }
            // Uno a uno, por si se corta a la mitad: si no, la próxima vez se importarían otra vez los ya importados. También los
            // fallidos, para no reintentarlos en cada escaneo (sí si cambian de tamaño).
            store.edit { it[SEEN] = it[SEEN].orEmpty() + key }
        }
        store.edit { it[SEEN] = nowSeen }
        Result(imported, failed)
    }

    private data class Entry(val uri: Uri, val documentId: String, val name: String, val size: Long, val parentName: String?)

    private fun list(tree: Uri): List<Entry> {
        val out = ArrayList<Entry>()
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        fun walk(documentId: String, folderName: String?, depth: Int) {
            if (depth > MAX_DEPTH) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
            val columns = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            context.contentResolver.query(children, columns, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(id, name, depth + 1)
                    } else if (LocalLibrary.typeOf(name, mime) != null) {
                        out += Entry(DocumentsContract.buildDocumentUriUsingTree(tree, id), id, name, c.getLong(3), folderName)
                    }
                }
            }
        }
        walk(rootId, null, 0)
        return out
    }

    private companion object {
        val FOLDER = stringPreferencesKey("watched_folder")
        val SEEN = stringSetPreferencesKey("watched_folder_seen")
        const val MAX_DEPTH = 4
    }
}

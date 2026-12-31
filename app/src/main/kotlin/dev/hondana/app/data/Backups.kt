package dev.hondana.app.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Cuándo y dónde se hacen las copias de seguridad ([Backup]). Van a «Hondana/Copias», sin tener que elegir nada, o a la
 * carpeta que se elija, que puede estar en una tarjeta o en un USB. De las automáticas solo se guardan las últimas
 * [AutoBackupPrefs.maxBackups]; las hechas a mano no se borran nunca.
 */
class Backups(
    private val context: Context,
    private val backup: Backup,
    private val settings: SettingsRepository,
    private val folder: HondanaFolder,
) {
    /** Programa las automáticas. */
    fun schedule(prefs: AutoBackupPrefs) {
        val work = WorkManager.getInstance(context)
        if (prefs.intervalHours <= 0) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(prefs.intervalHours.toLong(), TimeUnit.HOURS)
            .setInitialDelay(prefs.intervalHours.toLong(), TimeUnit.HOURS)
            .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** Si las automáticas están puestas y aún no se ha hecho ninguna, hace la primera sin esperar a que pase el plazo. */
    suspend fun saveFirst() {
        val prefs = settings.autoBackup.first()
        if (prefs.intervalHours > 0 && prefs.lastBackupEpochMs == null) saveAutomatic()
    }

    /**
     * Copia automática, si hay dónde guardarla. Si no se puede en la carpeta elegida (se ha borrado, o la tarjeta no está puesta) va a la
     * de siempre, y queda apuntado para decirlo en Ajustes.
     */
    suspend fun saveAutomatic() {
        val chosen = settings.autoBackup.first().folderUri != null
        if (!chosen && !folder.allowed) return
        val error = runCatchingCancellable { save(automatic = true) }.exceptionOrNull()
        settings.saveAutoBackup(settings.autoBackup.first().copy(lastError = error?.userMessage()))
        if (error == null) return
        if (!chosen || !folder.allowed) throw error
        save(automatic = true, place = SharedFolder(folder))
    }

    /** Hace una copia ahora. Devuelve cuántas series lleva. */
    suspend fun save(automatic: Boolean = false): Int {
        val chosen = settings.autoBackup.first().folderUri
        return save(automatic, if (chosen != null) ChosenFolder(context, Uri.parse(chosen)) else SharedFolder(folder))
    }

    private suspend fun save(automatic: Boolean, place: Place): Int = withContext(Dispatchers.IO) {
        val prefs = settings.autoBackup.first()
        val now = Date()
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US)
        val series = place.write((if (automatic) AUTOMATIC else MANUAL) + stamp.format(now) + EXTENSION, backup::export)
        // Las de una instalación anterior no cuentan: tras reinstalar son las que hay que recuperar, y las nuevas acabarían con ellas.
        if (automatic) place.keepLast(AUTOMATIC, AUTOMATIC + stamp.format(Date(settings.installedAt)), prefs.maxBackups.coerceAtLeast(1))
        settings.saveAutoBackup(settings.autoBackup.first().copy(lastBackupEpochMs = now.time))
        series
    }

    private interface Place {
        /** Escribe un archivo entero o nada: una copia a medias no serviría. */
        suspend fun write(name: String, content: suspend (OutputStream) -> Int): Int

        /** Borra los archivos que empiezan por [prefix], de [since] en adelante, menos los últimos. Sus nombres llevan la fecha, así que se ordenan solos. */
        fun keepLast(prefix: String, since: String, count: Int)
    }

    private class SharedFolder(private val folder: HondanaFolder) : Place {
        override suspend fun write(name: String, content: suspend (OutputStream) -> Int): Int {
            if (!folder.allowed) throw IOException("Falta dar acceso a la carpeta Hondana")
            folder.prepare()
            folder.backups.mkdirs()
            val tmp = File(folder.backups, "$name.part")
            try {
                val result = tmp.outputStream().use { content(it) }
                if (!tmp.renameTo(File(folder.backups, name))) throw IOException("No se pudo guardar la copia")
                return result
            } finally {
                tmp.delete()
            }
        }

        override fun keepLast(prefix: String, since: String, count: Int) =
            folder.backups.listFiles().orEmpty().filter { it.name.startsWith(prefix) && it.name >= since }.sortedByDescending { it.name }.drop(count).forEach { it.delete() }
    }

    /** Una carpeta elegida con el selector de Android: solo se puede usar a través de él, no con [File]. */
    private class ChosenFolder(private val context: Context, private val tree: Uri) : Place {
        private val id = DocumentsContract.getTreeDocumentId(tree)

        override suspend fun write(name: String, content: suspend (OutputStream) -> Int): Int {
            val file = DocumentsContract.createDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, id), "application/octet-stream", name)
                ?: throw IOException("No se puede escribir en la carpeta elegida")
            try {
                return context.contentResolver.openOutputStream(file)?.use { content(it) } ?: throw IOException("No se pudo escribir la copia")
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, file) }
                throw e
            }
        }

        override fun keepLast(prefix: String, since: String, count: Int) {
            val found = ArrayList<Pair<String, String>>()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            context.contentResolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (name.startsWith(prefix) && name >= since) found += name to c.getString(0)
                }
            }
            found.sortedByDescending { it.first }.drop(count).forEach { (_, documentId) ->
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, documentId)) }
            }
        }
    }

    private companion object {
        const val WORK_NAME = "auto-backup-periodic"
        const val MANUAL = "hondana-"
        const val AUTOMATIC = "hondana-auto-"
        const val EXTENSION = ".hondana"
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val backups: Backups by inject()

    override suspend fun doWork(): Result =
        runCatchingCancellable { backups.saveAutomatic() }.fold({ Result.success() }, { Result.retry() })
}

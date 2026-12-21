package dev.hondana.app.data

import dev.hondana.core.model.runCatchingCancellable
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Copias de seguridad automáticas programadas con WorkManager en la carpeta elegida por el usuario.
 * Conserva solo las últimas [AutoBackupPrefs.maxBackups] copias automáticas.
 */
class AutoBackup(
    private val context: Context,
    private val backup: Backup,
    private val settings: SettingsRepository,
) {
    fun schedule(prefs: AutoBackupPrefs) {
        val wm = WorkManager.getInstance(context)
        if (prefs.intervalHours <= 0 || prefs.folderUri.isNullOrBlank()) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(prefs.intervalHours.toLong(), TimeUnit.HOURS)
            .setInitialDelay(prefs.intervalHours.toLong(), TimeUnit.HOURS)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    suspend fun runOnce(): Boolean = withContext(Dispatchers.IO) {
        val prefs = settings.autoBackup.first()
        val treeUri = prefs.folderUri?.let(Uri::parse) ?: return@withContext false
        val rootDocId = runCatchingCancellable { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return@withContext false
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())
        val name = "$PREFIX$stamp.hondana"
        val docUri = DocumentsContract.createDocument(context.contentResolver, parentDocUri, "application/octet-stream", name)
            ?: return@withContext false
        backup.export(docUri)
        settings.saveAutoBackup(prefs.copy(lastBackupEpochMs = System.currentTimeMillis()))
        pruneOld(treeUri, rootDocId, prefs.maxBackups.coerceAtLeast(1))
        true
    }

    private fun pruneOld(treeUri: Uri, rootDocId: String, maxKeep: Int) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val found = ArrayList<Pair<String, Long>>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        context.contentResolver.query(childrenUri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val docId = c.getString(0) ?: continue
                val name = c.getString(1) ?: continue
                val modified = c.getLong(2)
                if (name.startsWith(PREFIX) && name.endsWith(".hondana")) {
                    found += docId to modified
                }
            }
        }
        found.sortedByDescending { it.second }.drop(maxKeep).forEach { (docId, _) ->
            runCatchingCancellable {
                DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
            }
        }
    }

    private companion object {
        const val WORK_NAME = "auto-backup-periodic"
        const val PREFIX = "hondana-auto-"
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val autoBackup: AutoBackup by inject()

    override suspend fun doWork(): Result =
        runCatchingCancellable { autoBackup.runOnce() }.fold({ Result.success() }, { Result.retry() })
}

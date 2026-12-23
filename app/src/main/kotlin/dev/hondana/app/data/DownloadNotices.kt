package dev.hondana.app.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.hondana.app.MainActivity
import dev.hondana.app.R
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/** Cómo va la tanda de descargas: hechos y total, qué se está bajando y avance global de 0 a 1. */
data class DownloadSummary(val done: Int = 0, val total: Int = 0, val current: String = "", val progress: Float = 0f)

/** Avisos de las descargas: progreso con botones para pausar y cancelar, en pausa y fallos. */
class DownloadNotices(private val context: Context) {

    fun progress(summary: DownloadSummary): Notification {
        val waiting = summary.total == 0
        val title = if (waiting) context.getString(R.string.preparando_las_descargas)
        else context.getString(R.string.descargando_x_de_y, (summary.done + 1).coerceAtMost(summary.total), summary.total)
        return builder()
            .setContentTitle(title)
            .setContentText(summary.current.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary.current))
            .setProgress(PROGRESS_MAX, (summary.progress * PROGRESS_MAX).toInt(), waiting)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, context.getString(R.string.pausar), action(ACTION_PAUSE))
            .addAction(0, context.getString(R.string.cancelar_todo), action(ACTION_CANCEL))
            .build()
    }

    /** Se ha pausado desde el propio aviso: queda otro para poder seguir, que es lo que pasa al tocarlo. */
    fun paused(left: Int) = show(
        PAUSED_ID,
        builder(ACTION_RESUME_DOWNLOADS)
            .setContentTitle(context.getString(R.string.descargas_en_pausa))
            .setContentText(context.resources.getQuantityString(R.plurals.quedan_capitulos_toca_para_seguir, left, left)),
    )

    fun hidePaused() = NotificationManagerCompat.from(context).cancel(PAUSED_ID)

    fun hideFailed() = NotificationManagerCompat.from(context).cancel(FAILED_ID)

    fun finished(failed: Int) {
        if (failed == 0) return
        show(FAILED_ID, builder().setContentTitle(context.resources.getQuantityString(R.plurals.no_se_pudieron_descargar, failed, failed)))
    }

    private fun show(id: Int, notification: NotificationCompat.Builder) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(context).notify(id, notification.setAutoCancel(true).build())
    }

    /** Se crea la primera vez que hace falta un aviso. */
    private val channel: String by lazy {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.descargas), NotificationManager.IMPORTANCE_LOW),
        )
        CHANNEL
    }

    private fun builder(onTap: String = ACTION_OPEN_DOWNLOADS): NotificationCompat.Builder {
        val open = Intent(context, MainActivity::class.java).setAction(onTap)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, DownloadActionReceiver::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ACTION_OPEN_DOWNLOADS = "dev.hondana.app.action.DOWNLOADS"
        const val ACTION_RESUME_DOWNLOADS = "dev.hondana.app.action.DOWNLOADS_RESUME"
        const val ACTION_PAUSE = "dev.hondana.app.action.DOWNLOADS_PAUSE"
        const val ACTION_CANCEL = "dev.hondana.app.action.DOWNLOADS_CANCEL"
        const val PROGRESS_ID = 3001
        private const val PAUSED_ID = 3002
        private const val FAILED_ID = 3003
        private const val CHANNEL = "downloads"
        private const val PROGRESS_MAX = 1_000
    }
}

/** Botones del aviso de descargas. */
class DownloadActionReceiver : BroadcastReceiver(), KoinComponent {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val downloads = get<DownloadRepository>()
        get<CoroutineScope>().launch {
            try {
                runCatchingCancellable {
                    when (intent.action) {
                        DownloadNotices.ACTION_PAUSE -> downloads.pauseFromNotice()
                        DownloadNotices.ACTION_CANCEL -> downloads.cancelAll()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

package dev.hondana.app.data

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.hondana.app.MainActivity
import dev.hondana.app.R
import dev.hondana.app.widget.ContinueWidget
import dev.hondana.core.database.ChapterEntity
import dev.hondana.core.database.HondanaDatabase
import dev.hondana.core.database.SeriesEntity
import dev.hondana.core.database.cover
import dev.hondana.core.model.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/** Capítulos que han aparecido en una serie, en orden de lectura. */
data class NewChapters(val series: SeriesEntity, val chapters: List<ChapterEntity>)

/** Avisos de capítulos nuevos: uno por serie, con su portada y botones, agrupados bajo un resumen. */
class NewChapterNotices(private val context: Context) {

    /** [offerDownload]: enseñar el botón de descargar. */
    suspend fun show(found: List<NewChapters>, offerDownload: Boolean) {
        if (found.isEmpty()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        LibraryUpdates.ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)
        found.take(MAX_NOTICES).forEach { manager.notify(TAG, it.series.id.toInt(), notice(it, offerDownload)) }
        manager.notify(SUMMARY_ID, summary(found))
    }

    private suspend fun notice(new: NewChapters, offerDownload: Boolean) = NotificationCompat.Builder(context, LibraryUpdates.CHANNEL)
        .setSmallIcon(R.drawable.ic_launcher_monochrome)
        .setContentTitle(new.series.title)
        .setContentText(text(new.chapters))
        .setStyle(NotificationCompat.BigTextStyle().bigText(new.chapters.take(MAX_LINES).joinToString("\n") { it.title }))
        .setLargeIcon(new.series.cover?.let { cover(it) })
        .setContentIntent(open(new.series.id))
        .setAutoCancel(true)
        .setGroup(TAG)
        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
        .addAction(0, context.getString(R.string.marcar_como_leido), action(ACTION_READ, new))
        .apply { if (offerDownload) addAction(0, context.getString(R.string.descargar), action(ACTION_DOWNLOAD, new)) }
        .build()

    private fun text(chapters: List<ChapterEntity>): String =
        chapters.singleOrNull()?.title ?: context.resources.getQuantityString(R.plurals.capitulos_nuevos, chapters.size, chapters.size)

    private fun summary(found: List<NewChapters>) = NotificationCompat.Builder(context, LibraryUpdates.CHANNEL)
        .setSmallIcon(R.drawable.ic_launcher_monochrome)
        .setContentTitle(found.sumOf { it.chapters.size }.let { context.resources.getQuantityString(R.plurals.capitulos_nuevos, it, it) })
        .setContentText(found.joinToString(" · ") { it.series.title })
        .setStyle(NotificationCompat.InboxStyle().also { style -> found.take(MAX_LINES).forEach { style.addLine("${it.series.title}: ${text(it.chapters)}") } })
        .setContentIntent(
            PendingIntent.getActivity(
                context, 1,
                Intent(context, MainActivity::class.java).setAction(LibraryUpdates.ACTION_OPEN_UPDATES).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .setAutoCancel(true)
        .setGroup(TAG)
        .setGroupSummary(true)
        .build()

    /** Sigue la serie por donde toque, como el widget: puede haber capítulos anteriores sin leer. */
    private fun open(seriesId: Long) = PendingIntent.getActivity(
        context, seriesId.toInt(),
        Intent(context, MainActivity::class.java).setAction(ContinueWidget.ACTION_CONTINUE).putExtra(ContinueWidget.EXTRA_SERIES_ID, seriesId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun action(name: String, new: NewChapters) = PendingIntent.getBroadcast(
        context, new.series.id.toInt(),
        Intent(context, NewChapterActionReceiver::class.java).setAction(name)
            .putExtra(EXTRA_SERIES, new.series.id).putExtra(EXTRA_CHAPTERS, new.chapters.map { it.id }.toLongArray()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private suspend fun cover(url: String): Bitmap? = runCatchingCancellable {
        val request = ImageRequest.Builder(context).data(url).size(COVER_WIDTH, COVER_WIDTH * 3 / 2).allowHardware(false).build()
        (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
    }.getOrNull()

    companion object {
        const val ACTION_READ = "dev.hondana.app.action.NEW_READ"
        const val ACTION_DOWNLOAD = "dev.hondana.app.action.NEW_DOWNLOAD"
        const val EXTRA_SERIES = "series_id"
        const val EXTRA_CHAPTERS = "chapter_ids"
        private const val TAG = "new-chapters"
        private const val SUMMARY_ID = 2001
        private const val MAX_NOTICES = 20
        private const val MAX_LINES = 6
        private const val COVER_WIDTH = 256

        /** Quita el aviso de una serie y, si era el último, también el resumen. */
        fun dismiss(context: Context, seriesId: Long) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.cancel(TAG, seriesId.toInt())
            if (manager.activeNotifications.none { it.tag == TAG && it.id != seriesId.toInt() }) manager.cancel(SUMMARY_ID)
        }
    }
}

/** Botones de los avisos: marcar como leído o descargar sin abrir la app. */
class NewChapterActionReceiver : BroadcastReceiver(), KoinComponent {
    override fun onReceive(context: Context, intent: Intent) {
        val ids = intent.getLongArrayExtra(NewChapterNotices.EXTRA_CHAPTERS) ?: return
        val pending = goAsync()
        get<CoroutineScope>().launch {
            try {
                runCatchingCancellable {
                    val chapters = ids.toList().mapNotNull { get<HondanaDatabase>().chapterDao().get(it) }
                    when (intent.action) {
                        NewChapterNotices.ACTION_READ -> get<SeriesRepository>().setRead(chapters, true)
                        NewChapterNotices.ACTION_DOWNLOAD -> get<DownloadRepository>().enqueue(chapters)
                    }
                }
                NewChapterNotices.dismiss(context, intent.getLongExtra(NewChapterNotices.EXTRA_SERIES, -1))
            } finally {
                pending.finish()
            }
        }
    }
}

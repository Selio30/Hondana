package dev.hondana.app.widget

import dev.hondana.core.model.runCatchingCancellable
import dev.hondana.core.database.cover
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.hondana.app.MainActivity
import dev.hondana.app.R
import dev.hondana.core.database.HondanaDatabase
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Widget de la pantalla de inicio con las tres últimas series leídas. Un toque abre el lector. */
class ContinueWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    companion object {
        const val ACTION_CONTINUE = "dev.hondana.app.action.CONTINUE"
        const val EXTRA_SERIES_ID = "series_id"

        /** Vuelve a pintar los widgets puestos. No hace nada si no hay ninguno. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            if (manager.getAppWidgetIds(ComponentName(context, ContinueWidget::class.java)).isEmpty()) return
            WorkManager.getInstance(context).enqueueUniqueWork(
                "continue-widget",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ContinueWidgetWorker>().build(),
            )
        }
    }
}

/** Carga las series y sus portadas (con la autenticación de cada servidor) y actualiza el widget. */
class ContinueWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val db: HondanaDatabase by inject()

    override suspend fun doWork(): Result {
        val context = applicationContext
        val series = db.seriesDao().observeContinueReading(limit = SLOTS.size).first()
        val views = RemoteViews(context.packageName, R.layout.widget_continue)
        views.setViewVisibility(R.id.empty, if (series.isEmpty()) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.slots, if (series.isEmpty()) View.GONE else View.VISIBLE)
        SLOTS.forEachIndexed { index, slot ->
            val item = series.getOrNull(index)
            if (item == null) {
                views.setViewVisibility(slot.root, View.INVISIBLE)
                return@forEachIndexed
            }
            views.setViewVisibility(slot.root, View.VISIBLE)
            views.setTextViewText(slot.title, item.title)
            views.setContentDescription(slot.root, "Seguir leyendo ${item.title}")
            val cover = item.cover?.let { loadCover(it) }
            if (cover != null) views.setImageViewBitmap(slot.cover, cover) else views.setImageViewResource(slot.cover, 0)
            val open = Intent(context, MainActivity::class.java)
                .setAction(ContinueWidget.ACTION_CONTINUE)
                .putExtra(ContinueWidget.EXTRA_SERIES_ID, item.id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            views.setOnClickPendingIntent(
                slot.root,
                PendingIntent.getActivity(context, item.id.toInt(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        // Sin series, el widget abre la app.
        views.setOnClickPendingIntent(
            R.id.widget_root,
            PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
        val manager = AppWidgetManager.getInstance(context)
        manager.updateAppWidget(ComponentName(context, ContinueWidget::class.java), views)
        return Result.success()
    }

    /** Portada reducida: los widgets tienen un límite de memoria para imágenes. */
    private suspend fun loadCover(url: String): Bitmap? = runCatchingCancellable {
        val request = ImageRequest.Builder(applicationContext).data(url).size(COVER_WIDTH, COVER_HEIGHT).allowHardware(false).build()
        (SingletonImageLoader.get(applicationContext).execute(request) as? SuccessResult)?.image?.toBitmap()
    }.getOrNull()

    private class Slot(val root: Int, val cover: Int, val title: Int)

    private companion object {
        val SLOTS = listOf(
            Slot(R.id.slot0, R.id.cover0, R.id.title0),
            Slot(R.id.slot1, R.id.cover1, R.id.title1),
            Slot(R.id.slot2, R.id.cover2, R.id.title2),
        )
        const val COVER_WIDTH = 240
        const val COVER_HEIGHT = 360
    }
}

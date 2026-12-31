package dev.hondana.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.SizeF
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
import dev.hondana.app.data.LibraryRepository
import dev.hondana.core.database.cover
import dev.hondana.core.model.runCatchingCancellable
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import androidx.annotation.StringRes
import dev.hondana.core.database.SeriesEntity

/**
 * Widgets de la pantalla de inicio: las últimas series leídas y ([NewsWidget]) las que tienen capítulos nuevos. Un
 * toque abre el lector.
 *
 * Se adaptan al tamaño que se les dé ([WidgetLayout]). Las subclases solo existen para que el selector de widgets
 * ofrezca varios tamaños de partida; las de cada grupo pintan lo mismo.
 */
open class ContinueWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    companion object {
        const val ACTION_CONTINUE = "dev.hondana.app.action.CONTINUE"
        const val EXTRA_SERIES_ID = "series_id"

        /** Las que caben en el tamaño más grande. */
        val MAX_SERIES = WidgetLayout.BY_SIZE.values.maxOf { it.columns * it.rows }

        /** Cada widget del selector y el tamaño con el que se enseña en él. */
        internal val PROVIDERS = mapOf(
            ContinueWidgetSmall::class.java to WidgetLayout.Grid(columns = 1, rows = 1),
            ContinueWidgetStrip::class.java to WidgetLayout.Strip,
            ContinueWidgetBar::class.java to WidgetLayout.Bar,
            ContinueWidget::class.java to WidgetLayout.Grid(columns = 3, rows = 1),
            ContinueWidgetLarge::class.java to WidgetLayout.Grid(columns = 3, rows = 2),
        )
        internal val NEWS_PROVIDERS = mapOf(
            NewsWidget::class.java to WidgetLayout.Grid(columns = 3, rows = 1),
            NewsWidgetStrip::class.java to WidgetLayout.Strip,
        )

        /** Vuelve a pintar los widgets puestos y, si aún no la tienen, su vista previa del selector. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val placed = (PROVIDERS.keys + NEWS_PROVIDERS.keys).any { manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty() }
            if (!placed && !manager.lacksPreviews(context)) return
            val work = WorkManager.getInstance(context)
            work.enqueueUniqueWork("continue-widget", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<ContinueWidgetWorker>().build())
            // Al quedarse sin nada pendiente, WorkManager desactiva sus piezas; Android ve que la app ha cambiado y pide pintar otra vez los
            // widgets, y así sin parar. Con uno para dentro de diez años siempre le queda algo (Glance hace lo mismo).
            if (placed) work.enqueueUniqueWork("widget-keep", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ContinueWidgetWorker>().setInitialDelay(3_650, TimeUnit.DAYS).build())
        }
    }
}

/** Si el selector de widgets aún enseña el diseño vacío en vez de las series del usuario. */
private fun AppWidgetManager.lacksPreviews(context: Context) =
    getInstalledProvidersForPackage(context.packageName, null).any { it.generatedPreviewCategories == 0 }

class ContinueWidgetSmall : ContinueWidget()
class ContinueWidgetStrip : ContinueWidget()
class ContinueWidgetBar : ContinueWidget()
class ContinueWidgetLarge : ContinueWidget()
class NewsWidget : ContinueWidget()
class NewsWidgetStrip : ContinueWidget()

/** Qué se enseña según el espacio que tenga el widget. */
internal sealed interface WidgetLayout {
    val columns: Int
    val rows: Int

    /** Portadas en cuadrícula; con una sola, la portada ocupa todo el widget. */
    data class Grid(override val columns: Int, override val rows: Int) : WidgetLayout

    /** Una fila baja: la portada y, al lado, el título. */
    data object Bar : WidgetLayout {
        override val columns = 1
        override val rows = 1
    }

    /** Una fila baja y corta: hasta tres portadas sin título. */
    data object Strip : WidgetLayout {
        override val columns = 3
        override val rows = 1
    }

    companion object {
        /**
         * Tamaño mínimo, en dp, de cada disposición. Android elige la más parecida de las que caben, también al
         * estirar el widget. Las filas salen de que las portadas queden más altas que anchas.
         *
         * Un hueco de la pantalla de inicio mide entre 75 y 100 dp de ancho (en 5 o 4 columnas) y entre 85 y 115 de
         * alto. Los límites caen entre medias: dos huecos de ancho no llegan a 215, ni uno de alto a 135.
         */
        val BY_SIZE: Map<SizeF, WidgetLayout> = buildMap {
            put(SizeF(60f, 40f), Grid(1, 1))
            put(SizeF(130f, 40f), Strip)
            put(SizeF(215f, 40f), Bar)
            put(SizeF(60f, 135f), Grid(1, 1))
            put(SizeF(60f, 460f), Grid(1, 2))
            listOf(190f to 2, 280f to 3, 380f to 4).forEach { (width, columns) ->
                listOf(135f to 1, 290f to 2, 460f to 3).forEach { (height, rows) -> put(SizeF(width, height), Grid(columns, rows)) }
            }
        }
    }
}

/** Lo que se pinta de una serie. [news]: capítulos nuevos sin leer; 0 en «Seguir leyendo». */
internal class WidgetItem(val seriesId: Long, val title: String, val cover: Bitmap?, val news: Int = 0)

/** Monta las vistas del widget. Aparte de quien carga los datos para poder probarlas. */
internal class WidgetViews(
    private val context: Context,
    private val items: List<WidgetItem>,
    @param:StringRes private val heading: Int = R.string.widget_continue_title,
    @param:StringRes private val emptyText: Int = R.string.widget_continue_empty,
) {

    /** Una versión para cada tamaño: Android usa la que toque. */
    fun all() = RemoteViews(WidgetLayout.BY_SIZE.mapValues { (_, layout) -> render(layout) })

    fun render(layout: WidgetLayout): RemoteViews {
        val first = items.firstOrNull() ?: return empty()
        return when {
            // Con una sola serie, la barra pequeña también enseña el título en vez de una portada estirada.
            layout == WidgetLayout.Bar || layout == WidgetLayout.Strip && items.size == 1 -> item(R.layout.widget_bar, first)
            layout == WidgetLayout.Strip -> strip()
            layout.columns * layout.rows == 1 -> item(R.layout.widget_single, first)
            else -> grid(layout)
        }
    }

    private fun empty() = RemoteViews(context.packageName, R.layout.widget_empty).apply {
        setTextViewText(R.id.widget_root, context.getString(emptyText))
        setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
    }

    /** Dos o tres portadas, según lo que haya empezado, a partes iguales. */
    private fun strip() = RemoteViews(context.packageName, R.layout.widget_strip).apply {
        removeAllViews(R.id.row)
        items.take(WidgetLayout.Strip.columns).forEach { addView(R.id.row, item(R.layout.widget_thumb, it)) }
    }

    private fun grid(layout: WidgetLayout) = RemoteViews(context.packageName, R.layout.widget_grid).apply {
        setTextViewText(R.id.heading, context.getString(heading))
        removeAllViews(R.id.rows)
        items.take(layout.columns * layout.rows).chunked(layout.columns).forEach { inRow ->
            val row = RemoteViews(context.packageName, R.layout.widget_row)
            row.removeAllViews(R.id.row)
            inRow.forEach { row.addView(R.id.row, item(R.layout.widget_slot, it)) }
            // Los huecos conservan su sitio para que las portadas no se ensanchen.
            repeat(layout.columns - inRow.size) {
                row.addView(R.id.row, RemoteViews(context.packageName, R.layout.widget_slot).apply { setViewVisibility(R.id.slot, View.INVISIBLE) })
            }
            addView(R.id.rows, row)
        }
    }

    private fun item(layout: Int, item: WidgetItem) = RemoteViews(context.packageName, layout).apply {
        setTextViewText(R.id.title, item.title)
        if (item.news > 0) {
            val news = context.resources.getQuantityString(R.plurals.capitulos_nuevos, item.news, item.news)
            setContentDescription(R.id.slot, context.getString(R.string.x_capitulos_nuevos_de, item.title, news))
            if (layout == R.layout.widget_bar) {
                setTextViewText(R.id.label, news)
            } else {
                setTextViewText(R.id.badge, item.news.toString())
                setViewVisibility(R.id.badge, View.VISIBLE)
            }
        } else {
            setContentDescription(R.id.slot, context.getString(R.string.seguir_leyendo_x, item.title))
        }
        if (item.cover != null) setImageViewBitmap(R.id.cover, item.cover) else setImageViewResource(R.id.cover, 0)
        val open = Intent(context, MainActivity::class.java)
            .setAction(ContinueWidget.ACTION_CONTINUE)
            .putExtra(ContinueWidget.EXTRA_SERIES_ID, item.seriesId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        setOnClickPendingIntent(
            R.id.slot,
            PendingIntent.getActivity(context, item.seriesId.toInt(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }
}

/** Carga las series y sus portadas (con la autenticación de cada servidor) y actualiza los widgets. */
class ContinueWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {

    private val library: LibraryRepository by inject()

    override suspend fun doWork(): Result {
        val reading = items(library.observeContinueReading(ContinueWidget.MAX_SERIES).first().map { it to 0 })
        val news = items(library.observeNews(ContinueWidget.MAX_SERIES).first().map { it.series to it.news })
        update(ContinueWidget.PROVIDERS, reading, R.string.widget_continue_title, R.string.widget_continue_empty, preview = reading)
        // Sin novedades, el selector enseña cómo quedaría con lo que se está leyendo.
        val sample = reading.mapIndexed { i, item -> WidgetItem(item.seriesId, item.title, item.cover, news = i % 3 + 1) }
        update(ContinueWidget.NEWS_PROVIDERS, news, R.string.widget_news_title, R.string.widget_news_empty, preview = news.ifEmpty { sample })
        return Result.success()
    }

    private suspend fun items(series: List<Pair<SeriesEntity, Int>>) = series.mapIndexed { i, (s, news) ->
        // La primera se ve más grande en los tamaños de una sola serie.
        WidgetItem(s.id, s.title, s.cover?.let { loadCover(it, width = if (i == 0) 480 else 320) }, news)
    }

    private fun update(
        providers: Map<out Class<out ContinueWidget>, WidgetLayout>,
        items: List<WidgetItem>,
        heading: Int,
        emptyText: Int,
        /** Con qué se enseña en el selector de widgets. */
        preview: List<WidgetItem>,
    ) {
        val context = applicationContext
        val manager = AppWidgetManager.getInstance(context)
        val all = WidgetViews(context, items, heading, emptyText).all()
        providers.keys.forEach { manager.updateAppWidget(ComponentName(context, it), all) }
        if (preview.isNotEmpty() && manager.lacksPreviews(context)) {
            val views = WidgetViews(context, preview, heading, emptyText)
            providers.forEach { (provider, layout) ->
                manager.setWidgetPreview(ComponentName(context, provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, views.render(layout))
            }
        }
    }

    /** Portada reducida: los widgets tienen un límite de memoria para imágenes. */
    private suspend fun loadCover(url: String, width: Int): Bitmap? = runCatchingCancellable {
        val request = ImageRequest.Builder(applicationContext).data(url).size(width, width * 3 / 2).allowHardware(false).build()
        (SingletonImageLoader.get(applicationContext).execute(request) as? SuccessResult)?.image?.toBitmap()
    }.getOrNull()
}

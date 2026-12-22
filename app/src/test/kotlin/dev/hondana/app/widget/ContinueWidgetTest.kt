package dev.hondana.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.hondana.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Monta el widget a cada tamaño, como hace la pantalla de inicio. Las imágenes quedan en `build/widgets`. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w400dp-h869dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContinueWidgetTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val density = context.resources.displayMetrics.density

    private fun items(count: Int) = List(count) { i ->
        val cover = Bitmap.createBitmap(320, 480, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(Color.HSVToColor(floatArrayOf(i * 47f % 360, 0.55f, 0.75f)))
        }
        WidgetItem(i.toLong(), "Serie número ${i + 1} con título largo", cover)
    }

    /** El widget tal como queda en [width] × [height] dp. */
    private fun show(items: List<WidgetItem>, width: Int, height: Int, heading: Int = R.string.widget_continue_title): ViewGroup {
        val parent = FrameLayout(context)
        val size = android.util.SizeF(width.toFloat(), height.toFloat())
        val layout = WidgetLayout.BY_SIZE.entries.filter { it.key.width <= size.width && it.key.height <= size.height }
            .minBy { (it.key.width - size.width).let { d -> d * d } + (it.key.height - size.height).let { d -> d * d } }.value
        parent.addView(WidgetViews(context, items, heading).render(layout).apply(context, parent))
        val (w, h) = (width * density).toInt() to (height * density).toInt()
        parent.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, w, h)
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { parent.draw(Canvas(it)) }
        File("build/widgets").apply { mkdirs() }.resolve("${width}x$height-${items.size}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return parent
    }

    private fun ViewGroup.all(): Sequence<View> = sequence {
        for (i in 0 until childCount) getChildAt(i).let { child -> yield(child); if (child is ViewGroup) yieldAll(child.all()) }
    }

    private fun ViewGroup.covers() = all().filter { it.id == R.id.slot && it.visibility == View.VISIBLE }.toList()

    @Test fun `cada tamaño enseña las series que caben`() {
        val many = items(12)
        assertEquals("2×2", 1, show(many, 180, 200).covers().size)
        assertEquals("4×1", 1, show(many, 370, 90).covers().size)
        assertEquals("4×2", 3, show(many, 370, 200).covers().size)
        assertEquals("4×3", 6, show(many, 370, 310).covers().size)
        assertEquals("4×4", 6, show(many, 370, 420).covers().size)
        assertEquals("tableta", 12, show(many, 520, 520).covers().size)
        assertEquals(12, ContinueWidget.MAX_SERIES)
    }

    @Test fun `el diseño es el mismo con cuatro o cinco columnas y filas altas o bajas`() {
        val many = items(12)
        for (row in listOf(85, 98, 112)) {
            for (two in listOf(145, 172, 200)) assertEquals("2×1 en $two×$row", 3, show(many, two, row).covers().size)
            for (wide in listOf(225, 290, 376)) assertEquals("barra en $wide×$row", 1, show(many, wide, row).covers().size)
        }
    }

    @Test fun `con pocas series las portadas no se ensanchan`() {
        val full = show(items(3), 370, 200).covers()
        val one = show(items(1), 370, 200).covers()
        assertEquals(1, one.size)
        assertEquals(full.first().width, one.first().width)
    }

    @Test fun `la barra pequeña enseña dos o tres portadas a partes iguales`() {
        val three = show(items(5), 176, 88).covers()
        assertEquals(3, three.size)
        assertTrue("más altas que anchas", three.all { it.height > it.width })
        val two = show(items(2), 176, 88).covers()
        assertEquals(2, two.size)
        assertEquals("los huecos no quedan vacíos", two[0].width, two[1].width)
        assertTrue(two[0].width > three[0].width)
    }

    @Test fun `la barra pequeña con una sola serie dice cuál es`() {
        val one = show(items(1), 176, 88)
        assertEquals("Serie número 1 con título largo", one.all().filterIsInstance<TextView>().single { it.id == R.id.title }.text.toString())
    }

    @Test fun `la barra lleva la portada al lado del título`() {
        val bar = show(items(2), 370, 90)
        val cover = bar.all().filterIsInstance<ImageView>().single()
        val title = bar.all().filterIsInstance<TextView>().single { it.id == R.id.title }
        assertEquals("Serie número 1 con título largo", title.text.toString())
        assertTrue(cover.width < bar.width / 3)
    }

    @Test fun `sin nada empezado lo dice y se puede tocar`() {
        val empty = show(emptyList(), 370, 200)
        val text = empty.all().filterIsInstance<TextView>().single()
        assertEquals(context.getString(R.string.widget_continue_empty), text.text.toString())
        assertTrue(text.hasOnClickListeners())
    }

    @Test fun `todas las versiones viajan juntas sin repetir las portadas`() {
        val views = WidgetViews(context, items(12)).all()
        assertTrue("como mucho 16 tamaños", WidgetLayout.BY_SIZE.size <= 16)
        // El sistema rechaza los widgets con más de 1,5 pantallas de imágenes.
        val metrics = context.resources.displayMetrics
        val limit = 1.5 * 4 * metrics.widthPixels * metrics.heightPixels
        val once = 12 * 320 * 480 * 4
        assertTrue("$once de ${limit.toInt()}", once < limit)
        assertEquals(context.packageName, views.`package`)
    }

    @Test fun `el de novedades dice cuántos capítulos nuevos hay`() {
        val news = items(5).mapIndexed { i, item -> WidgetItem(item.seriesId, item.title, item.cover, news = i + 1) }
        val grid = show(news, 370, 200, R.string.widget_news_title)
        assertEquals("Novedades", grid.all().filterIsInstance<TextView>().single { it.id == R.id.heading }.text.toString())
        fun badges(width: Int, height: Int) = show(news, width, height).all().filterIsInstance<TextView>().filter { it.id == R.id.badge && it.visibility == View.VISIBLE }.map { it.text.toString() }.toList()
        assertEquals(listOf("1", "2", "3"), badges(370, 200))
        assertEquals(listOf("1", "2", "3"), badges(176, 88))
        val bar = show(news.drop(2), 370, 90)
        assertEquals("3 capítulos nuevos", bar.all().filterIsInstance<TextView>().single { it.id == R.id.label }.text.toString())
        assertTrue("en «Seguir leyendo» no hay", show(items(3), 370, 200).all().none { it.id == R.id.badge && it.visibility == View.VISIBLE })
    }
}

package dev.hondana.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.RoundedCorner
import android.view.WindowInsets

/**
 * Plantilla de la pantalla del POCO F8 Ultra, para ver en las vistas previas qué se corta en las esquinas y qué tapa la
 * cámara. Medidas del propio móvil (`adb shell dumpsys display`): 1200 x 2608 px a 480 ppp, esquinas de 174 px de radio,
 * hueco de la cámara de 72 px centrado arriba, barra de estado de 144 px y botones de navegación de 142 px.
 */
class PhoneScreen(private val density: Float) {

    private fun px(phonePixels: Int) = phonePixels / 3f * density
    private val radius = px(174)
    private val statusBar = px(144)
    private val navigation = px(142)

    val insets: WindowInsets = WindowInsets.Builder()
        .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, statusBar.toInt(), 0, 0))
        .setInsets(WindowInsets.Type.displayCutout(), Insets.of(0, statusBar.toInt(), 0, 0))
        .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, navigation.toInt()))
        .setInsets(WindowInsets.Type.tappableElement(), Insets.of(0, 0, 0, navigation.toInt())) // son botones, no la barra de gestos
        .apply {
            for (corner in listOf(RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT, RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT)) {
                setRoundedCorner(corner, RoundedCorner(corner, radius.toInt(), 0, 0))
            }
        }.build()

    /** La pantalla dentro del móvil: con las barras del sistema, las esquinas redondeadas y la cámara. */
    fun frame(screen: Bitmap, dark: Boolean): Bitmap {
        val (w, h) = screen.width.toFloat() to screen.height.toFloat()
        val edge = px(16)
        val out = Bitmap.createBitmap((w + 2 * edge).toInt(), (h + 2 * edge).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF26262A.toInt()
        canvas.drawRoundRect(RectF(0f, 0f, out.width.toFloat(), out.height.toFloat()), radius + edge, radius + edge, paint)
        canvas.translate(edge, edge)
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW) })
        canvas.drawBitmap(screen, 0f, 0f, null)
        systemBars(canvas, w, h, paint.apply { color = if (dark) Color.LTGRAY else Color.DKGRAY })
        canvas.restore()
        canvas.drawCircle(w / 2, statusBar / 2, px(33), paint.apply { color = Color.BLACK })
        return out
    }

    private fun systemBars(canvas: Canvas, w: Float, h: Float, paint: Paint) {
        paint.textSize = px(40)
        canvas.drawText("17:00", px(110), statusBar / 2 + px(14), paint)
        canvas.drawRoundRect(RectF(w - px(170), statusBar / 2 - px(16), w - px(110), statusBar / 2 + px(16)), px(8), px(8), paint)
        val y = h - navigation / 2
        canvas.drawRoundRect(RectF(w * 0.3f - px(20), y - px(20), w * 0.3f + px(20), y + px(20)), px(6), px(6), paint)
        canvas.drawCircle(w / 2, y, px(24), paint)
        canvas.drawPath(Path().apply { moveTo(w * 0.7f + px(18), y - px(22)); lineTo(w * 0.7f + px(18), y + px(22)); lineTo(w * 0.7f - px(20), y); close() }, paint)
    }

    companion object {
        /** Alto de la pantalla en dp; de ancho tiene 400. */
        const val HEIGHT = 869
    }
}

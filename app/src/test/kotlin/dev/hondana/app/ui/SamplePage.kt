package dev.hondana.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.random.Random

/** Página de manga dibujada aquí mismo, para enseñar el lector sin usar la obra de nadie. */
internal object SamplePage {

    private const val W = 1200
    private const val H = 1730

    fun draw(): Bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { page ->
        val canvas = Canvas(page)
        canvas.drawColor(Color.rgb(250, 250, 250))
        panel(canvas, RectF(36f, 36f, 1164f, 690f)) { lighthouse(it) }
        panel(canvas, RectF(36f, 712f, 560f, 1180f)) { traveler(it) }
        panel(canvas, RectF(582f, 712f, 1164f, 1180f)) { boat(it) }
        panel(canvas, RectF(36f, 1202f, 1164f, 1694f)) { door(it) }
        balloon(canvas, 900f, 470f, "La luz sigue", "encendida…")
        balloon(canvas, 210f, 800f, "¿Quién la", "cuida?")
        balloon(canvas, 985f, 800f, "Nadie, desde", "hace años.")
        balloon(canvas, 880f, 1575f, "Entonces, ¿quién", "nos espera?")
    }

    private fun panel(canvas: Canvas, box: RectF, content: (RectF) -> Unit) {
        canvas.save()
        canvas.clipRect(box)
        this.canvas = canvas
        content(box)
        canvas.restore()
        canvas.drawRect(box, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7f; color = Color.BLACK })
    }

    private lateinit var canvas: Canvas
    private fun gray(value: Int, alpha: Int = 255) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(alpha, value, value, value) }
    private fun shape(vararg points: Float, paint: Paint) = canvas.drawPath(
        Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
            close()
        },
        paint,
    )

    private fun sky(box: RectF, top: Int, bottom: Int) = canvas.drawRect(
        box,
        Paint().apply { shader = LinearGradient(0f, box.top, 0f, box.bottom, Color.rgb(top, top, top), Color.rgb(bottom, bottom, bottom), Shader.TileMode.CLAMP) },
    )

    private fun glow(x: Float, y: Float, radius: Float, alpha: Int) = canvas.drawCircle(
        x, y, radius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(x, y, radius, Color.argb(alpha, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP) },
    )

    private fun rain(box: RectF, seed: Int) = Random(seed).let { r ->
        repeat(70) {
            val x = box.left + r.nextFloat() * (box.width() + 120)
            val y = box.top + r.nextFloat() * box.height()
            canvas.drawLine(x, y, x - 22, y + 62, gray(255, 90).apply { strokeWidth = 2.5f })
        }
    }

    /** El faro de noche, sobre el acantilado. */
    private fun lighthouse(box: RectF) {
        sky(box, 22, 120)
        val r = Random(4)
        repeat(90) { canvas.drawCircle(box.left + r.nextFloat() * box.width(), box.top + r.nextFloat() * 330, 1f + r.nextFloat() * 2.4f, gray(255, 120 + r.nextInt(130))) }
        glow(960f, 180f, 230f, 90)
        canvas.drawCircle(960f, 180f, 74f, gray(244))
        canvas.drawCircle(930f, 160f, 15f, gray(222))
        canvas.drawCircle(985f, 205f, 22f, gray(226))
        canvas.drawRect(box.left, 520f, box.right, box.bottom, gray(46))
        repeat(16) { val y = 535f + it * 10; canvas.drawLine(660f + r.nextFloat() * 260, y, 900f + r.nextFloat() * 240, y, gray(210, 110).apply { strokeWidth = 3f }) }
        shape(300f, 215f, 1164f, 60f, 1164f, 330f, paint = gray(255, 56))
        shape(300f, 215f, 36f, 150f, 36f, 300f, paint = gray(255, 56))
        shape(36f, 470f, 190f, 440f, 420f, 452f, 520f, 520f, 560f, 600f, 640f, 690f, 36f, 690f, paint = gray(10))
        shape(258f, 446f, 342f, 446f, 324f, 250f, 276f, 250f, paint = gray(238))
        shape(266f, 366f, 334f, 366f, 330f, 316f, 270f, 316f, paint = gray(60))
        shape(258f, 446f, 342f, 446f, 339f, 412f, 261f, 412f, paint = gray(60))
        canvas.drawRect(268f, 236f, 332f, 250f, gray(30))
        canvas.drawRect(280f, 196f, 320f, 236f, gray(255))
        shape(270f, 196f, 330f, 196f, 300f, 160f, paint = gray(30))
        glow(300f, 215f, 120f, 220)
    }

    /** Quien llega, de espaldas y con un farol. */
    private fun traveler(box: RectF) {
        sky(box, 150, 60)
        shape(36f, 1100f, 560f, 1060f, 560f, 1180f, 36f, 1180f, paint = gray(18))
        glow(452f, 1010f, 190f, 200)
        shape(300f, 905f, 215f, 1180f, 445f, 1180f, 372f, 905f, paint = gray(12))
        canvas.drawOval(RectF(284f, 838f, 388f, 966f), gray(12))
        shape(372f, 960f, 452f, 984f, 448f, 1000f, 366f, 1000f, paint = gray(12))
        canvas.drawRoundRect(RectF(432f, 996f, 472f, 1046f), 8f, 8f, gray(255))
        canvas.drawRect(428f, 1044f, 476f, 1054f, gray(20))
        shape(428f, 998f, 476f, 998f, 452f, 974f, paint = gray(20))
        rain(box, 2)
    }

    /** La barca entre las olas. */
    private fun boat(box: RectF) {
        sky(box, 92, 178)
        shape(884f, 1052f, 884f, 868f, 1010f, 1040f, paint = gray(246))
        shape(872f, 1052f, 872f, 900f, 790f, 1040f, paint = gray(222))
        canvas.drawRect(874f, 856f, 882f, 1062f, gray(14))
        shape(760f, 1054f, 1036f, 1054f, 990f, 1108f, 806f, 1108f, paint = gray(14))
        for (row in 0..3) {
            val y = 1096f + row * 28
            val wave = Path().apply {
                moveTo(box.left, y)
                var x = box.left - row * 30
                while (x < box.right) { quadTo(x + 40, y - 26, x + 80, y); x += 80 }
                lineTo(box.right, box.bottom); lineTo(box.left, box.bottom); close()
            }
            canvas.drawPath(wave, gray(84 - row * 20))
        }
        rain(box, 9)
    }

    /** La puerta abierta, con alguien dentro. */
    private fun door(box: RectF) {
        canvas.drawRect(box, gray(9))
        glow(420f, 1450f, 430f, 90)
        shape(310f, 1694f, 60f, 1694f, 340f, 1610f, 500f, 1610f, 700f, 1694f, paint = gray(255, 70))
        canvas.drawRoundRect(RectF(340f, 1270f, 500f, 1614f), 80f, 80f, gray(252))
        canvas.drawRect(340f, 1400f, 500f, 1614f, gray(252))
        shape(398f, 1440f, 368f, 1612f, 472f, 1612f, 442f, 1440f, paint = gray(12))
        canvas.drawCircle(420f, 1420f, 30f, gray(12))
        val r = Random(6)
        repeat(26) { val x = 560f + r.nextFloat() * 580; val y = 1230f + r.nextFloat() * 420; canvas.drawRect(x, y, x + 60 + r.nextFloat() * 40, y + 26, gray(255, 14)) }
    }

    private fun balloon(canvas: Canvas, x: Float, y: Float, vararg lines: String) {
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 34f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER }
        val half = lines.maxOf(text::measureText) / 2
        val box = RectF(x - half - 48, y - lines.size * 24f - 30, x + half + 48, y + lines.size * 24f + 26)
        canvas.drawOval(box, gray(255))
        canvas.drawOval(box, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.BLACK })
        lines.forEachIndexed { i, line -> canvas.drawText(line, x, y - (lines.size - 1) * 21f + i * 42f + 10, text) }
    }
}

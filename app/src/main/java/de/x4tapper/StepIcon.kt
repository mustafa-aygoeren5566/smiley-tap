package de.x4tapper

import android.content.Context
import android.graphics.*
import android.view.View

// Eigene Linien-Icons für "So geht's" (24er-Raster, Blau→Violett-Verlauf)
class StepIcon(c: Context, private val kind: Int) : View(c) {
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fi = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(26, 28, 46) }

    override fun onDraw(cv: Canvas) {
        val k = minOf(width, height) * 0.58f / 24f
        cv.translate((width - 24 * k) / 2, (height - 24 * k) / 2); cv.scale(k, k)
        val sh = LinearGradient(2f, 2f, 22f, 22f, Color.rgb(110, 180, 255), Color.rgb(176, 140, 255), Shader.TileMode.CLAMP)
        st.shader = sh; fi.shader = sh; st.strokeWidth = 1.9f
        when (kind) {
            0 -> { // Controller
                cv.drawRoundRect(RectF(2.5f, 7f, 21.5f, 17.5f), 5f, 5f, st)
                cv.drawLine(6.5f, 12.2f, 10.5f, 12.2f, st); cv.drawLine(8.5f, 10.2f, 8.5f, 14.2f, st)
                cv.drawCircle(15.3f, 11f, 1.25f, fi); cv.drawCircle(17.6f, 13.4f, 1.25f, fi)
            }
            1 -> { // Pfeil auf Balken
                cv.drawRoundRect(RectF(9f, 9.5f, 21.5f, 14.5f), 2.5f, 2.5f, st)
                cv.drawLine(13f, 9.5f, 13f, 14.5f, st)
                cv.drawPath(Path().apply { moveTo(2.5f, 8f); lineTo(6.5f, 12f); lineTo(2.5f, 16f) }, st)
            }
            2 -> { // Ziel
                cv.drawCircle(12f, 12f, 8.5f, st); cv.drawCircle(12f, 12f, 4.3f, st); cv.drawCircle(12f, 12f, 1.4f, fi)
            }
            3 -> // Blitz
                cv.drawPath(Path().apply { moveTo(13.5f, 2.5f); lineTo(4.5f, 13.5f); lineTo(11f, 13.5f); lineTo(10.5f, 21.5f); lineTo(19.5f, 10f); lineTo(13f, 10f); close() }, st)
            else -> { // Regler
                cv.drawLine(3f, 8f, 21f, 8f, st); cv.drawLine(3f, 16f, 21f, 16f, st)
                cv.drawCircle(9f, 8f, 2.6f, bg); cv.drawCircle(9f, 8f, 2.6f, st)
                cv.drawCircle(15f, 16f, 2.6f, bg); cv.drawCircle(15f, 16f, 2.6f, st)
            }
        }
    }
}

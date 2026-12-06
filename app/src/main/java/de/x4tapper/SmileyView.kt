package de.x4tapper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

// Gezeichneter Smiley-Knopf: sitzt immer genau mittig. Ring = AN (grün) / AUS (grau).
// Kleiner Pfeil am Rand zeigt, in welche Richtung das Feld auf- bzw. zuklappt.
class SmileyView(c: Context) : View(c) {
    var armed = false; set(v) { field = v; invalidate() }
    var open = true; set(v) { field = v; invalidate() }
    var onRight = false; set(v) { field = v; invalidate() }
    var showArrow = true; set(v) { field = v; invalidate() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 31, 48) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = Color.rgb(28, 31, 48) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Color.WHITE }

    override fun onDraw(cv: Canvas) {
        val s = minOf(width, height).toFloat()
        val cx = width / 2f; val cy = height / 2f
        val rw = s * 0.07f
        val r = s / 2f - rw

        // Ring
        ring.strokeWidth = rw; ring.color = if (armed) Ui.GREEN else Color.rgb(70, 74, 100)
        cv.drawCircle(cx, cy, r, ring)
        // Gesicht mit leichtem Verlauf
        fill.shader = android.graphics.RadialGradient(cx - r * 0.3f, cy - r * 0.35f, r * 1.3f,
            Color.rgb(255, 222, 90), Color.rgb(255, 176, 20), android.graphics.Shader.TileMode.CLAMP)
        val f = r - rw * 0.9f
        cv.drawCircle(cx, cy, f, fill)
        // Augen
        val ew = f * 0.13f; val eh = f * 0.2f
        cv.drawOval(RectF(cx - f * 0.36f - ew, cy - f * 0.28f - eh, cx - f * 0.36f + ew, cy - f * 0.28f + eh), ink)
        cv.drawOval(RectF(cx + f * 0.36f - ew, cy - f * 0.28f - eh, cx + f * 0.36f + ew, cy - f * 0.28f + eh), ink)
        // Lächeln (breiter, wenn AN)
        line.strokeWidth = f * 0.13f
        val sw = if (armed) 0.55f else 0.45f
        cv.drawArc(RectF(cx - f * sw, cy - f * 0.25f, cx + f * sw, cy + f * 0.55f), 25f, 130f, false, line)

        // Pfeil-Plakette außen: zeigt Auf-/Zuklapp-Richtung
        if (!showArrow) return
        val pr = s * 0.16f
        val px = if (onRight) cx - r * 0.78f else cx + r * 0.78f
        val py = cy + r * 0.78f
        fill.shader = null; fill.color = Color.rgb(36, 40, 60)
        cv.drawCircle(px, py, pr, fill)
        arrow.strokeWidth = pr * 0.32f
        // offen → Pfeil zeigt zum Rand (zuklappen), zu → Pfeil zeigt ins Bild (aufklappen)
        val pointRight = open == onRight
        val d = pr * 0.38f; val dir = if (pointRight) 1 else -1
        val path = android.graphics.Path().apply {
            moveTo(px - d * 0.5f * dir, py - d); lineTo(px + d * 0.6f * dir, py); lineTo(px - d * 0.5f * dir, py + d)
        }
        cv.drawPath(path, arrow)
    }
}

package de.x4tapper

import android.content.Context
import android.graphics.*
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

    private val logo: Bitmap? = runCatching { BitmapFactory.decodeResource(c.resources, R.drawable.gb_logo) }.getOrNull()
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(cv: Canvas) {
        val s = minOf(width, height).toFloat()
        val cx = width / 2f; val cy = height / 2f
        val rw = s * 0.05f
        val r = s / 2f - rw * 1.5f

        // weicher Schein, wenn AN
        if (armed) {
            glow.shader = RadialGradient(cx, cy, s / 2f, intArrayOf(Color.argb(110, 70, 220, 110), Color.argb(0, 70, 220, 110)), null, Shader.TileMode.CLAMP)
            cv.drawCircle(cx, cy, s / 2f, glow)
        }
        // Logo rund
        val f = r - rw * 0.6f
        logo?.let { b ->
            bmp.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply { val k = 2 * f / minOf(b.width, b.height) * 1.18f; setScale(k, k); postTranslate(cx - b.width * k / 2, cy - b.height * k / 2) })
            }
            cv.drawCircle(cx, cy, f, bmp)
        }
        // Ring
        ring.strokeWidth = rw; ring.color = if (armed) Ui.GREEN else Color.argb(60, 255, 255, 255)
        cv.drawCircle(cx, cy, r, ring)

        // Pfeil-Plakette außen: zeigt Auf-/Zuklapp-Richtung
        if (!showArrow) return
        val pr = s * 0.14f
        val px = if (onRight) cx - r * 0.78f else cx + r * 0.78f
        val py = cy + r * 0.78f
        fill.shader = null; fill.color = Color.rgb(30, 33, 52)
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

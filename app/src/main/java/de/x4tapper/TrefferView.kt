package de.x4tapper

import android.content.Context
import android.graphics.*
import android.view.View

// Treffer-Übersicht im Bedienfeld: "136 Treffer · 196 Tipps" links, Quote rechts, darunter Balken
class TrefferView(c: Context) : View(c) {
    var hit = 0; var gesamt = 0
    fun setze(h: Int, g: Int) { if (h != hit || g != gesamt) { hit = h; gesamt = g; invalidate() } }
    private val d = c.resources.displayMetrics.density
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.TEXT; textSize = 15 * d; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.MUTED; textSize = 11 * d }
    private val pct = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13 * d; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); textAlign = Paint.Align.RIGHT }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), (30 * d).toInt())

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val base = 17 * d
        if (gesamt == 0) { cv.drawText("Noch keine Tipps", 0f, base, small); return }
        val q = hit * 100 / gesamt
        val farbe = when { q >= 60 -> Ui.GREEN; q >= 35 -> Ui.GOLD; else -> Ui.PINK }
        small.textSize = 13 * d
        cv.drawText("Hits: ", 0f, base, small)
        cv.drawText("$hit/$gesamt", small.measureText("Hits: "), base, big)
        small.textSize = 11 * d
        pct.color = farbe; cv.drawText("$q %", w - 8 * d, base, pct)
        val y = 24 * d; val hgt = 4 * d; val r = hgt / 2
        bar.shader = null; bar.color = Color.argb(30, 255, 255, 255); cv.drawRoundRect(0f, y, w, y + hgt, r, r, bar)
        val fx = maxOf(hgt, w * q / 100f)
        bar.color = farbe; cv.drawRoundRect(0f, y, fx, y + hgt, r, r, bar)
    }
}

// − / + als gezeichnete Linien: immer exakt mittig im runden Knopf
class PlusMinus(c: Context, private val plus: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.TEXT; strokeCap = Paint.Cap.ROUND; strokeWidth = 2f * c.resources.displayMetrics.density }
    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val a = minOf(width, height) * 0.2f
        cv.drawLine(cx - a, cy, cx + a, cy, p)
        if (plus) cv.drawLine(cx, cy - a, cx, cy + a, p)
    }
}

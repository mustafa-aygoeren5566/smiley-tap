package de.x4tapper

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView

// Gemeinsames Design: dunkel, runde Ecken, Neon-Akzente
object Ui {
    val BG = Color.rgb(10, 11, 20)
    val CARD = Color.rgb(22, 24, 38)
    val CARD2 = Color.rgb(30, 33, 52)
    val STROKE = Color.argb(28, 255, 255, 255)
    val VIOLET = Color.rgb(124, 92, 255)
    val TEXT = Color.rgb(236, 238, 248)
    val MUTED = Color.rgb(150, 156, 184)
    val BLUE = Color.rgb(46, 140, 255)
    val GREEN = Color.rgb(70, 220, 110)
    val PINK = Color.rgb(255, 64, 120)
    val GOLD = Color.rgb(255, 196, 40)

    fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    fun round(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    fun gradient(a: Int, b: Int, radius: Float) =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(a, b)).apply { cornerRadius = radius }

    fun Context.label(t: String, size: Float = 15f, color: Int = TEXT, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }

    // Runder Knopf mit Druck-Effekt
    fun Context.pill(t: String, bg: android.graphics.drawable.Drawable, onClick: () -> Unit) = label(t, 15f, Color.WHITE, true).apply {
        gravity = Gravity.CENTER
        background = bg
        setPadding(dp(18), dp(12), dp(18), dp(12))
        isClickable = true
        setOnTouchListener { v, e ->
            when (e.action) {
                android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
        setOnClickListener { onClick() }
    }

    // Glas-Karte: leichter Verlauf + feiner Rand
    fun Context.cardBg(radius: Int = 24) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(CARD2, CARD)).apply {
        cornerRadius = dp(radius).toFloat(); setStroke(dp(1), STROKE)
    }

    // Platz für Status- und Navigationsleiste (Android 15 zeichnet randlos)
    fun View.sicherRand() {
        val l = paddingLeft; val t = paddingTop; val r = paddingRight; val b = paddingBottom
        setOnApplyWindowInsetsListener { v, i ->
            val oben: Int; val unten: Int
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val s = i.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                oben = s.top; unten = s.bottom
            } else { @Suppress("DEPRECATION") run { oben = i.systemWindowInsetTop; unten = i.systemWindowInsetBottom } }
            v.setPadding(l, t + oben, r, b + unten); i
        }
        requestApplyInsets()
    }

    fun Context.spacer(h: Int) = View(this).apply { minimumHeight = dp(h) }
}

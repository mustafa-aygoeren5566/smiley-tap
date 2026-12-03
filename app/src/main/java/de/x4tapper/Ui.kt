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
    val BG = Color.rgb(14, 16, 26)
    val CARD = Color.rgb(28, 31, 48)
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

    fun Context.spacer(h: Int) = View(this).apply { minimumHeight = dp(h) }
}

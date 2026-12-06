package de.x4tapper

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import de.x4tapper.Ui.cardBg
import de.x4tapper.Ui.dp
import de.x4tapper.Ui.label
import de.x4tapper.Ui.pill
import de.x4tapper.Ui.sicherRand
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Lizenz: Lifetime-Key, beim ersten Aktivieren an dieses Handy gebunden (Server prüft)
object Lizenz {
    const val PREFIX = "GAMEBOOSTERTAP-"
    private const val URL_ = "https://65-20-95-163.sslip.io/api/smiley/lizenz"
    const val DISCORD = "https://discord.gg/rfyZmTQSS7"   // Einladungslink zum Kaufen, z. B. https://discord.gg/...

    private fun p(c: Context) = c.getSharedPreferences("lizenz", Context.MODE_PRIVATE)
    fun key(c: Context) = p(c).getString("key", null)
    fun aktiviert(c: Context) = p(c).getLong("akt", 0)
    fun ok(c: Context) = key(c) != null
    fun ausloggen(c: Context) = p(c).edit().remove("key").remove("akt").apply()
    fun letzter(c: Context) = p(c).getString("letzter", null) ?: key(c)
    fun merke(c: Context, k: String) = p(c).edit().putString("letzter", k).apply()
    @SuppressLint("HardwareIds")
    fun geraet(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.ANDROID_ID) ?: "x"

    /** null = ok, sonst Fehlertext. Läuft im Hintergrund-Thread. */
    fun aktivieren(c: Context, key: String): String? = runCatching {
        val con = URL(URL_).openConnection() as HttpURLConnection
        con.connectTimeout = 8000; con.readTimeout = 8000; con.requestMethod = "POST"; con.doOutput = true
        con.setRequestProperty("Content-Type", "application/json")
        con.outputStream.use { it.write(JSONObject().put("key", key).put("geraet", geraet(c)).toString().toByteArray()) }
        if (con.responseCode == 429) return "Zu viele Versuche – bitte später nochmal."
        val j = JSONObject(con.inputStream.bufferedReader().readText())
        if (j.optBoolean("ok")) { p(c).edit().putString("key", key).putString("letzter", key).putLong("akt", j.optLong("aktiviert") * 1000).apply(); null }
        else when (j.optString("grund")) {
            "vergeben" -> "Dieser Key ist schon auf einem anderen Handy aktiv."
            "gesperrt" -> "Dieser Key wurde gesperrt."
            else -> "Key ungültig – bitte prüfen."
        }
    }.getOrElse { "Keine Verbindung – Internet prüfen." }

    /** Beim Start still nachprüfen; nur bei klarer Absage (gesperrt/vergeben) sperren. */
    fun nachpruefen(c: Context) {
        val k = key(c) ?: return
        Thread {
            val r = aktivieren(c, k)
            if (r != null && (r.contains("gesperrt") || r.contains("anderen Handy"))) p(c).edit().remove("key").apply()
        }.start()
    }
}

class LizenzActivity : Activity() {
    private val V = Color.rgb(143, 164, 255)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        window.statusBarColor = Color.rgb(20, 22, 46); window.navigationBarColor = Ui.BG
        zeigeEingabe()
    }

    private fun basis(gesperrt: Boolean): LinearLayout {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(20), dp(22), dp(26)) }
        root.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = resources.displayMetrics.widthPixels * 0.95f
            setGradientCenter(0.5f, 0f); colors = intArrayOf(Color.rgb(28, 31, 68), Ui.BG)
        }
        val c = if (gesperrt) Color.rgb(185, 168, 255) else Color.rgb(125, 240, 160)
        val a = if (gesperrt) Ui.VIOLET else Ui.GREEN
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("GAMEBOOSTER TAP", 11f, Ui.MUTED, true).apply { letterSpacing = 0.27f }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(LinearLayout(this@LizenzActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(9), dp(4), dp(9), dp(4))
                background = Ui.round(Color.argb(34, Color.red(a), Color.green(a), Color.blue(a)), dp(10).toFloat(), dp(1), Color.argb(85, Color.red(a), Color.green(a), Color.blue(a)))
                addView(Glyph(this@LizenzActivity, if (gesperrt) Glyph.SCHLOSS else Glyph.HAKEN, c, 3f), LinearLayout.LayoutParams(dp(11), dp(11)))
                addView(label(if (gesperrt) " GESPERRT" else " AKTIV", 10f, c, true).apply { letterSpacing = 0.1f })
            })
        })
        setContentView(root); root.sicherRand()
        return root
    }

    private fun logo(size: Int) = ImageView(this).apply {
        setImageResource(R.drawable.gb_logo); clipToOutline = true; elevation = dp(14).toFloat()
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, v.width * 0.29f) }
        }
    }.also { it.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { gravity = Gravity.CENTER_HORIZONTAL } }

    private fun zeigeEingabe() {
        val root = basis(true)
        root.addView(logo(140).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(26) })
        root.addView(label("Jetzt freischalten", 30f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(22), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(label("Gib deinen Lizenz-Key ein", 14f, Ui.MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(18)) }, LinearLayout.LayoutParams(-1, -2))

        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            listOf(Glyph.BLITZ to "Auto x4", Glyph.UNENDLICH to "Lifetime", Glyph.DOWNLOAD to "Gratis Updates").forEachIndexed { i, (g, t) ->
                addView(LinearLayout(this@LizenzActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(dp(11), dp(7), dp(11), dp(7))
                    background = Ui.round(Color.argb(12, 255, 255, 255), dp(20).toFloat(), dp(1), Color.argb(24, 255, 255, 255))
                    addView(Glyph(this@LizenzActivity, g, V, 2.4f), LinearLayout.LayoutParams(dp(14), dp(14)))
                    addView(label(" $t", 12f, Ui.TEXT, true))
                }, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) leftMargin = dp(8) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(20) })

        // Eingabe: ein durchgehender Text "GAMEBOOSTERTAP-4821-3957-0164"
        val feld = EditText(this).apply {
            setText(Lizenz.PREFIX); setSelection(text.length)
            textSize = 15f; setTextColor(Ui.TEXT); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); letterSpacing = 0.04f
            background = null; setPadding(dp(10), 0, 0, 0); isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(Lizenz.PREFIX.length + 14))
        }
        val hinweis = label("", 12f, Ui.MUTED)
        fun ziffern() = feld.text.toString().uppercase().removePrefix("GAMEBOOSTERTAP").filter { it.isDigit() }.take(12)
        feld.addTextChangedListener(object : TextWatcher {
            var busy = false
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                if (busy) return; busy = true
                val z = ziffern()
                val t = Lizenz.PREFIX + z.chunked(4).joinToString("-")
                if (t != feld.text.toString()) { feld.setText(t); feld.setSelection(t.length) }
                hinweis.text = "${z.length} / 12 Ziffern"; busy = false
            }
        })
        hinweis.text = "0 / 12 Ziffern"
        Lizenz.letzter(this)?.let { feld.setText(it); feld.setSelection(feld.text.length) }   // gespeicherten Key vorausfüllen
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), 0, dp(12), 0)
            background = Ui.round(Color.argb(8, 255, 255, 255), dp(18).toFloat(), dp(2), Color.argb(200, 124, 92, 255))
            addView(Glyph(this@LizenzActivity, Glyph.SCHLUESSEL, V, 2f), LinearLayout.LayoutParams(dp(20), dp(20)))
            addView(feld, LinearLayout.LayoutParams(0, -1, 1f))
        }, LinearLayout.LayoutParams(-1, dp(58)))
        val fehler = label("", 13f, Ui.PINK).apply { visibility = View.GONE; setPadding(dp(4), dp(8), 0, 0) }
        root.addView(LinearLayout(this).apply {
            setPadding(dp(4), dp(9), dp(4), 0)
            addView(label("Gilt für 1 Handy", 12f, Ui.MUTED), LinearLayout.LayoutParams(0, -2, 1f)); addView(hinweis)
        })
        root.addView(fehler)

        lateinit var btn: TextView
        btn = pill("FREISCHALTEN", Ui.gradient(Ui.BLUE, Ui.VIOLET, dp(20).toFloat())) {
            val z = ziffern()
            if (z.length < 12) { fehler.text = "Bitte alle 12 Ziffern eingeben."; fehler.visibility = View.VISIBLE; return@pill }
            val key = Lizenz.PREFIX + z.chunked(4).joinToString("-")
            Lizenz.merke(this, key)
            btn.isEnabled = false; btn.text = "PRÜFE…"; fehler.visibility = View.GONE
            Thread {
                val r = Lizenz.aktivieren(this, key)
                runOnUiThread {
                    btn.isEnabled = true; btn.text = "FREISCHALTEN"
                    if (r == null) zeigeFertig() else { fehler.text = r; fehler.visibility = View.VISIBLE }
                }
            }.start()
        }.apply { textSize = 16f; letterSpacing = 0.12f; elevation = dp(10).toFloat(); setPadding(0, dp(18), 0, dp(18)) }
        root.addView(btn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        root.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14))
            background = Ui.round(Color.rgb(14, 15, 26), dp(22).toFloat(), dp(1), Color.argb(28, 255, 255, 255))
            addView(FrameLayout(this@LizenzActivity).apply {
                background = Ui.round(Color.rgb(88, 101, 242), dp(14).toFloat())
                addView(Glyph(this@LizenzActivity, Glyph.DISCORD, Color.WHITE, 0f), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(LinearLayout(this@LizenzActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0)
                addView(label("Noch keinen Key?", 15f, Ui.TEXT, true)); addView(label("Auf Discord kaufen", 12f, Ui.MUTED))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(LinearLayout(this@LizenzActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                addView(label("5 €", 22f, Ui.TEXT, true)); addView(label("LIFETIME", 10f, Ui.MUTED, true).apply { letterSpacing = 0.15f })
            })
            isClickable = true
            setOnClickListener {
                if (Lizenz.DISCORD.isNotEmpty()) startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Lizenz.DISCORD)))
                else android.widget.Toast.makeText(this@LizenzActivity, "Discord-Link folgt", android.widget.Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun zeigeFertig() {
        val root = basis(false)
        root.addView(FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(24, 70, 220, 110)); setStroke(dp(2), Ui.GREEN) }
            addView(Glyph(this@LizenzActivity, Glyph.HAKEN, Ui.GREEN, 2.8f), FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(104), dp(104)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(90) })
        root.addView(label("Willkommen!", 30f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(26), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(label("Deine Lifetime-Lizenz ist aktiv.", 14f, Ui.MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(20)); elevation = dp(12).toFloat()
            background = cardBg(24)
            addView(LinearLayout(this@LizenzActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(logo(38).apply { elevation = 0f })
                addView(label("  GAMEBOOSTER TAP", 14f, Ui.TEXT, true).apply { letterSpacing = 0.07f }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(label("LIFETIME", 10f, Color.rgb(185, 168, 255), true).apply {
                    letterSpacing = 0.2f; setPadding(dp(9), dp(5), dp(9), dp(5)); background = Ui.round(Color.argb(34, 124, 92, 255), dp(8).toFloat())
                })
            })
            addView(label("LIZENZ-KEY", 10f, Ui.MUTED, true).apply { letterSpacing = 0.2f; setPadding(dp(2), dp(22), 0, dp(8)) })
            addView(label(Lizenz.key(this@LizenzActivity) ?: "", 15f, Ui.TEXT, true).apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); gravity = Gravity.CENTER; maxLines = 1
                setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                background = Ui.round(Color.argb(60, 0, 0, 0), dp(14).toFloat(), dp(1), Color.argb(24, 255, 255, 255))
                setPadding(dp(12), dp(14), dp(12), dp(14))
            }, LinearLayout.LayoutParams(-1, -2))
            addView(LinearLayout(this@LizenzActivity).apply {
                setPadding(dp(2), dp(12), dp(2), 0)
                val d = java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.GERMANY).format(java.util.Date(Lizenz.aktiviert(this@LizenzActivity).takeIf { it > 0 } ?: System.currentTimeMillis()))
                addView(label("AKTIVIERT $d", 11f, Ui.MUTED).apply { letterSpacing = 0.08f }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(label("1 GERÄT", 11f, Ui.MUTED).apply { letterSpacing = 0.08f })
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(26) })
        root.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(pill("LOS GEHT'S", Ui.gradient(Ui.BLUE, Ui.VIOLET, dp(20).toFloat())) {
            startActivity(Intent(this, MainActivity::class.java)); finish()
        }.apply { textSize = 16f; letterSpacing = 0.12f; elevation = dp(10).toFloat(); setPadding(0, dp(18), 0, dp(18)) }, LinearLayout.LayoutParams(-1, -2))
    }
}

// Eigene Linien-Icons (24er-Raster)
class Glyph(c: Context, private val art: Int, private val farbe: Int, private val strich: Float) : View(c) {
    companion object { const val SCHLOSS = 0; const val HAKEN = 1; const val BLITZ = 2; const val UNENDLICH = 3; const val DOWNLOAD = 4; const val SCHLUESSEL = 5; const val DISCORD = 6; const val TUER = 7 }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    override fun onDraw(cv: Canvas) {
        val k = minOf(width, height) / 24f; cv.scale(k, k)
        p.color = farbe; p.strokeWidth = strich; p.style = Paint.Style.STROKE
        when (art) {
            SCHLOSS -> { cv.drawRoundRect(RectF(5f, 11f, 19f, 21f), 2.5f, 2.5f, p); cv.drawPath(Path().apply { moveTo(8f, 11f); lineTo(8f, 8f); arcTo(RectF(8f, 4f, 16f, 12f), 180f, 180f); lineTo(16f, 11f) }, p) }
            HAKEN -> cv.drawPath(Path().apply { moveTo(5f, 12.5f); lineTo(9.5f, 17f); lineTo(19f, 7.5f) }, p)
            BLITZ -> cv.drawPath(Path().apply { moveTo(13.5f, 2.5f); lineTo(4.5f, 13.5f); lineTo(11f, 13.5f); lineTo(10.5f, 21.5f); lineTo(19.5f, 10f); lineTo(13f, 10f); close() }, p)
            UNENDLICH -> { cv.drawOval(RectF(2f, 8f, 12f, 16f), p); cv.drawOval(RectF(12f, 8f, 22f, 16f), p) }
            DOWNLOAD -> { cv.drawLine(12f, 3f, 12f, 15f, p); cv.drawPath(Path().apply { moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f) }, p); cv.drawLine(4f, 20f, 20f, 20f, p) }
            SCHLUESSEL -> { cv.drawCircle(8f, 15f, 4f, p); cv.drawLine(11f, 12f, 20f, 3f, p); cv.drawLine(17f, 6f, 20f, 9f, p); cv.drawLine(15f, 8f, 17f, 10f, p) }
            TUER -> {   // Tür mit Pfeil nach rechts raus
                cv.drawPath(Path().apply { moveTo(14f, 4f); lineTo(6f, 4f); quadTo(4f, 4f, 4f, 6f); lineTo(4f, 18f); quadTo(4f, 20f, 6f, 20f); lineTo(14f, 20f) }, p)
                cv.drawLine(10f, 12f, 21f, 12f, p); cv.drawPath(Path().apply { moveTo(17f, 8f); lineTo(21f, 12f); lineTo(17f, 16f) }, p)
            }
            DISCORD -> {   // Discord-Controller-Symbol
                p.style = Paint.Style.FILL
                cv.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(
                    "M19.3 5.3A17 17 0 0 0 15 4l-.5 1a15.6 15.6 0 0 0-5 0L9 4a17 17 0 0 0-4.3 1.3C2 9.4 1.2 13.4 1.6 17.3A17 17 0 0 0 6.9 20l1-1.7a11 11 0 0 1-1.7-.8l.4-.3a12 12 0 0 0 10.8 0l.4.3-1.7.8 1 1.7a17 17 0 0 0 5.3-2.7c.5-4.5-.8-8.5-3.1-12zM8.5 14.9c-1 0-1.9-1-1.9-2.1s.8-2.1 1.9-2.1 1.9 1 1.9 2.1-.8 2.1-1.9 2.1zm7 0c-1 0-1.9-1-1.9-2.1s.8-2.1 1.9-2.1 1.9 1 1.9 2.1-.8 2.1-1.9 2.1z"), p)
            }
        }
    }
}

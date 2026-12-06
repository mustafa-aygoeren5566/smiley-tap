package de.x4tapper

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import de.x4tapper.Ui.cardBg
import de.x4tapper.Ui.dp
import de.x4tapper.Ui.label
import de.x4tapper.Ui.pill
import de.x4tapper.Ui.sicherRand
import de.x4tapper.Ui.spacer

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private val checks = mutableListOf<Pair<TextView, () -> Boolean>>()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (!Lizenz.ok(this)) { startActivity(Intent(this, LizenzActivity::class.java)); finish(); return }
        Lizenz.nachpruefen(this)
        Diag.installCrashHandler(this)
        Reporter.sendSoon(this, 2000)   // z. B. Absturz vom letzten Mal
        window.statusBarColor = Color.rgb(24, 20, 50); window.navigationBarColor = Ui.BG
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)

        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(36)) }
        val glow = android.graphics.drawable.GradientDrawable().apply {
            gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT
            gradientRadius = resources.displayMetrics.widthPixels * 0.9f
            setGradientCenter(0.5f, 0.12f)
            colors = intArrayOf(Color.rgb(40, 30, 90), Ui.BG)
        }
        setContentView(ScrollView(this).apply { background = glow; isVerticalScrollBarEnabled = false; addView(root) }); root.sicherRand()
        val ver = packageManager.getPackageInfo(packageName, 0).versionName

        // Obere Leiste
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("GAMEBOOSTER TAP", 12f, Ui.MUTED, true).apply { letterSpacing = 0.25f }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("v$ver", 11f, Ui.MUTED, true).apply {
                background = Ui.round(Color.argb(20, 255, 255, 255), dp(10).toFloat(), dp(1), Ui.STROKE); setPadding(dp(10), dp(4), dp(10), dp(4))
            })
            // Ausloggen: zurück zum Lizenz-Bildschirm
            addView(android.widget.FrameLayout(this@MainActivity).apply {
                background = Ui.round(Color.argb(20, 255, 255, 255), dp(10).toFloat(), dp(1), Ui.STROKE)
                addView(Glyph(this@MainActivity, Glyph.TUER, Ui.MUTED, 2.2f), android.widget.FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER))
                contentDescription = "Ausloggen"; isClickable = true
                setOnClickListener {
                    android.app.AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Ausloggen?")
                        .setMessage("Du kannst dich mit deinem Key jederzeit wieder einloggen – auf diesem Handy.")
                        .setNegativeButton("Abbrechen", null)
                        .setPositiveButton("Ausloggen") { _, _ ->
                            stopService(Intent(this@MainActivity, CaptureService::class.java))
                            Lizenz.ausloggen(this@MainActivity)
                            startActivity(Intent(this@MainActivity, LizenzActivity::class.java)); finish()
                        }.show()
                }
            }, LinearLayout.LayoutParams(dp(30), dp(24)).apply { leftMargin = dp(8) })
        })

        // Held: leuchtender Smiley
        root.addView(android.widget.FrameLayout(this).apply {
            addView(android.view.View(this@MainActivity).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    gradientType = android.graphics.drawable.GradientDrawable.RADIAL_GRADIENT; gradientRadius = dp(110).toFloat()
                    colors = intArrayOf(Color.argb(130, 60, 110, 255), Color.argb(0, 60, 110, 255))
                }
            }, android.widget.FrameLayout.LayoutParams(dp(220), dp(220), Gravity.CENTER))
            hero = android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.gb_logo); clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: android.view.View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(40).toFloat()) }
                }
                elevation = dp(16).toFloat()
            }
            addView(hero, android.widget.FrameLayout.LayoutParams(dp(150), dp(150), Gravity.CENTER))
            hero.animate().scaleX(1.04f).scaleY(1.04f).setDuration(1600).withEndAction(object : Runnable {
                var up = false
                override fun run() { val t = if (up) 1.04f else 1f; up = !up; hero.animate().scaleX(t).scaleY(t).setDuration(1600).withEndAction(this).start() }
            }).start()
        }, LinearLayout.LayoutParams(-1, dp(220)))

        val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val gruss = when (hr) { in 5..10 -> "Guten Morgen"; in 11..16 -> "Guten Mittag"; else -> "Guten Abend" }
        root.addView(label(gruss, 30f, Ui.TEXT, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2))
        root.addView(label("Gamebooster Tap", 15f, Ui.MUTED, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(14)) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(spacer(24))

        // Start
        root.addView(pill("▶   STARTEN", Ui.gradient(Ui.BLUE, Ui.VIOLET, dp(30).toFloat())) {
            Diag.log(this, "Start gedrückt")
            startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 7)
        }.apply { textSize = 18f; letterSpacing = 0.1f; elevation = dp(12).toFloat(); setPadding(0, dp(20), 0, dp(20)) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(pill("■   STOPPEN", Ui.round(Color.argb(16, 255, 255, 255), dp(30).toFloat(), dp(1), Color.argb(60, 255, 255, 255))) {
            stopService(Intent(this, CaptureService::class.java))
        }.apply { textSize = 18f; letterSpacing = 0.1f; setPadding(0, dp(20), 0, dp(20)) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(14) })
        root.addView(spacer(10))

        // Einrichtung (nur sichtbar, solange etwas fehlt)
        setup = card("Einrichtung") { c ->
            c.addView(step("Über anderen Apps anzeigen", { Settings.canDrawOverlays(this) }) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            })
            c.addView(step("Bedienungshilfe „Gamebooster Tap“", { TapService.inst != null }) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
        }
        root.addView(setup, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        // Anleitung als Zeitleiste
        root.addView(card("So geht's") { c ->
            val steps = listOf(
                Pair("Spiel öffnen", "Bis zum Multiplikator-Balken."),
                Pair("Balken wird erkannt", "Der pinke Pfeil springt von selbst darauf."),
                Pair("Knopf wird erkannt", "Der grüne Ring sitzt auf „Kostenlos multiplizieren“."),
                Pair("AN tippen", "Die App lernt kurz den Takt – dann tippt sie für dich."),
                Pair("Feinjustieren", "Zu früh oder zu spät? Mit − / + anpassen.")
            )
            steps.forEachIndexed { i, (t, d) ->
                c.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = Ui.round(Color.argb(10, 255, 255, 255), dp(18).toFloat(), dp(1), Ui.STROKE)
                    setPadding(dp(12), dp(12), dp(14), dp(12))
                    addView(StepIcon(this@MainActivity, i).apply {
                        background = Ui.round(Color.rgb(26, 28, 46), dp(14).toFloat(), dp(1), Color.argb(60, 124, 92, 255))
                    }, LinearLayout.LayoutParams(dp(44), dp(44)))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(6), 0)
                        addView(label(t, 15f, Ui.TEXT, true))
                        addView(label(d, 13f, Ui.MUTED).apply { setPadding(0, dp(2), 0, 0); setLineSpacing(0f, 1.15f) })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(label("${i + 1}", 12f, Ui.VIOLET, true))
                }, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(8) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

        // Einstellungen als ruhige Liste
        val n = Diag.dir(this).listFiles()?.count { it.name.endsWith(".jpg") } ?: 0
        val settings = card("Einstellungen") { c ->
            c.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label("Fehlerberichte senden", 15f, Ui.TEXT))
                    addView(label("Automatisch, nach 2 Tagen gelöscht", 12f, Ui.MUTED))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(android.widget.Switch(this@MainActivity).apply {
                    thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                    trackTintList = android.content.res.ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(Ui.VIOLET, Color.rgb(60, 64, 90)))
                    isChecked = Reporter.enabled(this@MainActivity)
                    setOnCheckedChangeListener { _, on -> Reporter.setEnabled(this@MainActivity, on); if (on) Reporter.sendSoon(this@MainActivity, 0) }
                })
            })
            c.addView(divider())
            c.addView(row("Protokoll teilen", "$n Bilder") { share() })
            c.addView(divider())
            c.addView(row("Protokoll leeren", "") { Diag.clear(this@MainActivity); recreate() })
            c.addView(divider())
            c.addView(row("Version $ver", "Suche…") {}.apply { tag = "urow" })
        }
        root.addView(settings)
        checkUpdate(settings)
    }

    private lateinit var hero: android.widget.ImageView
    private lateinit var setup: LinearLayout

    override fun onResume() { super.onResume(); refreshChecks() }

    private fun refreshChecks() {
        var all = true
        checks.forEach { (v, ok) ->
            val good = ok(); all = all && good; v.text = if (good) "✓" else "!"
            v.background = Ui.round(if (good) Ui.GREEN else Ui.PINK, dp(9).toFloat())
        }
        setup.visibility = if (all) android.view.View.GONE else android.view.View.VISIBLE
    }

    private fun divider() = android.view.View(this).apply { setBackgroundColor(Ui.STROKE) }.also {
        it.layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(4); bottomMargin = dp(4) }
    }

    private fun row(t: String, sub: String, onClick: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)); isClickable = true
        setOnClickListener { onClick() }
        addView(label(t, 15f, Ui.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
        addView(label(sub, 13f, Ui.MUTED).apply { tag = "sub" })
        addView(label("  ›", 18f, Ui.MUTED))
    }

    private fun card(title: String, fill: (LinearLayout) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = cardBg()
        setPadding(dp(20), dp(18), dp(20), dp(14))
        addView(label(title.uppercase(), 11f, Ui.MUTED, true).apply { letterSpacing = 0.18f; setPadding(0, 0, 0, dp(10)) })
        fill(this)
    }

    private fun step(t: String, ok: () -> Boolean, open: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8))
        val mark = label("!", 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
        checks += mark to ok
        addView(mark, LinearLayout.LayoutParams(dp(26), dp(26)))
        addView(label(t, 15f, Ui.TEXT).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(pill("Öffnen", Ui.round(Color.argb(18, 255, 255, 255), dp(14).toFloat(), dp(1), Ui.STROKE)) { open() }.apply {
            textSize = 13f; setPadding(dp(14), dp(8), dp(14), dp(8))
        })
    }

    private fun share() {
        val z = Diag.zip(this)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", z)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Protokoll teilen"))
    }

    private fun checkUpdate(c: LinearLayout) = Thread {
        val r = Updater.check(this)
        runOnUiThread {
            val info = c.findViewWithTag<LinearLayout>("urow").findViewWithTag<TextView>("sub")
            if (r == null) { info.text = "Aktuell"; return@runOnUiThread }
            info.text = "Neu: ${r.name}"; info.setTextColor(Ui.GREEN)
            val b = pill("⬇  Update installieren", Ui.gradient(Ui.GREEN, Color.rgb(20, 170, 120), dp(16).toFloat())) {}
            b.setOnClickListener {
                b.isEnabled = false
                Thread {
                    runCatching { Updater.download(this, r) { p -> runOnUiThread { b.text = "Lade… $p %" } } }
                        .onSuccess { f -> runOnUiThread { b.text = "Installieren"; b.isEnabled = true; b.setOnClickListener { Updater.install(this, f) }; Updater.install(this, f) } }
                        .onFailure { e -> Diag.log(this, "Update-Download Fehler: ${e.message}"); runOnUiThread { b.text = "Fehler – nochmal"; b.isEnabled = true } }
                }.start()
            }
            c.addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
    }.start()

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req == 7 && res == RESULT_OK && data != null) {
            startForegroundService(Intent(this, CaptureService::class.java).putExtra("code", res).putExtra("data", data))
            moveTaskToBack(true)
        } else if (req == 7) Diag.log(this, "Bildschirmaufnahme abgelehnt")
    }
}

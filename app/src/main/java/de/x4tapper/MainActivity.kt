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
import de.x4tapper.Ui.dp
import de.x4tapper.Ui.label
import de.x4tapper.Ui.pill
import de.x4tapper.Ui.spacer

class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private val checks = mutableListOf<Pair<TextView, () -> Boolean>>()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Diag.installCrashHandler(this)
        Reporter.sendSoon(this, 2000)   // z. B. Absturz vom letzten Mal
        window.statusBarColor = Ui.BG; window.navigationBarColor = Ui.BG
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)

        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(28), dp(20), dp(28)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(root) })

        // Kopf
        root.addView(label("☺ SMILEY", 40f, Ui.GOLD, true).apply { letterSpacing = 0.05f })
        root.addView(label("TAP", 16f, Ui.TEXT, true).apply { letterSpacing = 0.4f })
        root.addView(label("Trifft x4 beim Multiplikator – automatisch.", 14f, Ui.MUTED).apply { setPadding(0, dp(6), 0, 0) })
        root.addView(rainbow(), LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(16); bottomMargin = dp(20) })

        // Einrichtung
        root.addView(card("Einrichtung") { c ->
            c.addView(step("Über anderen Apps anzeigen", { Settings.canDrawOverlays(this) }) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            })
            c.addView(step("Bedienungshilfe „Smiley Tap“", { TapService.inst != null }) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
        })
        root.addView(spacer(14))

        // Start / Stopp
        root.addView(pill("▶  STARTEN", Ui.gradient(Ui.BLUE, Color.rgb(120, 80, 255), dp(18).toFloat())) {
            Diag.log(this, "Start gedrückt")
            startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 7)
        }.apply { textSize = 18f; setPadding(0, dp(16), 0, dp(16)) }, LinearLayout.LayoutParams(-1, -2))
        root.addView(pill("■  Stopp", Ui.round(Ui.CARD, dp(18).toFloat(), dp(1), Color.rgb(60, 64, 90))) {
            stopService(Intent(this, CaptureService::class.java))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        root.addView(spacer(14))

        // Anleitung
        root.addView(card("So geht's") { c ->
            listOf(
                "Spiel bis zum Multiplikator-Balken öffnen.",
                "Der pinke Pfeil links setzt sich selbst auf den Balken.",
                "Der grüne Ring springt selbst auf „Kostenlos multiplizieren“.",
                "AN drücken – ein paar Pendel lang lernt die App den Takt, dann tippt sie.",
                "Zu früh / zu spät? Mit − / + den Vorlauf ändern."
            ).forEachIndexed { i, t ->
                c.addView(LinearLayout(this).apply {
                    setPadding(0, dp(6), 0, dp(6))
                    addView(label("${i + 1}", 13f, Ui.BG, true).apply {
                        gravity = Gravity.CENTER; background = Ui.round(Ui.GOLD, dp(11).toFloat())
                    }, LinearLayout.LayoutParams(dp(22), dp(22)))
                    addView(label(t, 14f, Ui.TEXT).apply { setPadding(dp(12), 0, 0, 0) })
                })
            }
        })
        root.addView(spacer(14))

        // Protokoll
        root.addView(card("Fehler-Protokoll") { c ->
            val n = Diag.dir(this).listFiles()?.count { it.name.endsWith(".jpg") } ?: 0
            c.addView(label("Speichert, was die App sieht und woran es scheitert ($n Bilder).", 13f, Ui.MUTED))
            c.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0)
                addView(label("Automatisch an den Entwickler senden\n(wird nach 2 Tagen gelöscht)", 13f, Ui.TEXT), LinearLayout.LayoutParams(0, -2, 1f))
                addView(android.widget.Switch(this@MainActivity).apply {
                    isChecked = Reporter.enabled(this@MainActivity)
                    setOnCheckedChangeListener { _, on -> Reporter.setEnabled(this@MainActivity, on); if (on) Reporter.sendSoon(this@MainActivity, 0) }
                })
            })
            c.addView(LinearLayout(this).apply {
                setPadding(0, dp(10), 0, 0)
                addView(pill("Teilen", Ui.round(Ui.BLUE, dp(14).toFloat())) { share() }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(pill("Leeren", Ui.round(Color.rgb(50, 54, 78), dp(14).toFloat())) { Diag.clear(this@MainActivity); recreate() },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
            })
        })
        root.addView(spacer(14))

        // Version + Update
        val upd = card("Version ${packageManager.getPackageInfo(packageName, 0).versionName}") { c ->
            c.addView(label("Suche nach Updates…", 13f, Ui.MUTED).apply { tag = "u" })
        }
        root.addView(upd)
        checkUpdate(upd)
    }

    override fun onResume() { super.onResume(); refreshChecks() }

    private fun refreshChecks() = checks.forEach { (v, ok) ->
        val good = ok(); v.text = if (good) "✓" else "!"
        v.background = Ui.round(if (good) Ui.GREEN else Ui.PINK, dp(13).toFloat())
    }

    private fun rainbow() = android.view.View(this).apply {
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Ui.PINK, Ui.GOLD, Ui.GREEN, Ui.BLUE, Ui.GREEN, Ui.GOLD, Ui.PINK)).apply { cornerRadius = dp(4).toFloat() }
    }

    private fun card(title: String, fill: (LinearLayout) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = Ui.round(Ui.CARD, dp(20).toFloat())
        setPadding(dp(18), dp(16), dp(18), dp(16))
        addView(label(title.uppercase(), 12f, Ui.MUTED, true).apply { letterSpacing = 0.15f; setPadding(0, 0, 0, dp(8)) })
        fill(this)
    }

    private fun step(t: String, ok: () -> Boolean, open: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8))
        val mark = label("!", 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
        checks += mark to ok
        addView(mark, LinearLayout.LayoutParams(dp(26), dp(26)))
        addView(label(t, 15f, Ui.TEXT).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(pill("Öffnen", Ui.round(Color.rgb(48, 52, 76), dp(12).toFloat())) { open() }.apply {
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
            val info = c.findViewWithTag<TextView>("u")
            if (r == null) { info.text = "Du hast die neueste Version."; return@runOnUiThread }
            info.text = "Neu: ${r.name}\n${r.notes}".trim(); info.setTextColor(Ui.TEXT)
            val b = pill("⬇  Update installieren", Ui.gradient(Ui.GREEN, Color.rgb(20, 170, 120), dp(14).toFloat())) {}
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

package de.x4tapper

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class CaptureService : Service() {
    private var mp: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private lateinit var wm: WindowManager
    private val views = mutableListOf<View>()
    private val worker = HandlerThread("cap").apply { start() }

    @Volatile private var lineY = 0          // Bildschirm-Y der Messzeile
    @Volatile private var armed = false
    @Volatile private var tapX = 0f; @Volatile private var tapY = 0f   // Ziel: "kostenlos multiplizieren"
    private lateinit var target: TextView; private lateinit var tp: WindowManager.LayoutParams
    @Volatile private var leadMs = 70L       // Vorlauf (Eingabeverzögerung) – lernt selbst nach
    private val prefs by lazy { getSharedPreferences("smiley", MODE_PRIVATE) }
    @Volatile private var fieldOkAt = 0L     // wann an der Griff-Höhe zuletzt x4-Feld + Zeiger gesehen
    // Auswertung nach einem Tipp: wo bleibt der Zeiger stehen?
    @Volatile private var evalUntil = 0L
    private var evalX = -1f; private var evalStable = 0
    private var tapDir = 0f; private var tapSpeed = 0f; private var tapMin = 0; private var tapMax = 0
    private var curV = 0f                    // aktuelle Zeigergeschwindigkeit px/ms (geglättet)
    private var lastTap = 0L
    private val hist = ArrayDeque<Pair<Long, Float>>()
    private var w = 0; private var h = 0
    private val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    @Volatile private var ocrBusy = false
    private var lastOcr = 0L
    @Volatile private var btnSeen = 0L       // wann der Knopf zuletzt erkannt wurde

    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("c", "Gamebooster Tap", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "c").setContentTitle("Gamebooster Tap läuft").setSmallIcon(android.R.drawable.ic_media_play).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(1, n)

        val m = resources.displayMetrics
        // echte Bildschirmgröße inkl. Status- und Navigationsleiste (sonst wird die Aufnahme verzerrt)
        if (Build.VERSION.SDK_INT >= 30) getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.let { w = it.width(); h = it.height() }
        else { val r = android.util.DisplayMetrics(); @Suppress("DEPRECATION") getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(r); w = r.widthPixels; h = r.heightPixels }
        lineY = prefs.getInt("lineY", h / 2)
        leadMs = prefs.getLong("leadMs", 70L)
        leadR = prefs.getFloat("leadR2", 100f).toDouble(); leadL = prefs.getFloat("leadL2", 100f).toDouble(); leadMs = ((leadR + leadL) / 2).toLong()
        Diag.log(this, "Gemerkt: Griff y=$lineY, Vorlauf ${leadMs} ms, bisher x4 ${prefs.getInt("hit2", 0)} / daneben ${prefs.getInt("miss2", 0)}")
        val data: Intent = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra("data", Intent::class.java)!! else @Suppress("DEPRECATION") i.getParcelableExtra("data")!!
        mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(i.getIntExtra("code", 0), data)
        mp!!.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, Handler(Looper.getMainLooper()))
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        reader!!.setOnImageAvailableListener({ onFrame() }, Handler(worker.looper))
        vd = mp!!.createVirtualDisplay("x4", w, h, m.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)
        wm = getSystemService(WindowManager::class.java)
        buildOverlay()
        Diag.installCrashHandler(this)
        Diag.log(this, "Start – " + Diag.header(this))
        return START_NOT_STICKY
    }

    private fun lp(x: Int, y: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y
        flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    // Overlay-Fenster können trotzdem unter der Statusleiste beginnen: Versatz messen
    @Volatile private var offY = 0
    private fun gripY() = lineY - offY - gripBig.height.coerceAtLeast(1) / 2
    private fun placeGrip() { gbp.y = gripY(); runCatching { wm.updateViewLayout(gripBig, gbp) } }

    private lateinit var gripBig: LinearLayout; private lateinit var gbp: WindowManager.LayoutParams
    private var msView: TextView? = null
    private lateinit var status: TrefferView; private lateinit var tog: TextView

    private lateinit var bubble: SmileyView

    // ── Statusleiste oben: sagt in Worten, was gerade passiert
    private var banner: TextView? = null
    @Volatile private var flashText = ""; @Volatile private var flashColor = 0; @Volatile private var flashUntil = 0L
    @Volatile private var fieldSeenAt = 0L; @Volatile private var pointerSeenAt = 0L
    private var lastStatusPost = 0L

    fun flash(t: String, color: Int, ms: Long = 1500) {
        flashText = t; flashColor = color; flashUntil = SystemClock.uptimeMillis() + ms
        Handler(Looper.getMainLooper()).post { updStatus() }
    }

    private fun phase(): Pair<String, Int> {
        val now = SystemClock.uptimeMillis()
        if (now < flashUntil) return flashText to flashColor
        if (!armed) return "Pausiert – tippe AN" to Ui.MUTED
        if (TapService.inst == null) return "Bedienungshilfe ist aus!" to Ui.PINK
        val field = now - fieldSeenAt < 1500; val pointer = now - pointerSeenAt < 1500
        val btn = now - btnSeen < 3000
        return when {
            !field && !barFound -> "Suche Multiplikator…" to Ui.MUTED
            !field -> "Multiplikator gefunden · richte Messlinie aus…" to Ui.GOLD
            !btn -> "Warte auf den Multiplikator-Knopf…" to Ui.GOLD
            !pointer -> "Warte auf Zeiger…" to Ui.GOLD
            evalUntil > 0 -> "Gedrückt – prüfe Ergebnis…" to Ui.BLUE
            learnedHalf() <= 0 -> "Lerne Takt des Zeigers…" to Ui.BLUE
            else -> "Bereit · drücke bei x4" to Ui.GREEN
        }
    }

    // Beruhigung: neuer Zustand erst nach 0,8 s Stabilität, jeder Text bleibt mind. 1,5 s
    private var shownText = ""; private var shownColor = 0; private var shownAt = 0L
    private var candText = ""; private var candSince = 0L
    private val mainH = Handler(Looper.getMainLooper())
    private val recheck = Runnable { updStatus() }

    fun updStatus() {
        val now = SystemClock.uptimeMillis()
        val (pt, pc) = phase()
        if (pt != candText) { candText = pt; candSince = now }
        val isFlash = now < flashUntil
        if (pt != shownText && (isFlash || shownText.isEmpty() || (now - candSince >= 800 && now - shownAt >= 1500))) {
            shownText = pt; shownColor = pc; shownAt = now
        } else if (pt != shownText) {
            mainH.removeCallbacks(recheck); mainH.postDelayed(recheck, 300)
        }
        val t = shownText; val c = shownColor
        banner?.let { b ->
            if (b.text != t) b.text = t
            b.background = Ui.round(Color.argb(225, 14, 15, 26), b.height / 2f + 1, (1.5f * resources.displayMetrics.density).toInt(), Color.argb(170, Color.red(c), Color.green(c), Color.blue(c)))
            b.setTextColor(Ui.TEXT)

        }
        if (!::status.isInitialized) return
        val hit = prefs.getInt("hit2", 0); val miss = prefs.getInt("miss2", 0)
        status.setze(hit, hit + miss)
    }

    private fun postStatus() {
        val now = SystemClock.uptimeMillis()
        if (now - lastStatusPost < 250) return
        lastStatusPost = now; Handler(Looper.getMainLooper()).post { updStatus() }
    }

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun buildOverlay() {
        with(Ui) {
            val glass = Color.argb(232, 18, 20, 34)
            val edge = Color.argb(40, 255, 255, 255)

            // ── Messzeilen-Marker: schmale pinke Lasche + feine Linie (setzt sich selbst auf den Balken)
            gripBig = LinearLayout(this@CaptureService).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), dp(12), dp(12))
                addView(View(context).apply { background = round(PINK, dp(4).toFloat()) }, LinearLayout.LayoutParams(dp(8), dp(22)))
                addView(View(context).apply { background = round(Color.argb(170, 255, 64, 120), dp(1).toFloat()) },
                    LinearLayout.LayoutParams(dp(40), dp(2)))
            }
            gbp = lp(0, lineY - 60)
            var dy = 0f; var sy = 0
            gripBig.setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { dy = e.rawY; sy = gbp.y; manualAt = SystemClock.uptimeMillis() }
                    MotionEvent.ACTION_MOVE -> { gbp.y = sy + (e.rawY - dy).toInt(); lineY = gbp.y + offY + gripBig.height / 2; manualAt = SystemClock.uptimeMillis(); wm.updateViewLayout(gripBig, gbp) }
                    MotionEvent.ACTION_UP -> { prefs.edit().putInt("lineY", lineY).apply(); Diag.log(this@CaptureService, "Griff von Hand auf y=$lineY") }
                }
                true
            }
            // Messleiste wird nicht mehr gebraucht: die App findet den Balken in jedem Bild selbst
            gripBig.post {
                val loc = IntArray(2); gripBig.getLocationOnScreen(loc); offY = loc[1] - gbp.y
                Diag.log(this@CaptureService, "Overlay-Versatz $offY px, Bildschirm ${w}x$h")
                placeGrip()
            }

            // ── Bedienfeld: Smiley-Knopf (tippen = auf/zu, ziehen = verschieben) + Inhalt
            bubble = SmileyView(this@CaptureService)
            fun paintBubble() { bubble.armed = armed }

            val body = LinearLayout(this@CaptureService).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(2), dp(6), dp(2)) }
            val row = LinearLayout(this@CaptureService).apply { gravity = Gravity.CENTER_VERTICAL }
            val offBg = round(Color.argb(20, 255, 255, 255), dp(14).toFloat(), dp(1), STROKE)
            // eigene Icons: Play (AN) / Stop (AUS)
            fun icon(play: Boolean, shift: Float = 0f) = object : android.graphics.drawable.Drawable() {
                val pt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeJoin = android.graphics.Paint.Join.ROUND; strokeWidth = dp(1).toFloat(); style = android.graphics.Paint.Style.FILL_AND_STROKE }
                override fun draw(cv: android.graphics.Canvas) {
                    cv.save(); cv.translate(0f, shift)
                    val r = bounds; val w = r.width().toFloat(); val h = r.height().toFloat()
                    if (play) cv.drawPath(android.graphics.Path().apply { moveTo(r.left + w * 0.12f, r.top + h * 0.06f); lineTo(r.left + w * 0.96f, r.top + h * 0.5f); lineTo(r.left + w * 0.12f, r.top + h * 0.94f); close() }, pt)
                    else cv.drawRoundRect(r.left + w * 0.06f, r.top + h * 0.06f, r.left + w * 0.94f, r.top + h * 0.94f, w * 0.14f, w * 0.14f, pt)
                    cv.restore()
                }
                override fun setAlpha(a: Int) {}; override fun setColorFilter(f: android.graphics.ColorFilter?) {}
                @Deprecated("") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
            }.apply { setBounds(0, 0, dp(12), dp(12)) }
            val RED = Color.rgb(240, 70, 80)
            fun togBg(on: Boolean) = if (on) gradient(GREEN, Color.rgb(20, 170, 120), dp(14).toFloat()) else gradient(RED, Color.rgb(200, 40, 70), dp(14).toFloat())
            // Icon genau so hoch wie die Großbuchstaben, unten auf der Grundlinie -> sitzt mittig zum Text
            fun togText(on: Boolean) = android.text.SpannableString(if (on) "x  AN" else "x  AUS").apply {
                val cap = android.graphics.Rect().also { tog.paint.getTextBounds("A", 0, 1, it) }.height()
                setSpan(android.text.style.ImageSpan(run { val g = if (on) (cap * 1.2f).toInt() else cap; icon(on, (g - cap) / 2f).apply { setBounds(0, 0, g, g) } }, android.text.style.DynamicDrawableSpan.ALIGN_BASELINE), 0, 1, 0)
            }
            tog = pill("", togBg(false)) {
                armed = !armed; hist.clear(); rhythm.clear(); curModel = null; prevT = 0; armedAt = SystemClock.uptimeMillis()
                tog.text = togText(armed)
                tog.background = togBg(armed)
                // bei AN: Ziel klick-durchlässig, damit der Tipp den Knopf darunter trifft
                tp.flags = if (armed) tp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                           else tp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                target.alpha = if (armed) 0.5f else 1f
                wm.updateViewLayout(target, tp); updStatus(); paintBubble()
                Diag.log(this@CaptureService, if (armed) "AN (Griff y=$lineY, Ziel ${tapX.toInt()},${tapY.toInt()})" else "AUS")
            }.apply { textSize = 13f; letterSpacing = 0.06f; setPadding(dp(14), 0, dp(14), 0); gravity = Gravity.CENTER }
            tog.text = togText(false)
            status = TrefferView(this@CaptureService)
            body.addView(status, LinearLayout.LayoutParams(dp(210), -2).apply { bottomMargin = dp(6) })
            row.addView(tog, LinearLayout.LayoutParams(0, dp(38), 1f))

            // Vorlauf als ein Segment: [ −  70 ms  + ]
            val seg = LinearLayout(this@CaptureService).apply { gravity = Gravity.CENTER_VERTICAL; background = round(Color.argb(14, 255, 255, 255), dp(14).toFloat(), dp(1), STROKE) }
            val ms = label("${leadMs} ms", 13f, TEXT, true).apply { gravity = Gravity.CENTER }
            msView = ms
            fun adj(d: Long) { leadMs = (leadMs + d).coerceIn(0, 500); leadR = (leadR + d).coerceIn(0.0, 500.0); leadL = (leadL + d).coerceIn(0.0, 500.0); ms.text = "${leadMs} ms"; prefs.edit().putLong("leadMs", leadMs).putFloat("leadR2", leadR.toFloat()).putFloat("leadL2", leadL.toFloat()).apply(); Diag.log(this@CaptureService, "Vorlauf ${leadMs} ms") }
            fun segBtn(t: String, d: Long) = PlusMinus(this@CaptureService, t == "+").apply {
                isClickable = true; background = round(Color.argb(22, 255, 255, 255), dp(11).toFloat()); setOnClickListener { adj(d) }
            }
            seg.setPadding(dp(4), dp(4), dp(4), dp(4))
            seg.addView(segBtn("−", -10), LinearLayout.LayoutParams(dp(28), dp(28))); seg.addView(ms, LinearLayout.LayoutParams(dp(58), -2)); seg.addView(segBtn("+", 10), LinearLayout.LayoutParams(dp(28), dp(28)))
            row.addView(seg, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
            body.addView(row, LinearLayout.LayoutParams(dp(210), -2))

            val panel = LinearLayout(this@CaptureService).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = round(glass, dp(40).toFloat(), dp(1), edge)
                elevation = dp(10).toFloat()
                setPadding(dp(5), dp(5), dp(5), dp(5))   // gleichmäßig → eingeklappt ein sauberer Kreis
            }
            val pp = lp(prefs.getInt("panelX", 0), prefs.getInt("panelY", dp(48)))
            fun arrange() {   // Smiley immer zur Bildschirmkante hin
                panel.removeAllViews()
                val right = pp.x > w / 2
                if (right) { panel.addView(body); panel.addView(bubble, LinearLayout.LayoutParams(dp(50), dp(50))) }
                else { panel.addView(bubble, LinearLayout.LayoutParams(dp(50), dp(50))); panel.addView(body) }
                val open = prefs.getBoolean("panelOpen", true)
                body.visibility = if (open) View.VISIBLE else View.GONE
                panel.background = round(glass, dp(if (open) 30 else 40).toFloat(), dp(1), edge)
                bubble.open = open; bubble.onRight = right
            }
            fun snap() = panel.post {
                pp.x = if (pp.x + panel.width / 2 > w / 2) w - panel.width else 0
                pp.y = pp.y.coerceIn(0, h - panel.height)
                arrange()
                panel.post {
                    if (pp.x > 0) pp.x = w - panel.width
                    runCatching { wm.updateViewLayout(panel, pp) }
                    prefs.edit().putInt("panelX", pp.x).putInt("panelY", pp.y).apply()
                }
            }
            var px0 = 0f; var py0 = 0f; var sx = 0; var sy2 = 0; var moved = false
            bubble.setOnTouchListener { v, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { px0 = e.rawX; py0 = e.rawY; sx = pp.x; sy2 = pp.y; moved = false; v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start() }
                    MotionEvent.ACTION_MOVE -> {
                        if (abs(e.rawX - px0) + abs(e.rawY - py0) > dp(8)) moved = true
                        if (moved) { pp.x = sx + (e.rawX - px0).toInt(); pp.y = sy2 + (e.rawY - py0).toInt(); wm.updateViewLayout(panel, pp) }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        if (!moved && e.action == MotionEvent.ACTION_UP)
                            prefs.edit().putBoolean("panelOpen", body.visibility != View.VISIBLE).apply()
                        snap()
                    }
                }
                true
            }
            arrange()
            wm.addView(panel, pp); views += panel
            snap(); paintBubble()

            banner = label("", 13f, TEXT, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(16), dp(7), dp(16), dp(7)); elevation = dp(6).toFloat()
            }
            wm.addView(banner, lp(0, dp(34)).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }); views += banner!!
            updStatus()

            // ── Ziel: dünner grüner Ring auf "Kostenlos multiplizieren" (per Texterkennung gesetzt)
            target = TextView(this@CaptureService).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(40, 70, 220, 110)); setStroke(dp(3), GREEN) }
            }
            tp = lp(w / 2 - 50, h * 3 / 4).apply { width = dp(34); height = dp(34) }
            var tdx = 0f; var tdy = 0f; var tsx = 0; var tsy = 0
            target.setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { tdx = e.rawX; tdy = e.rawY; tsx = tp.x; tsy = tp.y }
                    MotionEvent.ACTION_MOVE -> { tp.x = tsx + (e.rawX - tdx).toInt(); tp.y = tsy + (e.rawY - tdy).toInt(); wm.updateViewLayout(target, tp) }
                    MotionEvent.ACTION_UP -> updTarget()
                }
                true
            }
            wm.addView(target, tp); views += target
            target.post { updTarget() }
        }
    }

    private fun updTarget() {
        val loc = IntArray(2); target.getLocationOnScreen(loc)
        tapX = loc[0] + target.width / 2f; tapY = loc[1] + target.height / 2f
    }

    private fun isWhite(r: Int, g: Int, b: Int) = r > 215 && g > 215 && b > 215
    private fun isBlue(r: Int, g: Int, b: Int) = b > 160 && b - r > 90 && g > 110 && b >= g - 30

    private val rhythm = Rhythm()
    @Volatile private var curModel: Rhythm.Model? = null
    private var prevX = 0f; private var prevT = 0L; private var prevFt = 0.0
    // Vorlauf getrennt je Laufrichtung (→ / ←), gelernt aus den Ergebnissen
    @Volatile private var leadR = 70.0; @Volatile private var leadL = 70.0
    private fun lead(dir: Int) = if (dir > 0) leadR else leadL
    @Volatile private var scheduled = false
    @Volatile private var armedAt = 0L
    // eigener Faden nur fürs Tippen: der Bild-Faden ist oft beschäftigt und würde den Tipp zufällig verzögern
    private val tapThread by lazy { android.os.HandlerThread("tipp", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() } }
    private val timer by lazy { Handler(tapThread.looper) }

    // halbe Pendelzeit, wenn der Takt sicher gelernt ist, sonst 0
    private fun learnedHalf(): Long = curModel?.let { if (rhythm.sure(it)) it.half.toLong() else 0 } ?: 0

    private fun isGreen(r: Int, g: Int, b: Int) = g > 150 && g - r > 40 && g - b > 60

    @Volatile private var trackLow = -1; private var trackMiss = 0; private var lastFull = 0L
    @Volatile private var manualAt = 0L      // wann der Griff zuletzt von Hand gezogen wurde
    @Volatile var barFound = false

    // Sucht den Balken selbst: unterste Zeile, in der ein blaues Feld mit Grün links+rechts liegt.
    // Der Zeiger läuft an der Unterkante entlang → Griff knapp darüber setzen.
    private fun isYellow(r: Int, g: Int, b: Int) = r > 200 && g > 150 && b < 110 && r - b > 120
    private fun isPink(r: Int, g: Int, b: Int) = r > 200 && g < 130 && b > 70 && r - g > 90

    // Prüft eine Bildzeile auf die Balken-Farbfolge GELB – GRÜN – BLAU – GRÜN – GELB.
    // Gibt das blaue x4-Feld als (Start shl 16 or Ende) zurück, sonst -1.
    private val segC = IntArray(64); private val segS = IntArray(64); private val segE = IntArray(64)
    private fun barInRow(buf: java.nio.ByteBuffer, base: Int, ps: Int, W: Int): Int {
        val minW = (W * 0.012f).toInt().coerceAtLeast(3)
        var n = 0; var cur = 0; var start = 0
        fun close(endX: Int) {
            if (cur != 0 && endX - start >= minW) {
                if (n > 0 && segC[n - 1] == cur) segE[n - 1] = endX       // gleiche Farbe über kleine Lücke: verbinden
                else if (n < 64) { segC[n] = cur; segS[n] = start; segE[n] = endX; n++ }
            }
        }
        for (x in 0 until W) {
            val o = base + x * ps
            val r = buf.get(o).toInt() and 255; val g = buf.get(o + 1).toInt() and 255; val b = buf.get(o + 2).toInt() and 255
            val c = when { isWhite(r, g, b) -> 0; isBlue(r, g, b) -> 3; isGreen(r, g, b) -> 2; isYellow(r, g, b) -> 1; isPink(r, g, b) -> 4; else -> 0 }
            if (c != cur) { close(x - 1); cur = c; start = x }
        }
        close(W - 1)
        for (i in 0..n - 5) {
            if (segC[i] == 1 && segC[i + 1] == 2 && segC[i + 2] == 3 && segC[i + 3] == 2 && segC[i + 4] == 1) {
                val bw = segE[i + 2] - segS[i + 2]
                val g1 = segE[i + 1] - segS[i + 1]; val g2 = segE[i + 3] - segS[i + 3]
                // Felder ungefähr gleich breit und nicht riesig (sonst ist es kein Balken)
                if (bw < W / 5 && g1 < W / 5 && g2 < W / 5 && g1 > bw / 3 && g2 > bw / 3)
                    return (segS[i + 2] shl 16) or segE[i + 2]
            }
        }
        return -1
    }

    private fun autoLine(img: android.media.Image) {
        val pl = img.planes[0]; val buf = pl.buffer; val ps = pl.pixelStride
        var low = -1; var rows = 0
        var y = (img.height * 0.08f).toInt()
        val end = (img.height * 0.92f).toInt()
        while (y < end) {
            if (barInRow(buf, y * pl.rowStride, ps, img.width) >= 0) { low = y; rows++ }
            y += 4
        }
        if (rows < 2) low = -1   // eine einzelne Zeile reicht nicht (Zufallstreffer)
        barFound = low >= 0
        Handler(Looper.getMainLooper()).post { updStatus() }
        if (low < 0) return
        val ny = low + (img.height * 0.012f).toInt()   // Band erfasst noch Blau UND den Zeiger darunter
        if (abs(ny - lineY) < 4) return
        Diag.log(this, "Griff automatisch: y=$lineY → $ny")
        lineY = ny; prefs.edit().putInt("lineY", ny).apply()
    }

    private fun onFrame() {
        val img = reader?.acquireLatestImage() ?: return
        try {
            if (!armed) { postStatus(); return }
            val now0 = SystemClock.uptimeMillis()
            if (!ocrBusy && now0 - lastOcr > 500) { lastOcr = now0; runOcr(img) }
            val pl = img.planes[0]; val buf = pl.buffer; val ps = pl.pixelStride; val W = img.width
            val k = img.height / 2712f
            // Balken suchen: bekannt → nur Umgebung prüfen, unbekannt → ganzes Bild, aber höchstens alle 250 ms
            var rows = 0; var low = -1
            val fMin = IntArray(img.height); val fMax = IntArray(img.height)
            fun scan(from: Int, to: Int, step: Int) {
                var y = from.coerceAtLeast(0)
                while (y < to.coerceAtMost(img.height - 1)) {
                    val f = barInRow(buf, y * pl.rowStride, ps, W)
                    if (f >= 0) { fMin[y] = f shr 16; fMax[y] = f and 0xFFFF; rows++; low = y } else fMax[y] = -1
                    y += step
                }
            }
            if (trackLow >= 0) scan(trackLow - (140 * k).toInt(), trackLow + (40 * k).toInt(), 2)
            else if (now0 - lastFull > 250) { lastFull = now0; scan((img.height * 0.08f).toInt(), (img.height * 0.92f).toInt(), 4) }
            var bMin = -1; var bMax = -1; var wSum = 0L; var wCnt = 0
            if (rows >= 3) {
                if (trackLow < 0) Diag.log(this, "Multiplikator-Balken gefunden bei y=$low")
                trackLow = low; trackMiss = 0; barFound = true; lineY = low
                // x4-Feld aus den untersten Zeilen (dort läuft der Zeiger)
                val y0 = low - (30 * k).toInt()
                for (y in y0.coerceAtLeast(0)..low) if (fMax[y] > 0) { bMin = if (bMin < 0) fMin[y] else minOf(bMin, fMin[y]); bMax = maxOf(bMax, fMax[y]) }
                // Zeiger = weiße Pixel knapp unter/an der Unterkante, nur im Bereich des Balkens
                val bw = (bMax - bMin).coerceAtLeast(1)
                val xa = (bMin - 5 * bw).coerceAtLeast(0); val xb = (bMax + 5 * bw).coerceAtMost(W - 1)
                var y = (low - (40 * k).toInt()).coerceAtLeast(0)
                while (y < (low + (60 * k).toInt()).coerceAtMost(img.height - 1)) {
                    val base = y * pl.rowStride
                    for (x in xa..xb) {
                        val o = base + x * ps
                        if ((buf.get(o).toInt() and 255) > 215 && (buf.get(o + 1).toInt() and 255) > 215 && (buf.get(o + 2).toInt() and 255) > 215) { wSum += x; wCnt++ }
                    }
                    y += 2
                }
            } else if (trackLow >= 0 && ++trackMiss > 6) {
                Diag.log(this, "Multiplikator-Balken verschwunden"); trackLow = -1; barFound = false
            }
            val now = SystemClock.uptimeMillis()
            if (snapAfter in 1..now) { snapAfter = 0; Diag.snap(this, frameBitmap(img), "nach-tipp") }
            if (bMin >= 0) fieldSeenAt = now
            if (wCnt >= 10) pointerSeenAt = now
            postStatus()
            if (wCnt < 10 || bMin < 0) {
                hist.clear()
                if (evalUntil > 0 && now > evalUntil) {   // Zeiger verschwunden: letzte bekannte Position werten
                    if (evalX >= 0) evaluate(evalX) else Diag.log(this, "Ergebnis unbekannt – Zeiger nach dem Tipp nicht mehr gesehen")
                    evalUntil = 0
                }
                if (now - armedAt > 4000 && Diag.every("sieht", 15000)) {
                    val why = when {
                        bMin < 0 && wCnt < 10 -> "weder x4-Feld noch Zeiger"
                        bMin < 0 -> "kein x4-Feld"
                        else -> "kein Zeiger (weiß)"
                    }
                    // nur melden, wenn der Knopf da ist (dann MÜSSTE der Balken sichtbar sein)
                    if (now - btnSeen < 2000) {
                        Diag.log(this, "Knopf sichtbar, aber $why (Balken y=$trackLow, weiße Pixel=$wCnt)")
                        Diag.snap(this, frameBitmap(img), "nichts-erkannt"); Reporter.sendSoon(this)
                    }
                }
                return
            }
            val mx = wSum.toFloat() / wCnt
            val center = (bMin + bMax) / 2f
            val tol = (bMax - bMin) * 0.3f
            lastMin = bMin; lastMax = bMax

            // genaue Aufnahmezeit des Bildes (statt Auswertezeit) – spart 10–30 ms Schwankung
            var ft = img.timestamp / 1e6
            if (abs(ft - now) > 300) { ft = now.toDouble(); if (Diag.every("zeit", 60000)) Diag.log(this, "Bild-Zeitstempel unbrauchbar, nehme Auswertezeit") }
            if (prevT > 0 && ft - prevFt in 1.0..150.0) curV = curV * 0.5f + ((mx - prevX) / (ft - prevFt)).toFloat() * 0.5f
            fieldOkAt = now
            if (evalUntil > 0) {
                // nach dem Tipp: steht der Zeiger still?
                evalStable = if (evalX >= 0 && abs(mx - evalX) < 3) evalStable + 1 else 0
                evalX = mx
                if (evalStable >= 2 || now > evalUntil) { evaluate(mx); evalUntil = 0 }
                prevX = mx; prevT = now; prevFt = ft
                return
            }
            prevX = mx; prevT = now; prevFt = ft
            rhythm.add(ft, mx.toDouble(), center.toDouble())
            val m = rhythm.model()
            curModel = m
            if (m != null && rhythm.sure(m)) {
                // Takt sicher: nächsten Mitten-Durchgang vorausberechnen, Vorlauf je Richtung abziehen
                if (!scheduled && now - lastTap > 1200) {
                    var k = ((ft - m.t0) / m.half).toInt()
                    var at: Double
                    while (true) {
                        at = m.timeOf(k) - lead(m.dirOf(k))
                        if (at > now + 5) break
                        k++
                    }
                    if (at - now < 400) {
                        scheduled = true
                        val dir = m.dirOf(k); val spd = m.speed
                        val info = "Takt ${(m.half * 2).toInt()} ms (±${"%.1f".format(m.rms)} ms aus ${m.n} Durchgängen), " +
                            "Richtung ${if (dir > 0) "→" else "←"}, Mitte x=${center.toInt()}, Feld $bMin-$bMax"
                        val target = at.toLong()
                        timer.postAtTime({
                            val late = SystemClock.uptimeMillis() - target
                            if (armed) doTap("$info, Verspätung $late ms", dir, spd)
                            rhythm.clear(); hist.clear(); scheduled = false
                        }, target)
                    }
                }
                return
            }
            if (m != null && Diag.every("unsicher", 8000))
                Diag.log(this, "Takt noch unsicher: ${(m.half * 2).toInt()} ms, Streuung ${"%.1f".format(m.rms)} ms (${m.n} Durchgänge)")

        } catch (e: IllegalStateException) { /* Aufnahme wurde gerade beendet */ } finally { runCatching { img.close() } }
    }

    // Sucht den Knopf "kostenlos multiplizieren" per Texterkennung und setzt das Tippziel darauf
    private fun runOcr(img: android.media.Image) {
        val pl = img.planes[0]
        val full = Bitmap.createBitmap(pl.rowStride / pl.pixelStride, img.height, Bitmap.Config.ARGB_8888)
        pl.buffer.rewind(); full.copyPixelsFromBuffer(pl.buffer); pl.buffer.rewind()
        val small = Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true); full.recycle()
        ocrBusy = true
        ocr.process(InputImage.fromBitmap(small, 0)).addOnSuccessListener { t ->
            for (b in t.textBlocks) for (l in b.lines) {
                val s = l.text.lowercase()
                val letters = s.filter { it.isLetter() }
                // der echte Knopf: kurz, "kostenlos" + "multipliz…" (nicht "Multiplikatoren", nicht unser eigener Status-Text)
                val isBtn = letters.length <= 26 && ("kostenlos" in letters && "multipliz" in letters || letters == "kostenlos" || letters == "multiplizieren")
                if (isBtn && (l.boundingBox?.exactCenterY() ?: 0f) * 2 > h * 0.2f) {
                    val r = l.boundingBox ?: continue
                    tapX = r.exactCenterX() * 2; tapY = r.exactCenterY() * 2; btnSeen = SystemClock.uptimeMillis()
                    if (Diag.every("knopf-ok", 30000)) Diag.log(this@CaptureService, "Knopf erkannt: '${l.text}' bei ${tapX.toInt()},${tapY.toInt()}")
                    Handler(Looper.getMainLooper()).post { tp.x = tapX.toInt() - target.width / 2; tp.y = tapY.toInt() - offY - target.height / 2; runCatching { wm.updateViewLayout(target, tp) } }
                    return@addOnSuccessListener
                }
            }
            if (SystemClock.uptimeMillis() - btnSeen > 5000 && Diag.every("knopf", 20000)) {
                Diag.log(this@CaptureService, "Knopf 'kostenlos multiplizieren' nicht gefunden. Gelesen: " +
                    t.textBlocks.joinToString(" | ") { it.text.replace('\n', ' ') }.take(300))
                Diag.snap(this@CaptureService, small, "kein-knopf")
            }
            Handler(Looper.getMainLooper()).post { updStatus() }
        }.addOnFailureListener { e -> Diag.log(this@CaptureService,"Texterkennung Fehler: ${e.message}") }.addOnCompleteListener { small.recycle(); ocrBusy = false }
    }

    @Volatile private var snapAfter = 0L

    private var lastMin = 0; private var lastMax = 0

    // Wo ist der Zeiger stehen geblieben? Treffer zählen und Vorlauf nachstellen.
    private fun evaluate(stopX: Float) {
        val center = (tapMin + tapMax) / 2f
        // nur die innere Hälfte des Feldes zählt sicher als x4 (am Rand wertet das Spiel oft schon x3)
        val hit = abs(stopX - center) <= (tapMax - tapMin) * 0.2f
        val e = prefs.edit()
        if (hit) e.putInt("hit2", prefs.getInt("hit2", 0) + 1) else e.putInt("miss2", prefs.getInt("miss2", 0) + 1)
        // Abstand in Bewegungsrichtung: + = zu spät getippt (Zeiger schon drüber), − = zu früh
        val errPx = (stopX - center) * tapDir
        var info = "Ergebnis: ${if (hit) "x4 ✓" else "DANEBEN"} – Zeiger steht bei x=${stopX.toInt()}, Mitte ${center.toInt()}, Abstand ${errPx.toInt()} px"
        if (tapSpeed > 0.05f) {
            val errMs = errPx / tapSpeed
            // idealer Vorlauf dieses Tipps = Vorlauf + Fehler; neuer Vorlauf = Median der letzten 7 → einzelne Ausreißer verstellen nichts
            val key = if (tapDir > 0) "idealR" else "idealL"
            val cur = if (tapDir > 0) leadR else leadL
            val hist = (prefs.getString(key, "")!!.split(",").mapNotNull { it.toDoubleOrNull() } + (cur + errMs)).takeLast(7)
            e.putString(key, hist.joinToString(","))
            val med = hist.sorted()[hist.size / 2]
            val step = (if (hist.size >= 3) med - cur else errMs * 0.5).coerceIn(-60.0, 60.0)
            if (abs(step) >= 1) {
                if (tapDir > 0) leadR = (leadR + step).coerceIn(0.0, 500.0) else leadL = (leadL + step).coerceIn(0.0, 500.0)
                leadMs = ((leadR + leadL) / 2).toLong()
                e.putFloat("leadR2", leadR.toFloat()).putFloat("leadL2", leadL.toFloat()).putLong("leadMs", leadMs)
                info += " → Vorlauf ${if (tapDir > 0) "→" else "←"} ${if (step > 0) "+" else ""}${step.toInt()} (→ ${leadR.toInt()} / ← ${leadL.toInt()} ms)"
                Handler(Looper.getMainLooper()).post { msView?.text = "${leadMs} ms" }
            }
        }
        e.apply()
        Diag.log(this, info)
        Reporter.sendSoon(this)
        flash(if (hit) "x4 getroffen ✓" else "Daneben – passe Vorlauf an (${leadMs} ms)", if (hit) Ui.GREEN else Ui.PINK, 2200)
        Handler(Looper.getMainLooper()).post { updStatus() }
    }

    private fun doTap(info: String, dir: Int, speed: Double) {
        // Sperre: nur tippen, wenn "Kostenlos multiplizieren" gerade auf dem Bildschirm steht
        if (SystemClock.uptimeMillis() - btnSeen > 2000) {
            if (Diag.every("gesperrt", 10000)) Diag.log(this, "Tipp gesperrt – Knopf 'Kostenlos multiplizieren' nicht sichtbar ($info)")
            return
        }
        val ts = TapService.inst
        lastTap = SystemClock.uptimeMillis()
        if (ts == null) { Diag.log(this, "TIPP FEHLT: Bedienungshilfe 'Smiley Tap' ist aus"); return }
        ts.tap(tapX, tapY)
        flash("Gedrückt!", Ui.BLUE, 900)
        Diag.log(this, "Tipp bei ${tapX.toInt()},${tapY.toInt()} – $info, Vorlauf ${lead(dir).toInt()} ms")
        snapAfter = lastTap + 300   // Bild kurz danach: wo ist der Zeiger stehen geblieben?
        tapDir = dir.toFloat(); tapSpeed = speed.toFloat()
        tapMin = lastMin; tapMax = lastMax
        evalX = -1f; evalStable = 0; evalUntil = lastTap + 900
    }

    private fun frameBitmap(img: android.media.Image): Bitmap {
        val pl = img.planes[0]
        val full = Bitmap.createBitmap(pl.rowStride / pl.pixelStride, img.height, Bitmap.Config.ARGB_8888)
        pl.buffer.rewind(); full.copyPixelsFromBuffer(pl.buffer); pl.buffer.rewind()
        val small = Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true); full.recycle()
        // Messzeile einzeichnen, damit man auf dem Bild sieht, wo gesucht wurde
        val c = android.graphics.Canvas(small)
        c.drawLine(0f, lineY / 2f, small.width.toFloat(), lineY / 2f, android.graphics.Paint().apply { color = Color.MAGENTA; strokeWidth = 2f })
        return small
    }

    override fun onDestroy() {
        Diag.log(this, "Dienst beendet"); Reporter.sendSoon(this, 0)
        views.forEach { runCatching { wm.removeView(it) } }
        vd?.release(); reader?.close(); mp?.stop(); worker.quitSafely()
        super.onDestroy()
    }
}

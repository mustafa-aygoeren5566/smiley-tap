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
    @Volatile private var leadMs = 70L       // Vorlauf (Eingabeverzögerung)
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
        nm.createNotificationChannel(NotificationChannel("c", "Smiley Tap", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "c").setContentTitle("Smiley Tap läuft").setSmallIcon(android.R.drawable.ic_media_play).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(1, n)

        val m = resources.displayMetrics
        // echte Bildschirmgröße inkl. Status- und Navigationsleiste (sonst wird die Aufnahme verzerrt)
        if (Build.VERSION.SDK_INT >= 30) getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.let { w = it.width(); h = it.height() }
        else { val r = android.util.DisplayMetrics(); @Suppress("DEPRECATION") getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(r); w = r.widthPixels; h = r.heightPixels }
        lineY = h / 2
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
    private lateinit var status: TextView; private lateinit var tog: TextView

    fun updStatus() {
        if (!::status.isInitialized) return
        val btn = SystemClock.uptimeMillis() - btnSeen < 3000
        val half = learnedHalf()
        status.text = buildString {
            append(if (barFound) "● Balken" else "○ Balken"); append("   ")
            append(if (btn) "● Knopf" else "○ Knopf"); append("   ")
            append(if (half > 0) "● Takt ${half * 2} ms" else if (armed) "◌ lerne…" else "")
        }
        status.setTextColor(if (barFound && btn) Ui.GREEN else Ui.MUTED)
    }

    @SuppressLint("ClickableViewAccessibility", "SetTextI18n")
    private fun buildOverlay() {
        with(Ui) {
            // Griff am linken Rand: Pfeil, der auf die Messzeile zeigt (setzt sich selbst auf den Balken)
            val grip = label("▶", 18f, PINK, true).apply {
                background = round(Color.argb(210, 20, 20, 30), dp(10).toFloat(), dp(2), PINK)
                setPadding(dp(6), dp(2), dp(8), dp(2))
            }
            gripBig = LinearLayout(this@CaptureService).apply { addView(grip); setPadding(0, dp(10), dp(14), dp(10)); gravity = Gravity.CENTER_VERTICAL }
            gbp = lp(0, lineY - 60)
            var dy = 0f; var sy = 0
            gripBig.setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { dy = e.rawY; sy = gbp.y; manualAt = SystemClock.uptimeMillis() }
                    MotionEvent.ACTION_MOVE -> { gbp.y = sy + (e.rawY - dy).toInt(); lineY = gbp.y + offY + gripBig.height / 2; manualAt = SystemClock.uptimeMillis(); wm.updateViewLayout(gripBig, gbp) }
                }
                true
            }
            wm.addView(gripBig, gbp); views += gripBig
            gripBig.post {
                val loc = IntArray(2); gripBig.getLocationOnScreen(loc); offY = loc[1] - gbp.y
                Diag.log(this@CaptureService, "Overlay-Versatz $offY px, Bildschirm ${w}x$h")
                placeGrip()
            }

            // Bedienkarte oben links
            val card = LinearLayout(this@CaptureService).apply {
                orientation = LinearLayout.VERTICAL
                background = round(Color.argb(225, 18, 20, 32), dp(18).toFloat(), dp(1), Color.argb(90, 120, 140, 255))
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val row = LinearLayout(this@CaptureService).apply { gravity = Gravity.CENTER_VERTICAL }
            val ms = label("${leadMs} ms", 14f, TEXT, true).apply { setPadding(dp(8), 0, dp(8), 0) }
            fun adj(d: Long) { leadMs = (leadMs + d).coerceIn(0, 300); ms.text = "${leadMs} ms"; Diag.log(this@CaptureService, "Vorlauf ${leadMs} ms") }
            tog = pill("AUS", round(Color.rgb(60, 64, 88), dp(14).toFloat())) {
                armed = !armed; hist.clear(); crossings.clear(); prevT = 0; armedAt = SystemClock.uptimeMillis()
                tog.text = if (armed) "AN" else "AUS"
                tog.background = if (armed) gradient(GREEN, Color.rgb(20, 170, 120), dp(14).toFloat()) else round(Color.rgb(60, 64, 88), dp(14).toFloat())
                // bei AN: Ziel klick-durchlässig, damit der Tipp den Knopf darunter trifft
                tp.flags = if (armed) tp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                           else tp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                target.alpha = if (armed) 0.45f else 1f
                wm.updateViewLayout(target, tp); updStatus()
                Diag.log(this@CaptureService, if (armed) "AN (Griff y=$lineY, Ziel ${tapX.toInt()},${tapY.toInt()})" else "AUS")
            }
            row.addView(tog)
            row.addView(pill("−", round(Color.rgb(44, 48, 70), dp(14).toFloat())) { adj(-10) }.apply { setPadding(dp(14), dp(10), dp(14), dp(10)) },
                LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) })
            row.addView(ms)
            row.addView(pill("+", round(Color.rgb(44, 48, 70), dp(14).toFloat())) { adj(10) }.apply { setPadding(dp(14), dp(10), dp(14), dp(10)) })
            card.addView(row)
            status = label("○ Balken   ○ Knopf", 12f, MUTED).apply { setPadding(dp(2), dp(6), 0, 0) }
            card.addView(status)

            // Griffleiste: tippen = ein-/ausklappen, ziehen = verschieben (rastet am linken/rechten Rand ein)
            val handle = label("◀", 16f, TEXT, true).apply {
                gravity = Gravity.CENTER
                background = round(Color.argb(225, 18, 20, 32), dp(14).toFloat(), dp(1), Color.argb(90, 120, 140, 255))
                setPadding(dp(8), dp(14), dp(8), dp(14))
            }
            val panel = LinearLayout(this@CaptureService).apply { gravity = Gravity.CENTER_VERTICAL }
            panel.addView(handle); panel.addView(card, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
            val pp = lp(0, dp(40))
            var px0 = 0f; var py0 = 0f; var sx = 0; var sy2 = 0; var moved = false
            fun look() {
                val open = card.visibility == View.VISIBLE
                val right = pp.x > w / 2
                handle.text = if (open == right) "▶" else "◀"
                // eingeklappt: Farbe zeigt AN (grün) / AUS
                handle.setTextColor(if (!open && armed) GREEN else TEXT)
            }
            handle.setOnTouchListener { _, e ->
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { px0 = e.rawX; py0 = e.rawY; sx = pp.x; sy2 = pp.y; moved = false }
                    MotionEvent.ACTION_MOVE -> {
                        if (abs(e.rawX - px0) + abs(e.rawY - py0) > dp(8)) moved = true
                        if (moved) { pp.x = sx + (e.rawX - px0).toInt(); pp.y = sy2 + (e.rawY - py0).toInt(); wm.updateViewLayout(panel, pp) }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) card.visibility = if (card.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                        panel.post {
                            pp.x = if (pp.x + panel.width / 2 > w / 2) w - panel.width else 0   // an den Rand
                            pp.y = pp.y.coerceIn(0, h - panel.height)
                            // rechts: Griff außen rechts, Karte links davon
                            panel.removeAllViews()
                            if (pp.x > 0) { panel.addView(card); panel.addView(handle, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) }) }
                            else { panel.addView(handle); panel.addView(card, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) }) }
                            panel.post { if (pp.x > 0) pp.x = w - panel.width; wm.updateViewLayout(panel, pp) }
                            wm.updateViewLayout(panel, pp); look()
                        }
                    }
                }
                true
            }
            tog.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> look() }
            wm.addView(panel, pp); views += panel

            // Ziel: Ring auf dem Knopf "kostenlos multiplizieren" (wird per Texterkennung selbst gesetzt)
            target = label("◎", 34f, GREEN, true).apply { setPadding(dp(4), 0, dp(4), 0); setShadowLayer(8f, 0f, 0f, Color.BLACK) }
            tp = lp(w / 2 - 50, h * 3 / 4)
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

    private val crossings = ArrayDeque<Long>()   // Zeitpunkte der Mitten-Durchgänge
    private var prevX = 0f; private var prevT = 0L
    @Volatile private var scheduled = false
    @Volatile private var armedAt = 0L
    private val timer by lazy { Handler(worker.looper) }

    // halbe Pendelzeit (Mitte → Mitte), wenn die Abstände gleichmäßig sind (±12 %), sonst 0
    private fun learnedHalf(): Long {
        if (crossings.size < 4) return 0
        val d = crossings.zipWithNext { a, b -> b - a }
        val avg = d.average()
        if (avg < 80 || d.any { abs(it - avg) > avg * 0.12 }) return 0
        return avg.toLong()
    }

    private fun isGreen(r: Int, g: Int, b: Int) = g > 150 && g - r > 40 && g - b > 60

    @Volatile private var manualAt = 0L      // wann der Griff zuletzt von Hand gezogen wurde
    @Volatile var barFound = false

    // Sucht den Balken selbst: unterste Zeile, in der ein blaues Feld mit Grün links+rechts liegt.
    // Der Zeiger läuft an der Unterkante entlang → Griff knapp darüber setzen.
    private fun autoLine(img: android.media.Image) {
        val pl = img.planes[0]; val buf = pl.buffer; val ps = pl.pixelStride
        val W = img.width; val gap = W / 25
        var low = -1
        var y = (img.height * 0.08f).toInt()
        val end = (img.height * 0.92f).toInt()
        val kind = ByteArray(W)              // 1 = blau, 2 = grün
        while (y < end) {
            val base = y * pl.rowStride
            for (x in 0 until W) {
                val o = base + x * ps
                val r = buf.get(o).toInt() and 255; val g = buf.get(o + 1).toInt() and 255; val b = buf.get(o + 2).toInt() and 255
                kind[x] = when { isWhite(r, g, b) -> 0; isBlue(r, g, b) -> 1; isGreen(r, g, b) -> 2; else -> 0 }
            }
            var s = -1
            for (x in 0..W) {
                val on = x < W && kind[x].toInt() == 1
                if (on && s < 0) s = x
                if (!on && s >= 0) {
                    val e = x - 1
                    if (e - s in 15 until W / 4) {
                        var gl = 0; var gr = 0
                        for (k in (s - gap).coerceAtLeast(0) until s) if (kind[k].toInt() == 2) gl++
                        for (k in e + 1..(e + gap).coerceAtMost(W - 1)) if (kind[k].toInt() == 2) gr++
                        if (gl >= 3 && gr >= 3) low = y
                    }
                    s = -1
                }
            }
            y += 4
        }
        barFound = low >= 0
        Handler(Looper.getMainLooper()).post { updStatus() }
        if (low < 0) return
        val ny = low + (img.height * 0.012f).toInt()   // Band erfasst noch Blau UND den Zeiger darunter
        if (abs(ny - lineY) < 4) return
        lineY = ny
        Handler(Looper.getMainLooper()).post { placeGrip() }
    }

    private fun onFrame() {
        val img = reader?.acquireLatestImage() ?: return
        try {
            if (!armed) return
            val now0 = SystemClock.uptimeMillis()
            if (!ocrBusy && now0 - lastOcr > 600) {
                lastOcr = now0
                if (now0 - manualAt > 8000) autoLine(img)
                runOcr(img)
            }
            // Band um die Griff-Höhe (Balken ist gebogen), jede 2. Zeile
            val band = (img.height * 0.03f).toInt()
            val pl = img.planes[0]; val buf = pl.buffer; val ps = pl.pixelStride
            var wSum = 0L; var wCnt = 0
            val blueCol = IntArray(img.width); val greenCol = IntArray(img.width)
            var yy = (lineY - band).coerceAtLeast(0)
            while (yy < (lineY + band).coerceAtMost(img.height - 1)) {
                val base = yy * pl.rowStride
                for (x in 60 until img.width) {
                    val o = base + x * ps
                    val r = buf.get(o).toInt() and 255; val g = buf.get(o + 1).toInt() and 255; val bb = buf.get(o + 2).toInt() and 255
                    if (isWhite(r, g, bb)) { wSum += x; wCnt++ }
                    else if (isBlue(r, g, bb)) blueCol[x]++
                    else if (isGreen(r, g, bb)) greenCol[x]++
                }
                yy += 2
            }
            // x4-Feld = Blau-Bereich mit grünem x3-Feld direkt links UND rechts
            // (blauer Hintergrund am Rand hat kein Grün daneben und fällt raus)
            val gap = img.width / 25
            fun greenNear(a: Int, b: Int): Boolean {
                var n = 0
                for (x in a.coerceAtLeast(0)..b.coerceAtMost(img.width - 1)) if (greenCol[x] >= 2) n++
                return n >= 3
            }
            var bMin = -1; var bMax = -1; var runS = -1
            for (x in 0..img.width) {
                val on = x < img.width && blueCol[x] >= 2
                if (on && runS < 0) runS = x
                if (!on && runS >= 0) {
                    val e = x - 1
                    if (e - runS > bMax - bMin && e - runS < img.width / 4 &&
                        greenNear(runS - gap, runS - 1) && greenNear(e + 1, e + gap)) { bMin = runS; bMax = e }
                    runS = -1
                }
            }
            val now = SystemClock.uptimeMillis()
            if (snapAfter in 1..now) { snapAfter = 0; Diag.snap(this, frameBitmap(img), "nach-tipp") }
            if (wCnt < 10 || bMin < 0) {
                hist.clear()
                if (now - armedAt > 4000 && Diag.every("sieht", 15000)) {
                    val why = when {
                        bMin < 0 && wCnt < 10 -> "weder x4-Feld noch Zeiger"
                        bMin < 0 -> "kein x4-Feld (blau mit grün daneben)"
                        else -> "kein Zeiger (weiß)"
                    }
                    Diag.log(this, "Messzeile y=$lineY ±$band: $why, weiße Pixel=$wCnt, Balken auto=${barFound}")
                    Diag.snap(this, frameBitmap(img), "nichts-erkannt")
                }
                return
            }
            val mx = wSum.toFloat() / wCnt
            val center = (bMin + bMax) / 2f
            val tol = (bMax - bMin) * 0.3f

            // Rhythmus lernen: Zeitpunkte merken, an denen der Zeiger die x4-Mitte kreuzt
            if (prevT > 0 && now - prevT < 150 && mx != prevX && (prevX - center) * (mx - center) <= 0) {
                val tc = prevT + ((center - prevX) / (mx - prevX) * (now - prevT)).toLong()
                crossings.addLast(tc); while (crossings.size > 6) crossings.removeFirst()
            }
            prevX = mx; prevT = now
            val half = learnedHalf()
            if (half > 0) {
                // Pendelzeit bekannt: nächste Mitte vorausberechnen und genau dann tippen
                if (!scheduled && now - lastTap > 1200) {
                    var next = crossings.last() + half
                    while (next - leadMs <= now) next += half
                    if (next - leadMs - now < 400) {
                        scheduled = true
                        timer.postAtTime({
                            if (armed) doTap("Takt ${half * 2} ms, Mitte x=${center.toInt()}, Feld ${bMin}-${bMax}")
                            crossings.clear(); hist.clear(); scheduled = false
                        }, next - leadMs)
                    }
                }
                return
            }

            // noch nicht gelernt: Geschwindigkeit aus den letzten Bildern schätzen
            hist.addLast(now to mx); while (hist.size > 6) hist.removeFirst()
            if (now - armedAt < 4000) return   // erst Rhythmus lernen, Schätzung nur als Notlösung
            if (hist.size < 3 || now - lastTap < 1200 || scheduled) return
            val (t0, x0) = hist.first()
            val v = (mx - x0) / (now - t0).coerceAtLeast(1)   // px pro ms
            val pred = mx + v * leadMs
            if (abs(pred - center) < tol) {
                doTap("Schätzung v=${"%.2f".format(v)} px/ms, Zeiger x=${mx.toInt()} → ${pred.toInt()}, Mitte ${center.toInt()}")
                hist.clear()
            }
        } finally { img.close() }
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
                if ("kostenlos" in s || "multiplizier" in s) {   // nicht "Multiplikatoren"!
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

    private fun doTap(info: String) {
        val ts = TapService.inst
        lastTap = SystemClock.uptimeMillis()
        if (ts == null) { Diag.log(this, "TIPP FEHLT: Bedienungshilfe 'Smiley Tap' ist aus"); return }
        ts.tap(tapX, tapY)
        Diag.log(this, "Tipp bei ${tapX.toInt()},${tapY.toInt()} – $info, Vorlauf ${leadMs} ms")
        snapAfter = lastTap + 300   // Bild kurz danach: wo ist der Zeiger stehen geblieben?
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
        Diag.log(this, "Dienst beendet")
        views.forEach { runCatching { wm.removeView(it) } }
        vd?.release(); reader?.close(); mp?.stop(); worker.quitSafely()
        super.onDestroy()
    }
}

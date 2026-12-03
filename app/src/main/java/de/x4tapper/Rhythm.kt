package de.x4tapper

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

// Lernt den Pendeltakt des Zeigers.
// 1) Jeder Mitten-Durchgang wird per Ausgleichsgerade durch mehrere Bilder bestimmt (nicht nur 2 Punkte).
// 2) Aus allen Durchgängen zusammen werden Startzeit t0 und halbe Pendelzeit H ausgeglichen (lineare Regression).
// 3) Erst wenn die Streuung klein ist, gilt der Takt als sicher.
class Rhythm {
    data class Crossing(val t: Double, val dir: Int, val speed: Double)
    data class Model(val t0: Double, val half: Double, val dir0: Int, val rms: Double, val speed: Double, val n: Int) {
        fun timeOf(k: Int) = t0 + k * half
        fun dirOf(k: Int) = if (k % 2 == 0) dir0 else -dir0
    }

    private val ts = DoubleArray(12); private val xs = DoubleArray(12); private var n = 0
    private var pending = -1                  // Index des ersten Bildes hinter der Mitte
    val crossings = ArrayDeque<Crossing>()
    var center = 0.0

    fun clear() { n = 0; pending = -1; crossings.clear() }

    fun add(t: Double, x: Double, c: Double) {
        if (abs(c - center) > 6) { clear(); center = c }      // Feld hat sich verschoben → neu lernen
        center = c
        if (n > 0 && t - ts[n - 1] > 150) { n = 0; pending = -1 }   // Lücke → Bilderfolge neu
        if (n > 0 && t <= ts[n - 1]) return
        if (n == ts.size) { System.arraycopy(ts, 1, ts, 0, n - 1); System.arraycopy(xs, 1, xs, 0, n - 1); n--; if (pending > 0) pending-- }
        ts[n] = t; xs[n] = x; n++
        if (pending >= 0) {
            // ein Bild nach dem Durchgang abwarten (oder Wende) → dann ausgleichen
            if (n - 1 - pending >= 1) { fit(); pending = -1 }
        } else if (n >= 2 && (xs[n - 2] - c) * (xs[n - 1] - c) <= 0 && xs[n - 1] != xs[n - 2]) {
            pending = n - 1
        }
    }

    private fun fit() {
        val dir = sign(xs[pending] - xs[pending - 1]).toInt()
        if (dir == 0) return
        // bis zu 3 Bilder davor, alle danach – solange die Richtung gleich bleibt
        var a = pending - 1
        while (a > 0 && pending - a < 3 && sign(xs[a] - xs[a - 1]).toInt() == dir) a--
        var b = pending
        while (b + 1 < n && sign(xs[b + 1] - xs[b]).toInt() == dir) b++
        val m = b - a + 1
        if (m < 2) return
        var st = 0.0; var sx = 0.0
        for (i in a..b) { st += ts[i]; sx += xs[i] }
        val mt = st / m; val mx = sx / m
        var num = 0.0; var den = 0.0
        for (i in a..b) { num += (ts[i] - mt) * (xs[i] - mx); den += (ts[i] - mt) * (ts[i] - mt) }
        if (den <= 0) return
        val slope = num / den
        if (abs(slope) < 0.02) return
        val tc = mt + (center - mx) / slope
        crossings.addLast(Crossing(tc, dir, abs(slope)))
        while (crossings.size > 10) crossings.removeFirst()
    }

    fun model(): Model? {
        if (crossings.size < 5) return null
        val c = crossings.toList()
        val diffs = c.zipWithNext { p, q -> q.t - p.t }.filter { it > 60 }.sorted()
        if (diffs.isEmpty()) return null
        val h0 = diffs[0].coerceAtLeast(diffs[diffs.size / 2] * 0.6)   // kleinster plausibler Abstand
        val k = c.map { ((it.t - c[0].t) / h0).roundToInt() }
        // Richtungen müssen abwechseln, passend zum Index
        for (i in c.indices) if ((if (k[i] % 2 == 0) c[0].dir else -c[0].dir) != c[i].dir) return null
        val mk = k.average(); val mt = c.map { it.t }.average()
        var num = 0.0; var den = 0.0
        for (i in c.indices) { num += (k[i] - mk) * (c[i].t - mt); den += (k[i] - mk) * (k[i] - mk) }
        if (den <= 0) return null
        val half = num / den
        val t0 = mt - half * mk
        var se = 0.0
        for (i in c.indices) { val e = c[i].t - (t0 + half * k[i]); se += e * e }
        val rms = sqrt(se / c.size)
        if (half < 80) return null
        return Model(t0, half, c[0].dir, rms, c.map { it.speed }.average(), c.size)
    }

    // sicher genug zum Tippen? Streuung höchstens 12 ms und unter 6 % der halben Pendelzeit
    fun sure(m: Model) = m.rms <= 12.0 && m.rms <= m.half * 0.06
}

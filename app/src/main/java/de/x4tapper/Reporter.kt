package de.x4tapper

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Schickt neue Protokollzeilen + neue Bilder an den eigenen Server (dort 2 Tage aufbewahrt).
// Nur was seit dem letzten Senden dazukam; gebündelt, höchstens alle 20 s.
object Reporter {
    private const val URL_ = "https://65-20-95-163.sslip.io/api/smiley/bericht"
    private val th = HandlerThread("bericht").apply { start() }
    private val h = Handler(th.looper)
    @Volatile private var queued = false

    private fun prefs(c: Context) = c.getSharedPreferences("bericht", Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getBoolean("an", true)
    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("an", on).apply()

    // zufällige Kennung pro Installation (keine persönlichen Daten)
    private fun id(c: Context): String {
        val p = prefs(c); var v = p.getString("id", null)
        if (v == null) { v = UUID.randomUUID().toString().take(8); p.edit().putString("id", v).apply() }
        return v
    }

    fun sendSoon(c: Context, delayMs: Long = 20_000) {
        if (!enabled(c) || BuildConfig.BERICHT_KEY.isEmpty() || queued) return
        queued = true
        val app = c.applicationContext
        h.postDelayed({ queued = false; runCatching { send(app) }.onFailure { Diag.log(app, "Bericht senden fehlgeschlagen: ${it.message}") } }, delayMs)
    }

    private fun send(c: Context) {
        val d = Diag.dir(c); val p = prefs(c)
        val log = File(d, "log.txt")
        var off = p.getLong("logOff", 0)
        if (off > log.length()) off = 0                     // Protokoll wurde umbenannt/geleert
        val sent = p.getStringSet("bilder", emptySet())!!
        val pics = d.listFiles { f -> f.name.endsWith(".jpg") && f.name !in sent }?.sortedBy { it.name }?.take(6) ?: emptyList()
        if (log.length() <= off && pics.isEmpty()) return

        val bytes = ByteArrayOutputStream()
        val newOff = log.length()
        ZipOutputStream(bytes).use { z ->
            z.putNextEntry(ZipEntry("info.txt")); z.write((Diag.header(c) + "\nKennung: ${id(c)}\n").toByteArray()); z.closeEntry()
            if (newOff > off) {
                val buf = ByteArray((newOff - off).toInt().coerceAtMost(1_000_000))
                RandomAccessFile(log, "r").use { it.seek(newOff - buf.size); it.readFully(buf) }
                z.putNextEntry(ZipEntry("log.txt")); z.write(buf); z.closeEntry()
            }
            for (f in pics) { z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
        }
        val c2 = URL(URL_).openConnection() as HttpURLConnection
        c2.requestMethod = "POST"; c2.doOutput = true; c2.connectTimeout = 10000; c2.readTimeout = 15000
        c2.setRequestProperty("Content-Type", "application/zip")
        c2.setRequestProperty("X-Smiley-Key", BuildConfig.BERICHT_KEY)
        c2.setRequestProperty("X-Geraet", "${Build.MODEL.replace(" ", "")}-${id(c)}")
        c2.outputStream.use { it.write(bytes.toByteArray()) }
        val code = c2.responseCode
        if (code == 200) {
            p.edit().putLong("logOff", newOff).putStringSet("bilder", (sent + pics.map { it.name }).filter { File(d, it).exists() }.toSet()).apply()
            if (pics.size == 6) sendSoon(c, 3000)            // noch mehr Bilder übrig
        } else Diag.log(c, "Bericht abgelehnt: HTTP $code")
    }
}

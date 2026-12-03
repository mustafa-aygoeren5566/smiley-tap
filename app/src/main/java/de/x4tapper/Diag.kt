package de.x4tapper

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Fehler-Protokoll: was die App sieht und woran es scheitert. Liegt in files/diag/, teilbar als ZIP.
object Diag {
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.GERMAN)
    private val fileFmt = SimpleDateFormat("MMdd-HHmmss", Locale.GERMAN)
    private val lastByKey = HashMap<String, Long>()

    fun dir(c: Context) = File(c.filesDir, "diag").apply { mkdirs() }

    @Synchronized fun log(c: Context, msg: String) {
        val f = File(dir(c), "log.txt")
        if (f.length() > 400_000) { f.renameTo(File(dir(c), "log.alt.txt")) }
        f.appendText("${fmt.format(Date())}  $msg\n")
    }

    // nur alle `everyMs` je Schlüssel – damit das Protokoll nicht vollläuft
    @Synchronized fun every(key: String, everyMs: Long): Boolean {
        val now = System.currentTimeMillis()
        if (now - (lastByKey[key] ?: 0) < everyMs) return false
        lastByKey[key] = now; return true
    }

    // Bildschirmfoto mit Grund im Namen; es bleiben die 12 neuesten
    fun snap(c: Context, bmp: Bitmap, reason: String) {
        val d = dir(c)
        val name = "${fileFmt.format(Date())}_$reason.jpg"
        FileOutputStream(File(d, name)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        d.listFiles { f -> f.name.endsWith(".jpg") }?.sortedByDescending { it.name }?.drop(12)?.forEach { it.delete() }
        log(c, "Bild gespeichert: $name")
    }

    fun installCrashHandler(c: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { log(c, "ABSTURZ in ${t.name}: ${e.stackTraceToString().take(3000)}") }
            prev?.uncaughtException(t, e)
        }
    }

    fun header(c: Context) = "Gerät: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, App ${
        c.packageManager.getPackageInfo(c.packageName, 0).versionName}, Bildschirm ${
        c.resources.displayMetrics.widthPixels}x${c.resources.displayMetrics.heightPixels}"

    // alles in eine ZIP packen (zum Teilen)
    fun zip(c: Context): File {
        val out = File(c.cacheDir, "smiley-tap-protokoll.zip")
        java.util.zip.ZipOutputStream(FileOutputStream(out)).use { z ->
            z.putNextEntry(java.util.zip.ZipEntry("info.txt")); z.write(header(c).toByteArray()); z.closeEntry()
            dir(c).listFiles()?.forEach { f ->
                z.putNextEntry(java.util.zip.ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
        return out
    }

    fun clear(c: Context) { dir(c).listFiles()?.forEach { it.delete() } }
}

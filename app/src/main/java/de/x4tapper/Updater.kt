package de.x4tapper

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

// Prüft GitHub-Releases auf eine neuere APK (Tag "v<versionCode>") und installiert sie.
object Updater {
    const val REPO = "mustafa-aygoeren5566/smiley-tap"

    data class Release(val code: Int, val name: String, val notes: String, val apkUrl: String)

    fun currentCode(a: Activity): Int =
        @Suppress("DEPRECATION") a.packageManager.getPackageInfo(a.packageName, 0).versionCode

    // läuft im Hintergrund-Thread
    fun check(a: Activity): Release? = runCatching {
        val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json"); c.connectTimeout = 8000; c.readTimeout = 8000
        val j = JSONObject(c.inputStream.bufferedReader().readText())
        val code = j.getString("tag_name").trimStart('v', 'V').toInt()
        val assets = j.getJSONArray("assets")
        var url = ""
        for (i in 0 until assets.length()) {
            val o = assets.getJSONObject(i)
            if (o.getString("name").endsWith(".apk")) url = o.getString("browser_download_url")
        }
        if (code > currentCode(a) && url.isNotEmpty()) Release(code, j.optString("name", "v$code"), j.optString("body", ""), url) else null
    }.onFailure { Diag.log(a, "Update-Prüfung fehlgeschlagen: ${it.message}") }.getOrNull()

    // läuft im Hintergrund-Thread; progress 0..100
    fun download(a: Activity, r: Release, progress: (Int) -> Unit): File {
        val out = File(a.cacheDir, "update.apk")
        var u = URL(r.apkUrl); var c: HttpURLConnection
        while (true) {   // GitHub leitet auf den Datei-Server um
            c = u.openConnection() as HttpURLConnection; c.instanceFollowRedirects = false
            if (c.responseCode in 300..399) { u = URL(c.getHeaderField("Location")); continue }
            break
        }
        val total = c.contentLengthLong
        c.inputStream.use { inp ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024); var done = 0L; var n: Int
                while (inp.read(buf).also { n = it } > 0) {
                    o.write(buf, 0, n); done += n
                    if (total > 0) progress((done * 100 / total).toInt())
                }
            }
        }
        Diag.log(a, "Update ${r.name} geladen (${out.length() / 1024} KB)")
        return out
    }

    fun install(a: Activity, f: File) {
        if (!a.packageManager.canRequestPackageInstalls()) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.packageName}")))
            return
        }
        val uri = FileProvider.getUriForFile(a, "${a.packageName}.files", f)
        a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

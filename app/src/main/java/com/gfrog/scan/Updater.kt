package com.gfrog.scan

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks this app's GitHub Releases for a newer version, downloads the APK and
 * hands it to Android's installer. No Play Store or Obtainium needed.
 */
object Updater {
    private const val REPO = "abrahandejesusaparicio-code/G-frog-scan"
    private const val PREFS = "updater"

    /** [build] is the versionCode in the APK's file name ("…-build7.apk"), 0 for older releases without one. */
    data class Release(val version: String, val build: Long, val notes: String, val apkUrl: String, val size: Long)

    fun currentVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    fun currentBuild(context: Context): Long =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    private val BUILD = Regex("""build(\d+)\.apk$""")

    /** The latest release if it is newer than what's installed, else null. */
    suspend fun checkForUpdate(context: Context): Release? = withContext(Dispatchers.IO) {
        val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        try {
            if (conn.responseCode != 200) error("GitHub answered ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            context.getSharedPreferences(PREFS, 0).edit()
                .putLong("lastCheck", System.currentTimeMillis()).apply()
            val version = json.getString("tag_name").removePrefix("v")
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") } ?: return@withContext null
            // Fixes can be uploaded into the same release with a higher build number,
            // so the build number decides when there is one; the version name otherwise.
            val build = BUILD.find(apk.getString("name"))?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val newer = if (build > 0) build > currentBuild(context) else isNewer(version, currentVersion(context))
            if (!newer) return@withContext null
            Release(
                version = version,
                build = build,
                notes = json.optString("body").trim(),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.optLong("size"),
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Checks at most every 12 hours when the app opens. */
    fun dueForAutoCheck(context: Context): Boolean {
        val last = context.getSharedPreferences(PREFS, 0).getLong("lastCheck", 0)
        return System.currentTimeMillis() - last > 12 * 60 * 60 * 1000
    }

    suspend fun download(context: Context, release: Release, progress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "G-frog-Scan-${release.version}.apk")
            val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            try {
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.size
                conn.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) progress(done.toFloat() / total)
                        }
                    }
                }
            } finally {
                conn.disconnect()
            }
            file
        }

    /**
     * Opens Android's installer. The first time, Android asks you to allow
     * G-frog Scan to install apps; returns false if that permission is still missing.
     */
    fun install(context: Context, apk: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }

    fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }
}

/**
 * Update state for the whole app, so it survives going to the camera and back.
 * [autoCheck] runs every time the app is opened or comes back to the screen
 * (at most once a minute), so a new release shows up right away.
 */
class UpdateModel(app: Application) : AndroidViewModel(app) {
    var update by mutableStateOf<Updater.Release?>(null)
    var checking by mutableStateOf(false); private set
    var downloading by mutableStateOf<Float?>(null)
    var downloaded by mutableStateOf<File?>(null)
    private var lastAuto = 0L

    fun autoCheck() {
        val now = System.currentTimeMillis()
        if (checking || now - lastAuto < 60_000) return
        lastAuto = now
        viewModelScope.launch {
            checking = true
            runCatching { Updater.checkForUpdate(getApplication()) }.onSuccess { found ->
                if (found != null && found.build != update?.build) downloaded = null
                if (found != null) update = found
            }
            checking = false
        }
    }

    /** Manual check: reports the result through [onResult] (null = up to date, or the error). */
    fun checkNow(onResult: (Result<Updater.Release?>) -> Unit) {
        if (checking) return
        viewModelScope.launch {
            checking = true
            val r = runCatching { Updater.checkForUpdate(getApplication()) }
            checking = false
            r.onSuccess { update = it }
            onResult(r)
        }
    }
}

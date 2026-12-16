package com.personal.lifeos.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.personal.lifeos.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val remoteVersionCode: Int,
    val apkDownloadUrl: String,
    val releaseNotes: String,
    val isNewer: Boolean
)

object AppUpdater {

    private const val GITHUB_LATEST_RELEASE_API =
        "https://api.github.com/repos/ganggawidi/life-os/releases/latest"

    suspend fun checkLatestRelease(): Result<ReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(GITHUB_LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "LifeOS-Android-Updater")
            }

            if (conn.responseCode == 404) {
                throw IllegalStateException("Belum ada rilis di GitHub Releases.")
            }
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("GitHub API merespons kode ${conn.responseCode}.")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "")
            val notes = json.optString("body", "").trim()
            val assets = json.optJSONArray("assets")
                ?: throw IllegalStateException("Rilis belum memiliki file APK.")

            var apkUrl = ""
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url", "")
                    break
                }
            }
            if (apkUrl.isBlank()) {
                throw IllegalStateException("File APK tidak ditemukan pada rilis terbaru.")
            }

            // Format tag CI: "v1.0.<run_number>" -> versionCode = 100 + <run_number>
            val buildNum = tagName.substringAfterLast('.', "").filter { it.isDigit() }.toIntOrNull()
            val remoteCode = if (buildNum != null) 100 + buildNum else BuildConfig.VERSION_CODE
            val isNewer = remoteCode > BuildConfig.VERSION_CODE ||
                (tagName.isNotBlank() && tagName != "v${BuildConfig.VERSION_NAME}")

            ReleaseInfo(
                tagName = tagName,
                remoteVersionCode = remoteCode,
                apkDownloadUrl = apkUrl,
                releaseNotes = notes,
                isNewer = isNewer
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgressPercent: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val targetFile = File(updatesDir, "life-os-update.apk")
            if (targetFile.exists()) targetFile.delete()

            val conn = (URL(downloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "LifeOS-Android-Updater")
            }
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Gagal mengunduh APK (HTTP ${conn.responseCode}).")
            }

            val totalBytes = conn.contentLengthLong
            var downloaded = 0L

            conn.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    var lastReported = -1
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReported) {
                                lastReported = pct
                                onProgressPercent(pct)
                            }
                        }
                    }
                }
            }
            targetFile
        }
    }

    /**
     * Mengembalikan true jika dialog instalasi Android berhasil dibuka,
     * atau false jika pengguna diarahkan untuk mengaktifkan izin "Install unknown apps" terlebih dahulu.
     */
    fun triggerInstallApk(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}

package com.possystem.update

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object InAppUpdater {

    // Karena repo sudah public, bisa ambil langsung dari release latest
    private const val VERSION_JSON_URL =
        "https://github.com/tlecobra7/Pos-Kasir/releases/latest/download/version.json"

    data class ReleaseInfo(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String
    )

    suspend fun checkForUpdate(activity: Activity, showNoUpdateToast: Boolean = false) {
        val info = fetchReleaseInfo() ?: return
        val currentCode = getCurrentVersionCode(activity)

        withContext(Dispatchers.Main) {
            if (info.versionCode > currentCode) {
                AlertDialog.Builder(activity)
                    .setTitle("Update Tersedia (v${info.versionName})")
                    .setMessage(info.notes.ifBlank { "Versi baru aplikasi POS Kasir siap dipasang." })
                    .setCancelable(false)
                    .setPositiveButton("Unduh & Pasang") { _, _ ->
                        startDownloadAndInstall(activity, info)
                    }
                    .setNegativeButton("Nanti", null)
                    .show()
            } else if (showNoUpdateToast) {
                AlertDialog.Builder(activity)
                    .setTitle("Info Update")
                    .setMessage("Aplikasi sudah menggunakan versi terbaru.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    private suspend fun fetchReleaseInfo(): ReleaseInfo? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(VERSION_JSON_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            ReleaseInfo(
                versionCode = json.optInt("versionCode", 0),
                versionName = json.optString("versionName", ""),
                apkUrl = json.optString("apkUrl", ""),
                notes = json.optString("notes", "")
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun getCurrentVersionCode(activity: Activity): Int {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.packageManager.getPackageInfo(
                activity.packageName,
                android.content.pm.PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            activity.packageManager.getPackageInfo(activity.packageName, 0)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode
        }
    }

    private fun startDownloadAndInstall(activity: Activity, info: ReleaseInfo) {
        if (info.apkUrl.isBlank()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${activity.packageName}")
            }
            activity.startActivity(intent)
            return
        }

        @Suppress("DEPRECATION")
        val progress = ProgressDialog(activity).apply {
            setMessage("Mengunduh POS Kasir v${info.versionName}...")
            setCancelable(false)
            show()
        }

        Thread {
            var conn: HttpURLConnection? = null
            try {
                val updatesDir = File(activity.cacheDir, "updates").apply { mkdirs() }
                val apkFile = File(updatesDir, "Pos-Kasir-v${info.versionName}.apk")

                conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${conn.responseCode}")
                }

                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buffer = ByteArray(8 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }

                activity.runOnUiThread {
                    progress.dismiss()
                    installApk(activity, apkFile)
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    progress.dismiss()
                    AlertDialog.Builder(activity)
                        .setTitle("Gagal Mengunduh")
                        .setMessage(e.message ?: "Terjadi kesalahan saat mengunduh APK.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            } finally {
                conn?.disconnect()
            }
        }.start()
    }

    private fun installApk(activity: Activity, apkFile: File) {
        val authority = "${activity.packageName}.fileprovider"
        val apkUri = FileProvider.getUriForFile(activity, authority, apkFile)

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(intent)
    }
}

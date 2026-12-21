package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val hasUpdate: Boolean,
    val remoteVersion: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val releaseUrl: String
)

object TesseraUpdateManager {

    private const val PREFS_NAME = "tessera_keyboard_update_prefs"
    private const val KEY_LAST_CHECK = "last_check_timestamp"
    private const val KEY_CACHED_VERSION = "cached_remote_version"
    private const val KEY_CACHED_NOTES = "cached_release_notes"
    private const val KEY_CACHED_DOWNLOAD_URL = "cached_download_url"
    private const val KEY_CACHED_RELEASE_URL = "cached_release_url"
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

    suspend fun checkForUpdates(
        context: Context,
        repoOwner: String = "beyonder96",
        repoName: String = "Tessera-Keyboard",
        forceCheck: Boolean = false
    ): AppUpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L)
            val now = System.currentTimeMillis()

            val currentVersion = try {
                val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                pInfo.versionName ?: ""
            } catch (e: Exception) {
                ""
            }

            if (!forceCheck && (now - lastCheck < CHECK_INTERVAL_MS)) {
                val cachedVersion = prefs.getString(KEY_CACHED_VERSION, "") ?: ""
                if (cachedVersion.isNotBlank() && isNewerVersion(cachedVersion, currentVersion)) {
                    return@withContext AppUpdateInfo(
                        hasUpdate = true,
                        remoteVersion = cachedVersion,
                        releaseNotes = prefs.getString(KEY_CACHED_NOTES, "Nova versão disponível do Tessera Keyboard.")
                            ?: "Nova versão disponível do Tessera Keyboard.",
                        downloadUrl = prefs.getString(
                            KEY_CACHED_DOWNLOAD_URL,
                            "https://github.com/$repoOwner/$repoName/raw/main/apks/app-release.apk"
                        ) ?: "https://github.com/$repoOwner/$repoName/raw/main/apks/app-release.apk",
                        releaseUrl = prefs.getString(
                            KEY_CACHED_RELEASE_URL,
                            "https://github.com/$repoOwner/$repoName/releases/latest"
                        ) ?: "https://github.com/$repoOwner/$repoName/releases/latest"
                    )
                }
                return@withContext null
            }

            val url = URL("https://api.github.com/repos/$repoOwner/$repoName/releases/latest")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "Tessera-Keyboard-Android")
            conn.setRequestProperty("Accept", "application/vnd.github.v3+json")
            conn.connectTimeout = 8000
            conn.readTimeout = 8000

            if (conn.responseCode != 200) {
                return@withContext null
            }

            val jsonText = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(jsonText)
            val tagName = json.optString("tag_name", "").trim()
            val remoteVersion = tagName.removePrefix("v").removePrefix("V").trim()
            val releaseNotes = json.optString("body", "Nova versão disponível do Tessera Keyboard.")
            val releaseUrl = json.optString("html_url", "https://github.com/$repoOwner/$repoName/releases/latest")

            var downloadUrl = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val assetName = asset.optString("name", "")
                    if (assetName.contains("release", ignoreCase = true) && assetName.endsWith(".apk", ignoreCase = true)) {
                        downloadUrl = asset.optString("browser_download_url", "")
                        break
                    } else if (assetName.endsWith(".apk", ignoreCase = true) && downloadUrl.isBlank()) {
                        downloadUrl = asset.optString("browser_download_url", "")
                    }
                }
            }

            // Fallback prioritário: se os assets da release não tiverem APK,
            // baixa diretamente o APK de release publicado no repositório
            if (downloadUrl.isBlank()) {
                downloadUrl = "https://github.com/$repoOwner/$repoName/raw/main/apks/app-release.apk"
            }

            val hasUpdate = isNewerVersion(remoteVersion, currentVersion)
            prefs.edit().apply {
                putLong(KEY_LAST_CHECK, now)
                if (hasUpdate) {
                    putString(KEY_CACHED_VERSION, remoteVersion)
                    putString(KEY_CACHED_NOTES, releaseNotes)
                    putString(KEY_CACHED_DOWNLOAD_URL, downloadUrl)
                    putString(KEY_CACHED_RELEASE_URL, releaseUrl)
                } else {
                    remove(KEY_CACHED_VERSION)
                    remove(KEY_CACHED_NOTES)
                    remove(KEY_CACHED_DOWNLOAD_URL)
                    remove(KEY_CACHED_RELEASE_URL)
                }
                apply()
            }

            AppUpdateInfo(
                hasUpdate = hasUpdate,
                remoteVersion = remoteVersion,
                releaseNotes = releaseNotes,
                downloadUrl = downloadUrl,
                releaseUrl = releaseUrl
            )
        } catch (e: Exception) {
            null
        }
    }

    fun isNewerVersion(remote: String, current: String): Boolean {
        if (remote.isBlank() || current.isBlank()) return false
        val cleanRemote = remote.removePrefix("v").removePrefix("V").trim()
        val cleanCurrent = current.removePrefix("v").removePrefix("V").trim()
        val pRemote = cleanRemote.split(".").map { it.toIntOrNull() ?: 0 }
        val pCurrent = cleanCurrent.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(pRemote.size, pCurrent.size)
        for (i in 0 until maxLen) {
            val r = pRemote.getOrElse(i) { 0 }
            val c = pCurrent.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun launchDownload(context: Context, downloadUrl: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

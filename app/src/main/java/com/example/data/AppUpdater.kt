package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releaseNotes: String,
    val forceUpdate: Boolean
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data class Available(val info: AppUpdateInfo) : UpdateUiState
    data class Downloading(
        val info: AppUpdateInfo,
        val progressPercent: Int
    ) : UpdateUiState
    data class AwaitingInstallPermission(
        val info: AppUpdateInfo,
        val apkFilePath: String
    ) : UpdateUiState
    data class Error(
        val info: AppUpdateInfo,
        val message: String
    ) : UpdateUiState
}

object AppUpdater {
    /**
     * Configure your GitHub Raw URL pointing to version.json in your repository.
     */
    const val GITHUB_VERSION_JSON_URL =
        "https://raw.githubusercontent.com/USERNAME/REPO/main/version.json"

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 10

    fun parseVersionJson(rawJson: String): AppUpdateInfo? {
        return try {
            val json = JSONObject(rawJson.trim())
            val versionCode = json.optInt("versionCode", 0)
            val versionName = json.optString("versionName", "").trim()
            val apkUrl = json.optString("apkUrl", "").trim()
            val releaseNotes = json.optString("releaseNotes", "").trim()
            val forceUpdate = json.optBoolean("forceUpdate", false)

            if (versionCode <= 0 || versionName.isEmpty() || !apkUrl.startsWith("https://")) {
                null
            } else {
                AppUpdateInfo(
                    versionCode = versionCode,
                    versionName = versionName,
                    apkUrl = apkUrl,
                    releaseNotes = releaseNotes.ifBlank { "تحسينات في الأداء واستقرار الاتصال." },
                    forceUpdate = forceUpdate
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isUpdateAvailable(
        remote: AppUpdateInfo,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): Boolean {
        return remote.versionCode > currentVersionCode &&
            remote.apkUrl.startsWith("https://") &&
            !remote.apkUrl.contains("USERNAME/REPO")
    }

    suspend fun checkForUpdate(
        versionJsonUrl: String = GITHUB_VERSION_JSON_URL,
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): AppUpdateInfo? = withContext(Dispatchers.IO) {
        if (versionJsonUrl.isBlank() ||
            !versionJsonUrl.startsWith("https://") ||
            versionJsonUrl.contains("USERNAME/REPO")
        ) {
            return@withContext null
        }

        var connection: HttpURLConnection? = null
        try {
            connection = openConnectionFollowingRedirects(versionJsonUrl, acceptHeader = "application/json")
            if (connection.responseCode !in 200..299) {
                return@withContext null
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val parsed = parseVersionJson(body) ?: return@withContext null
            if (isUpdateAvailable(parsed, currentVersionCode)) parsed else null
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!apkUrl.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("رابط التحديث غير صالح"))
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val finalFile = File(updatesDir, "gigatak-update.apk")
        val partFile = File(updatesDir, "gigatak-update.apk.part")

        var connection: HttpURLConnection? = null
        try {
            if (partFile.exists()) partFile.delete()
            if (finalFile.exists()) finalFile.delete()

            connection = openConnectionFollowingRedirects(
                initialUrl = apkUrl,
                acceptHeader = "application/vnd.android.package-archive, application/octet-stream"
            )
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(IllegalStateException("فشل التحميل (HTTP $code)"))
            }

            val totalBytes = connection.contentLengthLong
            var downloadedBytes = 0L
            var lastReportedPct = -1

            onProgress(0)
            connection.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0L) {
                            val pct = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    output.flush()
                }
            }

            if (partFile.length() <= 0L) {
                partFile.delete()
                return@withContext Result.failure(IllegalStateException("الملف المحمّل فارغ"))
            }

            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            onProgress(100)
            Result.success(finalFile)
        } catch (e: Exception) {
            partFile.delete()
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createInstallPermissionIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        return try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun openConnectionFollowingRedirects(
        initialUrl: String,
        acceptHeader: String
    ): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0..MAX_REDIRECTS) {
            if (!currentUrl.startsWith("https://")) {
                throw IllegalArgumentException("يُسمح بروابط HTTPS فقط")
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("User-Agent", "Gigatak-Android-Updater/${BuildConfig.VERSION_NAME}")
            }
            val status = conn.responseCode
            val isRedirect = status == HttpURLConnection.HTTP_MOVED_PERM ||
                status == HttpURLConnection.HTTP_MOVED_TEMP ||
                status == HttpURLConnection.HTTP_SEE_OTHER ||
                status == 307 ||
                status == 308
            if (!isRedirect) {
                return conn
            }
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (location.isNullOrBlank()) {
                throw IllegalStateException("توجيه غير مكتمل من الخادم")
            }
            currentUrl = URL(URL(currentUrl), location).toString()
        }
        throw IllegalStateException("تجاوز الحد الأقصى لإعادة التوجيه")
    }
}

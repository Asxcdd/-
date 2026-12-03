package com.example.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.AppUpdateConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class RemoteVersionInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkSizeMb: Double = 0.0,
    val releaseNotes: String,
    val forceUpdate: Boolean
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: RemoteVersionInfo) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data object SkippedOrUnavailable : UpdateCheckResult()
}

sealed class UpdateDialogState {
    data object Hidden : UpdateDialogState()
    data class Available(val info: RemoteVersionInfo) : UpdateDialogState()
    data class Downloading(
        val info: RemoteVersionInfo,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progress: Float?
    ) : UpdateDialogState()
    data class NeedsInstallPermission(
        val info: RemoteVersionInfo,
        val apkFile: File
    ) : UpdateDialogState()
    data class Error(
        val info: RemoteVersionInfo,
        val message: String
    ) : UpdateDialogState()
}

object AppUpdateManager {

    /**
     * Replace with your GitHub repository's raw version.json URL before releasing updates:
     * https://raw.githubusercontent.com/<owner>/<repo>/main/version.json
     */
    const val GITHUB_VERSION_JSON_URL =
        "https://raw.githubusercontent.com/YOUR_GITHUB_USERNAME/YOUR_REPO_NAME/main/version.json"

    private const val MAX_REDIRECTS = 6
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    fun fromAppConfig(
        config: AppUpdateConfig,
        installedVersionCode: Int = BuildConfig.VERSION_CODE
    ): UpdateCheckResult {
        val url = config.apkUrl.trim()
        if (config.latestVersionCode <= 0 || url.isEmpty() || !url.startsWith("https://", ignoreCase = true)) {
            return UpdateCheckResult.SkippedOrUnavailable
        }
        return if (isNewerVersion(config.latestVersionCode, installedVersionCode)) {
            UpdateCheckResult.UpdateAvailable(
                RemoteVersionInfo(
                    versionCode = config.latestVersionCode,
                    versionName = config.latestVersionName.ifBlank { config.latestVersionCode.toString() },
                    apkUrl = url,
                    apkSizeMb = config.apkSizeMb.coerceAtLeast(0.0),
                    releaseNotes = config.updateNotes.ifBlank { "يتوفر إصدار أحدث من تطبيق جيجاتك." },
                    forceUpdate = config.forceUpdate
                )
            )
        } else {
            UpdateCheckResult.UpToDate
        }
    }

    fun parseVersionJson(
        jsonBody: String,
        installedVersionCode: Int = BuildConfig.VERSION_CODE
    ): UpdateCheckResult {
        val fields = parseFlatJsonFields(jsonBody)
        val remoteCode = (fields["versionCode"] ?: fields["latest_version_code"])?.toIntOrNull() ?: 0
        val remoteName = (fields["versionName"] ?: fields["latest_version_name"])?.trim().orEmpty()
        val apkUrl = (fields["apkUrl"] ?: fields["apk_url"])?.trim().orEmpty()
        val apkSizeMb = (fields["apkSizeMb"] ?: fields["apk_size_mb"])?.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val releaseNotes = (fields["releaseNotes"] ?: fields["update_notes"])?.trim().orEmpty()
        val forceUpdate = (fields["forceUpdate"] ?: fields["force_update"])?.equals("true", ignoreCase = true) == true

        if (remoteCode <= 0 || apkUrl.isEmpty() || !apkUrl.startsWith("https://", ignoreCase = true)) {
            return UpdateCheckResult.SkippedOrUnavailable
        }
        return if (isNewerVersion(remoteCode, installedVersionCode)) {
            UpdateCheckResult.UpdateAvailable(
                RemoteVersionInfo(
                    versionCode = remoteCode,
                    versionName = remoteName.ifBlank { remoteCode.toString() },
                    apkUrl = apkUrl,
                    apkSizeMb = apkSizeMb,
                    releaseNotes = releaseNotes.ifBlank { "يتوفر إصدار أحدث من تطبيق جيجاتك." },
                    forceUpdate = forceUpdate
                )
            )
        } else {
            UpdateCheckResult.UpToDate
        }
    }

    private fun parseFlatJsonFields(json: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return result

        var idx = 1
        val len = trimmed.length - 1

        fun skipWhitespaceAndCommas() {
            while (idx < len && (trimmed[idx].isWhitespace() || trimmed[idx] == ',')) {
                idx++
            }
        }

        fun readQuotedString(): String {
            idx++ // skip opening quote
            val sb = StringBuilder()
            while (idx < len) {
                val ch = trimmed[idx]
                if (ch == '\\' && idx + 1 < len) {
                    val next = trimmed[idx + 1]
                    when (next) {
                        '"', '\\', '/' -> sb.append(next)
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (idx + 5 < len) {
                                val hex = trimmed.substring(idx + 2, idx + 6)
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                idx += 4
                            }
                        }
                        else -> sb.append(next)
                    }
                    idx += 2
                } else if (ch == '"') {
                    idx++
                    return sb.toString()
                } else {
                    sb.append(ch)
                    idx++
                }
            }
            return sb.toString()
        }

        while (idx < len) {
            skipWhitespaceAndCommas()
            if (idx >= len || trimmed[idx] != '"') break
            val key = readQuotedString()
            while (idx < len && trimmed[idx].isWhitespace()) idx++
            if (idx >= len || trimmed[idx] != ':') break
            idx++
            while (idx < len && trimmed[idx].isWhitespace()) idx++
            if (idx >= len) break

            val value = if (trimmed[idx] == '"') {
                readQuotedString()
            } else {
                val start = idx
                while (idx < len && trimmed[idx] != ',' && trimmed[idx] != '}' && !trimmed[idx].isWhitespace()) {
                    idx++
                }
                trimmed.substring(start, idx)
            }
            result[key] = value
        }
        return result
    }

    fun isNewerVersion(
        remoteVersionCode: Int,
        installedVersionCode: Int = BuildConfig.VERSION_CODE
    ): Boolean = remoteVersionCode > installedVersionCode

    suspend fun checkForUpdate(
        versionJsonUrl: String = GITHUB_VERSION_JSON_URL
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        if (versionJsonUrl.contains("YOUR_GITHUB_USERNAME") ||
            versionJsonUrl.contains("YOUR_REPO_NAME")
        ) {
            return@withContext UpdateCheckResult.SkippedOrUnavailable
        }
        try {
            val connection = openFollowingRedirects(versionJsonUrl)
            val statusCode = connection.responseCode
            if (statusCode !in 200..299) {
                connection.disconnect()
                return@withContext UpdateCheckResult.SkippedOrUnavailable
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            connection.disconnect()
            parseVersionJson(body, BuildConfig.VERSION_CODE)
        } catch (_: Exception) {
            UpdateCheckResult.SkippedOrUnavailable
        }
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        onProgress: (bytesDownloaded: Long, totalBytes: Long, progress: Float?) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            val updatesDir = File(context.cacheDir, "updates").apply {
                if (!exists()) mkdirs()
            }
            val tempFile = File(updatesDir, "gigatak-update.apk.part")
            val finalFile = File(updatesDir, "gigatak-update.apk")
            if (tempFile.exists()) tempFile.delete()
            if (finalFile.exists()) finalFile.delete()

            connection = openFollowingRedirects(apkUrl)
            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("فشل تنزيل التحديث (رمز الاستجابة: $code).")
                )
            }

            val totalBytes = connection.contentLengthLong
            var downloaded = 0L
            var lastEmitMs = 0L

            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 120L || (totalBytes > 0L && downloaded >= totalBytes)) {
                            lastEmitMs = now
                            val fraction = if (totalBytes > 0L) {
                                (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            onProgress(downloaded, totalBytes, fraction)
                        }
                    }
                    output.flush()
                }
            }

            if (downloaded <= 0L || !tempFile.exists()) {
                return@withContext Result.failure(IllegalStateException("تم تنزيل ملف تحديث فارغ."))
            }

            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            Result.success(finalFile)
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(e.message ?: "تعذر تنزيل ملف التحديث من GitHub.")
            )
        } finally {
            connection?.disconnect()
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun createUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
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
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun openFollowingRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0
        while (true) {
            val url = URL(currentUrl)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("Accept", "*/*")
                setRequestProperty("User-Agent", "Gigatak-Android-Updater/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("رابط إعادة التوجيه غير صالح.")
                }
                redirects++
                if (redirects > MAX_REDIRECTS) {
                    throw IllegalStateException("عدد إعادة التوجيهات تجاوز الحد المسموح.")
                }
                currentUrl = URL(url, location).toString()
            } else {
                return conn
            }
        }
    }
}

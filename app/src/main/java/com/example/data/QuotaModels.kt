package com.example.data

import java.util.Locale
import kotlin.math.roundToLong

const val BYTES_PER_MB: Long = 1024L * 1024L
const val BYTES_PER_GB: Long = 1024L * 1024L * 1024L

fun roundMbTo2Decimals(mb: Double): Double {
    val safe = mb.coerceAtLeast(0.0)
    return (safe * 100.0).roundToLong() / 100.0
}

data class TopAppUsage(
    val appName: String,
    val packageName: String,
    val usedMb: Double
) {
    fun toFirebaseMap(): Map<String, Any> = mapOf(
        "app_name" to appName,
        "package_name" to packageName,
        "used_mb" to roundMbTo2Decimals(usedMb)
    )
}

data class InstalledAppInfo(
    val appName: String,
    val packageName: String
) {
    fun toFirebaseMap(): Map<String, Any> = mapOf(
        "app_name" to appName,
        "package_name" to packageName
    )
}

data class AppUpdateConfig(
    val latestVersionCode: Int = 0,
    val latestVersionName: String = "",
    val apkUrl: String = "",
    val apkSizeMb: Double = 0.0,
    val updateNotes: String = "",
    val forceUpdate: Boolean = false
)

enum class AppThemePreset(
    val id: String,
    val displayNameAr: String,
    val subtitleAr: String,
    val isDark: Boolean
) {
    EMERALD_CYBER("emerald_cyber", "السليت الداكن", "داكن • أزرق هادئ ورمادي", true),
    AURORA_VIOLET("aurora_violet", "الأزرق العميق", "داكن • كحلي وأزرق صافي", true),
    SUNSET_AMBER("sunset_amber", "الجرافيت الدافئ", "داكن • فحمي وأخضر هادئ", true),
    CRISP_DAYLIGHT("crisp_daylight", "النهار الصافي", "فاتح • أبيض وأزرق متزن", false);

    companion object {
        fun fromId(id: String?): AppThemePreset =
            entries.firstOrNull { it.id == id } ?: EMERALD_CYBER
    }
}

enum class QuotaGaugeStyle(
    val id: String,
    val displayNameAr: String,
    val descriptionAr: String
) {
    DEFAULT(
        id = "default",
        displayNameAr = "العرض الافتراضي",
        descriptionAr = "مقياس دائري متزن يوضح المتبقي ونسبة الاستهلاك"
    ),
    REMAINING_BAR(
        id = "remaining_bar",
        displayNameAr = "شريط الباقة المتبقية",
        descriptionAr = "شريط أفقي واضح يبرز الرصيد المتبقي من إجمالي الباقة"
    );

    companion object {
        fun fromId(id: String?): QuotaGaugeStyle = when (id) {
            REMAINING_BAR.id -> REMAINING_BAR
            else -> DEFAULT
        }
    }
}

data class AppearancePreferences(
    val themePreset: AppThemePreset = AppThemePreset.EMERALD_CYBER,
    val quotaGaugeStyle: QuotaGaugeStyle = QuotaGaugeStyle.DEFAULT
)

enum class QuotaAlertLevel(val thresholdPct: Int) {
    WARNING_75(75),
    WARNING_90(90)
}

object QuotaAlertEvaluator {
    data class EvaluationResult(
        val alertToSend: QuotaAlertLevel?,
        val updatedCycleTs: Long,
        val updatedThresholdPct: Int
    )

    fun evaluate(
        isLoggedIn: Boolean,
        isActive: Boolean,
        quotaLimitMb: Long,
        usedBytes: Long,
        sessionCycleTs: Long,
        lastAlertedCycleTs: Long,
        lastAlertedThresholdPct: Int
    ): EvaluationResult {
        if (!isLoggedIn || !isActive || quotaLimitMb <= 0L) {
            return EvaluationResult(null, lastAlertedCycleTs, lastAlertedThresholdPct)
        }

        val effectiveCycleTs = if (sessionCycleTs > 0L) sessionCycleTs else 1L
        val limitBytes = quotaLimitMb * BYTES_PER_MB
        if (limitBytes <= 0L) {
            return EvaluationResult(null, lastAlertedCycleTs, lastAlertedThresholdPct)
        }

        val percentage = (usedBytes.coerceAtLeast(0L).toDouble() * 100.0) / limitBytes.toDouble()

        // Reset threshold markers when starting a new quota cycle or when admin lowered usage below 75%
        var currentCycleTs = lastAlertedCycleTs
        var currentThreshold = lastAlertedThresholdPct
        if (currentCycleTs != effectiveCycleTs || percentage < 75.0) {
            currentCycleTs = effectiveCycleTs
            currentThreshold = 0
        }

        if (percentage >= 100.0) {
            // Quota already exceeded; blocking notification handles 100% state
            val marked = maxOf(currentThreshold, 90)
            return EvaluationResult(null, currentCycleTs, marked)
        }

        return when {
            percentage >= 90.0 && currentThreshold < 90 -> {
                EvaluationResult(QuotaAlertLevel.WARNING_90, currentCycleTs, 90)
            }
            percentage >= 75.0 && currentThreshold < 75 -> {
                EvaluationResult(QuotaAlertLevel.WARNING_75, currentCycleTs, 75)
            }
            else -> {
                EvaluationResult(null, currentCycleTs, currentThreshold)
            }
        }
    }
}

data class UserQuotaRecord(
    val username: String,
    val quotaLimitMb: Long,
    val usedMb: Double,
    val isActive: Boolean,
    val sessionStartTimestamp: Long = System.currentTimeMillis(),
    val adminPin: String = "",
    val blockedPackages: List<String> = emptyList(),
    val speedLimitKbps: Long = 0L,
    val topApps: List<TopAppUsage> = emptyList()
)

data class PersistedSession(
    val isLoggedIn: Boolean = false,
    val username: String = "",
    val quotaLimitMb: Long = 0L,
    val usedMb: Double = 0.0,
    val isActive: Boolean = false,
    val sessionStartTimestamp: Long = 0L,
    val lastSyncEpochMs: Long = 0L,
    val adminPin: String = "",
    val blockedPackages: Set<String> = emptySet(),
    val speedLimitKbps: Long = 0L,
    val topApps: List<TopAppUsage> = emptyList(),
    val alertedCycleTs: Long = 0L,
    val alertedThresholdPct: Int = 0
) {
    val effectiveUsedBytes: Long
        get() = (usedMb.coerceAtLeast(0.0) * BYTES_PER_MB).roundToLong()

    val shouldBlockTraffic: Boolean
        get() = !isLoggedIn || !isActive || effectiveUsedBytes >= (quotaLimitMb.coerceAtLeast(0L) * BYTES_PER_MB)
}

data class QuotaStatusSnapshot(
    val isLoggedIn: Boolean = false,
    val username: String = "",
    val quotaLimitMb: Long = 0L,
    val usedBytes: Long = 0L,
    val isActive: Boolean = false,
    val sessionStartTimestamp: Long = 0L,
    val isWifiConnected: Boolean = false,
    val isMonitoring: Boolean = false,
    val isVpnBlocking: Boolean = false,
    val vpnPermissionGranted: Boolean = false,
    val hasUsageAccessPermission: Boolean = false,
    val isBatteryOptimizationIgnored: Boolean = false,
    val isAlwaysOnActive: Boolean = false,
    val isLockdownEnabled: Boolean = false,
    val lastSyncEpochMs: Long = 0L,
    val syncStatusMessage: String = "",
    val isFirebaseConfigured: Boolean = true,
    val adminPin: String = "",
    val blockedPackages: Set<String> = emptySet(),
    val speedLimitKbps: Long = 0L,
    val topApps: List<TopAppUsage> = emptyList(),
    val installedAppsCount: Int = 0
) {
    val effectiveUsedMb: Double
        get() = roundMbTo2Decimals(usedBytes.coerceAtLeast(0L).toDouble() / BYTES_PER_MB.toDouble())

    val quotaLimitBytes: Long
        get() = quotaLimitMb.coerceAtLeast(0L) * BYTES_PER_MB

    val remainingBytes: Long
        get() = (quotaLimitBytes - usedBytes.coerceAtLeast(0L)).coerceAtLeast(0L)

    val remainingMb: Long
        get() = remainingBytes / BYTES_PER_MB

    val shouldBlockTraffic: Boolean
        get() = !isLoggedIn || !isActive || usedBytes.coerceAtLeast(0L) >= quotaLimitBytes

    val usageFraction: Float
        get() {
            val limit = quotaLimitBytes
            return if (limit <= 0L) 1f else (usedBytes.coerceAtLeast(0L).toFloat() / limit.toFloat()).coerceIn(0f, 1f)
        }

    val blockReason: BlockReason?
        get() = when {
            !isLoggedIn -> null
            !isActive -> BlockReason.ACCOUNT_DISABLED
            usedBytes.coerceAtLeast(0L) >= quotaLimitBytes -> BlockReason.QUOTA_EXCEEDED
            else -> null
        }
}

enum class BlockReason {
    ACCOUNT_DISABLED,
    QUOTA_EXCEEDED
}

object DataFormatter {
    fun formatBytes(bytes: Long): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        return when {
            safeBytes >= BYTES_PER_GB -> {
                String.format(Locale.US, "%.2f جيجابايت", safeBytes.toDouble() / BYTES_PER_GB.toDouble())
            }
            safeBytes >= BYTES_PER_MB -> {
                String.format(Locale.US, "%.2f ميجابايت", safeBytes.toDouble() / BYTES_PER_MB.toDouble())
            }
            safeBytes >= 1024L -> {
                String.format(Locale.US, "%.0f كيلوبايت", safeBytes.toDouble() / 1024.0)
            }
            else -> "$safeBytes بايت"
        }
    }

    fun formatMb(mb: Long): String {
        val safeMb = mb.coerceAtLeast(0L)
        return if (safeMb >= 1024L) {
            String.format(Locale.US, "%.2f جيجابايت", safeMb.toDouble() / 1024.0)
        } else {
            "$safeMb ميجابايت"
        }
    }

    fun formatMbDouble(mb: Double): String {
        val safeMb = mb.coerceAtLeast(0.0)
        return if (safeMb >= 1024.0) {
            String.format(Locale.US, "%.2f جيجابايت", safeMb / 1024.0)
        } else {
            String.format(Locale.US, "%.2f ميجابايت", safeMb)
        }
    }
}

object TopAppsCodec {
    fun encode(items: List<TopAppUsage>): String {
        if (items.isEmpty()) return ""
        return items.joinToString("\n") { item ->
            val safeName = item.appName.replace("|", " ").replace("\n", " ").trim()
            val safePkg = item.packageName.replace("|", "").replace("\n", "").trim()
            "$safePkg|$safeName|${roundMbTo2Decimals(item.usedMb)}"
        }
    }

    fun decode(raw: String?): List<TopAppUsage> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size < 3) return@mapNotNull null
                val pkg = parts[0].trim()
                val name = parts[1].trim()
                val usedMb = parts[2].trim().toDoubleOrNull() ?: return@mapNotNull null
                if (pkg.isEmpty() || name.isEmpty()) return@mapNotNull null
                TopAppUsage(appName = name, packageName = pkg, usedMb = roundMbTo2Decimals(usedMb))
            }
            .toList()
    }
}

object InstalledAppsCodec {
    fun encode(items: List<InstalledAppInfo>): String {
        if (items.isEmpty()) return ""
        return items.joinToString("\n") { item ->
            val safeName = item.appName.replace("|", " ").replace("\n", " ").trim()
            val safePkg = item.packageName.replace("|", "").replace("\n", "").trim()
            "$safePkg|$safeName"
        }
    }
}

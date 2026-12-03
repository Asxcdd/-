package com.example.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.MessageDigest
import kotlin.coroutines.resume

sealed interface AuthResult {
    data class Success(val record: UserQuotaRecord) : AuthResult
    data object InvalidCredentials : AuthResult
    data object InvalidUsernameFormat : AuthResult
    data object NotConfigured : AuthResult
    data class Error(val message: String) : AuthResult
}

sealed interface QuotaRemoteUpdate {
    data class Updated(val record: UserQuotaRecord) : QuotaRemoteUpdate
    data object UserRemoved : QuotaRemoteUpdate
    data object NotConfigured : QuotaRemoteUpdate
    data class Error(val message: String) : QuotaRemoteUpdate
}

sealed interface AppConfigRemoteUpdate {
    data class Updated(val config: AppUpdateConfig) : AppConfigRemoteUpdate
    data object NotAvailable : AppConfigRemoteUpdate
}

class FirebaseQuotaRepository(private val context: Context) {

    companion object {
        const val FIREBASE_DATABASE_URL =
            "https://limit-app-fb76a-default-rtdb.europe-west1.firebasedatabase.app"
        private val USERNAME_REGEX = Regex("^[a-zA-Z0-9_-]{2,32}$")
    }

    fun isFirebaseConfigured(): Boolean {
        return try {
            FirebaseApp.getApps(context).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun isValidUsername(username: String): Boolean = USERNAME_REGEX.matches(username.trim())

    private fun rootRef() =
        FirebaseDatabase.getInstance(FIREBASE_DATABASE_URL).reference

    private fun usersRef() = rootRef().child("users")

    private fun appConfigRef() = rootRef().child("app_config")

    suspend fun authenticateUser(rawUsername: String, rawPassword: String): AuthResult {
        val username = rawUsername.trim()
        if (!isValidUsername(username)) {
            return AuthResult.InvalidUsernameFormat
        }
        if (rawPassword.isEmpty()) {
            return AuthResult.InvalidCredentials
        }
        if (!isFirebaseConfigured()) {
            return AuthResult.NotConfigured
        }

        return try {
            val userRef = usersRef().child(username)
            suspendCancellableCoroutine { continuation ->
                userRef.get()
                    .addOnSuccessListener { snapshot ->
                        if (!continuation.isActive) return@addOnSuccessListener
                        try {
                            if (!snapshot.exists()) {
                                continuation.resume(AuthResult.InvalidCredentials)
                                return@addOnSuccessListener
                            }
                            val storedPassword = snapshot.child("password").toStringSafe()
                            if (storedPassword == null || !constantTimeEquals(storedPassword, rawPassword)) {
                                continuation.resume(AuthResult.InvalidCredentials)
                                return@addOnSuccessListener
                            }
                            var record = parseUserRecord(username, snapshot)
                            if (record.sessionStartTimestamp <= 0L) {
                                val now = System.currentTimeMillis()
                                userRef.child("session_start_timestamp").setValue(now)
                                record = record.copy(sessionStartTimestamp = now)
                            }
                            continuation.resume(AuthResult.Success(record))
                        } catch (e: Exception) {
                            continuation.resume(
                                AuthResult.Error(
                                    e.localizedMessage ?: "حدث خطأ أثناء قراءة بيانات الحساب."
                                )
                            )
                        }
                    }
                    .addOnFailureListener { error ->
                        if (!continuation.isActive) return@addOnFailureListener
                        continuation.resume(
                            AuthResult.Error(
                                error.localizedMessage ?: "تعذر الاتصال بالخادم، يرجى التحقق من الإنترنت."
                            )
                        )
                    }
            }
        } catch (_: IllegalStateException) {
            AuthResult.NotConfigured
        } catch (e: Exception) {
            AuthResult.Error(e.localizedMessage ?: "حدث خطأ غير متوقع أثناء تسجيل الدخول.")
        }
    }

    fun observeUserQuota(rawUsername: String): Flow<QuotaRemoteUpdate> = callbackFlow {
        val username = rawUsername.trim()
        if (!isValidUsername(username)) {
            trySend(QuotaRemoteUpdate.Error("صيغة اسم المستخدم غير صالحة"))
            close()
            return@callbackFlow
        }
        if (!isFirebaseConfigured()) {
            trySend(QuotaRemoteUpdate.NotConfigured)
            close()
            return@callbackFlow
        }

        val userRef = try {
            usersRef().child(username)
        } catch (_: IllegalStateException) {
            trySend(QuotaRemoteUpdate.NotConfigured)
            close()
            return@callbackFlow
        }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    trySend(QuotaRemoteUpdate.UserRemoved)
                    return
                }
                try {
                    trySend(QuotaRemoteUpdate.Updated(parseUserRecord(username, snapshot)))
                } catch (e: Exception) {
                    trySend(QuotaRemoteUpdate.Error(e.localizedMessage ?: "خطأ في قراءة البيانات"))
                }
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(QuotaRemoteUpdate.Error(error.message))
            }
        }

        userRef.addValueEventListener(listener)
        awaitClose {
            userRef.removeEventListener(listener)
        }
    }

    fun observeAppConfig(): Flow<AppConfigRemoteUpdate> = callbackFlow {
        if (!isFirebaseConfigured()) {
            trySend(AppConfigRemoteUpdate.NotAvailable)
            close()
            return@callbackFlow
        }

        val configRef = try {
            appConfigRef()
        } catch (_: IllegalStateException) {
            trySend(AppConfigRemoteUpdate.NotAvailable)
            close()
            return@callbackFlow
        }

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    trySend(AppConfigRemoteUpdate.NotAvailable)
                    return
                }
                try {
                    val config = parseAppConfig(snapshot)
                    trySend(AppConfigRemoteUpdate.Updated(config))
                } catch (_: Exception) {
                    trySend(AppConfigRemoteUpdate.NotAvailable)
                }
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(AppConfigRemoteUpdate.NotAvailable)
            }
        }

        configRef.addValueEventListener(listener)
        awaitClose {
            configRef.removeEventListener(listener)
        }
    }

    suspend fun updateUsedMb(rawUsername: String, usedMb: Double): Result<Unit> {
        val username = rawUsername.trim()
        if (!isValidUsername(username)) {
            return Result.failure(IllegalArgumentException("اسم المستخدم غير صالح"))
        }
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("خدمة المزامنة غير متاحة حالياً"))
        }

        val roundedMb = roundMbTo2Decimals(usedMb)
        return try {
            val usedMbRef = usersRef().child(username).child("used_mb")
            suspendCancellableCoroutine { continuation ->
                usedMbRef.setValue(roundedMb)
                    .addOnSuccessListener {
                        if (continuation.isActive) {
                            continuation.resume(Result.success(Unit))
                        }
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(error))
                        }
                    }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateTopApps(rawUsername: String, topApps: List<TopAppUsage>): Result<Unit> {
        val username = rawUsername.trim()
        if (!isValidUsername(username)) {
            return Result.failure(IllegalArgumentException("اسم المستخدم غير صالح"))
        }
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("خدمة المزامنة غير متاحة حالياً"))
        }

        val payload = topApps.map { it.toFirebaseMap() }
        return try {
            val topAppsRef = usersRef().child(username).child("top_apps")
            suspendCancellableCoroutine { continuation ->
                topAppsRef.setValue(payload)
                    .addOnSuccessListener {
                        if (continuation.isActive) {
                            continuation.resume(Result.success(Unit))
                        }
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(error))
                        }
                    }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateInstalledApps(
        rawUsername: String,
        installedApps: List<InstalledAppInfo>
    ): Result<Unit> {
        val username = rawUsername.trim()
        if (!isValidUsername(username)) {
            return Result.failure(IllegalArgumentException("اسم المستخدم غير صالح"))
        }
        if (!isFirebaseConfigured()) {
            return Result.failure(IllegalStateException("خدمة المزامنة غير متاحة حالياً"))
        }

        val payload = installedApps.map { it.toFirebaseMap() }
        return try {
            val installedRef = usersRef().child(username).child("installed_apps")
            suspendCancellableCoroutine { continuation ->
                installedRef.setValue(payload)
                    .addOnSuccessListener {
                        if (continuation.isActive) {
                            continuation.resume(Result.success(Unit))
                        }
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(error))
                        }
                    }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseUserRecord(username: String, snapshot: DataSnapshot): UserQuotaRecord {
        val limitPrimary = snapshot.child("quota_limit_mb").toLongSafe(-1L)
        val quotaLimitMb = if (limitPrimary >= 0L) {
            limitPrimary
        } else {
            snapshot.child("quota_mb").toLongSafe(0L)
        }
        val usedMb = roundMbTo2Decimals(snapshot.child("used_mb").toDoubleSafe(0.0))
        val isActive = snapshot.child("is_active").toBooleanSafe(false)
        val sessionStartTs = snapshot.child("session_start_timestamp").toLongSafe(0L)
        val adminPin = snapshot.child("admin_pin").toStringSafe()?.trim().orEmpty()
        val blockedPackages = snapshot.child("blocked_packages").toPackageListSafe()
        val speedLimitKbps = snapshot.child("speed_limit_kbps").toLongSafe(0L).coerceAtLeast(0L)
        val topApps = snapshot.child("top_apps").toTopAppsListSafe()

        return UserQuotaRecord(
            username = username,
            quotaLimitMb = quotaLimitMb.coerceAtLeast(0L),
            usedMb = usedMb,
            isActive = isActive,
            sessionStartTimestamp = sessionStartTs,
            adminPin = adminPin,
            blockedPackages = blockedPackages,
            speedLimitKbps = speedLimitKbps,
            topApps = topApps
        )
    }

    private fun parseAppConfig(snapshot: DataSnapshot): AppUpdateConfig {
        val latestVersionCode = snapshot.child("latest_version_code").toLongSafe(0L).toInt()
        val latestVersionName = snapshot.child("latest_version_name").toStringSafe()?.trim().orEmpty()
        val apkUrl = snapshot.child("apk_url").toStringSafe()?.trim().orEmpty()
        val apkSizeMb = snapshot.child("apk_size_mb").toDoubleSafe(0.0).coerceAtLeast(0.0)
        val updateNotes = snapshot.child("update_notes").toStringSafe()?.trim().orEmpty()
        val forceUpdate = snapshot.child("force_update").toBooleanSafe(false)
        return AppUpdateConfig(
            latestVersionCode = latestVersionCode,
            latestVersionName = latestVersionName,
            apkUrl = apkUrl,
            apkSizeMb = roundMbTo2Decimals(apkSizeMb),
            updateNotes = updateNotes,
            forceUpdate = forceUpdate
        )
    }

    private fun DataSnapshot.toPackageListSafe(): List<String> {
        if (!exists() || value == null) return emptyList()
        if (hasChildren()) {
            return children.mapNotNull { child ->
                val v = child.toStringSafe()?.trim()
                if (!v.isNullOrEmpty() && v != "true" && v != "false") {
                    v
                } else if (child.toBooleanSafe(false)) {
                    child.key?.replace("_", ".")?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }.distinct()
        }
        val single = toStringSafe()?.trim().orEmpty()
        if (single.isEmpty()) return emptyList()
        return single.split(",", ";", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    private fun DataSnapshot.toTopAppsListSafe(): List<TopAppUsage> {
        if (!exists() || !hasChildren()) return emptyList()
        return children.mapNotNull { child ->
            val pkg = child.child("package_name").toStringSafe()?.trim().orEmpty()
            val name = child.child("app_name").toStringSafe()?.trim().orEmpty()
            val usedMb = roundMbTo2Decimals(child.child("used_mb").toDoubleSafe(0.0))
            if (pkg.isEmpty() || name.isEmpty()) return@mapNotNull null
            TopAppUsage(appName = name, packageName = pkg, usedMb = usedMb)
        }
    }

    private fun DataSnapshot.toStringSafe(): String? {
        val raw = value ?: return null
        return when (raw) {
            is String -> raw
            is Long -> raw.toString()
            is Int -> raw.toString()
            is Boolean -> raw.toString()
            is Double -> if (raw % 1.0 == 0.0) raw.toLong().toString() else raw.toString()
            is Number -> raw.toString()
            else -> raw.toString()
        }
    }

    private fun DataSnapshot.toBooleanSafe(default: Boolean): Boolean {
        val raw = value ?: return default
        return when (raw) {
            is Boolean -> raw
            is Number -> raw.toLong() != 0L
            is String -> when (raw.trim().lowercase()) {
                "true", "1", "yes" -> true
                "false", "0", "no" -> false
                else -> default
            }
            else -> default
        }
    }

    private fun DataSnapshot.toDoubleSafe(default: Double): Double {
        val raw = value ?: return default
        return when (raw) {
            is Double -> raw
            is Float -> raw.toDouble()
            is Long -> raw.toDouble()
            is Int -> raw.toDouble()
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull() ?: default
            else -> default
        }
    }

    private fun DataSnapshot.toLongSafe(default: Long): Long {
        val raw = value ?: return default
        return when (raw) {
            is Long -> raw
            is Int -> raw.toLong()
            is Double -> raw.toLong()
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull() ?: default
            else -> default
        }
    }

    private fun constantTimeEquals(expected: String, actual: String): Boolean {
        val expectedBytes = expected.toByteArray(Charsets.UTF_8)
        val actualBytes = actual.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(expectedBytes, actualBytes)
    }
}

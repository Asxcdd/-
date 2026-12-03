package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.AppConfigRemoteUpdate
import com.example.data.AppThemePreset
import com.example.data.AuthResult
import com.example.data.BYTES_PER_MB
import com.example.data.FirebaseQuotaRepository
import com.example.data.QuotaGaugeStyle
import com.example.data.QuotaPreferences
import com.example.data.QuotaStatusSnapshot
import com.example.service.QuotaRuntimeState
import com.example.service.QuotaServiceController
import com.example.updater.AppUpdateManager
import com.example.updater.UpdateCheckResult
import com.example.updater.UpdateDialogState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

data class MainUiState(
    val isInitializing: Boolean = true,
    val isLoggingIn: Boolean = false,
    val loginError: String? = null,
    val updateDialogState: UpdateDialogState = UpdateDialogState.Hidden,
    val themePreset: AppThemePreset = AppThemePreset.EMERALD_CYBER,
    val quotaGaugeStyle: QuotaGaugeStyle = QuotaGaugeStyle.DEFAULT,
    val snapshot: QuotaStatusSnapshot = QuotaStatusSnapshot()
)

private data class LocalUiFlags(
    val isInitializing: Boolean = true,
    val isLoggingIn: Boolean = false,
    val loginError: String? = null,
    val updateDialogState: UpdateDialogState = UpdateDialogState.Hidden
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val preferences = QuotaPreferences(appContext)
    private val repository = FirebaseQuotaRepository(appContext)

    private val uiFlags = MutableStateFlow(LocalUiFlags())
    private var dismissedUpdateVersionCode: Int? = null

    val uiState: StateFlow<MainUiState> = combine(
        uiFlags,
        QuotaRuntimeState.status,
        preferences.appearanceFlow
    ) { flags, snapshot, appearance ->
        MainUiState(
            isInitializing = flags.isInitializing,
            isLoggingIn = flags.isLoggingIn,
            loginError = flags.loginError,
            updateDialogState = flags.updateDialogState,
            themePreset = appearance.themePreset,
            quotaGaugeStyle = appearance.quotaGaugeStyle,
            snapshot = snapshot
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState()
    )

    init {
        restoreSession()
        observeFirebaseAppConfig()
        checkForAppUpdates()
    }

    private fun restoreSession() {
        viewModelScope.launch {
            QuotaRuntimeState.refreshCapabilities(appContext)
            val session = preferences.getSessionSnapshot()
            if (session.isLoggedIn && session.username.isNotBlank()) {
                QuotaRuntimeState.update {
                    it.copy(
                        isLoggedIn = true,
                        username = session.username,
                        quotaLimitMb = session.quotaLimitMb,
                        usedBytes = session.effectiveUsedBytes,
                        isActive = session.isActive,
                        sessionStartTimestamp = session.sessionStartTimestamp,
                        lastSyncEpochMs = session.lastSyncEpochMs,
                        adminPin = session.adminPin,
                        blockedPackages = session.blockedPackages,
                        speedLimitKbps = session.speedLimitKbps,
                        topApps = session.topApps
                    )
                }
                QuotaServiceController.startProtection(appContext)
                if (QuotaServiceController.isVpnPermissionGranted(appContext)) {
                    if (session.shouldBlockTraffic) {
                        QuotaServiceController.activateSinkholeVpn(appContext)
                    } else {
                        QuotaServiceController.activateAllowVpn(
                            context = appContext,
                            blockedPackages = session.blockedPackages,
                            speedLimitKbps = session.speedLimitKbps
                        )
                    }
                }
            }
            uiFlags.update { it.copy(isInitializing = false) }
        }
    }

    private fun observeFirebaseAppConfig() {
        viewModelScope.launch {
            repository.observeAppConfig().collect { update ->
                if (update is AppConfigRemoteUpdate.Updated) {
                    val result = AppUpdateManager.fromAppConfig(
                        config = update.config,
                        installedVersionCode = BuildConfig.VERSION_CODE
                    )
                    if (result is UpdateCheckResult.UpdateAvailable) {
                        val info = result.info
                        if (info.forceUpdate || info.versionCode != dismissedUpdateVersionCode) {
                            uiFlags.update { flags ->
                                when (flags.updateDialogState) {
                                    is UpdateDialogState.Hidden,
                                    is UpdateDialogState.Available -> {
                                        flags.copy(updateDialogState = UpdateDialogState.Available(info))
                                    }
                                    else -> flags
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun checkForAppUpdates() {
        viewModelScope.launch {
            when (val result = AppUpdateManager.checkForUpdate()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    val info = result.info
                    if (info.forceUpdate || info.versionCode != dismissedUpdateVersionCode) {
                        uiFlags.update { flags ->
                            if (flags.updateDialogState is UpdateDialogState.Hidden) {
                                flags.copy(updateDialogState = UpdateDialogState.Available(info))
                            } else {
                                flags
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    fun startUpdateDownload() {
        val info = when (val current = uiFlags.value.updateDialogState) {
            is UpdateDialogState.Available -> current.info
            is UpdateDialogState.Error -> current.info
            else -> return
        }

        viewModelScope.launch {
            uiFlags.update {
                it.copy(
                    updateDialogState = UpdateDialogState.Downloading(
                        info = info,
                        bytesDownloaded = 0L,
                        totalBytes = -1L,
                        progress = null
                    )
                )
            }

            val result = AppUpdateManager.downloadApk(appContext, info.apkUrl) { downloaded, total, progress ->
                uiFlags.update { flags ->
                    flags.copy(
                        updateDialogState = UpdateDialogState.Downloading(
                            info = info,
                            bytesDownloaded = downloaded,
                            totalBytes = total,
                            progress = progress
                        )
                    )
                }
            }

            result.onSuccess { apkFile ->
                if (AppUpdateManager.canInstallPackages(appContext)) {
                    val launched = AppUpdateManager.launchApkInstaller(appContext, apkFile)
                    if (launched) {
                        uiFlags.update {
                            it.copy(
                                updateDialogState = if (info.forceUpdate) {
                                    UpdateDialogState.Available(info)
                                } else {
                                    UpdateDialogState.Hidden
                                }
                            )
                        }
                    } else {
                        uiFlags.update {
                            it.copy(
                                updateDialogState = UpdateDialogState.Error(
                                    info = info,
                                    message = "تعذر فتح مثبت الحزم لتثبيت التحديث."
                                )
                            )
                        }
                    }
                } else {
                    uiFlags.update {
                        it.copy(
                            updateDialogState = UpdateDialogState.NeedsInstallPermission(
                                info = info,
                                apkFile = apkFile
                            )
                        )
                    }
                }
            }.onFailure { err ->
                uiFlags.update {
                    it.copy(
                        updateDialogState = UpdateDialogState.Error(
                            info = info,
                            message = err.message ?: "حدث خطأ أثناء تنزيل التحديث."
                        )
                    )
                }
            }
        }
    }

    fun onResumeUpdatePermissionCheck() {
        val state = uiFlags.value.updateDialogState
        if (state is UpdateDialogState.NeedsInstallPermission &&
            AppUpdateManager.canInstallPackages(appContext)
        ) {
            val launched = AppUpdateManager.launchApkInstaller(appContext, state.apkFile)
            if (launched) {
                uiFlags.update {
                    it.copy(
                        updateDialogState = if (state.info.forceUpdate) {
                            UpdateDialogState.Available(state.info)
                        } else {
                            UpdateDialogState.Hidden
                        }
                    )
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        val current = uiFlags.value.updateDialogState
        val isForced = when (current) {
            is UpdateDialogState.Available -> current.info.forceUpdate
            is UpdateDialogState.Downloading -> true
            is UpdateDialogState.NeedsInstallPermission -> current.info.forceUpdate
            is UpdateDialogState.Error -> current.info.forceUpdate
            UpdateDialogState.Hidden -> false
        }
        if (!isForced) {
            val versionCode = when (current) {
                is UpdateDialogState.Available -> current.info.versionCode
                is UpdateDialogState.NeedsInstallPermission -> current.info.versionCode
                is UpdateDialogState.Error -> current.info.versionCode
                else -> null
            }
            if (versionCode != null) {
                dismissedUpdateVersionCode = versionCode
            }
            uiFlags.update { it.copy(updateDialogState = UpdateDialogState.Hidden) }
        }
    }

    fun login(
        username: String,
        password: String,
        onRequireVpnPermissionCheck: () -> Unit
    ) {
        viewModelScope.launch {
            uiFlags.update { it.copy(isLoggingIn = true, loginError = null) }
            when (val result = repository.authenticateUser(username, password)) {
                is AuthResult.Success -> {
                    val record = result.record
                    preferences.saveLoginSession(record)
                    QuotaRuntimeState.update {
                        it.copy(
                            isLoggedIn = true,
                            username = record.username,
                            quotaLimitMb = record.quotaLimitMb,
                            usedBytes = (record.usedMb * BYTES_PER_MB).roundToLong(),
                            isActive = record.isActive,
                            sessionStartTimestamp = record.sessionStartTimestamp,
                            lastSyncEpochMs = System.currentTimeMillis(),
                            syncStatusMessage = "المزامنة المباشرة نشطة",
                            adminPin = record.adminPin,
                            blockedPackages = record.blockedPackages.toSet(),
                            speedLimitKbps = record.speedLimitKbps,
                            topApps = record.topApps
                        )
                    }
                    QuotaServiceController.startProtection(appContext)
                    uiFlags.update { it.copy(isLoggingIn = false, loginError = null) }
                    onRequireVpnPermissionCheck()
                }

                AuthResult.InvalidUsernameFormat -> {
                    uiFlags.update {
                        it.copy(
                            isLoggingIn = false,
                            loginError = "يجب أن يتكون اسم المستخدم من ٢ إلى ٣٢ حرفاً (أحرف إنجليزية أو أرقام أو _ أو -)."
                        )
                    }
                }

                AuthResult.InvalidCredentials -> {
                    uiFlags.update {
                        it.copy(
                            isLoggingIn = false,
                            loginError = "اسم المستخدم أو كلمة المرور غير صحيحة."
                        )
                    }
                }

                AuthResult.NotConfigured -> {
                    uiFlags.update {
                        it.copy(
                            isLoggingIn = false,
                            loginError = "تعذر الاتصال بالخادم حالياً، يرجى التحقق من الإنترنت والمحاولة لاحقاً."
                        )
                    }
                }

                is AuthResult.Error -> {
                    uiFlags.update {
                        it.copy(
                            isLoggingIn = false,
                            loginError = result.message
                        )
                    }
                }
            }
        }
    }

    fun onVpnPermissionOutcome(granted: Boolean) {
        QuotaRuntimeState.refreshCapabilities(appContext)
        val snapshot = QuotaRuntimeState.status.value
        if (snapshot.isLoggedIn) {
            QuotaServiceController.startProtection(appContext)
            if (granted) {
                if (snapshot.shouldBlockTraffic) {
                    QuotaServiceController.activateSinkholeVpn(appContext)
                } else {
                    QuotaServiceController.activateAllowVpn(
                        context = appContext,
                        blockedPackages = snapshot.blockedPackages,
                        speedLimitKbps = snapshot.speedLimitKbps
                    )
                }
            }
        }
    }

    fun refreshSystemCapabilities() {
        QuotaRuntimeState.refreshCapabilities(appContext)
    }

    fun syncNow() {
        QuotaServiceController.requestImmediateSync(appContext)
    }

    fun logout() {
        viewModelScope.launch {
            QuotaServiceController.stopAllProtection(appContext)
            preferences.clearSession()
            uiFlags.update { it.copy(loginError = null) }
        }
    }

    fun clearError() {
        uiFlags.update { it.copy(loginError = null) }
    }

    fun selectThemePreset(preset: AppThemePreset) {
        viewModelScope.launch {
            preferences.setThemePreset(preset)
        }
    }

    fun selectQuotaGaugeStyle(style: QuotaGaugeStyle) {
        viewModelScope.launch {
            preferences.setQuotaGaugeStyle(style)
        }
    }
}

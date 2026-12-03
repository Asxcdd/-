package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AdminPinDialog
import com.example.ui.AppUpdateDialog
import com.example.ui.DashboardScreen
import com.example.ui.LoginScreen
import com.example.ui.MainViewModel
import com.example.ui.theme.FamilyQuotaTheme
import com.example.updater.UpdateDialogState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                val viewModel: MainViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val view = LocalView.current
                if (!view.isInEditMode) {
                    SideEffect {
                        val insetsController = WindowCompat.getInsetsController(window, view)
                        insetsController.isAppearanceLightStatusBars = !uiState.themePreset.isDark
                        insetsController.isAppearanceLightNavigationBars = !uiState.themePreset.isDark
                    }
                }
                FamilyQuotaTheme(themePreset = uiState.themePreset) {
                    val context = LocalContext.current
                    val lifecycleOwner = LocalLifecycleOwner.current

                    var notificationsGranted by remember {
                        mutableStateOf(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == PackageManager.PERMISSION_GRANTED
                            } else {
                                true
                            }
                        )
                    }

                    val uiPrefs = remember(context) {
                        context.getSharedPreferences("gigatak_ui_prefs", Context.MODE_PRIVATE)
                    }
                    var notificationsAutoPrompted by remember {
                        mutableStateOf(uiPrefs.getBoolean("notif_auto_prompted", false))
                    }

                    val notificationPermissionLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.RequestPermission()
                    ) { granted ->
                        notificationsGranted = granted
                        notificationsAutoPrompted = true
                        uiPrefs.edit().putBoolean("notif_auto_prompted", true).apply()
                    }

                    val vpnPermissionLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.StartActivityForResult()
                    ) { result ->
                        viewModel.onVpnPermissionOutcome(result.resultCode == Activity.RESULT_OK)
                    }

                    val requestVpnPermission = {
                        val prepareIntent = VpnService.prepare(context)
                        if (prepareIntent != null) {
                            vpnPermissionLauncher.launch(prepareIntent)
                        } else {
                            viewModel.onVpnPermissionOutcome(true)
                        }
                    }

                    DisposableEffect(lifecycleOwner) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                viewModel.refreshSystemCapabilities()
                                viewModel.onResumeUpdatePermissionCheck()
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationsGranted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) == PackageManager.PERMISSION_GRANTED
                                }
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                        }
                    }

                    LaunchedEffect(uiState.snapshot.isLoggedIn) {
                        viewModel.refreshSystemCapabilities()
                        if (uiState.snapshot.isLoggedIn &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !notificationsGranted &&
                            !notificationsAutoPrompted
                        ) {
                            notificationsAutoPrompted = true
                            uiPrefs.edit().putBoolean("notif_auto_prompted", true).apply()
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }

                    var pendingPinAction by remember {
                        mutableStateOf<Pair<String, () -> Unit>?>(null)
                    }

                    val requireAdminPin: (String, () -> Unit) -> Unit = { description, action ->
                        val configuredPin = uiState.snapshot.adminPin.trim()
                        if (configuredPin.isNotEmpty()) {
                            pendingPinAction = description to action
                        } else {
                            action()
                        }
                    }

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        contentWindowInsets = WindowInsets.safeDrawing
                    ) { innerPadding ->
                        val screenStage = when {
                            uiState.isInitializing -> 0
                            !uiState.snapshot.isLoggedIn -> 1
                            else -> 2
                        }

                        AnimatedContent(
                            targetState = screenStage,
                            transitionSpec = {
                                (fadeIn(animationSpec = tween(280)) +
                                    scaleIn(initialScale = 0.97f, animationSpec = tween(280)))
                                    .togetherWith(fadeOut(animationSpec = tween(200)))
                            },
                            label = "root_screen_transition"
                        ) { stage ->
                            when (stage) {
                                0 -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator()
                                    }
                                }

                                1 -> {
                                    LoginScreen(
                                        isLoggingIn = uiState.isLoggingIn,
                                        loginError = uiState.loginError,
                                        contentPadding = innerPadding,
                                        onLogin = { user, pass ->
                                            viewModel.login(user, pass) {
                                                requestVpnPermission()
                                            }
                                        },
                                        onClearError = { viewModel.clearError() }
                                    )
                                }

                                else -> {
                                    DashboardScreen(
                                        snapshot = uiState.snapshot,
                                        notificationsGranted = notificationsGranted,
                                        themePreset = uiState.themePreset,
                                        quotaGaugeStyle = uiState.quotaGaugeStyle,
                                        contentPadding = innerPadding,
                                        onSelectThemePreset = viewModel::selectThemePreset,
                                        onSelectQuotaGaugeStyle = viewModel::selectQuotaGaugeStyle,
                                        onRequestVpnPermission = requestVpnPermission,
                                        onRequestUsageAccess = {
                                            requireAdminPin(
                                                "أدخل رمز الحماية لفتح صلاحية الوصول لبيانات الاستخدام."
                                            ) {
                                                val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                                                    data = Uri.fromParts("package", context.packageName, null)
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                try {
                                                    context.startActivity(intent)
                                                } catch (_: Exception) {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                    )
                                                }
                                            }
                                        },
                                        onRequestNotificationPermission = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                val canShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                                                    this@MainActivity,
                                                    Manifest.permission.POST_NOTIFICATIONS
                                                )
                                                if (!notificationsAutoPrompted || canShowRationale) {
                                                    notificationsAutoPrompted = true
                                                    uiPrefs.edit().putBoolean("notif_auto_prompted", true).apply()
                                                    notificationPermissionLauncher.launch(
                                                        Manifest.permission.POST_NOTIFICATIONS
                                                    )
                                                } else {
                                                    val settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    }
                                                    try {
                                                        context.startActivity(settingsIntent)
                                                    } catch (_: Exception) {
                                                        context.startActivity(
                                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                                data = Uri.fromParts("package", context.packageName, null)
                                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        onOpenBatterySettings = {
                                            requireAdminPin(
                                                "أدخل رمز الحماية لفتح إعدادات البطارية والتشغيل في الخلفية."
                                            ) {
                                                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                try {
                                                    context.startActivity(intent)
                                                } catch (_: Exception) {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                            data = Uri.fromParts("package", context.packageName, null)
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                    )
                                                }
                                            }
                                        },
                                        onOpenVpnSettings = {
                                            requireAdminPin(
                                                "أدخل رمز الحماية لفتح إعدادات الحماية الدائمة (VPN)."
                                            ) {
                                                val vpnIntent = Intent(Settings.ACTION_VPN_SETTINGS).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                try {
                                                    context.startActivity(vpnIntent)
                                                } catch (_: Exception) {
                                                    try {
                                                        context.startActivity(
                                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                                data = Uri.fromParts("package", context.packageName, null)
                                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                            }
                                                        )
                                                    } catch (_: Exception) {
                                                        // Settings activity unavailable
                                                    }
                                                }
                                            }
                                        },
                                        onSyncNow = { viewModel.syncNow() },
                                        onLogout = {
                                            requireAdminPin(
                                                "أدخل رمز الحماية لتسجيل الخروج وإيقاف الحماية."
                                            ) {
                                                viewModel.logout()
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        pendingPinAction?.let { (description, action) ->
                            AdminPinDialog(
                                expectedPin = uiState.snapshot.adminPin,
                                actionDescription = description,
                                onVerified = {
                                    pendingPinAction = null
                                    action()
                                },
                                onDismiss = { pendingPinAction = null }
                            )
                        }

                        if (uiState.updateDialogState !is UpdateDialogState.Hidden) {
                            AppUpdateDialog(
                                state = uiState.updateDialogState,
                                onStartDownload = { viewModel.startUpdateDownload() },
                                onDismiss = { viewModel.dismissUpdateDialog() }
                            )
                        }
                    }
                }
            }
        }
    }
}

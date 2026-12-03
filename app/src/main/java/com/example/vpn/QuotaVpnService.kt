package com.example.vpn

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.ServiceCompat
import com.example.R
import com.example.data.QuotaPreferences
import com.example.service.QuotaNotificationHelper
import com.example.service.QuotaRuntimeState
import com.example.service.QuotaServiceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.IOException

/**
 * Local Sinkhole VPN Service running continuously as a Foreground Service.
 *
 * Dynamically switches between two TUN states by closing the old ParcelFileDescriptor
 * and calling Builder.establish() again:
 *
 * 1. ALLOW INTERNET STATE (Logged in && is_active && used_mb < quota_limit_mb):
 *    Calls addDisallowedApplication() for every installed package via
 *    packageManager.getInstalledApplications(0) so 100% of traffic flows at native
 *    Wi-Fi speed while the VPN stays active for Android's "Block connections without VPN".
 *
 * 2. BLOCK INTERNET STATE (Logged out || !is_active || used_mb >= quota_limit_mb):
 *    Does NOT exclude user apps — only excludes this app (packageName) so Firebase
 *    Realtime Database stays reachable, and drops all other device traffic locally.
 */
class QuotaVpnService : VpnService() {

    companion object {
        const val ACTION_ALLOW_TRAFFIC = "com.example.vpn.ACTION_ALLOW_TRAFFIC"
        const val ACTION_BLOCK_TRAFFIC = "com.example.vpn.ACTION_BLOCK_TRAFFIC"
        const val ACTION_STOP_OR_LOCK_ON_LOGOUT = "com.example.vpn.ACTION_STOP_OR_LOCK_ON_LOGOUT"
        const val EXTRA_APP_STARTED = "extra_app_started"
        const val EXTRA_BLOCKED_PACKAGES = "extra_blocked_packages"
        const val EXTRA_SPEED_LIMIT_KBPS = "extra_speed_limit_kbps"
    }

    private data class TunnelSignature(
        val blockInternet: Boolean,
        val blockedPackages: Set<String>,
        val speedLimitKbps: Long
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var drainJob: Job? = null
    private var forwarder: ThrottledTunForwarder? = null
    private var currentTunnelSignature: TunnelSignature? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val isAppStarted = intent?.getBooleanExtra(EXTRA_APP_STARTED, false) == true
        val alwaysOnDetected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isAlwaysOn || !isAppStarted
        } else {
            !isAppStarted
        }
        val lockdownDetected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isLockdownEnabled
        } else {
            false
        }

        QuotaRuntimeState.update {
            it.copy(
                isAlwaysOnActive = alwaysOnDetected,
                isLockdownEnabled = lockdownDetected,
                vpnPermissionGranted = true
            )
        }

        when (intent?.action) {
            ACTION_ALLOW_TRAFFIC -> {
                val snapshot = QuotaRuntimeState.status.value
                val rawBlocked = intent.getStringArrayListExtra(EXTRA_BLOCKED_PACKAGES)
                    ?.toSet()
                    ?: snapshot.blockedPackages
                val blockedPackages = rawBlocked
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it != packageName }
                    .toSet()
                val speedLimitKbps = if (intent.hasExtra(EXTRA_SPEED_LIMIT_KBPS)) {
                    intent.getLongExtra(EXTRA_SPEED_LIMIT_KBPS, 0L).coerceAtLeast(0L)
                } else {
                    snapshot.speedLimitKbps.coerceAtLeast(0L)
                }

                promoteToForeground(isBlocking = false)
                switchVpnState(
                    blockInternet = false,
                    blockedPackages = blockedPackages,
                    speedLimitKbps = speedLimitKbps
                )
                return START_STICKY
            }

            ACTION_BLOCK_TRAFFIC -> {
                promoteToForeground(isBlocking = true)
                switchVpnState(
                    blockInternet = true,
                    blockedPackages = emptySet(),
                    speedLimitKbps = 0L
                )
                return START_STICKY
            }

            ACTION_STOP_OR_LOCK_ON_LOGOUT -> {
                val keepAlwaysOnLock = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    isAlwaysOn
                } else {
                    false
                }
                if (keepAlwaysOnLock) {
                    promoteToForeground(isBlocking = true)
                    switchVpnState(
                        blockInternet = true,
                        blockedPackages = emptySet(),
                        speedLimitKbps = 0L
                    )
                    return START_STICKY
                } else {
                    closeTunnel()
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return START_NOT_STICKY
                }
            }

            else -> {
                // Started by Android system (Always-on VPN on boot or Settings toggle)
                val initialBlock = QuotaRuntimeState.status.value.shouldBlockTraffic
                promoteToForeground(isBlocking = initialBlock)
                serviceScope.launch {
                    val session = QuotaPreferences(applicationContext).getSessionSnapshot()
                    if (session.isLoggedIn) {
                        QuotaServiceController.startProtection(applicationContext)
                    }
                    val shouldBlock = session.shouldBlockTraffic
                    val blocked = session.blockedPackages
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && it != packageName }
                        .toSet()
                    val speedKbps = session.speedLimitKbps.coerceAtLeast(0L)

                    QuotaRuntimeState.update {
                        it.copy(
                            blockedPackages = blocked,
                            speedLimitKbps = speedKbps
                        )
                    }
                    promoteToForeground(isBlocking = shouldBlock)
                    switchVpnState(
                        blockInternet = shouldBlock,
                        blockedPackages = if (shouldBlock) emptySet() else blocked,
                        speedLimitKbps = if (shouldBlock) 0L else speedKbps
                    )
                }
                return START_STICKY
            }
        }
    }

    private fun promoteToForeground(isBlocking: Boolean) {
        val notification = QuotaNotificationHelper.buildVpnNotification(
            context = this,
            snapshot = QuotaRuntimeState.status.value,
            isBlocking = isBlocking
        )
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            QuotaNotificationHelper.VPN_NOTIFICATION_ID,
            notification,
            fgType
        )
    }

    @Synchronized
    private fun switchVpnState(
        blockInternet: Boolean,
        blockedPackages: Set<String>,
        speedLimitKbps: Long
    ) {
        val sanitizedBlocked = if (blockInternet) {
            emptySet()
        } else {
            blockedPackages
                .map { it.trim() }
                .filter { it.isNotEmpty() && it != packageName }
                .toSet()
        }
        val sanitizedSpeed = if (blockInternet) 0L else speedLimitKbps.coerceAtLeast(0L)
        val blockedDomains = if (blockInternet) {
            emptySet()
        } else {
            AppDomainCatalog.resolveBlockedDomains(this, sanitizedBlocked)
        }
        val targetSignature = TunnelSignature(
            blockInternet = blockInternet,
            blockedPackages = sanitizedBlocked,
            speedLimitKbps = sanitizedSpeed
        )

        if (vpnInterface != null && currentTunnelSignature == targetSignature) {
            QuotaRuntimeState.update { it.copy(isVpnBlocking = blockInternet) }
            QuotaNotificationHelper.notifyVpnUpdate(this, QuotaRuntimeState.status.value, blockInternet)
            return
        }

        // Close old ParcelFileDescriptor & forwarder before establishing the new TUN state
        closeTunnel()

        val useFilterForwarder = !blockInternet &&
            (sanitizedSpeed > 0L || sanitizedBlocked.isNotEmpty() || blockedDomains.isNotEmpty())

        val builder = Builder()
            .setSession(getString(R.string.vpn_service_name))
            .setMtu(1500)
            .addAddress("10.0.0.2", 32)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("8.8.8.8")
            .setBlocking(true)

        if (!blockInternet && !useFilterForwarder) {
            // ALLOW + UNLIMITED + NO BLOCKED APPS/WEBSITES:
            // Exclude all installed apps so 100% of traffic flows at native Wi-Fi speed.
            val excludedPackages = HashSet<String>()
            val installedApps = try {
                packageManager.getInstalledApplications(0)
            } catch (_: Exception) {
                emptyList()
            }
            for (appInfo in installedApps) {
                val pkg = appInfo.packageName
                if (excludedPackages.add(pkg)) {
                    try {
                        builder.addDisallowedApplication(pkg)
                    } catch (_: PackageManager.NameNotFoundException) {
                        // Ignore uninstalled or unreachable packages
                    }
                }
            }
            if (excludedPackages.add(packageName)) {
                try {
                    builder.addDisallowedApplication(packageName)
                } catch (_: PackageManager.NameNotFoundException) {
                    // Ignore
                }
            }
        } else {
            // BLOCK ALL, SPEED LIMIT, OR APP+WEBSITE FILTERING:
            // Trap IPv4 & IPv6, excluding only this app so Firebase stays reachable and unthrottled.
            builder.addAddress("fd00::2", 128)
            builder.addRoute("::", 0)
            try {
                builder.addDisallowedApplication(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                // Ignore
            }
        }

        val tun = try {
            builder.establish()
        } catch (_: Exception) {
            null
        }

        if (tun == null) {
            currentTunnelSignature = null
            QuotaRuntimeState.update {
                it.copy(isVpnBlocking = false, vpnPermissionGranted = false)
            }
            return
        }

        vpnInterface = tun
        currentTunnelSignature = targetSignature
        QuotaRuntimeState.update {
            it.copy(isVpnBlocking = blockInternet, vpnPermissionGranted = true)
        }
        QuotaNotificationHelper.notifyVpnUpdate(this, QuotaRuntimeState.status.value, blockInternet)

        if (useFilterForwarder) {
            val blockedUids = resolveBlockedUids(sanitizedBlocked)
            forwarder = ThrottledTunForwarder(
                vpnService = this,
                tunFd = tun.fileDescriptor,
                speedLimitKbps = sanitizedSpeed,
                blockedUids = blockedUids,
                blockedDomains = blockedDomains
            ).apply {
                start()
            }
        } else {
            drainJob = serviceScope.launch {
                val buffer = ByteArray(32767)
                try {
                    FileInputStream(tun.fileDescriptor).use { input ->
                        while (isActive) {
                            val length = input.read(buffer)
                            if (length < 0) break
                            // Sinkhole: drop incoming packets cleanly without forwarding
                        }
                    }
                } catch (_: IOException) {
                    // Expected when ParcelFileDescriptor is closed during state switch
                } catch (_: InterruptedException) {
                    // Expected on shutdown
                }
            }
        }
    }

    private fun resolveBlockedUids(blockedPackages: Set<String>): Set<Int> {
        if (blockedPackages.isEmpty()) return emptySet()
        val selfUid = applicationInfo.uid
        val result = HashSet<Int>()
        for (pkg in blockedPackages) {
            try {
                val info = packageManager.getApplicationInfo(pkg, 0)
                if (info.uid != selfUid) {
                    result.add(info.uid)
                }
            } catch (_: Exception) {
                // Package not installed on this device; skip safely
            }
        }
        return result
    }

    @Synchronized
    private fun closeTunnel() {
        forwarder?.stop()
        forwarder = null
        drainJob?.cancel()
        drainJob = null
        try {
            vpnInterface?.close()
        } catch (_: IOException) {
            // Ignore close errors
        }
        vpnInterface = null
        currentTunnelSignature = null
    }

    override fun onRevoke() {
        closeTunnel()
        QuotaRuntimeState.update {
            it.copy(isVpnBlocking = false, vpnPermissionGranted = false)
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        closeTunnel()
        serviceScope.cancel()
        super.onDestroy()
    }
}

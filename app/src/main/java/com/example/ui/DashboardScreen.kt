package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppThemePreset
import com.example.data.QuotaGaugeStyle
import com.example.data.QuotaStatusSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DashboardTab(
    val title: String,
    val icon: ImageVector,
    val testTag: String
) {
    HOME("الباقة", Icons.Rounded.Shield, "tab_home"),
    TOP_APPS("المستهلكة", Icons.Rounded.DataUsage, "tab_top_apps"),
    BLOCKED_APPS("المحظورة", Icons.Rounded.Block, "tab_blocked_apps"),
    SETTINGS("الإعدادات", Icons.Rounded.Settings, "tab_settings")
}

@Composable
fun DashboardScreen(
    snapshot: QuotaStatusSnapshot,
    notificationsGranted: Boolean,
    themePreset: AppThemePreset,
    quotaGaugeStyle: QuotaGaugeStyle,
    contentPadding: PaddingValues,
    onSelectThemePreset: (AppThemePreset) -> Unit,
    onSelectQuotaGaugeStyle: (QuotaGaugeStyle) -> Unit,
    onRequestVpnPermission: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onSyncNow: () -> Unit,
    onLogout: () -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(DashboardTab.HOME) }

    BackHandler(enabled = selectedTab != DashboardTab.HOME) {
        selectedTab = DashboardTab.HOME
    }

    val targetStatusColor = when {
        snapshot.shouldBlockTraffic -> MaterialTheme.colorScheme.error
        snapshot.usageFraction >= 0.8f -> MaterialTheme.colorScheme.tertiary
        snapshot.isWifiConnected -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    val statusColor by animateColorAsState(
        targetValue = targetStatusColor,
        animationSpec = tween(durationMillis = 250),
        label = "status_color_morph"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        top = contentPadding.calculateTopPadding() + 12.dp,
                        start = 16.dp,
                        end = 16.dp,
                        bottom = 16.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Clean Practical Header Bar
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = statusColor.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.30f)),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (snapshot.shouldBlockTraffic) {
                                            Icons.Rounded.Block
                                        } else {
                                            Icons.Rounded.Security
                                        },
                                        contentDescription = null,
                                        tint = statusColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = snapshot.username,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(statusColor)
                                    )
                                    Text(
                                        text = if (snapshot.shouldBlockTraffic) {
                                            "متوقف (انتهت الباقة أو موقوف)"
                                        } else {
                                            "متصل (الإنترنت يعمل)"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = statusColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = onLogout,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("logout_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "تسجيل الخروج",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                // Subtle Crossfade Tab Content
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                    },
                    label = "dashboard_tab_transition"
                ) { currentTab ->
                    when (currentTab) {
                        DashboardTab.HOME -> {
                            HomeDashboardTab(
                                snapshot = snapshot,
                                notificationsGranted = notificationsGranted,
                                quotaGaugeStyle = quotaGaugeStyle,
                                statusColor = statusColor,
                                onRequestVpnPermission = onRequestVpnPermission,
                                onRequestUsageAccess = onRequestUsageAccess,
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onSyncNow = onSyncNow
                            )
                        }

                        DashboardTab.TOP_APPS -> {
                            TopAppsTabContent(
                                snapshot = snapshot,
                                onRequestUsageAccess = onRequestUsageAccess,
                                onSyncNow = onSyncNow
                            )
                        }

                        DashboardTab.BLOCKED_APPS -> {
                            BlockedAppsTabContent(snapshot = snapshot)
                        }

                        DashboardTab.SETTINGS -> {
                            SettingsTabContent(
                                snapshot = snapshot,
                                notificationsGranted = notificationsGranted,
                                selectedTheme = themePreset,
                                selectedGaugeStyle = quotaGaugeStyle,
                                onSelectThemePreset = onSelectThemePreset,
                                onSelectQuotaGaugeStyle = onSelectQuotaGaugeStyle,
                                onRequestUsageAccess = onRequestUsageAccess,
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onOpenBatterySettings = onOpenBatterySettings,
                                onOpenVpnSettings = onOpenVpnSettings
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
            }
        }

        // Standard Clean M3 Navigation Bar with WindowInsets
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
            )
        ) {
            NavigationBar(
                containerColor = Color.Transparent,
                tonalElevation = 0.dp,
                windowInsets = WindowInsets.navigationBars
            ) {
                DashboardTab.entries.forEach { tab ->
                    val isSelected = selectedTab == tab
                    val badgeCount = when (tab) {
                        DashboardTab.TOP_APPS -> snapshot.topApps.size
                        DashboardTab.BLOCKED_APPS -> snapshot.blockedPackages.size
                        else -> 0
                    }
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { selectedTab = tab },
                        modifier = Modifier.testTag(tab.testTag),
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        icon = {
                            if (badgeCount > 0) {
                                BadgedBox(
                                    badge = {
                                        Badge(
                                            containerColor = if (tab == DashboardTab.BLOCKED_APPS) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            contentColor = if (tab == DashboardTab.BLOCKED_APPS) {
                                                MaterialTheme.colorScheme.onError
                                            } else {
                                                MaterialTheme.colorScheme.onPrimary
                                            }
                                        ) {
                                            Text(badgeCount.toString())
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = tab.title
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.title
                                )
                            }
                        },
                        label = {
                            Text(
                                text = tab.title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeDashboardTab(
    snapshot: QuotaStatusSnapshot,
    notificationsGranted: Boolean,
    quotaGaugeStyle: QuotaGaugeStyle,
    statusColor: Color,
    onRequestVpnPermission: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSyncNow: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AnimatedVisibility(
            visible = !snapshot.vpnPermissionGranted,
            enter = fadeIn(tween(180)) + expandVertically(),
            exit = fadeOut(tween(150)) + shrinkVertically()
        ) {
            PermissionActionCard(
                icon = Icons.Rounded.VpnKey,
                title = "مطلوب موافقة الـ VPN",
                description = "اسمح بتشغيل اتصال VPN المحلي ليتمكن التطبيق من تمرير الإنترنت بالسرعة الكاملة أثناء الباقة أو حظره فور انتهائها.",
                buttonLabel = "منح موافقة الـ VPN",
                isErrorContainer = true,
                buttonTestTag = "grant_vpn_button",
                onClick = onRequestVpnPermission
            )
        }

        AnimatedVisibility(
            visible = !snapshot.hasUsageAccessPermission,
            enter = fadeIn(tween(180)) + expandVertically(),
            exit = fadeOut(tween(150)) + shrinkVertically()
        ) {
            PermissionActionCard(
                icon = Icons.Rounded.DataUsage,
                title = "صلاحية الوصول لبيانات الاستخدام",
                description = "افتح الإعدادات واختر \"جيجاتك\" ثم فعّل \"السماح بالوصول إلى بيانات الاستخدام\" لاحتساب استهلاك الواي فاي بدقة.",
                buttonLabel = "تفعيل صلاحية بيانات الاستخدام",
                isErrorContainer = false,
                buttonTestTag = "grant_usage_access_button",
                onClick = onRequestUsageAccess
            )
        }

        AnimatedVisibility(
            visible = !notificationsGranted,
            enter = fadeIn(tween(180)) + expandVertically(),
            exit = fadeOut(tween(150)) + shrinkVertically()
        ) {
            PermissionActionCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "تفعيل إشعار الحالة المستمر",
                description = "اسمح بالإشعارات لعرض الرصيد المتبقي من الباقة وتنبيهات الاقتراب من الحد في شريط الإشعارات.",
                buttonLabel = "السماح بالإشعارات",
                isErrorContainer = false,
                buttonTestTag = "enable_notifications_button",
                onClick = onRequestNotificationPermission
            )
        }

        // Default Circular Meter OR Remaining Quota Bar (remaining_bar)
        QuotaHeroCard(
            snapshot = snapshot,
            gaugeStyle = quotaGaugeStyle,
            statusColor = statusColor
        )

        // 2-Column Practical Status Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val wifiAccent = if (snapshot.isWifiConnected) {
                MaterialTheme.colorScheme.secondary
            } else {
                MaterialTheme.colorScheme.tertiary
            }
            BentoMiniStatusCard(
                icon = if (snapshot.isWifiConnected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                title = "اتصال الواي فاي",
                status = if (snapshot.isWifiConnected) "متصل الآن" else "غير متصل",
                detail = if (snapshot.isWifiConnected) "قياس كل 15 ثانية" else "بانتظار الواي فاي",
                accentColor = wifiAccent,
                modifier = Modifier.weight(1f)
            )

            val shieldAccent = when {
                snapshot.isVpnBlocking -> MaterialTheme.colorScheme.error
                snapshot.speedLimitKbps > 0L || snapshot.blockedPackages.isNotEmpty() ->
                    MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }
            BentoMiniStatusCard(
                icon = if (snapshot.isVpnBlocking) Icons.Rounded.Lock else Icons.Rounded.Shield,
                title = "حالة الحماية",
                status = when {
                    snapshot.isVpnBlocking -> "حظر كامل نشط"
                    snapshot.blockedPackages.isNotEmpty() -> "حظر ${snapshot.blockedPackages.size} تطبيق"
                    snapshot.speedLimitKbps > 0L -> "${snapshot.speedLimitKbps} ك.بت/ث"
                    else -> "حماية نشطة"
                },
                detail = when {
                    snapshot.isVpnBlocking -> "تم إيقاف الإنترنت"
                    snapshot.speedLimitKbps > 0L -> "تحديد السرعة مفعّل"
                    snapshot.blockedPackages.isNotEmpty() -> "مع منع المواقع المرتبطة"
                    else -> "السرعة الكاملة متاحة"
                },
                accentColor = shieldAccent,
                modifier = Modifier.weight(1f)
            )
        }

        // Compact Live Sync Card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "المزامنة اللحظية",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "تحديث مستمر مع الخادم في الخلفية",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.size(8.dp))
                    OutlinedButton(
                        onClick = onSyncNow,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("sync_now_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = "مزامنة الآن",
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                val syncTimeLabel = if (snapshot.lastSyncEpochMs > 0L) {
                    SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        .format(Date(snapshot.lastSyncEpochMs))
                } else {
                    "قيد الانتظار"
                }

                StatusInfoRow(
                    icon = Icons.Rounded.CloudDone,
                    title = "حالة المزامنة",
                    value = "${snapshot.syncStatusMessage.ifBlank { "كل 15 ثانية + تحديث فوري" }} ($syncTimeLabel)",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun BentoMiniStatusCard(
    icon: ImageVector,
    title: String,
    status: String,
    detail: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accentColor.copy(alpha = 0.12f),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = status,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PermissionActionCard(
    icon: ImageVector,
    title: String,
    description: String,
    buttonLabel: String,
    isErrorContainer: Boolean,
    buttonTestTag: String,
    onClick: () -> Unit
) {
    val containerColor = if (isErrorContainer) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = if (isErrorContainer) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    val buttonColor = if (isErrorContainer) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    val buttonContentColor = if (isErrorContainer) {
        MaterialTheme.colorScheme.onError
    } else {
        MaterialTheme.colorScheme.onTertiary
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, buttonColor.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = buttonColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = contentColor
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor
            )
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = buttonColor,
                    contentColor = buttonContentColor
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag(buttonTestTag)
            ) {
                Text(
                    text = buttonLabel,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
internal fun StatusInfoRow(
    icon: ImageVector,
    title: String,
    value: String,
    tint: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = tint.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, tint.copy(alpha = 0.24f)),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

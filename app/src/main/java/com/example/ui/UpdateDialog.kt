package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.data.AppUpdateInfo
import com.example.data.UpdateUiState
import com.example.ui.theme.Amber400
import com.example.ui.theme.Coral400
import com.example.ui.theme.Cyan400

@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onStartDownload: (AppUpdateInfo) -> Unit,
    onRequestInstallPermission: () -> Unit,
    onRetryInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    if (state is UpdateUiState.Idle) return

    val info = when (state) {
        is UpdateUiState.Available -> state.info
        is UpdateUiState.Downloading -> state.info
        is UpdateUiState.AwaitingInstallPermission -> state.info
        is UpdateUiState.Error -> state.info
        UpdateUiState.Idle -> return
    }

    val isDownloading = state is UpdateUiState.Downloading
    val canDismiss = !info.forceUpdate && !isDownloading

    AlertDialog(
        onDismissRequest = {
            if (canDismiss) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = canDismiss
        ),
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = {
            val iconTint = when (state) {
                is UpdateUiState.Error -> Coral400
                is UpdateUiState.AwaitingInstallPermission -> Amber400
                else -> Cyan400
            }
            val icon = when (state) {
                is UpdateUiState.Error -> Icons.Rounded.WarningAmber
                is UpdateUiState.AwaitingInstallPermission -> Icons.Rounded.InstallMobile
                else -> Icons.Rounded.SystemUpdate
            }
            Surface(
                shape = CircleShape,
                color = iconTint.copy(alpha = 0.15f),
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = when (state) {
                    is UpdateUiState.Downloading -> "جاري تحميل التحديث..."
                    is UpdateUiState.AwaitingInstallPermission -> "مطلوب إذن تثبيت التطبيق"
                    is UpdateUiState.Error -> "تعذر إكمال التحديث"
                    else -> "يتوفر تحديث جديد (${info.versionName})"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (state) {
                    is UpdateUiState.Available -> {
                        if (info.forceUpdate) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Amber400.copy(alpha = 0.14f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "هذا التحديث إجباري للاستمرار في استخدام التطبيق بأمان.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Amber400,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "ما الجديد في الإصدار ${info.versionName}:",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = info.releaseNotes,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is UpdateUiState.Downloading -> {
                        Text(
                            text = "يتم تنزيل حزمة التحديث مباشرة داخل التطبيق...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val progressFraction = (state.progressPercent.coerceIn(0, 100)) / 100f
                        LinearProgressIndicator(
                            progress = { progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(50))
                                .testTag("update_download_progress")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "الإصدار ${info.versionName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${state.progressPercent}%",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Cyan400
                            )
                        }
                    }

                    is UpdateUiState.AwaitingInstallPermission -> {
                        Text(
                            text = "تم تحميل ملف التحديث بنجاح. يرجى تفعيل خيار \"السماح من هذا المصدر\" في الإعدادات ثم العودة لإكمال التثبيت تلقائياً.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    is UpdateUiState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Coral400
                        )
                    }

                    UpdateUiState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateUiState.Available -> {
                    Button(
                        onClick = { onStartDownload(info) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("update_now_button")
                    ) {
                        Text("تحديث الآن")
                    }
                }

                is UpdateUiState.AwaitingInstallPermission -> {
                    Button(
                        onClick = onRequestInstallPermission,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("grant_install_permission_button")
                    ) {
                        Text("فتح إذن التثبيت")
                    }
                }

                is UpdateUiState.Error -> {
                    Button(
                        onClick = { onStartDownload(info) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("retry_update_button")
                    ) {
                        Text("إعادة المحاولة")
                    }
                }

                is UpdateUiState.Downloading, UpdateUiState.Idle -> Unit
            }
        },
        dismissButton = {
            when {
                state is UpdateUiState.AwaitingInstallPermission -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onRetryInstall,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("retry_install_button")
                        ) {
                            Text("تثبيت الآن")
                        }
                        if (!info.forceUpdate) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("update_later_button")
                            ) {
                                Text("لاحقاً")
                            }
                        }
                    }
                }

                canDismiss -> {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("update_later_button")
                    ) {
                        Text("لاحقاً")
                    }
                }
            }
        }
    )
}

package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SecurityUpdate
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.data.DataFormatter
import com.example.updater.AppUpdateManager
import com.example.updater.UpdateDialogState

@Composable
fun AppUpdateDialog(
    state: UpdateDialogState,
    onStartDownload: () -> Unit,
    onDismiss: () -> Unit
) {
    if (state is UpdateDialogState.Hidden) return

    val context = LocalContext.current
    val info = when (state) {
        is UpdateDialogState.Available -> state.info
        is UpdateDialogState.Downloading -> state.info
        is UpdateDialogState.NeedsInstallPermission -> state.info
        is UpdateDialogState.Error -> state.info
        UpdateDialogState.Hidden -> return
    }

    val isForced = info.forceUpdate || state is UpdateDialogState.Downloading

    AlertDialog(
        onDismissRequest = {
            if (!isForced) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = !isForced,
            dismissOnClickOutside = !isForced
        ),
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        icon = {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.size(54.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state is UpdateDialogState.NeedsInstallPermission) {
                            Icons.Rounded.SecurityUpdate
                        } else {
                            Icons.Rounded.SystemUpdate
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "تحديث جديد متوفر (${info.versionName})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "ما الجديد في الإصدار ${info.versionName}:",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (info.apkSizeMb > 0.0) {
                                Text(
                                    text = DataFormatter.formatMbDouble(info.apkSizeMb),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Text(
                            text = info.releaseNotes,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (info.forceUpdate) {
                            Text(
                                text = "هذا التحديث إلزامي لمواصلة استخدام التطبيق.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                when (state) {
                    is UpdateDialogState.Downloading -> {
                        val progressValue = state.progress
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (progressValue != null) {
                                LinearProgressIndicator(
                                    progress = { progressValue },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(50))
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (state.totalBytes > 0L) {
                                        "${DataFormatter.formatBytes(state.bytesDownloaded)} / ${DataFormatter.formatBytes(state.totalBytes)}"
                                    } else {
                                        "تم تنزيل ${DataFormatter.formatBytes(state.bytesDownloaded)}"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (progressValue != null) {
                                    Text(
                                        text = "${(progressValue * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    is UpdateDialogState.NeedsInstallPermission -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "تم تنزيل التحديث بنجاح! يرجى تفعيل خيار \"السماح من هذا المصدر\" لتثبيت الإصدار الجديد من جيجاتك.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    is UpdateDialogState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateDialogState.Available -> {
                    Button(
                        onClick = onStartDownload,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("update_now_button")
                    ) {
                        Text("تحديث الآن", fontWeight = FontWeight.Bold)
                    }
                }

                is UpdateDialogState.Error -> {
                    Button(
                        onClick = onStartDownload,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("retry_update_button")
                    ) {
                        Text("إعادة المحاولة", fontWeight = FontWeight.Bold)
                    }
                }

                is UpdateDialogState.NeedsInstallPermission -> {
                    Button(
                        onClick = {
                            if (AppUpdateManager.canInstallPackages(context)) {
                                AppUpdateManager.launchApkInstaller(context, state.apkFile)
                            } else {
                                context.startActivity(
                                    AppUpdateManager.createUnknownSourcesSettingsIntent(context)
                                )
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("grant_install_permission_button")
                    ) {
                        Text("السماح بالتثبيت", fontWeight = FontWeight.Bold)
                    }
                }

                is UpdateDialogState.Downloading -> {
                    Spacer(modifier = Modifier.size(1.dp))
                }

                UpdateDialogState.Hidden -> Unit
            }
        },
        dismissButton = {
            if (!isForced) {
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
    )
}

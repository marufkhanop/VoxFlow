package com.example.feature.permissions

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.design.BadgeTone
import com.example.core.design.SectionHeader
import com.example.core.design.StatusBadge
import com.example.core.design.VoxCard
import com.example.core.permissions.PermissionController
import com.example.core.permissions.PermissionSnapshot
import com.example.ui.theme.VoxTheme

@Composable
fun PermissionsScreen(
    permissions: PermissionSnapshot,
    onRefreshPermissions: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var showAccessibilityNotice by remember { mutableStateOf(false) }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { onRefreshPermissions() }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { onRefreshPermissions() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("permissions_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = "Permissions & Setup",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Enable only what your workflow needs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Progress Overview
        item {
            VoxCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Setup Progress",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    StatusBadge(
                        label = "${permissions.coreGrantedCount}/${permissions.coreTotalCount} Enabled",
                        tone = if (permissions.coreGrantedCount == permissions.coreTotalCount) {
                            BadgeTone.SUCCESS
                        } else {
                            BadgeTone.ACCENT
                        },
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { permissions.coreGrantedCount.toFloat() / permissions.coreTotalCount.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                )
            }
        }

        item { SectionHeader(title = "Core permissions") }

        item {
            PermissionRowCard(
                icon = Icons.Rounded.Mic,
                title = "Microphone",
                explanation = "Records 16 kHz audio locally after you tap the bubble",
                granted = permissions.microphoneGranted,
                buttonLabel = if (permissions.microphoneGranted) "Manage" else "Allow Microphone",
                testTag = "perm_microphone_button",
                onAction = {
                    if (permissions.microphoneGranted) {
                        context.startActivity(PermissionController.buildAppDetailsIntent(context))
                    } else {
                        micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
            )
        }

        item {
            PermissionRowCard(
                icon = Icons.Rounded.Layers,
                title = "Display over other apps",
                explanation = "Shows the floating bubble above other apps",
                granted = permissions.overlayGranted,
                buttonLabel = if (permissions.overlayGranted) "Manage" else "Open Settings",
                testTag = "perm_overlay_button",
                onAction = {
                    context.startActivity(PermissionController.buildOverlaySettingsIntent(context))
                },
            )
        }

        item {
            PermissionRowCard(
                icon = Icons.Rounded.Notifications,
                title = "Notifications",
                explanation = "Keeps Show Bubble and Stop controls accessible",
                granted = permissions.notificationsGranted,
                buttonLabel = if (permissions.notificationsGranted) "Manage" else "Allow Notifications",
                testTag = "perm_notifications_button",
                onAction = {
                    if (!permissions.notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        context.startActivity(PermissionController.buildAppNotificationSettingsIntent(context))
                    }
                },
            )
        }

        item {
            PermissionRowCard(
                icon = Icons.Rounded.AccessibilityNew,
                title = "Accessibility insertion",
                explanation = "Optional — required for Direct Insertion mode only",
                granted = permissions.accessibilityEnabled,
                buttonLabel = if (permissions.accessibilityEnabled) "Manage" else "Setup Steps",
                testTag = "perm_accessibility_button",
                onAction = { showAccessibilityNotice = true },
            )
        }

        if (!permissions.accessibilityEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                VoxCard {
                    Text(
                        text = "Android 13+ Restricted Settings (Sideloaded APKs)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "1. Tap \"Open App Info\" below.\n2. Tap the ⋮ More menu (top-right) and choose \"Allow restricted settings\".\n3. Return here and tap \"Open Accessibility Settings\", then enable \"VoxFlow Text Insertion\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { context.startActivity(PermissionController.buildAppDetailsIntent(context)) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("perm_open_app_info_button"),
                        ) {
                            Text("Open App Info")
                        }
                        Button(
                            onClick = { context.startActivity(PermissionController.buildAccessibilitySettingsIntent()) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("perm_open_accessibility_button"),
                        ) {
                            Text("Accessibility")
                        }
                    }
                }
            }
        }

        item { SectionHeader(title = "Battery") }

        item {
            VoxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryChargingFull,
                        contentDescription = null,
                        tint = if (permissions.batteryUnrestricted) {
                            VoxTheme.semantic.success
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (permissions.isXiaomiDevice) {
                                "Battery & HyperOS / MIUI"
                            } else {
                                "Battery Optimization"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (permissions.isXiaomiDevice) {
                                "VoxFlow runs zero polling while idle. If HyperOS closes the floating bubble unexpectedly, allow Autostart or choose No Restrictions for VoxFlow."
                            } else {
                                "Usually unnecessary because VoxFlow stops idle work. Adjust only if your device kills the active notification prematurely."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { context.startActivity(PermissionController.buildBatterySettingsIntent(context)) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("Open Battery Settings")
                }
            }
        }
    }

    if (showAccessibilityNotice) {
        AlertDialog(
            onDismissRequest = { showAccessibilityNotice = false },
            title = { Text("Enable Text Insertion") },
            text = {
                Text(
                    "If \"VoxFlow Text Insertion\" looks greyed out in Android Settings (common for sideloaded APKs on Android 13+), open App Info first, tap ⋮ More → Allow restricted settings, and then return to Accessibility Settings.\n\nVoxFlow only reads the focused editable field when you confirm dictation and never monitors passwords.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAccessibilityNotice = false
                        context.startActivity(PermissionController.buildAccessibilitySettingsIntent())
                    },
                ) {
                    Text("Accessibility Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showAccessibilityNotice = false
                        context.startActivity(PermissionController.buildAppDetailsIntent(context))
                    },
                ) {
                    Text("Open App Info")
                }
            },
        )
    }
}

@Composable
private fun PermissionRowCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    explanation: String,
    granted: Boolean,
    buttonLabel: String,
    testTag: String,
    onAction: () -> Unit,
) {
    VoxCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) VoxTheme.semantic.success else MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusBadge(
                        label = if (granted) "Enabled" else "Not enabled",
                        tone = if (granted) BadgeTone.SUCCESS else BadgeTone.WARNING,
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = explanation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (granted) {
                    OutlinedButton(
                        onClick = onAction,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag(testTag),
                    ) {
                        Text(buttonLabel)
                    }
                } else {
                    Button(
                        onClick = onAction,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag(testTag),
                    ) {
                        Text(buttonLabel)
                    }
                }
            }
        }
    }
}

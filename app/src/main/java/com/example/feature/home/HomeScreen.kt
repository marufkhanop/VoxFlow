package com.example.feature.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.design.BadgeTone
import com.example.core.design.MetricPair
import com.example.core.design.SectionHeader
import com.example.core.design.StatusBadge
import com.example.core.design.VoxCard
import com.example.core.design.VoxDivider
import com.example.core.design.pressScale
import com.example.core.permissions.PermissionSnapshot
import com.example.core.speech.EngineStatus
import com.example.core.storage.ModelFileType
import com.example.core.storage.ModelRecordEntity
import com.example.service.assistant.AssistantPhase
import com.example.service.assistant.AssistantSnapshot
import com.example.ui.theme.VoxTheme

@Composable
fun HomeScreen(
    assistantState: AssistantSnapshot,
    engineStatus: EngineStatus,
    permissions: PermissionSnapshot,
    models: List<ModelRecordEntity>,
    onStartFloatingAssistant: () -> Unit,
    onActivateNotificationOnly: () -> Unit,
    onShowBubble: () -> Unit,
    onStopAssistant: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
    onSelectLanguage: (String) -> Unit,
) {
    val activeSpeechModel = models.firstOrNull {
        it.parsedType == ModelFileType.SPEECH_MODEL && it.isActive
    }
    val activeVadModel = models.firstOrNull {
        it.parsedType == ModelFileType.VAD_MODEL && it.isActive
    }

    val statusBadge = when (assistantState.phase) {
        AssistantPhase.STOPPED -> "Stopped" to BadgeTone.NEUTRAL
        AssistantPhase.ACTIVE_HIDDEN -> "Hidden" to BadgeTone.WARNING
        AssistantPhase.ACTIVE_IDLE -> "Active" to BadgeTone.SUCCESS
        AssistantPhase.RECORDING -> "Recording" to BadgeTone.DANGER
        AssistantPhase.PROCESSING -> "Transcribing" to BadgeTone.ACCENT
        AssistantPhase.TRANSCRIPT_BOX -> "Transcript Open" to BadgeTone.ACCENT
        AssistantPhase.ERROR -> "Attention" to BadgeTone.WARNING
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Brand Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_voxflow_glyph),
                        contentDescription = "VoxFlow icon",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "VoxFlow",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Offline floating voice-to-text",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                StatusBadge(
                    label = statusBadge.first,
                    tone = statusBadge.second,
                    showDot = true,
                )
            }
        }

        // Primary Assistant Control Card
        item {
            VoxCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (assistantState.isRunning) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (assistantState.phase == AssistantPhase.RECORDING) {
                                Icons.Rounded.GraphicEq
                            } else {
                                Icons.Rounded.Mic
                            },
                            contentDescription = null,
                            tint = if (assistantState.isRunning) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when (assistantState.phase) {
                                AssistantPhase.STOPPED -> "Assistant is off"
                                AssistantPhase.ACTIVE_HIDDEN -> "Ready in notifications"
                                AssistantPhase.ACTIVE_IDLE -> "Floating bubble is active"
                                AssistantPhase.RECORDING -> "Capturing 16 kHz audio"
                                AssistantPhase.PROCESSING -> "Running TinyASR offline"
                                AssistantPhase.TRANSCRIPT_BOX -> "Showing transcript box"
                                AssistantPhase.ERROR -> "Action required"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = assistantState.lastError
                                ?: assistantState.lastStatusMessage
                                ?: "Works beside your keyboard with no background recording",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (assistantState.lastError != null) {
                                VoxTheme.semantic.warning
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                when (assistantState.phase) {
                    AssistantPhase.STOPPED -> {
                        val startInteraction = remember { MutableInteractionSource() }
                        Button(
                            onClick = onStartFloatingAssistant,
                            interactionSource = startInteraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .pressScale(startInteraction)
                                .testTag("start_floating_assistant_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Start Floating Assistant",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        val notifInteraction = remember { MutableInteractionSource() }
                        OutlinedButton(
                            onClick = onActivateNotificationOnly,
                            interactionSource = notifInteraction,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .pressScale(notifInteraction)
                                .testTag("start_notification_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Ready via Notification Only",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }

                    AssistantPhase.ACTIVE_HIDDEN -> {
                        Button(
                            onClick = onShowBubble,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("show_bubble_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Show Floating Bubble")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onStopAssistant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("stop_assistant_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = VoxTheme.semantic.danger,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Stop Assistant")
                        }
                    }

                    else -> {
                        OutlinedButton(
                            onClick = onStopAssistant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("stop_assistant_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = VoxTheme.semantic.danger,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Stop Assistant")
                        }
                    }
                }
            }
        }

        // Honest Native Engine Readiness Notice (if libtinyasr_jni.so is not yet packaged)
        if (engineStatus is EngineStatus.NativeLibraryMissing) {
            item {
                VoxCard {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = VoxTheme.semantic.warning,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "TinyASR native library unavailable for this ABI",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "VoxFlow bundles the real ARM64 TinyASR engine (lib/arm64-v8a/libtinyasr_jni.so). This device/emulator ABI cannot load arm64-v8a binaries.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Active Model & Readiness Summary
        item {
            SectionHeader(title = "Speech engine")
            VoxCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = activeSpeechModel?.displayName ?: "No model imported",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    val (label, tone) = when {
                        engineStatus is EngineStatus.Ready -> "Loaded" to BadgeTone.SUCCESS
                        engineStatus is EngineStatus.NativeLibraryMissing -> "Engine missing" to BadgeTone.WARNING
                        activeSpeechModel != null -> "Not loaded" to BadgeTone.ACCENT
                        else -> "Missing" to BadgeTone.NEUTRAL
                    }
                    StatusBadge(label = label, tone = tone)
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    val activeLangLabel = when (engineStatus) {
                        is EngineStatus.Ready -> engineStatus.selectedLanguage.ifBlank { engineStatus.language }
                        else -> activeSpeechModel?.language ?: "—"
                    }
                    MetricPair(
                        label = "Language",
                        value = activeLangLabel,
                        modifier = Modifier.weight(1f),
                    )
                    MetricPair(
                        label = "Silero VAD",
                        value = if (activeVadModel != null) "Installed" else "Missing",
                        valueColor = if (activeVadModel != null) {
                            VoxTheme.semantic.success
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (engineStatus is EngineStatus.Ready && engineStatus.availableLanguages.size > 1) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        engineStatus.availableLanguages.forEach { code ->
                            FilterChip(
                                selected = engineStatus.selectedLanguage.equals(code, ignoreCase = true),
                                onClick = { onSelectLanguage(code) },
                                label = { Text(code) },
                            )
                        }
                    }
                }
            }
        }

        // Permission Setup Progress
        item {
            SectionHeader(title = "Setup")
            VoxCard(contentPadding = false) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenPermissions)
                        .testTag("home_permissions_card")
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (permissions.coreGrantedCount == permissions.coreTotalCount) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.Security
                        },
                        contentDescription = null,
                        tint = if (permissions.coreGrantedCount == permissions.coreTotalCount) {
                            VoxTheme.semantic.success
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Permissions & Setup",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${permissions.coreGrantedCount} of ${permissions.coreTotalCount} core permissions enabled",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Open Permissions & Setup",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VoxDivider()
                QuickNavRow(
                    icon = Icons.Rounded.Memory,
                    title = "Models & Dependencies",
                    subtitle = "${models.size} local file(s)",
                    testTag = "home_models_row",
                    onClick = onOpenModels,
                )
                VoxDivider()
                QuickNavRow(
                    icon = Icons.Rounded.Settings,
                    title = "Settings",
                    subtitle = "Overlay, feedback, diagnostics & about",
                    testTag = "home_settings_row",
                    onClick = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun QuickNavRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

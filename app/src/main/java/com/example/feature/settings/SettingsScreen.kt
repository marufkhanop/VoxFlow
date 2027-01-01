package com.example.feature.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.design.BadgeTone
import com.example.core.design.SectionHeader
import com.example.core.design.StatusBadge
import com.example.core.design.VoxCard
import com.example.core.design.VoxDivider
import com.example.core.design.VoxSwitch
import com.example.core.speech.EngineStatus
import com.example.core.speech.TinyAsrNativeBridge
import com.example.core.storage.AnimationIntensity
import com.example.core.storage.TranscriptionMode
import com.example.core.storage.VoxFlowSettings
import com.example.ui.theme.ThemeMode
import kotlin.math.roundToInt

private const val GITHUB_PROFILE_URL = "https://github.com/marufkhanop"
private const val GITHUB_REPO_URL = "https://github.com/marufkhanop/VoxFlow"

@Composable
fun SettingsScreen(
    settings: VoxFlowSettings,
    engineStatus: EngineStatus,
    onThemeChange: (ThemeMode) -> Unit,
    onTranscriptionModeChange: (TranscriptionMode) -> Unit,
    onBubbleSizeChange: (Float) -> Unit,
    onResetBubblePosition: () -> Unit,
    onAnimationIntensityChange: (AnimationIntensity) -> Unit,
    onWaveformSensitivityChange: (Float) -> Unit,
    onHapticChange: (Boolean) -> Unit,
    onAudioFeedbackChange: (Boolean) -> Unit,
    onSaveHistoryChange: (Boolean) -> Unit,
    onClipboardFallbackChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Overlay, feedback, diagnostics, and project info",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Transcription mode
        item {
            SectionHeader(title = "Transcription mode")
            VoxCard {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    TranscriptionMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = settings.transcriptionMode == mode,
                            onClick = { onTranscriptionModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = TranscriptionMode.entries.size,
                            ),
                            modifier = Modifier.testTag("mode_segment_${mode.name.lowercase()}"),
                        ) {
                            Text(mode.label, maxLines = 1)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (settings.transcriptionMode == TranscriptionMode.DIRECT_INSERTION) {
                        "Inserts text into the focused field using Accessibility"
                    } else {
                        "Shows selectable text in a draggable floating box"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Appearance
        item {
            SectionHeader(title = "Appearance")
            VoxCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}"),
                        )
                    }
                }
            }
        }

        // Floating overlay
        item {
            SectionHeader(title = "Floating overlay")
            VoxCard(contentPadding = false) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Bubble size", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${settings.bubbleSizeDp.roundToInt()} dp",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Slider(
                        value = settings.bubbleSizeDp,
                        onValueChange = onBubbleSizeChange,
                        valueRange = 44f..68f,
                    )
                }
                VoxDivider()
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Waveform sensitivity", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${"%.1f".format(settings.waveformSensitivity)}x",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Slider(
                        value = settings.waveformSensitivity,
                        onValueChange = onWaveformSensitivityChange,
                        valueRange = 0.6f..2.4f,
                    )
                }
                VoxDivider()
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Animation speed", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AnimationIntensity.entries.forEach { intensity ->
                            FilterChip(
                                selected = settings.animationIntensity == intensity,
                                onClick = { onAnimationIntensityChange(intensity) },
                                label = { Text(intensity.label) },
                            )
                        }
                    }
                }
                VoxDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Saved position", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (settings.bubbleX < 0) {
                                "Default placement"
                            } else {
                                "${settings.bubbleX}, ${settings.bubbleY}"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    OutlinedButton(
                        onClick = onResetBubblePosition,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reset_bubble_position_button"),
                    ) {
                        Text("Reset")
                    }
                }
            }
        }

        // Feedback & storage
        item {
            SectionHeader(title = "Feedback and storage")
            VoxCard(contentPadding = false) {
                ToggleRow(
                    title = "Haptic feedback",
                    subtitle = "Tactile tick on start, cancel, and confirm",
                    checked = settings.hapticFeedbackEnabled,
                    onCheckedChange = onHapticChange,
                    testTag = "toggle_haptics",
                )
                VoxDivider()
                ToggleRow(
                    title = "Audio feedback",
                    subtitle = "Optional chime cue setting",
                    checked = settings.audioFeedbackEnabled,
                    onCheckedChange = onAudioFeedbackChange,
                    testTag = "toggle_audio_feedback",
                )
                VoxDivider()
                ToggleRow(
                    title = "Clipboard fallback",
                    subtitle = "Copy text when Accessibility insertion is unavailable",
                    checked = settings.clipboardFallbackEnabled,
                    onCheckedChange = onClipboardFallbackChange,
                    testTag = "toggle_clipboard_fallback",
                )
                VoxDivider()
                ToggleRow(
                    title = "Save local history",
                    subtitle = "Keep transcripts on this device",
                    checked = settings.saveHistoryEnabled,
                    onCheckedChange = onSaveHistoryChange,
                    testTag = "toggle_save_history",
                )
            }
        }

        // Privacy
        item {
            SectionHeader(title = "Privacy")
            VoxCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Offline only", style = MaterialTheme.typography.titleSmall)
                    StatusBadge(label = "No internet perm", tone = BadgeTone.SUCCESS)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "VoxFlow declares no internet permission, uses no cloud APIs, and clears audio buffers after transcription or cancellation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Diagnostics & licenses
        item {
            SectionHeader(title = "Diagnostics")
            VoxCard {
                DiagLine("Native library", if (TinyAsrNativeBridge.isNativeLibraryLoaded) "Loaded" else "Missing", mono = true)
                DiagLine("Engine state", engineStatus::class.simpleName ?: "Unknown", mono = true)
                DiagLine("Audio format", "16 kHz mono PCM", mono = true)
                DiagLine("Device ABIs", Build.SUPPORTED_ABIS.joinToString(", "), mono = true)
                DiagLine("Android API", "${Build.VERSION.SDK_INT}", mono = true)
                if (TinyAsrNativeBridge.loadError != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = TinyAsrNativeBridge.loadError,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Speech engine uses upstream dkaraush/tinyasr v10 (ARM64, Apache-2.0) supporting TZF1–TZF7, Zipformer, Zapformer, and Silero VAD v5/v6. See LICENSE_NOTICES.md.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // About & Developer
        item {
            SectionHeader(title = "About")
            VoxCard(contentPadding = false) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "VoxFlow",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Developed by Maruf Khan",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "GitHub @marufkhanop",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VoxDivider()
                ExternalLinkRow(
                    title = "GitHub Profile",
                    subtitle = "github.com/marufkhanop",
                    testTag = "dev_link_profile",
                    onClick = { openExternalUrl(context, GITHUB_PROFILE_URL) },
                )
                VoxDivider()
                ExternalLinkRow(
                    title = "Source Code",
                    subtitle = "github.com/marufkhanop/VoxFlow",
                    testTag = "dev_link_source",
                    onClick = { openExternalUrl(context, GITHUB_REPO_URL) },
                )
                VoxDivider()
                ExternalLinkRow(
                    title = "Updates",
                    subtitle = "github.com/marufkhanop/VoxFlow",
                    testTag = "dev_link_updates",
                    onClick = { openExternalUrl(context, GITHUB_REPO_URL) },
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(12.dp))
        VoxSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun ExternalLinkRow(
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_github),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun DiagLine(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            fontFamily = if (mono) FontFamily.Monospace else null,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

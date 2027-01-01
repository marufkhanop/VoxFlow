package com.example.feature.models

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.Formatters
import com.example.core.design.BadgeTone
import com.example.core.design.SectionHeader
import com.example.core.design.StatusBadge
import com.example.core.design.VoxCard
import com.example.core.design.pressScale
import com.example.core.speech.EngineStatus
import com.example.core.storage.CompatibilityStatus
import com.example.core.storage.ModelFileType
import com.example.core.storage.ModelRecordEntity
import com.example.ui.theme.VoxTheme

@Composable
fun ModelsScreen(
    models: List<ModelRecordEntity>,
    engineStatus: EngineStatus,
    isImporting: Boolean,
    onImportFile: (android.net.Uri, ModelFileType?) -> Unit,
    onReplaceFile: (ModelRecordEntity, android.net.Uri) -> Unit,
    onActivate: (ModelRecordEntity) -> Unit,
    onDeactivate: (ModelRecordEntity) -> Unit,
    onDelete: (ModelRecordEntity) -> Unit,
    onSelectLanguage: (String) -> Unit,
) {
    var inspected by remember { mutableStateOf<ModelRecordEntity?>(null) }
    var replaceTarget by remember { mutableStateOf<ModelRecordEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ModelRecordEntity?>(null) }

    val importModelLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportFile(uri, ModelFileType.SPEECH_MODEL)
    }

    val importDepLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportFile(uri, ModelFileType.VAD_MODEL)
    }

    val replaceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val target = replaceTarget
        replaceTarget = null
        if (uri != null && target != null) {
            onReplaceFile(target, uri)
        }
    }

    val speechModels = models.filter { it.parsedType == ModelFileType.SPEECH_MODEL }
    val vadModels = models.filter { it.parsedType == ModelFileType.VAD_MODEL }
    val runtimeDeps = models.filter { it.parsedType == ModelFileType.RUNTIME_DEPENDENCY }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Models",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Local TinyASR packs and Silero VAD ONNX files",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isImporting) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        // Import Action Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val importModelInteraction = remember { MutableInteractionSource() }
                Button(
                    onClick = { importModelLauncher.launch(arrayOf("*/*")) },
                    enabled = !isImporting,
                    interactionSource = importModelInteraction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .pressScale(importModelInteraction)
                        .testTag("import_model_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import .tzf", maxLines = 1)
                }
                val importDepInteraction = remember { MutableInteractionSource() }
                OutlinedButton(
                    onClick = { importDepLauncher.launch(arrayOf("*/*")) },
                    enabled = !isImporting,
                    interactionSource = importDepInteraction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .pressScale(importDepInteraction)
                        .testTag("import_vad_button"),
                ) {
                    Icon(Icons.Rounded.Extension, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import .onnx", maxLines = 1)
                }
            }
        }

        // Speech Models Section
        item {
            SectionHeader(title = "Speech models (.tzf)")
        }
        if (speechModels.isEmpty()) {
            item {
                EmptyModelCard(
                    icon = Icons.Rounded.Memory,
                    title = "No speech model",
                    subtitle = "Import a TinyASR .tzf or .tzf.gz pack",
                    statusLabel = "Missing",
                )
            }
        } else {
            items(speechModels, key = { it.id }) { item ->
                val loadedReady = (engineStatus as? EngineStatus.Ready)?.takeIf {
                    it.loadedModelPath == item.localFilePath
                }
                ModelItemCard(
                    record = item,
                    isLoadedInEngine = loadedReady != null,
                    availableLanguages = loadedReady?.availableLanguages.orEmpty(),
                    selectedLanguage = loadedReady?.selectedLanguage.orEmpty(),
                    onSelectLanguage = onSelectLanguage,
                    onInspect = { inspected = item },
                    onToggleActive = { if (item.isActive) onDeactivate(item) else onActivate(item) },
                    onReplace = {
                        replaceTarget = item
                        replaceLauncher.launch(arrayOf("*/*"))
                    },
                    onDelete = { deleteTarget = item },
                )
            }
        }

        // Silero VAD Section
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(title = "Voice detection (silero_vad.onnx)")
        }
        if (vadModels.isEmpty()) {
            item {
                EmptyModelCard(
                    icon = Icons.Rounded.Extension,
                    title = "Silero VAD missing",
                    subtitle = "Import silero_vad.onnx for speech segmentation",
                    statusLabel = "Missing",
                )
            }
        } else {
            items(vadModels, key = { it.id }) { item ->
                ModelItemCard(
                    record = item,
                    isLoadedInEngine = engineStatus is EngineStatus.Ready &&
                        engineStatus.vadPath == item.localFilePath,
                    onInspect = { inspected = item },
                    onToggleActive = { if (item.isActive) onDeactivate(item) else onActivate(item) },
                    onReplace = {
                        replaceTarget = item
                        replaceLauncher.launch(arrayOf("*/*"))
                    },
                    onDelete = { deleteTarget = item },
                )
            }
        }

        // Runtime Dependencies Section
        item {
            Spacer(modifier = Modifier.height(4.dp))
            SectionHeader(title = "Runtime dependencies")
        }
        if (runtimeDeps.isEmpty()) {
            item {
                VoxCard {
                    Text(
                        text = "No optional dependencies imported",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(runtimeDeps, key = { it.id }) { item ->
                ModelItemCard(
                    record = item,
                    isLoadedInEngine = false,
                    onInspect = { inspected = item },
                    onToggleActive = { if (item.isActive) onDeactivate(item) else onActivate(item) },
                    onReplace = {
                        replaceTarget = item
                        replaceLauncher.launch(arrayOf("*/*"))
                    },
                    onDelete = { deleteTarget = item },
                )
            }
        }
    }

    // Inspect Metadata Dialog
    inspected?.let { record ->
        AlertDialog(
            onDismissRequest = { inspected = null },
            title = { Text(record.displayName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InspectLine("Filename", record.fileName)
                    InspectLine("Type", record.parsedType.displayName)
                    InspectLine("Language", record.language)
                    InspectLine("Format", record.formatVersion)
                    InspectLine("Size", Formatters.formatBytes(record.sizeBytes))
                    InspectLine("Imported", Formatters.formatDate(record.importDateMs))
                    InspectLine("Status", record.parsedCompatibility.displayName)
                    InspectLine("SHA-256", Formatters.shortChecksum(record.sha256Checksum), mono = true)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = record.validationDetails,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { inspected = null }) { Text("Done") }
            },
        )
    }

    // Confirm Delete Dialog
    deleteTarget?.let { record ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${record.fileName}?") },
            text = {
                Text("This permanently removes the local copy stored inside VoxFlow. Your original file outside the app is untouched.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(record)
                        deleteTarget = null
                    },
                ) {
                    Text("Delete", color = VoxTheme.semantic.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun ModelItemCard(
    record: ModelRecordEntity,
    isLoadedInEngine: Boolean,
    availableLanguages: List<String> = emptyList(),
    selectedLanguage: String = "",
    onSelectLanguage: (String) -> Unit = {},
    onInspect: () -> Unit,
    onToggleActive: () -> Unit,
    onReplace: () -> Unit,
    onDelete: () -> Unit,
) {
    val compatTone = when (record.parsedCompatibility) {
        CompatibilityStatus.COMPATIBLE -> BadgeTone.SUCCESS
        CompatibilityStatus.WARNING -> BadgeTone.WARNING
        CompatibilityStatus.INCOMPATIBLE -> BadgeTone.DANGER
    }

    VoxCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onInspect),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (record.parsedType == ModelFileType.SPEECH_MODEL) {
                    Icons.Rounded.Memory
                } else {
                    Icons.Rounded.Description
                },
                contentDescription = null,
                tint = if (record.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${Formatters.formatBytes(record.sizeBytes)} · ${record.language} · ${record.formatVersion}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusBadge(
                label = when {
                    isLoadedInEngine -> "Loaded"
                    record.isActive -> "Active · Not Loaded"
                    else -> "Installed"
                },
                tone = when {
                    isLoadedInEngine -> BadgeTone.SUCCESS
                    record.isActive -> BadgeTone.ACCENT
                    else -> BadgeTone.NEUTRAL
                },
            )
            StatusBadge(
                label = record.parsedCompatibility.displayName,
                tone = compatTone,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        if (availableLanguages.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                availableLanguages.forEach { code ->
                    FilterChip(
                        selected = selectedLanguage.equals(code, ignoreCase = true),
                        onClick = { onSelectLanguage(code) },
                        label = { Text(code) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            OutlinedButton(
                onClick = onToggleActive,
                enabled = record.parsedCompatibility != CompatibilityStatus.INCOMPATIBLE || record.isActive,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.height(48.dp),
            ) {
                Text(if (record.isActive) "Deactivate" else "Activate")
            }
            Row {
                IconButton(onClick = onReplace) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = "Replace file",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete file",
                        tint = VoxTheme.semantic.danger,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyModelCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    statusLabel: String,
) {
    VoxCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    )
                    StatusBadge(label = statusLabel, tone = BadgeTone.WARNING)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun InspectLine(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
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
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) FontFamily.Monospace else null,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.feature.VoxFlowViewModel
import com.example.feature.history.HistoryScreen
import com.example.feature.home.HomeScreen
import com.example.feature.models.ModelsScreen
import com.example.feature.permissions.PermissionsScreen
import com.example.feature.settings.SettingsScreen
import com.example.ui.theme.VoxFlowTheme
import kotlinx.coroutines.launch

enum class VoxDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home),
    MODELS("Models", Icons.Rounded.Memory, Icons.Outlined.Memory),
    HISTORY("History", Icons.Rounded.History, Icons.Outlined.History),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings),
}

private val NavEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

private data class NavKey(
    val tab: VoxDestination,
    val showPermissions: Boolean,
)

class MainActivity : ComponentActivity() {
    private val viewModel: VoxFlowViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            VoxFlowTheme(themeMode = settings.themeMode) {
                VoxFlowApp(
                    viewModel = viewModel,
                    onMoveToBackground = { moveTaskToBack(true) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }
}

@Composable
private fun VoxFlowApp(
    viewModel: VoxFlowViewModel,
    onMoveToBackground: () -> Unit,
) {
    var currentTab by rememberSaveable { mutableStateOf(VoxDestination.HOME) }
    var showPermissions by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
    val engineStatus by viewModel.engineStatus.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val transcriptions by viewModel.transcriptions.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && !showPermissions) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        VoxDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail && !showPermissions) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        VoxDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label,
                                    )
                                },
                                label = { Text(dest.label) },
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 680.dp),
                    ) {
                        AnimatedContent(
                            targetState = NavKey(currentTab, showPermissions),
                            transitionSpec = {
                                val fadeSpec = tween<Float>(durationMillis = 190, easing = NavEase)
                                val slideSpec = tween<IntOffset>(durationMillis = 220, easing = NavEase)
                                when {
                                    targetState.showPermissions && !initialState.showPermissions -> {
                                        (slideInHorizontally(slideSpec) { it / 6 } + fadeIn(fadeSpec)) togetherWith
                                            (slideOutHorizontally(slideSpec) { -it / 10 } + fadeOut(fadeSpec))
                                    }
                                    !targetState.showPermissions && initialState.showPermissions -> {
                                        (slideInHorizontally(slideSpec) { -it / 10 } + fadeIn(fadeSpec)) togetherWith
                                            (slideOutHorizontally(slideSpec) { it / 6 } + fadeOut(fadeSpec))
                                    }
                                    targetState.tab.ordinal > initialState.tab.ordinal -> {
                                        (slideInHorizontally(slideSpec) { it / 14 } + fadeIn(fadeSpec)) togetherWith
                                            (slideOutHorizontally(slideSpec) { -it / 14 } + fadeOut(fadeSpec))
                                    }
                                    else -> {
                                        (slideInHorizontally(slideSpec) { -it / 14 } + fadeIn(fadeSpec)) togetherWith
                                            (slideOutHorizontally(slideSpec) { it / 14 } + fadeOut(fadeSpec))
                                    }
                                }
                            },
                            label = "vox_nav_transition",
                        ) { nav ->
                            if (nav.showPermissions) {
                                PermissionsScreen(
                                    permissions = permissions,
                                    onRefreshPermissions = viewModel::refreshPermissions,
                                    onBack = { showPermissions = false },
                                )
                            } else {
                                when (nav.tab) {
                                    VoxDestination.HOME -> HomeScreen(
                                        assistantState = assistantState,
                                        engineStatus = engineStatus,
                                        permissions = permissions,
                                        models = models,
                                        onStartFloatingAssistant = {
                                            viewModel.startFloatingAssistant(onMoveToBackground)
                                        },
                                        onActivateNotificationOnly = viewModel::activateNotificationOnly,
                                        onShowBubble = viewModel::showBubble,
                                        onStopAssistant = viewModel::stopAssistant,
                                        onOpenPermissions = { showPermissions = true },
                                        onOpenModels = { currentTab = VoxDestination.MODELS },
                                        onOpenSettings = { currentTab = VoxDestination.SETTINGS },
                                        onSelectLanguage = viewModel::selectModelLanguage,
                                    )

                                    VoxDestination.MODELS -> ModelsScreen(
                                        models = models,
                                        engineStatus = engineStatus,
                                        isImporting = isImporting,
                                        onImportFile = viewModel::importFile,
                                        onReplaceFile = viewModel::replaceModelFile,
                                        onActivate = viewModel::activateModel,
                                        onDeactivate = viewModel::deactivateModel,
                                        onDelete = viewModel::deleteModel,
                                        onSelectLanguage = viewModel::selectModelLanguage,
                                    )

                                    VoxDestination.HISTORY -> HistoryScreen(
                                        items = transcriptions,
                                        searchQuery = searchQuery,
                                        saveHistoryEnabled = settings.saveHistoryEnabled,
                                        onSearchChange = viewModel::updateSearchQuery,
                                        onDeleteItem = viewModel::deleteTranscription,
                                        onClearAll = viewModel::clearAllHistory,
                                        onCopiedMessage = { msg ->
                                            uiScope.launch { snackbarHostState.showSnackbar(msg) }
                                        },
                                    )

                                    VoxDestination.SETTINGS -> SettingsScreen(
                                        settings = settings,
                                        engineStatus = engineStatus,
                                        onThemeChange = viewModel::setThemeMode,
                                        onTranscriptionModeChange = viewModel::setTranscriptionMode,
                                        onBubbleSizeChange = viewModel::setBubbleSizeDp,
                                        onResetBubblePosition = viewModel::resetBubblePosition,
                                        onAnimationIntensityChange = viewModel::setAnimationIntensity,
                                        onWaveformSensitivityChange = viewModel::setWaveformSensitivity,
                                        onHapticChange = viewModel::setHapticFeedback,
                                        onAudioFeedbackChange = viewModel::setAudioFeedback,
                                        onSaveHistoryChange = viewModel::setSaveHistory,
                                        onClipboardFallbackChange = viewModel::setClipboardFallback,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

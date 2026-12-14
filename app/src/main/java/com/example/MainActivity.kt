package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainViewModel
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.StudyHubScreen
import com.example.ui.theme.MyApplicationTheme

enum class AppTab(val label: String, val icon: ImageVector, val testTag: String) {
    DASHBOARD("Server", Icons.Rounded.Dashboard, "tab_dashboard"),
    STUDY("Study Hub", Icons.Rounded.AutoStories, "tab_study"),
    FILES("Files", Icons.Rounded.Folder, "tab_files"),
    LOGS("Logs", Icons.Rounded.Terminal, "tab_logs"),
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                StudyMcpApp(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshWorkspace()
    }
}

@Composable
private fun StudyMcpApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val state by viewModel.serverState.collectAsStateWithLifecycle()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val currentFolder by viewModel.currentFolder.collectAsStateWithLifecycle()
    val folderChildCounts by viewModel.folderChildCounts.collectAsStateWithLifecycle()
    val fileClipboard by viewModel.fileClipboard.collectAsStateWithLifecycle()
    val cloudflaredBundled by viewModel.cloudflaredBundled.collectAsStateWithLifecycle()
    var activeTab by remember { mutableStateOf(AppTab.DASHBOARD) }
    var previousTab by remember { mutableStateOf(AppTab.DASHBOARD) }
    var selectedStudyFile by remember { mutableStateOf<String?>(null) }

    val isStudyFullscreen = activeTab == AppTab.STUDY

    // Toggle immersive fullscreen when entering/leaving Study Hub
    DisposableEffect(isStudyFullscreen) {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isStudyFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            val w = (context as? Activity)?.window
            if (w != null) {
                WindowCompat.getInsetsController(w, w.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (isStudyFullscreen) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
        bottomBar = {
            if (!isStudyFullscreen) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    windowInsets = WindowInsets.navigationBars,
                ) {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = activeTab == tab,
                            onClick = {
                                if (tab == AppTab.STUDY && activeTab != AppTab.STUDY) {
                                    previousTab = activeTab
                                }
                                activeTab = tab
                                if (tab == AppTab.FILES || tab == AppTab.STUDY) {
                                    viewModel.refreshWorkspace()
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag(tab.testTag),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (activeTab) {
                AppTab.DASHBOARD -> DashboardScreen(
                    state = state,
                    config = config,
                    cloudflaredBundled = cloudflaredBundled,
                    clientConfigJson = viewModel.buildMcpClientConfigJson(),
                    onToggleServer = viewModel::toggleServer,
                    onSetAuthRequired = viewModel::setAuthRequired,
                    onSetShellEnabled = viewModel::setShellEnabled,
                    onSetTunnelEnabled = viewModel::setTunnelEnabled,
                    onRestartTunnel = viewModel::restartTunnel,
                    onSavePort = viewModel::setPort,
                    onRegenerateToken = viewModel::regenerateToken,
                    onCopy = viewModel::copyToClipboard,
                )
                AppTab.STUDY -> StudyHubScreen(
                    workspaceManager = viewModel.workspaceManager,
                    initialFilePath = selectedStudyFile,
                    onExit = { activeTab = previousTab },
                )
                AppTab.FILES -> FilesScreen(
                    workspacePath = state.workspacePath,
                    currentFolder = currentFolder,
                    hasAllFilesAccess = state.hasAllFilesAccess,
                    files = files,
                    folderChildCounts = folderChildCounts,
                    clipboard = fileClipboard,
                    onRefresh = viewModel::refreshWorkspace,
                    onNavigateFolder = viewModel::navigateToFolder,
                    onNavigateUp = viewModel::navigateUpFolder,
                    onOpenFile = { path ->
                        previousTab = AppTab.FILES
                        selectedStudyFile = path
                        activeTab = AppTab.STUDY
                    },
                    onCreateNote = viewModel::createNewNote,
                    onCreateFolder = viewModel::createNewFolder,
                    onRenameItem = viewModel::renameItem,
                    onCopyItem = { viewModel.copyToFileClipboard(it, com.example.ui.FileClipboardOp.COPY) },
                    onCutItem = { viewModel.copyToFileClipboard(it, com.example.ui.FileClipboardOp.CUT) },
                    onPasteHere = viewModel::pasteClipboardHere,
                    onClearClipboard = viewModel::clearFileClipboard,
                    onDeleteFile = viewModel::deleteFile,
                )
                AppTab.LOGS -> LogsScreen(
                    logs = state.logs,
                    onClearLogs = viewModel::clearLogs,
                )
            }
        }
    }
}

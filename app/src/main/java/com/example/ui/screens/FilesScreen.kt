package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.WorkspaceFile
import com.example.core.WorkspaceManager
import com.example.ui.FileClipboard
import com.example.ui.FileClipboardOp
import com.example.ui.theme.AmberGlow
import com.example.ui.theme.CoralRed
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.OnAccentDark

@Composable
fun FilesScreen(
    workspacePath: String,
    currentFolder: String,
    hasAllFilesAccess: Boolean,
    files: List<WorkspaceFile>,
    folderChildCounts: Map<String, Int>,
    clipboard: FileClipboard?,
    onRefresh: () -> Unit,
    onNavigateFolder: (String) -> Unit,
    onNavigateUp: () -> Boolean,
    onOpenFile: (String) -> Unit,
    onCreateNote: (String, String) -> Boolean,
    onCreateFolder: (String) -> Boolean,
    onRenameItem: (String, String) -> Boolean,
    onCopyItem: (WorkspaceFile) -> Unit,
    onCutItem: (WorkspaceFile) -> Unit,
    onPasteHere: () -> Unit,
    onClearClipboard: () -> Unit,
    onDeleteFile: (String) -> Unit,
) {
    val context = LocalContext.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<WorkspaceFile?>(null) }
    var deleteTarget by remember { mutableStateOf<WorkspaceFile?>(null) }

    // Pressing Back inside a subfolder navigates up one folder level
    BackHandler(enabled = currentFolder.isNotEmpty()) {
        onNavigateUp()
    }

    val breadcrumbs = remember(currentFolder) {
        if (currentFolder.isEmpty()) {
            emptyList()
        } else {
            val parts = currentFolder.split('/').filter { it.isNotEmpty() }
            parts.mapIndexed { idx, name ->
                name to parts.take(idx + 1).joinToString("/")
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = ElectricCyan,
                contentColor = OnAccentDark,
                modifier = Modifier.testTag("create_note_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create file or folder")
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Clipboard Paste Banner (Copy / Cut)
            if (clipboard != null) {
                Surface(
                    color = ElectricCyan.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (clipboard.operation == FileClipboardOp.CUT) {
                                Icons.Rounded.ContentCut
                            } else {
                                Icons.Rounded.ContentCopy
                            },
                            contentDescription = null,
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${if (clipboard.operation == FileClipboardOp.CUT) "Move" else "Copy"}: ${clipboard.sourceName}",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Button(
                            onClick = onPasteHere,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Paste", fontSize = 12.sp)
                        }
                        IconButton(
                            onClick = onClearClipboard,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header & Interactive Breadcrumb Navigation Card
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    if (currentFolder.isNotEmpty()) {
                                        IconButton(
                                            onClick = { onNavigateUp() },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.ArrowBack,
                                                contentDescription = "Up one folder",
                                                tint = ElectricCyan,
                                            )
                                        }
                                        Spacer(Modifier.width(4.dp))
                                    } else {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = EmeraldMint)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = if (currentFolder.isEmpty()) "StudyMCP" else currentFolder.substringAfterLast('/'),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = onRefresh) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh files", tint = ElectricCyan)
                                }
                            }

                            // Clickable Breadcrumb Trail
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Root",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = if (breadcrumbs.isEmpty()) FontWeight.Bold else FontWeight.Normal,
                                    color = if (breadcrumbs.isEmpty()) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .clickable { onNavigateFolder("") }
                                        .padding(vertical = 4.dp, horizontal = 2.dp),
                                )
                                breadcrumbs.forEachIndexed { idx, (label, path) ->
                                    Text(
                                        text = " › ",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    val isLast = idx == breadcrumbs.lastIndex
                                    Text(
                                        text = label,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = if (isLast) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isLast) ElectricCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clickable { onNavigateFolder(path) }
                                            .padding(vertical = 4.dp, horizontal = 2.dp),
                                    )
                                }
                            }

                            Text(
                                text = workspacePath,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )

                            if (!hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = AmberGlow.copy(alpha = 0.14f),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "Grant All Files Access to use /storage/emulated/0/StudyMCP/ directly.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AmberGlow,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Button(
                                            onClick = {
                                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                                    data = Uri.parse("package:${context.packageName}")
                                                }
                                                context.startActivity(intent)
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                        ) {
                                            Text("Grant Folder Access")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (files.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Rounded.Folder,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (currentFolder.isEmpty()) {
                                    "No files yet. Tap + to create one."
                                } else {
                                    "This folder is empty."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(files, key = { it.relativePath }) { file ->
                        var menuExpanded by remember { mutableStateOf(false) }

                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (file.isDirectory) {
                                        onNavigateFolder(file.relativePath)
                                    } else {
                                        onOpenFile(file.relativePath)
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = when {
                                        file.isDirectory -> Icons.Rounded.Folder
                                        file.extension in listOf("html", "htm", "json") -> Icons.Rounded.Code
                                        else -> Icons.Rounded.Description
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        file.isDirectory -> AmberGlow
                                        file.extension in listOf("html", "htm") -> EmeraldMint
                                        else -> ElectricCyan
                                    },
                                    modifier = Modifier.size(26.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = file.name,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (file.isDirectory) {
                                            val count = folderChildCounts[file.relativePath] ?: 0
                                            "$count item${if (count == 1) "" else "s"} • ${WorkspaceManager.formatDate(file.lastModified)}"
                                        } else {
                                            "${WorkspaceManager.formatSize(file.sizeBytes)} • ${WorkspaceManager.formatDate(file.lastModified)}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box {
                                    IconButton(
                                        onClick = { menuExpanded = true },
                                        modifier = Modifier.size(40.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.MoreVert,
                                            contentDescription = "Actions for ${file.name}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Rename") },
                                            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                                            onClick = {
                                                menuExpanded = false
                                                renameTarget = file
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Copy") },
                                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                                            onClick = {
                                                menuExpanded = false
                                                onCopyItem(file)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Cut / Move") },
                                            leadingIcon = { Icon(Icons.Rounded.ContentCut, contentDescription = null) },
                                            onClick = {
                                                menuExpanded = false
                                                onCutItem(file)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Delete", color = CoralRed) },
                                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = CoralRed) },
                                            onClick = {
                                                menuExpanded = false
                                                deleteTarget = file
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    // Create File or Folder Dialog
    if (showCreateDialog) {
        var createFolderMode by remember { mutableStateOf(false) }
        var name by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("# New Study Note\n\n- Key idea 1\n- Key idea 2\n") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(if (createFolderMode) "New Folder" else "New Study File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !createFolderMode,
                            onClick = { createFolderMode = false },
                            label = { Text("File") },
                            leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        )
                        FilterChip(
                            selected = createFolderMode,
                            onClick = { createFolderMode = true },
                            label = { Text("Folder") },
                            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        )
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(if (createFolderMode) "Folder name" else "File name (e.g. Biology.md)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!createFolderMode) {
                        OutlinedTextField(
                            value = body,
                            onValueChange = { body = it },
                            label = { Text("Content") },
                            minLines = 4,
                            maxLines = 7,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ok = if (createFolderMode) {
                            onCreateFolder(name)
                        } else {
                            onCreateNote(name, body)
                        }
                        if (ok) showCreateDialog = false
                    },
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            },
        )
    }

    // Rename Dialog
    renameTarget?.let { target ->
        var newName by remember(target.relativePath) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename ${if (target.isDirectory) "Folder" else "File"}") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (onRenameItem(target.relativePath, newName)) {
                            renameTarget = null
                        }
                    },
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }

    // Delete Confirmation Dialog
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${if (target.isDirectory) "folder" else "file"}?") },
            text = {
                Text(
                    if (target.isDirectory) {
                        "Delete \"${target.name}\" and all items inside it? This cannot be undone."
                    } else {
                        "Delete \"${target.name}\"? This cannot be undone."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteFile(target.relativePath)
                        deleteTarget = null
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }
}

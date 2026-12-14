package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import com.example.core.AppConfig
import com.example.core.LogLevel
import com.example.core.McpServerState
import com.example.core.ServerConfig
import com.example.core.ServerStateHolder
import com.example.core.WorkspaceFile
import com.example.core.WorkspaceManager
import com.example.service.CloudflaredTunnel
import com.example.service.McpForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx: Context = application.applicationContext
    val appConfig = AppConfig(ctx)
    val workspaceManager = WorkspaceManager(ctx)
    private val tunnelProbe = CloudflaredTunnel(ctx)

    val serverState: StateFlow<McpServerState> = ServerStateHolder.state

    private val _config = MutableStateFlow(appConfig.load())
    val config: StateFlow<ServerConfig> = _config.asStateFlow()

    private val _files = MutableStateFlow<List<WorkspaceFile>>(emptyList())
    val files: StateFlow<List<WorkspaceFile>> = _files.asStateFlow()

    private val _cloudflaredBundled = MutableStateFlow(tunnelProbe.isBinaryAvailable())
    val cloudflaredBundled: StateFlow<Boolean> = _cloudflaredBundled.asStateFlow()

    init {
        workspaceManager.seedStarterFilesIfNeeded(appConfig)
        refreshWorkspace()
        ServerStateHolder.update {
            val cfg = _config.value
            it.copy(
                port = cfg.port,
                authRequired = cfg.authRequired,
                shellEnabled = cfg.shellEnabled,
                tunnelEnabled = cfg.tunnelEnabled,
                workspacePath = workspaceManager.displayPath(),
                hasAllFilesAccess = workspaceManager.hasAllFilesAccess(),
            )
        }
    }

    fun refreshWorkspace() {
        _files.value = workspaceManager.listFiles(recursive = true)
        _cloudflaredBundled.value = tunnelProbe.isBinaryAvailable()
        ServerStateHolder.update {
            it.copy(
                workspacePath = workspaceManager.displayPath(),
                hasAllFilesAccess = workspaceManager.hasAllFilesAccess(),
            )
        }
    }

    fun toggleServer() {
        if (serverState.value.isRunning) {
            McpForegroundService.stop(ctx)
        } else {
            McpForegroundService.start(ctx)
        }
    }

    fun setAuthRequired(required: Boolean) {
        appConfig.setAuthRequired(required)
        _config.value = appConfig.load()
        ServerStateHolder.update { it.copy(authRequired = required) }
        ServerStateHolder.log(
            LogLevel.INFO,
            "AUTH",
            if (required) "Bearer Auth enabled (token required)." else "No-Auth mode enabled (open endpoint).",
        )
    }

    fun setShellEnabled(enabled: Boolean) {
        appConfig.setShellEnabled(enabled)
        _config.value = appConfig.load()
        ServerStateHolder.update { it.copy(shellEnabled = enabled) }
        ServerStateHolder.log(
            LogLevel.INFO,
            "SHELL",
            if (enabled) "Sandboxed terminal commands enabled." else "Terminal commands disabled (read/write only).",
        )
    }

    fun setTunnelEnabled(enabled: Boolean) {
        appConfig.setTunnelEnabled(enabled)
        _config.value = appConfig.load()
        ServerStateHolder.update { it.copy(tunnelEnabled = enabled) }
        if (serverState.value.isRunning) {
            McpForegroundService.restartTunnel(ctx)
        }
    }

    fun restartTunnel() {
        if (serverState.value.isRunning) {
            McpForegroundService.restartTunnel(ctx)
        }
    }

    fun setPort(port: Int) {
        appConfig.setPort(port)
        _config.value = appConfig.load()
        ServerStateHolder.update { it.copy(port = _config.value.port) }
        Toast.makeText(ctx, "Port saved (${_config.value.port}). Restart server to apply.", Toast.LENGTH_SHORT).show()
    }

    fun regenerateToken() {
        appConfig.regenerateToken()
        _config.value = appConfig.load()
        ServerStateHolder.log(LogLevel.INFO, "AUTH", "Generated a new Bearer token.")
        Toast.makeText(ctx, "New Bearer token generated", Toast.LENGTH_SHORT).show()
    }

    fun createNewNote(fileName: String, content: String): Boolean {
        val cleaned = fileName.trim().let {
            if (it.isEmpty()) return false
            if (it.contains(".")) it else "$it.md"
        }
        return try {
            workspaceManager.writeFile(cleaned, content)
            refreshWorkspace()
            true
        } catch (e: Exception) {
            Toast.makeText(ctx, e.message ?: "Failed to create file", Toast.LENGTH_SHORT).show()
            false
        }
    }

    fun deleteFile(relativePath: String) {
        runCatching {
            workspaceManager.deletePath(relativePath)
            refreshWorkspace()
        }
    }

    fun clearLogs() = ServerStateHolder.clearLogs()

    fun copyToClipboard(label: String, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(ctx, "$label copied", Toast.LENGTH_SHORT).show()
    }

    fun buildMcpClientConfigJson(): String {
        val cfg = _config.value
        val baseUrl = serverState.value.tunnelUrl ?: "http://127.0.0.1:${cfg.port}"
        return if (cfg.authRequired) {
            """
            {
              "mcpServers": {
                "studymcp": {
                  "url": "$baseUrl/mcp",
                  "headers": {
                    "Authorization": "Bearer ${cfg.bearerToken}"
                  }
                }
              }
            }
            """.trimIndent()
        } else {
            """
            {
              "mcpServers": {
                "studymcp": {
                  "url": "$baseUrl/mcp"
                }
              }
            }
            """.trimIndent()
        }
    }
}

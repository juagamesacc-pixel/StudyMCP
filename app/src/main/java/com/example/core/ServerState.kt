package com.example.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LogLevel { INFO, MCP, TUNNEL, SUCCESS, WARN, ERROR }

enum class TunnelState {
    STOPPED,
    STARTING,
    ONLINE,
    BINARY_MISSING,
    ERROR,
}

data class LogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val source: String,
    val message: String,
)

data class McpServerState(
    val isRunning: Boolean = false,
    val port: Int = AppConfig.DEFAULT_PORT,
    val authRequired: Boolean = true,
    val shellEnabled: Boolean = true,
    val tunnelEnabled: Boolean = true,
    val tunnelState: TunnelState = TunnelState.STOPPED,
    val tunnelUrl: String? = null,
    val tunnelMessage: String? = null,
    val startedAtMillis: Long = 0L,
    val totalRequests: Long = 0L,
    val totalToolCalls: Long = 0L,
    val activeSseClients: Int = 0,
    val lastToolName: String? = null,
    val workspacePath: String = "/storage/emulated/0/StudyMCP",
    val hasAllFilesAccess: Boolean = false,
    val logs: List<LogEntry> = emptyList(),
)

object ServerStateHolder {
    private const val MAX_LOGS = 250
    private var logSequence = 0L
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _state = MutableStateFlow(McpServerState())
    val state: StateFlow<McpServerState> = _state.asStateFlow()

    fun update(transform: (McpServerState) -> McpServerState) {
        _state.update(transform)
    }

    fun log(level: LogLevel, source: String, message: String) {
        val entry = LogEntry(
            id = ++logSequence,
            timestamp = synchronized(timeFormat) { timeFormat.format(Date()) },
            level = level,
            source = source,
            message = message.take(600),
        )
        _state.update { current ->
            val updated = (current.logs + entry).takeLast(MAX_LOGS)
            current.copy(logs = updated)
        }
    }

    fun incrementRequests() {
        _state.update { it.copy(totalRequests = it.totalRequests + 1) }
    }

    fun recordToolCall(toolName: String) {
        _state.update {
            it.copy(
                totalToolCalls = it.totalToolCalls + 1,
                lastToolName = toolName,
            )
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }
}

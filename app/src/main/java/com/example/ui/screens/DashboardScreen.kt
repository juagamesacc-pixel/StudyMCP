package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.McpServerState
import com.example.core.ServerConfig
import com.example.core.TunnelState
import com.example.ui.theme.AmberGlow
import com.example.ui.theme.CoralRed
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldMint
import com.example.ui.theme.SlateBorder
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(
    state: McpServerState,
    config: ServerConfig,
    cloudflaredBundled: Boolean,
    clientConfigJson: String,
    onToggleServer: () -> Unit,
    onSetAuthRequired: (Boolean) -> Unit,
    onSetShellEnabled: (Boolean) -> Unit,
    onSetTunnelEnabled: (Boolean) -> Unit,
    onRestartTunnel: () -> Unit,
    onSavePort: (Int) -> Unit,
    onRegenerateToken: () -> Unit,
    onCopy: (String, String) -> Unit,
) {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.isRunning) {
        while (state.isRunning) {
            nowMillis = System.currentTimeMillis()
            delay(1000)
        }
    }

    var portText by remember(config.port) { mutableStateOf(config.port.toString()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Hero Server Control Card
        item {
            val statusColor by animateColorAsState(
                targetValue = if (state.isRunning) EmeraldMint else AmberGlow,
                label = "status_color",
            )
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            statusColor.copy(alpha = 0.65f),
                            SlateBorder,
                        ),
                    ),
                ),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(statusColor),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (state.isRunning) "MCP Server Online" else "MCP Server Stopped",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "127.0.0.1:${config.port}/mcp • HTTP/2 Tunnel",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = statusColor.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = if (state.isRunning) formatUptime(nowMillis - state.startedAtMillis) else "IDLE",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = statusColor,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Button(
                        onClick = onToggleServer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("toggle_server_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isRunning) CoralRed else ElectricCyan,
                            contentColor = Color(0xFF06101B),
                        ),
                    ) {
                        Icon(
                            imageVector = if (state.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (state.isRunning) "Stop Foreground Server" else "Start MCP Server & Tunnel",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricTile("Requests", state.totalRequests.toString(), ElectricCyan, Modifier.weight(1f))
                        MetricTile("Tool Calls", state.totalToolCalls.toString(), EmeraldMint, Modifier.weight(1f))
                        MetricTile("SSE Clients", state.activeSseClients.toString(), AmberGlow, Modifier.weight(1f))
                    }
                }
            }
        }

        // Cloudflare HTTP/2 Tunnel Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Public, contentDescription = null, tint = ElectricCyan)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "TryCloudflare Tunnel (HTTP/2)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Switch(
                            checked = config.tunnelEnabled,
                            onCheckedChange = onSetTunnelEnabled,
                            modifier = Modifier.testTag("tunnel_toggle_switch"),
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    val badgeText = when (state.tunnelState) {
                        TunnelState.ONLINE -> "ONLINE • HTTP/2"
                        TunnelState.STARTING -> "CONNECTING..."
                        TunnelState.BINARY_MISSING -> "BINARY NOT BUNDLED"
                        TunnelState.ERROR -> "ERROR"
                        TunnelState.STOPPED -> if (cloudflaredBundled) "READY" else "CI BUILD REQUIRED"
                    }
                    val badgeColor = when (state.tunnelState) {
                        TunnelState.ONLINE -> EmeraldMint
                        TunnelState.STARTING -> AmberGlow
                        TunnelState.BINARY_MISSING, TunnelState.ERROR -> CoralRed
                        TunnelState.STOPPED -> if (cloudflaredBundled) ElectricCyan else AmberGlow
                    }
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                    )

                    if (state.tunnelUrl != null) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${state.tunnelUrl}/mcp",
                                    modifier = Modifier.weight(1f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = EmeraldMint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(
                                    onClick = { onCopy("Tunnel URL", "${state.tunnelUrl}/mcp") },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy tunnel URL", tint = ElectricCyan)
                                }
                            }
                        }
                    } else if (!cloudflaredBundled) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Local MCP works immediately. To enable public trycloudflare tunneling on arm64-v8a devices, build the APK using the included GitHub Actions workflow which injects libcloudflared.so.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (!state.tunnelMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = state.tunnelMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (state.isRunning && config.tunnelEnabled) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onRestartTunnel,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reconnect HTTP/2 Tunnel")
                        }
                    }
                }
            }
        }

        // Auth Mode Card (Bearer Auth vs No-Auth)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (config.authRequired) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = if (config.authRequired) EmeraldMint else AmberGlow,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "MCP Authentication Mode",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = config.authRequired,
                            onClick = { onSetAuthRequired(true) },
                            label = { Text("Bearer Auth") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("auth_mode_bearer_chip"),
                        )
                        FilterChip(
                            selected = !config.authRequired,
                            onClick = { onSetAuthRequired(false) },
                            label = { Text("No-Auth (Open)") },
                            leadingIcon = {
                                Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("auth_mode_open_chip"),
                        )
                    }

                    if (config.authRequired) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, tint = AmberGlow, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = config.bearerToken,
                                    modifier = Modifier.weight(1f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(
                                    onClick = { onCopy("Bearer Token", config.bearerToken) },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy token", modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = onRegenerateToken,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate token", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    } else {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "No Bearer key is required right now. Only use No-Auth when you trust the active tunnel URL.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberGlow,
                        )
                    }
                }
            }
        }

        // Security & Port Settings Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, tint = ElectricCyan)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Sandboxed Shell Commands",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Locked to workspace • 15s timeout • 64KB cap",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Switch(
                            checked = config.shellEnabled,
                            onCheckedChange = onSetShellEnabled,
                            modifier = Modifier.testTag("shell_toggle_switch"),
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = portText,
                            onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) portText = it },
                            label = { Text("Local Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                val parsed = portText.toIntOrNull()
                                if (parsed != null && parsed in 1024..65535) onSavePort(parsed)
                            },
                            modifier = Modifier.height(52.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }

        // Copyable MCP Client JSON Config
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "MCP Client Config JSON",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        IconButton(
                            onClick = { onCopy("MCP Config", clientConfigJson) },
                            modifier = Modifier.testTag("copy_mcp_config_button"),
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy MCP config", tint = ElectricCyan)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF070D18),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = clientConfigJson,
                            modifier = Modifier.padding(12.dp),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = Color(0xFFBAE6FD),
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun MetricTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = value, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = color)
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatUptime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000
    val hrs = totalSec / 3600
    val min = (totalSec % 3600) / 60
    val sec = totalSec % 60
    return if (hrs > 0) "%d:%02d:%02d".format(hrs, min, sec) else "%02d:%02d".format(min, sec)
}

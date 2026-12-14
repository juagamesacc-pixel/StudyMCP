package com.example.service

import android.content.Context
import com.example.core.LogLevel
import com.example.core.ServerStateHolder
import com.example.core.TunnelState
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean

class CloudflaredTunnel(private val context: Context) {

    private val active = AtomicBoolean(false)
    private var process: Process? = null
    private var readerThread: Thread? = null

    fun isBinaryAvailable(): Boolean = findBinary() != null

    fun start(localPort: Int) {
        if (!active.compareAndSet(false, true)) return

        val binary = findBinary()
        if (binary == null) {
            active.set(false)
            val msg = "libcloudflared.so not bundled yet. Build via the GitHub Actions APK workflow to inject it."
            ServerStateHolder.update {
                it.copy(
                    tunnelState = TunnelState.BINARY_MISSING,
                    tunnelUrl = null,
                    tunnelMessage = msg,
                )
            }
            ServerStateHolder.log(LogLevel.WARN, "TUNNEL", msg)
            return
        }

        if (!binary.canExecute()) {
            runCatching { binary.setExecutable(true, false) }
        }

        ServerStateHolder.update {
            it.copy(
                tunnelState = TunnelState.STARTING,
                tunnelUrl = null,
                tunnelMessage = "Starting HTTP/2 trycloudflare tunnel...",
            )
        }
        ServerStateHolder.log(
            LogLevel.TUNNEL,
            "TUNNEL",
            "Launching ${binary.name} --url http://127.0.0.1:$localPort --protocol http2",
        )

        readerThread = Thread({
            try {
                val cmd = listOf(
                    binary.absolutePath,
                    "tunnel",
                    "--url", "http://127.0.0.1:$localPort",
                    "--protocol", "http2",
                    "--no-autoupdate",
                )
                val pb = ProcessBuilder(cmd)
                    .directory(context.filesDir)
                    .redirectErrorStream(true)
                process = pb.start()

                val reader = BufferedReader(InputStreamReader(process!!.inputStream))
                while (active.get()) {
                    val line = reader.readLine() ?: break
                    val text = line.trim()
                    if (text.isEmpty()) continue

                    val match = TRY_CLOUDFLARE_REGEX.find(text)
                    if (match != null) {
                        val url = match.value
                        ServerStateHolder.update {
                            it.copy(
                                tunnelState = TunnelState.ONLINE,
                                tunnelUrl = url,
                                tunnelMessage = "HTTP/2 tunnel online",
                            )
                        }
                        ServerStateHolder.log(LogLevel.SUCCESS, "TUNNEL", "Public URL ready: $url/mcp")
                    } else if (text.contains("ERR", ignoreCase = true) || text.contains("error", ignoreCase = true)) {
                        ServerStateHolder.log(LogLevel.WARN, "TUNNEL", text.take(220))
                    } else if (text.contains("Registered tunnel connection", ignoreCase = true) ||
                        text.contains("Starting tunnel", ignoreCase = true)
                    ) {
                        ServerStateHolder.log(LogLevel.TUNNEL, "TUNNEL", text.take(220))
                    }
                }

                if (active.get()) {
                    val exitCode = runCatching { process?.waitFor() ?: -1 }.getOrDefault(-1)
                    ServerStateHolder.update {
                        it.copy(
                            tunnelState = TunnelState.ERROR,
                            tunnelUrl = null,
                            tunnelMessage = "cloudflared exited with code $exitCode",
                        )
                    }
                    ServerStateHolder.log(LogLevel.ERROR, "TUNNEL", "Process exited unexpectedly (code $exitCode)")
                }
            } catch (e: Exception) {
                if (active.get()) {
                    ServerStateHolder.update {
                        it.copy(
                            tunnelState = TunnelState.ERROR,
                            tunnelUrl = null,
                            tunnelMessage = e.message ?: "Failed to launch cloudflared",
                        )
                    }
                    ServerStateHolder.log(LogLevel.ERROR, "TUNNEL", "Failed to start: ${e.message}")
                }
            } finally {
                active.set(false)
            }
        }, "cloudflared-http2").apply { start() }
    }

    fun stop() {
        active.set(false)
        runCatching { process?.destroy() }
        runCatching { process?.destroyForcibly() }
        process = null
        readerThread = null
        ServerStateHolder.update {
            it.copy(
                tunnelState = TunnelState.STOPPED,
                tunnelUrl = null,
                tunnelMessage = null,
            )
        }
    }

    private fun findBinary(): File? {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val candidates = listOf(
            File(nativeDir, "libcloudflared.so"),
            File(context.filesDir, "cloudflared"),
        )
        return candidates.firstOrNull { it.exists() && it.isFile && it.length() > 100_000L }
    }

    companion object {
        private val TRY_CLOUDFLARE_REGEX = Regex("""https://[a-zA-Z0-9-]+\.trycloudflare\.com""")
    }
}

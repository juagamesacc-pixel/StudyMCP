package com.example.mcp

import com.example.core.LogLevel
import com.example.core.ServerStateHolder
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class McpHttpServer(
    private val port: Int,
    private val toolEngine: McpToolEngine,
    private val authRequiredProvider: () -> Boolean,
    private val bearerTokenProvider: () -> String,
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var executor: ExecutorService? = null
    private val sseWriters = CopyOnWriteArrayList<Socket>()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        executor = Executors.newCachedThreadPool()
        serverSocket = ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"))
        ServerStateHolder.log(LogLevel.SUCCESS, "HTTP", "MCP server listening on http://127.0.0.1:$port/mcp")

        acceptThread = Thread({
            while (running.get()) {
                try {
                    val socket = serverSocket?.accept() ?: break
                    executor?.execute { handleClient(socket) }
                } catch (e: Exception) {
                    if (running.get()) {
                        ServerStateHolder.log(LogLevel.WARN, "HTTP", "Accept warning: ${e.message}")
                    }
                }
            }
        }, "mcp-http-accept").apply { start() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        sseWriters.forEach { runCatching { it.close() } }
        sseWriters.clear()
        ServerStateHolder.update { it.copy(activeSseClients = 0) }
        executor?.shutdownNow()
        executor = null
        ServerStateHolder.log(LogLevel.INFO, "HTTP", "MCP HTTP server stopped.")
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = BufferedInputStream(socket.getInputStream())
            val output = BufferedOutputStream(socket.getOutputStream())

            val requestLine = readLineAscii(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawPath = parts[1].substringBefore("?")

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineAscii(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val key = line.substring(0, colon).trim().lowercase()
                    val value = line.substring(colon + 1).trim()
                    headers[key] = value
                }
            }

            if (method == "OPTIONS") {
                sendCorsPreflight(output)
                return
            }

            if (rawPath == "/health" || rawPath == "/") {
                val health = JSONObject()
                    .put("status", "ok")
                    .put("server", "StudyMCP")
                    .put("endpoint", "/mcp")
                    .put("auth_required", authRequiredProvider())
                    .put("protocol", "http2-ready")
                    .toString()
                sendResponse(output, 200, "OK", "application/json", health, includeCors = false)
                return
            }

            if (rawPath != "/mcp" && rawPath != "/sse" && rawPath != "/messages") {
                sendResponse(
                    output,
                    404,
                    "Not Found",
                    "application/json",
                    """{"error":"Unknown endpoint. Use /mcp or /health"}""",
                    includeCors = false,
                )
                return
            }

            // Enforce Bearer authentication when authRequired is enabled
            if (authRequiredProvider()) {
                val authHeader = headers["authorization"].orEmpty()
                val expected = "Bearer ${bearerTokenProvider()}"
                if (!constantTimeEquals(authHeader, expected)) {
                    ServerStateHolder.log(LogLevel.WARN, "AUTH", "Rejected unauthorized $method $rawPath")
                    sendResponse(
                        output,
                        401,
                        "Unauthorized",
                        "application/json",
                        """{"error":"Unauthorized. Provide valid Authorization: Bearer <token> header."}""",
                        includeCors = false,
                    )
                    return
                }
            }

            ServerStateHolder.incrementRequests()

            when (method) {
                "GET" -> handleSseStream(socket, output)
                "DELETE" -> {
                    sendResponse(output, 200, "OK", "application/json", """{"ok":true}""", includeCors = true)
                }
                "POST" -> {
                    val body = readBody(input, headers)
                    if (body.length > MAX_BODY_BYTES) {
                        sendResponse(
                            output,
                            413,
                            "Payload Too Large",
                            "application/json",
                            """{"error":"Request exceeds 2MB limit"}""",
                            includeCors = true,
                        )
                        return
                    }
                    val responseJson = toolEngine.handleJsonRpc(body)
                    if (responseJson == null) {
                        sendResponse(output, 202, "Accepted", "text/plain", "", includeCors = true)
                    } else {
                        val sessionId = headers["mcp-session-id"] ?: UUID.randomUUID().toString()
                        sendResponse(
                            output,
                            200,
                            "OK",
                            "application/json",
                            responseJson,
                            includeCors = true,
                            extraHeaders = mapOf("Mcp-Session-Id" to sessionId),
                        )
                    }
                }
                else -> {
                    sendResponse(
                        output,
                        405,
                        "Method Not Allowed",
                        "application/json",
                        """{"error":"Method not allowed"}""",
                        includeCors = false,
                    )
                }
            }
        } catch (_: Exception) {
            // Client disconnected or timed out
        } finally {
            if (!sseWriters.contains(socket)) {
                runCatching { socket.close() }
            }
        }
    }

    private fun handleSseStream(socket: Socket, output: BufferedOutputStream) {
        socket.soTimeout = 0
        sseWriters.add(socket)
        ServerStateHolder.update { it.copy(activeSseClients = sseWriters.size) }
        try {
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: text/event-stream\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Connection: keep-alive\r\n")
                append("X-Accel-Buffering: no\r\n")
                append("\r\n")
                append("event: endpoint\ndata: /mcp\n\n")
            }
            output.write(header.toByteArray(Charsets.UTF_8))
            output.flush()

            while (running.get() && !socket.isClosed) {
                Thread.sleep(15_000)
                output.write(": keepalive\n\n".toByteArray(Charsets.UTF_8))
                output.flush()
            }
        } catch (_: Exception) {
        } finally {
            sseWriters.remove(socket)
            ServerStateHolder.update { it.copy(activeSseClients = sseWriters.size) }
            runCatching { socket.close() }
        }
    }

    private fun sendCorsPreflight(output: BufferedOutputStream) {
        val corsAllowed = !authRequiredProvider()
        val header = buildString {
            append("HTTP/1.1 204 No Content\r\n")
            if (corsAllowed) {
                append("Access-Control-Allow-Origin: *\r\n")
            }
            append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
            append("Access-Control-Allow-Headers: Content-Type, Authorization, Mcp-Session-Id\r\n")
            append("Content-Length: 0\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun sendResponse(
        output: BufferedOutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: String,
        includeCors: Boolean,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val allowWildcardCors = includeCors && !authRequiredProvider()
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n")
            if (allowWildcardCors) {
                append("Access-Control-Allow-Origin: *\r\n")
            }
            extraHeaders.forEach { (k, v) -> append("$k: $v\r\n") }
            append("\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        if (bytes.isNotEmpty()) output.write(bytes)
        output.flush()
    }

    private fun readBody(input: BufferedInputStream, headers: Map<String, String>): String {
        val contentLength = headers["content-length"]?.toIntOrNull()
        if (contentLength != null) {
            val capped = contentLength.coerceIn(0, MAX_BODY_BYTES + 1)
            val data = ByteArray(capped)
            var readTotal = 0
            while (readTotal < capped) {
                val n = input.read(data, readTotal, capped - readTotal)
                if (n <= 0) break
                readTotal += n
            }
            return String(data, 0, readTotal, Charsets.UTF_8)
        }
        val transferEncoding = headers["transfer-encoding"].orEmpty().lowercase()
        if (transferEncoding.contains("chunked")) {
            val out = ByteArrayOutputStream()
            while (true) {
                val sizeLine = readLineAscii(input)?.trim() ?: break
                val chunkSize = sizeLine.substringBefore(";").toIntOrNull(16) ?: break
                if (chunkSize == 0) break
                val buf = ByteArray(chunkSize)
                var read = 0
                while (read < chunkSize) {
                    val n = input.read(buf, read, chunkSize - read)
                    if (n <= 0) break
                    read += n
                }
                if (out.size() < MAX_BODY_BYTES) out.write(buf, 0, read)
                readLineAscii(input) // trailing CRLF
            }
            return out.toString(Charsets.UTF_8.name())
        }
        return ""
    }

    private fun readLineAscii(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        var seenAny = false
        while (true) {
            val b = input.read()
            if (b == -1) return if (seenAny) sb.toString() else null
            seenAny = true
            if (b == '\n'.code) {
                return if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') {
                    sb.substring(0, sb.length - 1)
                } else {
                    sb.toString()
                }
            }
            sb.append(b.toChar())
            if (sb.length > 16_384) return sb.toString()
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(Charsets.UTF_8),
            b.toByteArray(Charsets.UTF_8),
        )
    }

    companion object {
        private const val MAX_BODY_BYTES = 2 * 1024 * 1024
    }
}

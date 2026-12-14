package com.example.core

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WorkspaceFile(
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val extension: String,
)

class WorkspaceManager(private val context: Context) {

    val dedicatedDir: File
        get() {
            val primary = File(Environment.getExternalStorageDirectory(), FOLDER_NAME)
            return if (hasAllFilesAccess()) {
                if (!primary.exists()) primary.mkdirs()
                if (primary.exists() && primary.canWrite()) primary else fallbackDir()
            } else {
                fallbackDir()
            }
        }

    fun fallbackDir(): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, FOLDER_NAME)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val test = File(Environment.getExternalStorageDirectory(), FOLDER_NAME)
            test.exists() || test.mkdirs()
            test.canWrite()
        }
    }

    fun displayPath(): String = dedicatedDir.absolutePath

    /**
     * Resolves a user-supplied relative path safely inside the dedicated workspace folder.
     * Prevents directory traversal attacks (`../`, symlinks escaping root, absolute paths).
     */
    fun resolveSafe(relativePath: String): File {
        val root = dedicatedDir.canonicalFile
        val cleaned = relativePath.trim().trimStart('/').replace('\\', '/')
        val candidate = if (cleaned.isEmpty() || cleaned == ".") {
            root
        } else {
            File(root, cleaned)
        }
        val canonical = candidate.canonicalFile
        if (canonical != root && !canonical.path.startsWith(root.path + File.separator)) {
            throw SecurityException("Access denied: path escapes the StudyMCP workspace.")
        }
        return canonical
    }

    fun listFiles(relativePath: String = "", recursive: Boolean = true): List<WorkspaceFile> {
        val root = dedicatedDir.canonicalFile
        val target = resolveSafe(relativePath)
        if (!target.exists() || !target.isDirectory) return emptyList()

        val result = mutableListOf<WorkspaceFile>()
        fun walk(dir: File) {
            val children = dir.listFiles()?.sortedWith(
                compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.US) }
            ) ?: return
            for (file in children) {
                if (file.name.startsWith(".")) continue
                val rel = file.canonicalFile.relativeTo(root).path.replace(File.separatorChar, '/')
                result += WorkspaceFile(
                    relativePath = rel,
                    name = file.name,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isFile) file.length() else 0L,
                    lastModified = file.lastModified(),
                    extension = file.extension.lowercase(Locale.US),
                )
                if (recursive && file.isDirectory) {
                    walk(file)
                }
            }
        }
        walk(target)
        return result
    }

    fun readFilePartial(
        relativePath: String,
        startLine: Int? = null,
        endLine: Int? = null,
        includeLineNumbers: Boolean = true,
    ): String {
        val file = resolveSafe(relativePath)
        require(file.exists() && file.isFile) { "File not found: $relativePath" }
        val lines = file.readLines(Charsets.UTF_8)
        val total = lines.size
        if (total == 0) return "[File is empty: $relativePath (0 lines)]"

        val start = (startLine ?: 1).coerceIn(1, total)
        val end = (endLine ?: minOf(total, start + DEFAULT_MAX_LINES - 1)).coerceIn(start, total)

        val sb = StringBuilder()
        sb.appendLine("File: $relativePath | Lines $start-$end of $total")
        sb.appendLine("---")
        for (i in start..end) {
            if (includeLineNumbers) {
                sb.append(i).append("| ").appendLine(lines[i - 1])
            } else {
                sb.appendLine(lines[i - 1])
            }
        }
        if (end < total) {
            sb.appendLine("---")
            sb.append("[Truncated: ${total - end} more lines. Pass start_line=${end + 1} to continue reading.]")
        }
        return sb.toString()
    }

    fun readFileRaw(relativePath: String): String {
        val file = resolveSafe(relativePath)
        require(file.exists() && file.isFile) { "File not found: $relativePath" }
        return file.readText(Charsets.UTF_8)
    }

    fun writeFile(relativePath: String, content: String): String {
        val file = resolveSafe(relativePath)
        file.parentFile?.let { if (!it.exists()) it.mkdirs() }
        file.writeText(content, Charsets.UTF_8)
        val lineCount = content.lines().size
        return "Wrote ${content.toByteArray(Charsets.UTF_8).size} bytes ($lineCount lines) to $relativePath"
    }

    fun editFile(
        relativePath: String,
        oldText: String,
        newText: String,
        replaceAll: Boolean = false,
    ): String {
        require(oldText.isNotEmpty()) { "old_text must not be empty." }
        val file = resolveSafe(relativePath)
        require(file.exists() && file.isFile) { "File not found: $relativePath" }

        val original = file.readText(Charsets.UTF_8)
        val occurrences = countOccurrences(original, oldText)
        if (occurrences == 0) {
            throw IllegalArgumentException("old_text was not found in $relativePath. Use read_file or search_files first to confirm exact text.")
        }
        if (occurrences > 1 && !replaceAll) {
            throw IllegalArgumentException("old_text matched $occurrences times in $relativePath. Provide more context or set replace_all=true.")
        }

        val updated = if (replaceAll) {
            original.replace(oldText, newText)
        } else {
            original.replaceFirst(oldText, newText)
        }
        file.writeText(updated, Charsets.UTF_8)
        val replacedCount = if (replaceAll) occurrences else 1
        return "Edited $relativePath: replaced $replacedCount occurrence(s)."
    }

    fun deletePath(relativePath: String): String {
        val file = resolveSafe(relativePath)
        val root = dedicatedDir.canonicalFile
        if (file == root) throw SecurityException("Cannot delete workspace root directory.")
        require(file.exists()) { "Path not found: $relativePath" }
        val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
        return if (deleted) "Deleted $relativePath" else "Failed to delete $relativePath"
    }

    fun createDirectory(relativePath: String): String {
        val dir = resolveSafe(relativePath)
        if (dir.exists()) return "Directory already exists: $relativePath"
        return if (dir.mkdirs()) "Created directory: $relativePath" else "Failed to create directory: $relativePath"
    }

    fun countDirectChildren(relativePath: String): Int {
        val dir = resolveSafe(relativePath)
        if (!dir.exists() || !dir.isDirectory) return 0
        return dir.listFiles()?.count { !it.name.startsWith(".") } ?: 0
    }

    fun renamePath(relativePath: String, newName: String): String {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty() && !trimmed.contains('/') && !trimmed.contains('\\')) {
            "Enter a valid name without slashes."
        }
        val source = resolveSafe(relativePath)
        val root = dedicatedDir.canonicalFile
        if (source == root) throw SecurityException("Cannot rename workspace root.")
        require(source.exists()) { "Item not found: $relativePath" }
        val parentRel = source.parentFile?.canonicalFile?.relativeTo(root)?.path?.replace(File.separatorChar, '/').orEmpty()
        val destRel = if (parentRel.isEmpty() || parentRel == ".") trimmed else "$parentRel/$trimmed"
        val dest = resolveSafe(destRel)
        require(!dest.exists()) { "\"$trimmed\" already exists in this folder." }
        return if (source.renameTo(dest)) "Renamed to $trimmed" else "Failed to rename item."
    }

    fun copyPath(sourceRelPath: String, destDirRelPath: String): String {
        val source = resolveSafe(sourceRelPath)
        val destDir = resolveSafe(destDirRelPath)
        require(source.exists()) { "Source not found." }
        require(destDir.exists() && destDir.isDirectory) { "Destination folder not found." }

        if (source.isDirectory && (destDir == source || destDir.path.startsWith(source.path + File.separator))) {
            throw IllegalArgumentException("Cannot copy a folder into itself.")
        }

        val target = resolveUniqueTarget(destDir, source.name)
        val copied = if (source.isDirectory) {
            source.copyRecursively(target, overwrite = false)
        } else {
            source.copyTo(target, overwrite = false)
            true
        }
        return if (copied) "Copied to ${target.name}" else "Copy failed."
    }

    fun movePath(sourceRelPath: String, destDirRelPath: String): String {
        val source = resolveSafe(sourceRelPath)
        val destDir = resolveSafe(destDirRelPath)
        val root = dedicatedDir.canonicalFile
        if (source == root) throw SecurityException("Cannot move workspace root.")
        require(source.exists()) { "Source not found." }
        require(destDir.exists() && destDir.isDirectory) { "Destination folder not found." }

        if (source.isDirectory && (destDir == source || destDir.path.startsWith(source.path + File.separator))) {
            throw IllegalArgumentException("Cannot move a folder into itself.")
        }
        if (source.parentFile?.canonicalFile == destDir.canonicalFile) {
            return "Already in this folder."
        }

        val target = File(destDir, source.name)
        require(!target.exists()) { "\"${source.name}\" already exists here." }
        if (source.renameTo(target)) {
            return "Moved ${source.name}"
        }
        // Fallback across mount boundaries
        val copied = if (source.isDirectory) {
            source.copyRecursively(target, overwrite = false)
        } else {
            source.copyTo(target, overwrite = false)
            true
        }
        if (copied) {
            if (source.isDirectory) source.deleteRecursively() else source.delete()
            return "Moved ${source.name}"
        }
        return "Move failed."
    }

    private fun resolveUniqueTarget(destDir: File, originalName: String): File {
        var candidate = File(destDir, originalName)
        if (!candidate.exists()) return candidate
        val dot = originalName.lastIndexOf('.')
        val base = if (dot > 0) originalName.substring(0, dot) else originalName
        val ext = if (dot > 0) originalName.substring(dot) else ""
        var i = 1
        while (candidate.exists() && i < 200) {
            val suffix = if (i == 1) "_copy" else "_copy_$i"
            candidate = File(destDir, "$base$suffix$ext")
            i++
        }
        return candidate
    }

    fun searchFiles(
        query: String,
        relativePath: String = "",
        isRegex: Boolean = false,
        caseSensitive: Boolean = false,
        contextLines: Int = 1,
        maxResults: Int = 50,
    ): String {
        require(query.isNotBlank()) { "query must not be empty." }
        val root = dedicatedDir.canonicalFile
        val target = resolveSafe(relativePath)
        require(target.exists()) { "Search path not found: $relativePath" }

        val pattern = if (isRegex) {
            val flags = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Regex(query, flags)
        } else {
            null
        }
        val clampedContext = contextLines.coerceIn(0, 5)
        val clampedMax = maxResults.coerceIn(1, 200)
        val matches = mutableListOf<String>()
        var hitCount = 0

        val filesToScan = if (target.isFile) {
            listOf(target)
        } else {
            target.walkTopDown()
                .filter { it.isFile && !it.name.startsWith(".") && it.length() <= MAX_SEARCH_FILE_BYTES }
                .toList()
        }

        for (file in filesToScan) {
            if (hitCount >= clampedMax) break
            val rel = file.canonicalFile.relativeTo(root).path.replace(File.separatorChar, '/')
            val lines = try {
                file.readLines(Charsets.UTF_8)
            } catch (_: Exception) {
                continue
            }
            for (idx in lines.indices) {
                if (hitCount >= clampedMax) break
                val line = lines[idx]
                val matched = if (pattern != null) {
                    pattern.containsMatchIn(line)
                } else {
                    line.contains(query, ignoreCase = !caseSensitive)
                }
                if (matched) {
                    hitCount++
                    val from = (idx - clampedContext).coerceAtLeast(0)
                    val to = (idx + clampedContext).coerceAtMost(lines.lastIndex)
                    val block = StringBuilder()
                    block.appendLine("[$rel:${idx + 1}]")
                    for (c in from..to) {
                        val marker = if (c == idx) ">" else " "
                        block.appendLine("  $marker ${c + 1}| ${lines[c].take(220)}")
                    }
                    matches += block.toString().trimEnd()
                }
            }
        }

        if (matches.isEmpty()) {
            return "No matches found for \"$query\"."
        }
        val suffix = if (hitCount >= clampedMax) "\n[Reached max_results=$clampedMax]" else ""
        return "Found $hitCount match(es):\n\n${matches.joinToString("\n\n")}$suffix"
    }

    fun seedStarterFilesIfNeeded(config: AppConfig) {
        if (config.hasSeededStarterFiles() && listFiles().isNotEmpty()) return
        try {
            val welcomeMd = """
# Welcome to StudyMCP

Your **local MCP study workspace** lives at `/storage/emulated/0/StudyMCP/`.
Any AI coding agent connected through your **trycloudflare HTTP/2 tunnel** can create, search, partially read, and edit Markdown notes, HTML sheets, MCQ quizzes, and Mind Maps right here.

## Study Workflow

```mermaid
flowchart LR
    A[AI Agent via MCP] --> B[HTTP/2 Tunnel]
    B --> C[StudyMCP Folder]
    C --> D[Markdown Reader]
    C --> E[MCQ Quiz Mode]
    C --> F[Mind-Map Viewer]
```

## Colourful Reading Features

> **Pro Tip:** Switch between **Midnight Ocean**, **Nordic Forest**, **Sunset Amber**, **Lavender Dream**, **Rose Velvet**, and **Solar Paper** themes using the theme pills at the top of the Reader tab.

- **Partial File Reading**: Agents can use `search_files` and `read_file` with `start_line` and `end_line` to read huge notes efficiently.
- **Surgical Edits**: Update sections with `edit_file` without rewriting the whole document.
- **Mermaid Diagrams**: Embed `flowchart`, `sequenceDiagram`, or `mindmap` blocks right inside Markdown.
- **Task Checklist**:
  - [x] Start the MCP Foreground Service
  - [x] Connect your MCP client with Bearer Auth or No-Auth
  - [ ] Try the MCQ Quiz tab on `Networking_Quiz.md`
  - [ ] Explore the interactive Mind-Map tab

## Key HTTP/2 Concepts

| Feature | HTTP/1.1 | HTTP/2 |
| --- | --- | --- |
| Multiplexing | Head-of-line blocking | Single TCP connection, parallel streams |
| Header Compression | Plain text headers | HPACK binary compression |
| Android Reliability | High | Excellent over Cloudflare tunnel |

```kotlin
// Quick reminder: start tunnel with HTTP/2 for Android
val args = listOf(
    "tunnel",
    "--url", "http://127.0.0.1:8765",
    "--protocol", "http2",
    "--no-autoupdate"
)
```
            """.trimIndent()

            val quizMd = """
# Computer Networks & HTTP/2 MCQ Quiz

Practice questions covering HTTP/2, MCP, and Android networking fundamentals.

Q1. Why does StudyMCP pass `--protocol http2` when starting cloudflared on Android?
- A) HTTP/2 disables TLS encryption for faster local speed
- B) HTTP/2 avoids UDP/QUIC blocking and instability on many mobile networks
- C) HTTP/2 removes the need for a port number
- D) HTTP/2 only works in airplane mode
Answer: B
Explanation: Many carrier networks and Android firewalls throttle or drop QUIC (UDP 443). Forcing HTTP/2 over TCP keeps trycloudflare tunnels reliable.

Q2. What is the main advantage of partial file reading (`start_line` / `end_line`) for an MCP coding agent?
- A) It deletes unread lines automatically
- B) It lets agents inspect only the relevant slice of long files, saving tokens and time
- C) It converts Markdown into binary format
- D) It bypasses directory permissions
Answer: B
Explanation: Pairing `search_files` with line-range `read_file` mirrors how modern coding agents navigate large documents accurately and cheaply.

Q3. Which HTTP header carries the secret token when Bearer Auth mode is enabled?
- A) X-Study-Port
- B) Authorization: Bearer <token>
- C) Content-Type: text/markdown
- D) Upgrade: websocket
Answer: B
Explanation: Standard OAuth/API Bearer authentication passes the token in the `Authorization` header using the `Bearer ` prefix.

Q4. Which protocol underpins Model Context Protocol (MCP) tool calls?
- A) FTP
- B) SMTP
- C) JSON-RPC 2.0
- D) ICMP
Answer: C
Explanation: MCP uses structured JSON-RPC 2.0 messages (`initialize`, `tools/list`, `tools/call`) over HTTP/SSE or stdio transports.

Q5. In Android, why is a Foreground Service used to host a local MCP server?
- A) To change the screen wallpaper automatically
- B) To prevent the OS from killing the server process while the app is in the background
- C) To compress PNG images
- D) To disable Wi-Fi sleep globally without user consent
Answer: B
Explanation: A foreground service with a persistent notification tells Android the server is actively doing user-requested work so it stays alive.
            """.trimIndent()

            val mindMapMd = """
# Operating Systems & Android Core

## Process & Memory
- Virtual Memory
  - Paging & Page Tables
  - TLB Cache
  - Demand Paging
- Android Zygote
  - Copy-on-Write Forking
  - Shared Framework Classes
- Garbage Collection
  - Generational Heap
  - ART Concurrent Copying

## Concurrency
- Threads vs Coroutines
  - Structured Concurrency
  - Dispatchers.IO & Default
  - Cancellation Propagation
- Synchronization
  - Mutex & Semaphores
  - Deadlock Conditions
    - Mutual Exclusion
    - Hold and Wait
    - No Preemption
    - Circular Wait

## Storage & IPC
- File Systems
  - Canonical Path Safety
  - Scoped Storage vs Dedicated Folder
- Inter-Process Communication
  - Binder Driver
  - Intents & PendingIntents
  - WebView JavascriptInterface

## Networking & MCP
- HTTP/2 Tunneling
  - Multiplexed Streams
  - TLS Termination
- MCP Tools
  - Read & Partial Slice
  - Search with Context
  - Surgical Edit
  - Sandboxed Command Execution
            """.trimIndent()

            val cheatSheetHtml = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
<title>HTTP/2 Quick Reference</title>
<style>
  body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif; background: #0f172a; color: #e2e8f0; margin: 0; padding: 20px; line-height: 1.6; }
  h1 { color: #38bdf8; margin-top: 0; font-size: 1.4rem; }
  .card { background: #1e293b; border: 1px solid #334155; border-radius: 14px; padding: 14px 16px; margin-bottom: 12px; }
  .badge { display: inline-block; padding: 2px 8px; border-radius: 999px; font-size: 0.72rem; font-weight: 700; background: #064e3b; color: #6ee7b7; margin-bottom: 6px; }
  code { background: #0b1220; color: #facc15; padding: 2px 6px; border-radius: 6px; font-size: 0.85em; }
</style>
</head>
<body>
  <h1>⚡ HTTP/2 &amp; MCP Cheat Sheet</h1>
  <div class="card">
    <span class="badge">ENDPOINT</span>
    <p>Send JSON-RPC 2.0 POST requests to <code>/mcp</code> and keep an SSE channel open via <code>GET /mcp</code>.</p>
  </div>
  <div class="card">
    <span class="badge">AUTH MODES</span>
    <p><strong>Bearer Auth:</strong> Include <code>Authorization: Bearer smcp_...</code><br/><strong>No-Auth:</strong> Toggle Auth off in the Dashboard when testing inside trusted sessions.</p>
  </div>
  <div class="card">
    <span class="badge">PARTIAL READING</span>
    <p>First call <code>search_files</code> to locate the exact line number, then call <code>read_file</code> with <code>start_line</code> and <code>end_line</code>.</p>
  </div>
</body>
</html>
            """.trimIndent()

            writeFile("Welcome_Guide.md", welcomeMd)
            writeFile("Networking_Quiz.md", quizMd)
            writeFile("OS_MindMap.md", mindMapMd)
            writeFile("HTTP2_CheatSheet.html", cheatSheetHtml)
            config.markStarterFilesSeeded()
        } catch (e: Exception) {
            ServerStateHolder.log(LogLevel.WARN, "Workspace", "Starter seed skipped: ${e.message}")
        }
    }

    private fun countOccurrences(haystack: String, needle: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            val found = haystack.indexOf(needle, idx)
            if (found < 0) break
            count++
            idx = found + needle.length
        }
        return count
    }

    companion object {
        const val FOLDER_NAME = "StudyMCP"
        private const val DEFAULT_MAX_LINES = 200
        private const val MAX_SEARCH_FILE_BYTES = 2 * 1024 * 1024L

        fun formatDate(millis: Long): String {
            return SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(millis))
        }

        fun formatSize(bytes: Long): String {
            return when {
                bytes < 1024 -> "$bytes B"
                bytes < 1024 * 1024 -> "${bytes / 1024} KB"
                else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
            }
        }
    }
}

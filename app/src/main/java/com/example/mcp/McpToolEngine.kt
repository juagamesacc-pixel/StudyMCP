package com.example.mcp

import com.example.core.LogLevel
import com.example.core.ServerStateHolder
import com.example.core.WorkspaceManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class McpToolEngine(
    private val workspace: WorkspaceManager,
    private val shellEnabledProvider: () -> Boolean,
) {

    fun handleJsonRpc(rawBody: String): String? {
        val request = try {
            JSONObject(rawBody)
        } catch (e: Exception) {
            return jsonRpcError(null, -32700, "Parse error: ${e.message}")
        }

        val id = if (request.has("id") && !request.isNull("id")) request.get("id") else null
        val method = request.optString("method", "")
        val params = request.optJSONObject("params") ?: JSONObject()

        // JSON-RPC notifications have no id and expect no body
        if (id == null && method.startsWith("notifications/")) {
            return null
        }

        return when (method) {
            "initialize" -> handleInitialize(id, params)
            "ping" -> jsonRpcResult(id, JSONObject())
            "tools/list" -> handleToolsList(id)
            "tools/call" -> handleToolsCall(id, params)
            "resources/list" -> handleResourcesList(id)
            "resources/read" -> handleResourcesRead(id, params)
            "notifications/initialized", "notifications/cancelled" -> null
            else -> jsonRpcError(id, -32601, "Method not found: $method")
        }
    }

    private fun handleInitialize(id: Any?, params: JSONObject): String {
        val clientInfo = params.optJSONObject("clientInfo")
        val clientName = clientInfo?.optString("name", "unknown") ?: "unknown"
        ServerStateHolder.log(LogLevel.MCP, "MCP", "Initialized session with client: $clientName")

        val protocolVersion = params.optString("protocolVersion", "2025-03-26")
        val result = JSONObject()
            .put("protocolVersion", protocolVersion)
            .put(
                "capabilities",
                JSONObject()
                    .put("tools", JSONObject().put("listChanged", false))
                    .put("resources", JSONObject().put("listChanged", false)),
            )
            .put(
                "serverInfo",
                JSONObject()
                    .put("name", "StudyMCP-Android")
                    .put("version", "1.0.0"),
            )
            .put(
                "instructions",
                "Local Android MCP server confined to ${workspace.displayPath()}. Use search_files and read_file (with start_line/end_line) for partial reading of long files, edit_file for surgical changes, write_file to create Markdown/HTML study notes, and run_command for sandboxed shell commands.",
            )
        return jsonRpcResult(id, result)
    }

    private fun handleToolsList(id: Any?): String {
        val tools = JSONArray()
            .put(
                toolDef(
                    name = "list_files",
                    description = "List files and folders inside the dedicated StudyMCP workspace.",
                    properties = JSONObject()
                        .put("path", propString("Optional relative subdirectory path. Defaults to root."))
                        .put("recursive", propBool("List recursively. Defaults to true.")),
                    required = emptyList(),
                ),
            )
            .put(
                toolDef(
                    name = "read_file",
                    description = "Read a file in full or partially by 1-indexed line range (start_line / end_line) with line numbers.",
                    properties = JSONObject()
                        .put("path", propString("Relative file path inside StudyMCP workspace."))
                        .put("start_line", propInt("1-indexed starting line number (optional)."))
                        .put("end_line", propInt("1-indexed ending line number (optional)."))
                        .put("line_numbers", propBool("Include line number prefixes. Defaults to true.")),
                    required = listOf("path"),
                ),
            )
            .put(
                toolDef(
                    name = "search_files",
                    description = "Search text or regex across files with line numbers and surrounding context lines for targeted partial reading.",
                    properties = JSONObject()
                        .put("query", propString("Search text or regular expression pattern."))
                        .put("path", propString("Optional relative file or directory to scope the search."))
                        .put("regex", propBool("Treat query as a regex. Defaults to false."))
                        .put("case_sensitive", propBool("Case-sensitive match. Defaults to false."))
                        .put("context_lines", propInt("Number of context lines before and after each match (0-5)."))
                        .put("max_results", propInt("Maximum matches to return (1-200). Defaults to 50.")),
                    required = listOf("query"),
                ),
            )
            .put(
                toolDef(
                    name = "write_file",
                    description = "Create or overwrite a Markdown, HTML, JSON, or text file inside the StudyMCP workspace.",
                    properties = JSONObject()
                        .put("path", propString("Relative file path inside StudyMCP workspace."))
                        .put("content", propString("Full UTF-8 content to write.")),
                    required = listOf("path", "content"),
                ),
            )
            .put(
                toolDef(
                    name = "edit_file",
                    description = "Apply a surgical search-and-replace edit to an existing file without rewriting the whole file.",
                    properties = JSONObject()
                        .put("path", propString("Relative file path inside StudyMCP workspace."))
                        .put("old_text", propString("Exact existing text to find."))
                        .put("new_text", propString("Replacement text."))
                        .put("replace_all", propBool("Replace all occurrences instead of requiring a unique match.")),
                    required = listOf("path", "old_text", "new_text"),
                ),
            )
            .put(
                toolDef(
                    name = "delete_file",
                    description = "Delete a file or directory inside the StudyMCP workspace.",
                    properties = JSONObject()
                        .put("path", propString("Relative path to delete.")),
                    required = listOf("path"),
                ),
            )
            .put(
                toolDef(
                    name = "create_directory",
                    description = "Create a folder (including nested parent folders) inside the StudyMCP workspace.",
                    properties = JSONObject()
                        .put("path", propString("Relative folder path to create.")),
                    required = listOf("path"),
                ),
            )
            .put(
                toolDef(
                    name = "run_command",
                    description = "Execute a sandboxed shell command with cwd locked to the StudyMCP workspace (15s timeout, 64KB output cap).",
                    properties = JSONObject()
                        .put("command", propString("Shell command to run inside the workspace folder.")),
                    required = listOf("command"),
                ),
            )
            .put(
                toolDef(
                    name = "link_mindmap_node",
                    description = "Link a node inside a Markdown mind-map file to another .md file, a #heading section, or a start_line-end_line range (persisted as [[target.md...]]).",
                    properties = JSONObject()
                        .put("mindmap_file", propString("Relative path to the mind-map .md file."))
                        .put("node_text", propString("Text snippet identifying the mind-map heading or bullet line."))
                        .put("target_file", propString("Relative path of the .md/.html note file to link."))
                        .put("section", propString("Optional heading text inside target_file (e.g. 'Key Concepts')."))
                        .put("start_line", propInt("Optional 1-indexed start line in target_file."))
                        .put("end_line", propInt("Optional 1-indexed end line in target_file.")),
                    required = listOf("mindmap_file", "node_text", "target_file"),
                ),
            )
            .put(
                toolDef(
                    name = "create_mcq_question",
                    description = "Append a single MCQ question in StudyMCP Quiz Studio format (supports optional multi-step progressive hints and optional explanation).",
                    properties = JSONObject()
                        .put("file", propString("Relative path to the quiz .md file (created automatically if missing)."))
                        .put("question", propString("Question prompt (supports Markdown and LaTeX math)."))
                        .put("options", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")).put("description", "List of 2 to 6 answer options."))
                        .put("answer", propString("Correct option letter (A-F), 0-based index, or exact option text."))
                        .put("hints", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")).put("description", "Optional ordered multi-step hints revealed one per click."))
                        .put("explanation", propString("Optional explanation shown after answering."))
                        .put("title", propString("Optional quiz title used only if creating a new file.")),
                    required = listOf("file", "question", "options", "answer"),
                ),
            )
            .put(
                toolDef(
                    name = "create_mcq_set",
                    description = "Create or append a set/batch of MCQ questions in StudyMCP Quiz Studio format with optional multi-step hints and explanations.",
                    properties = JSONObject()
                        .put("file", propString("Relative path to the quiz .md file."))
                        .put("title", propString("Optional quiz heading title (used when creating or overwriting)."))
                        .put("overwrite", propBool("Overwrite existing file instead of appending. Defaults to false."))
                        .put(
                            "questions",
                            JSONObject()
                                .put("type", "array")
                                .put("description", "Array of MCQ objects: {question, options[], answer, hints[]?, explanation?}.")
                                .put(
                                    "items",
                                    JSONObject()
                                        .put("type", "object")
                                        .put(
                                            "properties",
                                            JSONObject()
                                                .put("question", propString("Question text."))
                                                .put("options", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                                                .put("answer", propString("Correct option letter (A-F) or text."))
                                                .put("hints", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                                                .put("explanation", propString("Optional explanation.")),
                                        )
                                        .put("required", JSONArray(listOf("question", "options", "answer"))),
                                ),
                        ),
                    required = listOf("file", "questions"),
                ),
            )
            .put(
                toolDef(
                    name = "create_mindmap",
                    description = "Create a dedicated StudyMCP mind-map .md file from a strict structured outline or JSON node tree. Automatically self-corrects minor bracket, parenthesis, bullet, and indentation errors.",
                    properties = JSONObject()
                        .put("file", propString("Relative path for the mind-map .md file (e.g. Organic_MindMap.md)."))
                        .put("title", propString("Root title of the mind map."))
                        .put("content", propString("Optional Markdown outline using ## headings and 2-space indented '-' bullets (links like [[Note.md#Section]] supported)."))
                        .put(
                            "nodes",
                            JSONObject()
                                .put("type", "array")
                                .put("description", "Optional structured JSON branch array: [{label, link?, children?: [...]}].")
                                .put("items", JSONObject().put("type", "object")),
                        ),
                    required = listOf("file", "title"),
                ),
            )

        return jsonRpcResult(id, JSONObject().put("tools", tools))
    }

    private fun handleToolsCall(id: Any?, params: JSONObject): String {
        val toolName = params.optString("name", "")
        val args = params.optJSONObject("arguments") ?: JSONObject()
        ServerStateHolder.recordToolCall(toolName)
        ServerStateHolder.log(LogLevel.MCP, "TOOL", "→ $toolName(${args.toString().take(120)})")

        return try {
            val output = when (toolName) {
                "list_files" -> {
                    val path = args.optString("path", "")
                    val recursive = args.optBoolean("recursive", true)
                    val items = workspace.listFiles(path, recursive)
                    if (items.isEmpty()) {
                        "Workspace directory is empty."
                    } else {
                        val sb = StringBuilder()
                        sb.appendLine("Workspace: ${workspace.displayPath()} (${items.size} entries)")
                        for (item in items) {
                            val typeTag = if (item.isDirectory) "DIR " else "FILE"
                            val size = if (item.isDirectory) "-" else WorkspaceManager.formatSize(item.sizeBytes)
                            sb.appendLine("$typeTag | $size | ${item.relativePath}")
                        }
                        sb.toString().trimEnd()
                    }
                }

                "read_file" -> {
                    val path = args.getString("path")
                    val startLine = if (args.has("start_line") && !args.isNull("start_line")) args.getInt("start_line") else null
                    val endLine = if (args.has("end_line") && !args.isNull("end_line")) args.getInt("end_line") else null
                    val lineNums = args.optBoolean("line_numbers", true)
                    workspace.readFilePartial(path, startLine, endLine, lineNums)
                }

                "search_files" -> {
                    val query = args.getString("query")
                    val path = args.optString("path", "")
                    val isRegex = args.optBoolean("regex", false)
                    val caseSensitive = args.optBoolean("case_sensitive", false)
                    val contextLines = args.optInt("context_lines", 1)
                    val maxResults = args.optInt("max_results", 50)
                    workspace.searchFiles(query, path, isRegex, caseSensitive, contextLines, maxResults)
                }

                "write_file" -> {
                    val path = args.getString("path")
                    val content = args.getString("content")
                    workspace.writeFile(path, content)
                }

                "edit_file" -> {
                    val path = args.getString("path")
                    val oldText = args.getString("old_text")
                    val newText = args.getString("new_text")
                    val replaceAll = args.optBoolean("replace_all", false)
                    workspace.editFile(path, oldText, newText, replaceAll)
                }

                "delete_file" -> {
                    workspace.deletePath(args.getString("path"))
                }

                "create_directory" -> {
                    workspace.createDirectory(args.getString("path"))
                }

                "run_command" -> {
                    if (!shellEnabledProvider()) {
                        throw SecurityException("Shell command execution is currently disabled in StudyMCP settings.")
                    }
                    executeSandboxedCommand(args.getString("command"))
                }

                "link_mindmap_node" -> {
                    val mmFile = args.getString("mindmap_file")
                    val nodeText = args.getString("node_text").trim()
                    val targetFile = args.getString("target_file").trim()
                    val section = args.optString("section", "").trim()
                    val startLine = if (args.has("start_line") && !args.isNull("start_line")) args.getInt("start_line") else null
                    val endLine = if (args.has("end_line") && !args.isNull("end_line")) args.getInt("end_line") else null

                    require(nodeText.isNotEmpty()) { "node_text must not be empty." }
                    // Verify both files stay inside workspace
                    workspace.resolveSafe(mmFile)
                    workspace.resolveSafe(targetFile)

                    val ref = when {
                        section.isNotEmpty() -> "$targetFile#$section"
                        startLine != null && endLine != null -> "$targetFile:$startLine-$endLine"
                        startLine != null -> "$targetFile:$startLine"
                        else -> targetFile
                    }
                    val wikiLink = "[[$ref]]"
                    val lines = workspace.readFileRaw(mmFile).replace("\r\n", "\n").split("\n").toMutableList()
                    val idx = lines.indexOfFirst { it.contains(nodeText, ignoreCase = true) }
                    require(idx >= 0) { "Could not find mind-map node matching \"$nodeText\" in $mmFile." }

                    val cleaned = lines[idx].replace(Regex("""\s*\[\[[^\]]+\]\]"""), "")
                    lines[idx] = "$cleaned $wikiLink"
                    workspace.writeFile(mmFile, lines.joinToString("\n"))
                    "Linked node on line ${idx + 1} of $mmFile to $wikiLink"
                }

                "create_mcq_question" -> {
                    val file = args.getString("file").trim()
                    val title = args.optString("title", "").trim()
                    workspace.resolveSafe(file)
                    val existing = runCatching { workspace.readFileRaw(file) }.getOrDefault("")
                    val startNum = countExistingQuestions(existing) + 1
                    val formatted = formatMcqBlock(startNum, args)

                    val sb = StringBuilder()
                    if (existing.isBlank()) {
                        val heading = title.ifEmpty { file.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ') }
                        sb.appendLine("# $heading").appendLine()
                    } else {
                        sb.appendLine(existing.trimEnd()).appendLine()
                    }
                    sb.append(formatted)
                    workspace.writeFile(file, sb.toString())
                    "Added Q$startNum to $file"
                }

                "create_mcq_set" -> {
                    val file = args.getString("file").trim()
                    val title = args.optString("title", "").trim()
                    val overwrite = args.optBoolean("overwrite", false)
                    val questions = args.getJSONArray("questions")
                    require(questions.length() > 0) { "questions array must not be empty." }
                    workspace.resolveSafe(file)

                    val existing = if (overwrite) "" else runCatching { workspace.readFileRaw(file) }.getOrDefault("")
                    var nextNum = countExistingQuestions(existing) + 1

                    val sb = StringBuilder()
                    if (existing.isBlank()) {
                        val heading = title.ifEmpty { file.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ') }
                        sb.appendLine("# $heading").appendLine()
                    } else {
                        sb.appendLine(existing.trimEnd()).appendLine()
                    }

                    for (i in 0 until questions.length()) {
                        val item = questions.getJSONObject(i)
                        sb.append(formatMcqBlock(nextNum++, item))
                        if (i < questions.length() - 1) sb.appendLine()
                    }
                    workspace.writeFile(file, sb.toString())
                    "Saved ${questions.length()} MCQ question(s) to $file"
                }

                "create_mindmap" -> {
                    val file = args.getString("file").trim()
                    val rawTitle = args.getString("title").trim()
                    val rawContent = args.optString("content", "")
                    val nodesArr = args.optJSONArray("nodes")
                    require(rawTitle.isNotEmpty()) { "title must not be empty." }
                    require(rawContent.isNotBlank() || (nodesArr != null && nodesArr.length() > 0)) {
                        "Provide either 'content' (Markdown outline) or 'nodes' (JSON tree array)."
                    }
                    workspace.resolveSafe(file)

                    val corrections = mutableListOf<String>()
                    val fixedTitle = selfCorrectLineBrackets(rawTitle, corrections)
                    val bodyBuilder = StringBuilder()
                    bodyBuilder.appendLine("# $fixedTitle")
                    bodyBuilder.appendLine()

                    if (nodesArr != null && nodesArr.length() > 0) {
                        appendMindMapJsonNodes(bodyBuilder, nodesArr, depth = 0, corrections = corrections)
                    } else {
                        val normalized = selfCorrectMindMapOutline(rawContent, corrections)
                        bodyBuilder.append(normalized)
                    }

                    workspace.writeFile(file, bodyBuilder.toString().trimEnd() + "\n")
                    if (corrections.isEmpty()) {
                        "Created mind map $file cleanly."
                    } else {
                        "Created mind map $file with ${corrections.size} auto-correction(s): ${corrections.take(5).joinToString("; ")}"
                    }
                }

                else -> throw IllegalArgumentException("Unknown tool: $toolName")
            }

            ServerStateHolder.log(LogLevel.SUCCESS, "TOOL", "✓ $toolName completed")
            jsonRpcResult(
                id,
                JSONObject()
                    .put(
                        "content",
                        JSONArray().put(
                            JSONObject()
                                .put("type", "text")
                                .put("text", output),
                        ),
                    )
                    .put("isError", false),
            )
        } catch (e: Exception) {
            val msg = e.message ?: "Tool execution failed"
            ServerStateHolder.log(LogLevel.ERROR, "TOOL", "✗ $toolName: $msg")
            jsonRpcResult(
                id,
                JSONObject()
                    .put(
                        "content",
                        JSONArray().put(
                            JSONObject()
                                .put("type", "text")
                                .put("text", "Error: $msg"),
                        ),
                    )
                    .put("isError", true),
            )
        }
    }

    private fun handleResourcesList(id: Any?): String {
        val resources = JSONArray()
        for (file in workspace.listFiles(recursive = true)) {
            if (file.isDirectory) continue
            val mime = when (file.extension) {
                "md", "markdown" -> "text/markdown"
                "html", "htm" -> "text/html"
                "json" -> "application/json"
                else -> "text/plain"
            }
            resources.put(
                JSONObject()
                    .put("uri", "studymcp:///${file.relativePath}")
                    .put("name", file.name)
                    .put("mimeType", mime),
            )
        }
        return jsonRpcResult(id, JSONObject().put("resources", resources))
    }

    private fun handleResourcesRead(id: Any?, params: JSONObject): String {
        val uri = params.optString("uri", "")
        val relPath = uri.removePrefix("studymcp:///").removePrefix("file://")
        return try {
            val text = workspace.readFileRaw(relPath)
            val contents = JSONArray().put(
                JSONObject()
                    .put("uri", uri)
                    .put("mimeType", "text/plain")
                    .put("text", text),
            )
            jsonRpcResult(id, JSONObject().put("contents", contents))
        } catch (e: Exception) {
            jsonRpcError(id, -32002, e.message ?: "Resource not found")
        }
    }

    private fun executeSandboxedCommand(rawCommand: String): String {
        val command = rawCommand.trim()
        require(command.isNotEmpty()) { "command must not be empty." }
        require(command.length <= 4096) { "command exceeds maximum length (4096 chars)." }

        val lower = command.lowercase()
        for (pattern in BLOCKED_COMMAND_PATTERNS) {
            if (pattern.containsMatchIn(lower)) {
                throw SecurityException("Blocked unsafe command pattern for device safety.")
            }
        }

        val startMs = System.currentTimeMillis()
        val process = ProcessBuilder("/system/bin/sh", "-c", command)
            .directory(workspace.dedicatedDir)
            .redirectErrorStream(false)
            .start()

        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()

        val outThread = Thread {
            copyLimited(process.inputStream, stdoutBuf, MAX_OUTPUT_BYTES)
        }
        val errThread = Thread {
            copyLimited(process.errorStream, stderrBuf, MAX_OUTPUT_BYTES)
        }
        outThread.start()
        errThread.start()

        val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
        }
        outThread.join(1000)
        errThread.join(1000)

        val elapsed = System.currentTimeMillis() - startMs
        val stdout = stdoutBuf.toString(Charsets.UTF_8.name())
        val stderr = stderrBuf.toString(Charsets.UTF_8.name())
        val exitCode = if (finished) process.exitValue() else -1

        val sb = StringBuilder()
        sb.appendLine("exit_code: $exitCode | duration_ms: $elapsed | cwd: ${workspace.displayPath()}")
        if (!finished) {
            sb.appendLine("[Command timed out after ${COMMAND_TIMEOUT_SECONDS}s]")
        }
        if (stdout.isNotEmpty()) {
            sb.appendLine("--- stdout ---")
            sb.appendLine(stdout.trimEnd())
        }
        if (stderr.isNotEmpty()) {
            sb.appendLine("--- stderr ---")
            sb.appendLine(stderr.trimEnd())
        }
        if (stdout.isEmpty() && stderr.isEmpty() && finished) {
            sb.append("(no output)")
        }
        return sb.toString().trimEnd()
    }

    private fun copyLimited(input: java.io.InputStream, output: ByteArrayOutputStream, limit: Int) {
        val buffer = ByteArray(4096)
        var total = 0
        try {
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                val remaining = limit - total
                if (remaining > 0) {
                    val toWrite = minOf(read, remaining)
                    output.write(buffer, 0, toWrite)
                    total += toWrite
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun countExistingQuestions(markdown: String): Int {
        if (markdown.isBlank()) return 0
        return Regex("""(?m)^Q\d+[.:)]""").findAll(markdown).count()
    }

    private fun resolveAnswerLetter(rawAnswer: String, options: List<String>): String {
        val trimmed = rawAnswer.trim()
        val singleLetter = trimmed.uppercase().removePrefix("(").removeSuffix(")")
        if (singleLetter.length == 1 && singleLetter[0] in 'A'..'F') {
            val idx = singleLetter[0] - 'A'
            if (idx < options.size) return singleLetter
        }
        val numIdx = trimmed.toIntOrNull()
        if (numIdx != null && numIdx in options.indices) {
            return ('A' + numIdx).toString()
        }
        val matchIdx = options.indexOfFirst { it.equals(trimmed, ignoreCase = true) }
        if (matchIdx >= 0) {
            return ('A' + matchIdx).toString()
        }
        throw IllegalArgumentException("Invalid answer \"$rawAnswer\". Use option letter A-${'A' + (options.size - 1)} or matching option text.")
    }

    private fun formatMcqBlock(number: Int, obj: JSONObject): String {
        val question = obj.getString("question").trim()
        require(question.isNotEmpty()) { "question must not be empty." }
        val optArr = obj.getJSONArray("options")
        require(optArr.length() in 2..6) { "options must contain between 2 and 6 items." }
        val options = (0 until optArr.length()).map { optArr.getString(it).trim() }
        val answerRaw = obj.opt("answer")?.toString().orEmpty()
        val answerLetter = resolveAnswerLetter(answerRaw, options)
        val explanation = obj.optString("explanation", "").trim()
        val hintsArr = obj.optJSONArray("hints")

        val sb = StringBuilder()
        sb.appendLine("Q$number. $question")
        options.forEachIndexed { idx, opt ->
            sb.appendLine("- ${'A' + idx}) $opt")
        }
        if (hintsArr != null) {
            var hNum = 1
            for (i in 0 until hintsArr.length()) {
                val hint = hintsArr.optString(i, "").trim()
                if (hint.isNotEmpty()) {
                    sb.appendLine("Hint ${hNum++}: $hint")
                }
            }
        }
        sb.appendLine("Answer: $answerLetter")
        if (explanation.isNotEmpty()) {
            sb.appendLine("Explanation: $explanation")
        }
        return sb.toString()
    }

    private fun selfCorrectLineBrackets(line: String, corrections: MutableList<String>): String {
        var s = line.trim()
        // Collapse accidental triple brackets like [[[file.md]]] -> [[file.md]]
        val collapsed = s.replace(Regex("""\[{3,}"""), "[[").replace(Regex("""\]{3,}"""), "]]")
        if (collapsed != s) {
            corrections += "collapsed extra brackets"
            s = collapsed
        }

        // Balance unmatched ( ), [ ], { }
        val pairs = listOf('(' to ')', '[' to ']', '{' to '}')
        for ((open, close) in pairs) {
            val openCount = s.count { it == open }
            val closeCount = s.count { it == close }
            if (openCount > closeCount) {
                s += close.toString().repeat(openCount - closeCount)
                corrections += "closed missing '$close'"
            } else if (closeCount > openCount) {
                var extra = closeCount - openCount
                val sb = StringBuilder()
                for (ch in s) {
                    if (ch == close && extra > 0) {
                        extra--
                    } else {
                        sb.append(ch)
                    }
                }
                s = sb.toString()
                corrections += "removed stray '$close'"
            }
        }
        return s
    }

    private fun selfCorrectMindMapOutline(raw: String, corrections: MutableList<String>): String {
        val out = mutableListOf<String>()
        val lines = raw.replace("\r\n", "\n").replace("\t", "  ").split("\n")
        for (rawLine in lines) {
            if (rawLine.isBlank()) {
                if (out.isNotEmpty() && out.last().isNotBlank()) out += ""
                continue
            }
            val leadingSpaces = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
            var trimmed = rawLine.trim()

            // Convert alternate bullet characters (*, •, –) to '-'
            if (trimmed.startsWith("* ") || trimmed.startsWith("• ") || trimmed.startsWith("– ")) {
                trimmed = "- " + trimmed.substring(2).trim()
                corrections += "normalized bullet marker"
            }

            if (trimmed.startsWith("#")) {
                val fixed = selfCorrectLineBrackets(trimmed, corrections)
                // Avoid duplicate H1 root headings inside outline body
                val normalizedHeading = if (fixed.startsWith("# ")) "## " + fixed.substring(2) else fixed
                if (normalizedHeading != fixed) corrections += "demoted nested H1 to H2"
                out += normalizedHeading
            } else if (trimmed.startsWith("- ")) {
                val fixed = selfCorrectLineBrackets(trimmed, corrections)
                val snappedIndent = (leadingSpaces / 2) * 2
                if (snappedIndent != leadingSpaces) corrections += "snapped odd indent"
                out += " ".repeat(snappedIndent) + fixed
            } else {
                val fixed = selfCorrectLineBrackets(trimmed, corrections)
                val snappedIndent = (leadingSpaces / 2) * 2
                out += " ".repeat(snappedIndent) + "- " + fixed
                corrections += "prefixed plain line with '- '"
            }
        }
        return out.joinToString("\n")
    }

    private fun appendMindMapJsonNodes(
        sb: StringBuilder,
        arr: JSONArray,
        depth: Int,
        corrections: MutableList<String>,
    ) {
        for (i in 0 until arr.length()) {
            val node = arr.optJSONObject(i) ?: continue
            val labelRaw = node.optString("label", node.optString("title", "")).trim()
            if (labelRaw.isEmpty()) continue
            val label = selfCorrectLineBrackets(labelRaw, corrections)
            val link = node.optString("link", "").trim()
            val suffix = if (link.isNotEmpty()) " [[$link]]" else ""

            if (depth == 0) {
                sb.appendLine("## $label$suffix")
            } else {
                sb.appendLine("  ".repeat((depth - 1).coerceAtMost(6)) + "- $label$suffix")
            }
            val children = node.optJSONArray("children")
            if (children != null && children.length() > 0) {
                appendMindMapJsonNodes(sb, children, depth + 1, corrections)
            }
            if (depth == 0) sb.appendLine()
        }
    }

    private fun toolDef(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>,
    ): JSONObject {
        val schema = JSONObject()
            .put("type", "object")
            .put("properties", properties)
        if (required.isNotEmpty()) {
            schema.put("required", JSONArray(required))
        }
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("inputSchema", schema)
    }

    private fun propString(desc: String) = JSONObject().put("type", "string").put("description", desc)
    private fun propInt(desc: String) = JSONObject().put("type", "integer").put("description", desc)
    private fun propBool(desc: String) = JSONObject().put("type", "boolean").put("description", desc)

    private fun jsonRpcResult(id: Any?, result: JSONObject): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put("result", result)
            .toString()

    private fun jsonRpcError(id: Any?, code: Int, message: String): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id ?: JSONObject.NULL)
            .put(
                "error",
                JSONObject()
                    .put("code", code)
                    .put("message", message),
            )
            .toString()

    companion object {
        private const val MAX_OUTPUT_BYTES = 64 * 1024
        private const val COMMAND_TIMEOUT_SECONDS = 15L

        private val BLOCKED_COMMAND_PATTERNS = listOf(
            Regex("""\brm\s+-[a-z]*r[a-z]*f?\s+/(\s|$)"""),
            Regex("""\b(su|sudo|doas)\b"""),
            Regex("""\b(mkfs|fdisk|dd\s+if=|reboot|shutdown|poweroff)\b"""),
            Regex("""\bchmod\s+777\s+/"""),
            Regex("""\bcurl\b.*\|\s*(sh|bash)"""),
            Regex("""\bwget\b.*\|\s*(sh|bash)"""),
        )
    }
}

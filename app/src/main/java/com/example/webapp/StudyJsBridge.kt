package com.example.webapp

import android.webkit.JavascriptInterface
import com.example.core.WorkspaceManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android <-> JavaScript bridge exposed to the bundled local Study Hub webapp as `window.StudyBridge`.
 */
class StudyJsBridge(
    private val workspace: WorkspaceManager,
    private val onExit: (() -> Unit)? = null,
) {

    @JavascriptInterface
    fun exitStudyHub() {
        onExit?.invoke()
    }

    @JavascriptInterface
    fun getStorageInfo(): String {
        val files = workspace.listFiles(recursive = true).filter { !it.isDirectory }
        return JSONObject()
            .put("workspacePath", workspace.displayPath())
            .put("hasAllFilesAccess", workspace.hasAllFilesAccess())
            .put("totalFiles", files.size)
            .put("markdownCount", files.count { it.extension in listOf("md", "markdown") })
            .put("htmlCount", files.count { it.extension in listOf("html", "htm") })
            .put("jsonCount", files.count { it.extension == "json" })
            .toString()
    }

    @JavascriptInterface
    fun listFiles(): String {
        val arr = JSONArray()
        val files = workspace.listFiles(recursive = true)
            .filter { !it.isDirectory && it.extension in SUPPORTED_EXTENSIONS }
        for (f in files) {
            arr.put(
                JSONObject()
                    .put("path", f.relativePath)
                    .put("name", f.name)
                    .put("ext", f.extension)
                    .put("size", f.sizeBytes)
                    .put("sizeLabel", WorkspaceManager.formatSize(f.sizeBytes))
                    .put("modified", WorkspaceManager.formatDate(f.lastModified)),
            )
        }
        return arr.toString()
    }

    @JavascriptInterface
    fun readFile(relativePath: String): String {
        return try {
            val content = workspace.readFileRaw(relativePath)
            JSONObject()
                .put("ok", true)
                .put("path", relativePath)
                .put("content", content)
                .toString()
        } catch (e: Exception) {
            JSONObject()
                .put("ok", false)
                .put("error", e.message ?: "Failed to read file")
                .toString()
        }
    }

    @JavascriptInterface
    fun saveFile(relativePath: String, content: String): String {
        return try {
            val msg = workspace.writeFile(relativePath, content)
            JSONObject()
                .put("ok", true)
                .put("message", msg)
                .toString()
        } catch (e: Exception) {
            JSONObject()
                .put("ok", false)
                .put("error", e.message ?: "Failed to save file")
                .toString()
        }
    }

    companion object {
        private val SUPPORTED_EXTENSIONS = setOf("md", "markdown", "html", "htm", "json", "txt")
    }
}

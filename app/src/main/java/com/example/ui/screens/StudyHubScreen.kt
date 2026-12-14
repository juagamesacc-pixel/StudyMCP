package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.LogLevel
import com.example.core.ServerStateHolder
import com.example.core.WorkspaceManager
import com.example.webapp.StudyJsBridge
import org.json.JSONObject

private fun loadBundledWebAppHtml(context: Context): String {
    val html = context.assets.open("webapp/index.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
    val css = context.assets.open("webapp/styles.css").bufferedReader(Charsets.UTF_8).use { it.readText() }
    val js = context.assets.open("webapp/app.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
    val fontFaceCss = runCatching {
        val bytes = context.resources.openRawResource(R.font.inter).use { it.readBytes() }
        val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
        """
        @font-face {
          font-family: 'Inter';
          src: url('data:font/ttf;base64,$b64') format('truetype');
          font-weight: 100 900;
          font-style: normal;
          font-display: swap;
        }
        """.trimIndent()
    }.getOrDefault("")
    return html
        .replace("""<link rel="stylesheet" href="styles.css" />""", "<style>\n$fontFaceCss\n$css\n</style>")
        .replace("""<script src="app.js"></script>""", "<script>\n$js\n</script>")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun StudyHubScreen(
    workspaceManager: WorkspaceManager,
    initialFilePath: String? = null,
    onExit: () -> Unit = {},
) {
    val context = LocalContext.current
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val bridge = remember(workspaceManager, onExit) {
        StudyJsBridge(
            workspace = workspaceManager,
            onExit = { mainHandler.post { onExit() } },
        )
    }
    val bundledHtml = remember(context) {
        runCatching { loadBundledWebAppHtml(context) }
            .getOrElse { "<html><body style='background:#0b1220;color:#e2e8f0;padding:24px;font-family:sans-serif;'><h3>Failed to load Study Hub</h3><p>${it.message}</p></body></html>" }
    }

    var reloadKey by remember { mutableIntStateOf(0) }
    var rendererCrashed by remember { mutableStateOf(false) }

    BackHandler(onBack = onExit)

    if (rendererCrashed) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Study Hub renderer restarted",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "The WebView renderer was stopped by the system. Tap below to reload.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    rendererCrashed = false
                    reloadKey++
                },
                modifier = Modifier.testTag("reload_study_hub_button"),
            ) {
                Text("Reload Study Hub")
            }
        }
        return
    }

    key(reloadKey) {
        var webViewRef by remember { mutableStateOf<WebView?>(null) }

        DisposableEffect(Unit) {
            onDispose {
                webViewRef?.let { wv ->
                    runCatching {
                        wv.stopLoading()
                        wv.removeJavascriptInterface("StudyBridge")
                        wv.webChromeClient = null
                        wv.loadUrl("about:blank")
                        wv.clearHistory()
                        wv.removeAllViews()
                        wv.destroy()
                    }
                }
                webViewRef = null
            }
        }

        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(0xFF0B1220.toInt())
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            safeBrowsingEnabled = false
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (!initialFilePath.isNullOrBlank()) {
                                val quoted = JSONObject.quote(initialFilePath)
                                view?.evaluateJavascript(
                                    "window.openStudyFile && window.openStudyFile($quoted);",
                                    null,
                                )
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?,
                        ): Boolean {
                            rendererCrashed = true
                            runCatching {
                                view?.removeJavascriptInterface("StudyBridge")
                                view?.destroy()
                            }
                            webViewRef = null
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                ServerStateHolder.log(
                                    LogLevel.ERROR,
                                    "WEBAPP",
                                    "${consoleMessage.message()} (line ${consoleMessage.lineNumber()})",
                                )
                            }
                            return super.onConsoleMessage(consoleMessage)
                        }
                    }
                    addJavascriptInterface(bridge, "StudyBridge")
                    loadDataWithBaseURL(
                        "https://studymcp.local/",
                        bundledHtml,
                        "text/html",
                        "UTF-8",
                        null,
                    )
                    webViewRef = this
                }
            },
            update = { view ->
                if (!initialFilePath.isNullOrBlank()) {
                    val quoted = JSONObject.quote(initialFilePath)
                    view.evaluateJavascript(
                        "window.openStudyFile && window.openStudyFile($quoted);",
                        null,
                    )
                }
            },
        )
    }
}

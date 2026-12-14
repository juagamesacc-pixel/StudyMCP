package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.AppConfig
import com.example.core.LogLevel
import com.example.core.ServerStateHolder
import com.example.core.WorkspaceManager
import com.example.mcp.McpHttpServer
import com.example.mcp.McpToolEngine

class McpForegroundService : Service() {

    private lateinit var appConfig: AppConfig
    private lateinit var workspaceManager: WorkspaceManager
    private var httpServer: McpHttpServer? = null
    private var tunnel: CloudflaredTunnel? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        appConfig = AppConfig(this)
        workspaceManager = WorkspaceManager(this)
        tunnel = CloudflaredTunnel(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAllAndFinish()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_TUNNEL -> {
                val cfg = appConfig.load()
                tunnel?.stop()
                if (cfg.tunnelEnabled && ServerStateHolder.state.value.isRunning) {
                    tunnel?.start(cfg.port)
                }
                return START_STICKY
            }
            else -> {
                startForegroundInternal()
                startServerStack()
                return START_STICKY
            }
        }
    }

    private fun startForegroundInternal() {
        val cfg = appConfig.load()
        val notification = buildNotification(
            text = "Listening on 127.0.0.1:${cfg.port} • ${if (cfg.authRequired) "Bearer Auth" else "No-Auth"}",
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startServerStack() {
        if (ServerStateHolder.state.value.isRunning) return

        acquireWakeLock()
        val cfg = appConfig.load()
        workspaceManager.seedStarterFilesIfNeeded(appConfig)

        val engine = McpToolEngine(
            workspace = workspaceManager,
            shellEnabledProvider = { appConfig.load().shellEnabled },
        )
        val server = McpHttpServer(
            port = cfg.port,
            toolEngine = engine,
            authRequiredProvider = { appConfig.load().authRequired },
            bearerTokenProvider = { appConfig.load().bearerToken },
        )
        try {
            server.start()
            httpServer = server
            ServerStateHolder.update {
                it.copy(
                    isRunning = true,
                    port = cfg.port,
                    authRequired = cfg.authRequired,
                    shellEnabled = cfg.shellEnabled,
                    tunnelEnabled = cfg.tunnelEnabled,
                    startedAtMillis = System.currentTimeMillis(),
                    workspacePath = workspaceManager.displayPath(),
                    hasAllFilesAccess = workspaceManager.hasAllFilesAccess(),
                )
            }
            if (cfg.tunnelEnabled) {
                tunnel?.start(cfg.port)
            } else {
                ServerStateHolder.log(LogLevel.INFO, "TUNNEL", "Tunnel disabled in settings; running local-only.")
            }
        } catch (e: Exception) {
            ServerStateHolder.log(LogLevel.ERROR, "SERVICE", "Failed to start server: ${e.message}")
            stopAllAndFinish()
        }
    }

    private fun stopAllAndFinish() {
        tunnel?.stop()
        httpServer?.stop()
        httpServer = null
        releaseWakeLock()
        ServerStateHolder.update {
            it.copy(
                isRunning = false,
                startedAtMillis = 0L,
                activeSseClients = 0,
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StudyMCP::ServerWakeLock").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L) // safety cap: 6 hours
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, McpForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_mcp)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.action_stop), stopPending)
            .build()
    }

    override fun onDestroy() {
        tunnel?.stop()
        httpServer?.stop()
        releaseWakeLock()
        ServerStateHolder.update { it.copy(isRunning = false, startedAtMillis = 0L) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "studymcp_server_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.example.action.START_MCP"
        const val ACTION_STOP = "com.example.action.STOP_MCP"
        const val ACTION_REFRESH_TUNNEL = "com.example.action.REFRESH_TUNNEL"

        fun start(context: Context) {
            val intent = Intent(context, McpForegroundService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, McpForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun restartTunnel(context: Context) {
            val intent = Intent(context, McpForegroundService::class.java).apply {
                action = ACTION_REFRESH_TUNNEL
            }
            context.startService(intent)
        }
    }
}

package com.example.core

import android.content.Context
import android.content.SharedPreferences
import java.security.SecureRandom

data class ServerConfig(
    val port: Int = 8765,
    val authRequired: Boolean = true,
    val bearerToken: String = "",
    val shellEnabled: Boolean = true,
    val tunnelEnabled: Boolean = true,
)

class AppConfig(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): ServerConfig {
        var token = prefs.getString(KEY_BEARER_TOKEN, null)
        if (token.isNullOrBlank()) {
            token = generateToken()
            prefs.edit().putString(KEY_BEARER_TOKEN, token).apply()
        }
        return ServerConfig(
            port = prefs.getInt(KEY_PORT, DEFAULT_PORT).coerceIn(1024, 65535),
            authRequired = prefs.getBoolean(KEY_AUTH_REQUIRED, true),
            bearerToken = token,
            shellEnabled = prefs.getBoolean(KEY_SHELL_ENABLED, true),
            tunnelEnabled = prefs.getBoolean(KEY_TUNNEL_ENABLED, true),
        )
    }

    fun setPort(port: Int) {
        prefs.edit().putInt(KEY_PORT, port.coerceIn(1024, 65535)).apply()
    }

    fun setAuthRequired(required: Boolean) {
        prefs.edit().putBoolean(KEY_AUTH_REQUIRED, required).apply()
    }

    fun setShellEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHELL_ENABLED, enabled).apply()
    }

    fun setTunnelEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TUNNEL_ENABLED, enabled).apply()
    }

    fun regenerateToken(): String {
        val token = generateToken()
        prefs.edit().putString(KEY_BEARER_TOKEN, token).apply()
        return token
    }

    fun hasSeededStarterFiles(): Boolean = prefs.getBoolean(KEY_STARTER_SEEDED, false)

    fun markStarterFilesSeeded() {
        prefs.edit().putBoolean(KEY_STARTER_SEEDED, true).apply()
    }

    companion object {
        private const val PREFS_NAME = "studymcp_prefs"
        private const val KEY_PORT = "server_port"
        private const val KEY_AUTH_REQUIRED = "auth_required"
        private const val KEY_BEARER_TOKEN = "bearer_token"
        private const val KEY_SHELL_ENABLED = "shell_enabled"
        private const val KEY_TUNNEL_ENABLED = "tunnel_enabled"
        private const val KEY_STARTER_SEEDED = "starter_seeded"
        const val DEFAULT_PORT = 8765

        fun generateToken(): String {
            val bytes = ByteArray(24)
            SecureRandom().nextBytes(bytes)
            val hex = bytes.joinToString("") { "%02x".format(it) }
            return "smcp_$hex"
        }
    }
}

package com.moyu.browser.download

import android.content.Context
import android.content.SharedPreferences

/** 下载配置：连接数等，持久化到 SharedPreferences */
object DownloadSettings {

    private const val PREF_NAME = "moyu_browser_download"
    private const val KEY_CONNECTIONS = "connections"
    private const val DEFAULT_CONNECTIONS = 8

    private lateinit var prefs: SharedPreferences

    /** 可选档位，避免用户设置过高导致源站拒绝或手机负载过大 */
    val options = listOf(2, 4, 8, 12, 16, 24, 32)

    fun init(context: Context) {
        if (!::prefs.isInitialized) {
            prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        }
    }

    var connections: Int
        get() {
            if (!::prefs.isInitialized) return DEFAULT_CONNECTIONS
            val value = prefs.getInt(KEY_CONNECTIONS, DEFAULT_CONNECTIONS)
            return value.takeIf { it in options } ?: DEFAULT_CONNECTIONS
        }
        set(value) {
            if (!::prefs.isInitialized) return
            prefs.edit().putInt(KEY_CONNECTIONS, value.coerceIn(1, 32)).apply()
        }
}

package com.mom.bus.data

import android.content.Context
import com.mom.bus.core.AppConfig
import com.mom.bus.core.ConfigJson
import java.io.File

/**
 * The configuration: the copy bundled with the app, replaced by the server's once that is newer.
 * Lines, directions, stops and the fitted model all live in it, so new content needs no new app.
 */
class ConfigStore(context: Context) {
    private val assets = context.assets
    private val saved = File(context.filesDir, "config.json")

    fun load(): AppConfig {
        val bundled = ConfigJson.parse(assets.open("config.json").bufferedReader().use { it.readText() })
        if (!saved.exists()) return bundled
        return try {
            ConfigJson.parse(saved.readText())
        } catch (error: Exception) {
            saved.delete()
            bundled
        }
    }

    /** The server's configuration when it is newer than [current], else null. Blocking; never throws. */
    fun refresh(current: AppConfig): AppConfig? {
        if (current.configUrl.isBlank()) return null
        return try {
            val text = Http.get(current.configUrl)
            val remote = ConfigJson.parse(text)
            if (remote.version > current.version) {
                saved.writeText(text)
                remote
            } else {
                null
            }
        } catch (error: Exception) {
            null
        }
    }
}

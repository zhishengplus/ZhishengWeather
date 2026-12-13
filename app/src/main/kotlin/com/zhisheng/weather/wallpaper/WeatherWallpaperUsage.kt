package com.zhisheng.weather.wallpaper

import android.app.WallpaperManager
import android.content.Context

/** The applied wallpaper is a desktop consumer even when there are no widgets. */
internal object WeatherWallpaperUsage {
    private val engines = WallpaperEngineRegistry()
    fun started(token: Any) = engines.start(token)
    fun stopped(token: Any) = engines.stop(token)
    fun active(context: Context): Boolean {
        if (engines.active()) return true
        val manager = WallpaperManager.getInstance(context)
        fun ours(info: android.app.WallpaperInfo?) = info?.let {
            it.packageName == context.packageName && it.serviceName == WeatherWallpaperService::class.java.name
        } == true
        if (try { ours(manager.wallpaperInfo) } catch (_: SecurityException) { false }) return true
        return android.os.Build.VERSION.SDK_INT >= 34 && try {
            ours(manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK))
        } catch (_: SecurityException) { false }
    }
}

/** Multiple actual engines may overlap during surface recreation; previews never enter this set. */
internal class WallpaperEngineRegistry {
    private val engines = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
    @Synchronized fun start(token: Any) { engines.add(token) }
    @Synchronized fun stop(token: Any) { engines.remove(token) }
    @Synchronized fun active(): Boolean = engines.isNotEmpty()
}

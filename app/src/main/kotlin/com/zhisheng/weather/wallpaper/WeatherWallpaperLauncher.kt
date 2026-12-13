package com.zhisheng.weather.wallpaper

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.zhisheng.weather.R

/** Opens a preview only. The system, not this app, asks the user to apply it. */
object WeatherWallpaperLauncher {
    fun open(context: Context) {
        Toast.makeText(context, R.string.weather_wallpaper_description, Toast.LENGTH_LONG).show()
        // HyperOS can silently reject CHANGE_LIVE_WALLPAPER even with
        // SET_WALLPAPER granted. Its standard chooser still opens the preview.
        val manufacturer = android.os.Build.MANUFACTURER
        if (manufacturer.equals("Xiaomi", ignoreCase = true) ||
            manufacturer.equals("Redmi", ignoreCase = true) ||
            manufacturer.equals("POCO", ignoreCase = true)) {
            openChooser(context)
            return
        }
        val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(context, WeatherWallpaperService::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(preview)
        } catch (_: android.content.ActivityNotFoundException) {
            openChooser(context)
        } catch (_: SecurityException) {
            openChooser(context)
        }
    }

    private fun openChooser(context: Context) {
        try {
            context.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "当前系统不支持动态壁纸入口", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, "系统限制了动态壁纸，请从系统壁纸设置中选择", Toast.LENGTH_LONG).show()
        }
    }
}

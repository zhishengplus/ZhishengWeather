package com.zhisheng.weather.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.zhisheng.weather.R
import com.zhisheng.weather.data.SettingsRepository
import com.zhisheng.weather.model.WeatherCondition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlin.math.roundToInt

/**
 * 形色 · Material You 异形天气组件。
 *
 * 轮廓随当前城市的实况变化。支持动态配色的桌面从系统调色板解析背景与文字。
 */
class ShapeWeatherWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        async {
            WidgetRefresh.schedule(context)
            WidgetRefresh.request(context, bindingsChanged = true)
            ShapeWeatherWidget.render(context, only = ids.toSet())
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        async { ShapeWeatherWidget.render(context, only = setOf(appWidgetId)) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        WidgetRefresh.schedule(context)
    }

    private fun async(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeout(8_000) { block() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.w("DesktopWeather", "Shape widget redraw deferred", e)
            } finally {
                pending.finish()
            }
        }
    }
}

/** Silhouette + ink per weather. */
internal enum class ShapeMood(val shape: Int, val ink: Int) {
    SUN(R.drawable.widget_shape_sun, R.color.widget_shape_sun_ink),
    NIGHT(R.drawable.widget_shape_night, R.color.widget_shape_night_ink),
    PARTLY(R.drawable.widget_shape_partly, R.color.widget_shape_partly_ink),
    PARTLY_NIGHT(R.drawable.widget_shape_partly_night, R.color.widget_shape_night_ink),
    CLOUD(R.drawable.widget_shape_cloud, R.color.widget_shape_cloud_ink),
    RAIN(R.drawable.widget_shape_rain, R.color.widget_shape_rain_ink),
    STORM(R.drawable.widget_shape_storm, R.color.widget_shape_storm_ink),
    SNOW(R.drawable.widget_shape_snow, R.color.widget_shape_snow_ink),
    FOG(R.drawable.widget_shape_fog, R.color.widget_shape_fog_ink),
    WIND(R.drawable.widget_shape_wind, R.color.widget_shape_wind_ink),
    IDLE(R.drawable.widget_shape_idle, R.color.widget_shape_cloud_ink),
}

internal fun shapeMood(condition: WeatherCondition?): ShapeMood = when (condition) {
    WeatherCondition.CLEAR -> ShapeMood.SUN
    WeatherCondition.CLEAR_NIGHT -> ShapeMood.NIGHT
    WeatherCondition.PARTLY_CLOUDY -> ShapeMood.PARTLY
    WeatherCondition.PARTLY_CLOUDY_NIGHT -> ShapeMood.PARTLY_NIGHT
    WeatherCondition.CLOUDY, WeatherCondition.OVERCAST -> ShapeMood.CLOUD
    WeatherCondition.RAIN, WeatherCondition.DRIZZLE,
    WeatherCondition.FREEZING_RAIN, WeatherCondition.FREEZING_DRIZZLE -> ShapeMood.RAIN
    WeatherCondition.THUNDERSTORM, WeatherCondition.HAIL -> ShapeMood.STORM
    WeatherCondition.SNOW, WeatherCondition.SLEET -> ShapeMood.SNOW
    WeatherCondition.FOG, WeatherCondition.HAZE, WeatherCondition.SAND -> ShapeMood.FOG
    WeatherCondition.WIND -> ShapeMood.WIND
    else -> ShapeMood.IDLE
}

internal object ShapeWeatherWidget {
    private val lock = Mutex()
    private val temperatureTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun ids(c: Context): IntArray = runCatching {
        AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, ShapeWeatherWidgetProvider::class.java))
    }.getOrNull() ?: IntArray(0)

    /** Redraw bound shape widgets from stored weather only; never fetches. Returns the IDs drawn. */
    suspend fun render(c: Context, only: Set<Int>? = null, cityKey: String? = null, except: Set<Int> = emptySet()): Set<Int> =
        lock.withLock {
            val targets = ids(c).filter { (only == null || it in only) && it !in except }
            if (targets.isEmpty()) return@withLock emptySet()
            val snapshot = WidgetRuntime.snapshot(c, WidgetConfig())
            if (cityKey != null && snapshot?.city?.locationKey != cityKey) return@withLock emptySet()
            val unit = SettingsRepository.tempUnit.first()
            val manager = AppWidgetManager.getInstance(c)
            val now = System.currentTimeMillis()
            val drawn = mutableSetOf<Int>()
            for (id in targets) {
                try {
                    manager.updateAppWidget(id, views(c, id, snapshot, manager.getAppWidgetOptions(id), unit, now))
                    drawn += id
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) { Log.w("DesktopWeather", "Shape widget $id unavailable", e) }
            }
            drawn
        }

    internal fun views(c: Context, id: Int, snapshot: WidgetSnapshot?, options: Bundle?, unit: String, now: Long,
                       interactive: Boolean = true): RemoteViews {
        val exact = options?.let(::widgetExactSizes).orEmpty()
        val (landscape, portrait) = legacySizes(options)
        return budgetedWidgetViews(c) { budget ->
            fun one(size: SizeF) = bind(c, id, snapshot, size.width, size.height, unit, now, interactive, budget)
            if (Build.VERSION.SDK_INT >= 31 && exact.isNotEmpty()) {
                RemoteViews(exact.associateWith(::one))
            } else RemoteViews(one(landscape), one(portrait))
        }
    }

    private fun legacySizes(options: Bundle?): Pair<SizeF, SizeF> {
        fun dimension(key: String, fallback: Int) = options?.getInt(key, fallback)?.takeIf { it > 0 } ?: fallback
        val minW = dimension(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 112)
        val minH = dimension(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 112)
        val maxW = dimension(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, minW).coerceAtLeast(minW)
        val maxH = dimension(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, minH).coerceAtLeast(minH)
        return SizeF(maxW.toFloat(), minH.toFloat()) to SizeF(minW.toFloat(), maxH.toFloat())
    }

    private fun degrees(value: Double?, unit: String): String? = value?.takeIf(Double::isFinite)?.let {
        (if (unit == "f") it * 1.8 + 32 else it).roundToInt().toString().replace('-', '−') + "°"
    }

    private fun bind(c: Context, id: Int, snapshot: WidgetSnapshot?, widthDp: Float, heightDp: Float, unit: String,
                     now: Long, interactive: Boolean, budget: WidgetBitmapBudget): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_shape)
        val density = c.resources.displayMetrics.density
        val side = minOf(widthDp, heightDp, 224f)
        fun px(dp: Float) = (dp * density).roundToInt().coerceAtLeast(0)

        if (Build.VERSION.SDK_INT >= 31) {
            v.setViewLayoutWidth(R.id.widget_shape_art, side, TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutHeight(R.id.widget_shape_art, side, TypedValue.COMPLEX_UNIT_DIP)
        } else {
            val padX = px((widthDp - side) / 2f)
            val padY = px((heightDp - side) / 2f)
            v.setViewPadding(R.id.widget_shape_root, padX, padY, padX, padY)
        }

        val weather = snapshot?.weather
        val current = weather?.current
        val condition = current?.condition?.takeIf { it != WeatherCondition.UNKNOWN }
        val mood = shapeMood(condition)
        v.setImageViewResource(R.id.widget_shape_silhouette, mood.shape)
        val badgeVisibility = if (condition == null) View.INVISIBLE else View.VISIBLE
        v.setViewVisibility(R.id.widget_shape_badge, badgeVisibility)
        v.setViewVisibility(R.id.widget_shape_icon, badgeVisibility)

        val today = weather?.todayDaily(now)
        val temperature = degrees(current?.temperature, unit)
        val tempText = temperature ?: "—"
        val label = current?.weatherText?.trim()?.takeIf(String::isNotEmpty) ?: condition?.label
        val high = degrees(today?.high, unit)
        val low = degrees(today?.low, unit)
        val range = if (high != null && low != null) "$high  /  $low" else null
        val city = snapshot?.city?.let { it.name.takeIf(String::isNotBlank) ?: it.displayName }?.takeIf { it.isNotBlank() }
        val stale = current != null && widgetStale(weather, now, WidgetConfig().intervalMinutes)

        // Measure the same typeface used by the layout to fit negatives and three-digit Fahrenheit.
        val numberPaint = Paint().apply {
            typeface = temperatureTypeface
            textSize = 100f
        }
        val tempWidthEm = numberPaint.measureText(tempText) / numberPaint.textSize
        val tempDp = minOf(side * .30f, side * .52f / tempWidthEm)
        val labelDp = (side * .078f).coerceIn(9.5f, 16f)
        val smallDp = (side * .068f).coerceIn(9f, 14f)
        v.setTextViewText(R.id.widget_shape_temp, tempText)
        v.setTextViewTextSize(R.id.widget_shape_temp, TypedValue.COMPLEX_UNIT_DIP, tempDp)

        val conditionText = when {
            city == null -> c.getString(R.string.widget_shape_choose_city)
            stale -> c.getString(R.string.widget_shape_stale)
            temperature == null -> c.getString(R.string.widget_shape_unavailable)
            else -> label ?: c.getString(R.string.widget_shape_unavailable)
        }
        text(v, R.id.widget_shape_condition, conditionText, labelDp)
        text(v, R.id.widget_shape_range, range?.takeIf { side >= 128f && temperature != null && !stale }, smallDp)
        text(v, R.id.widget_shape_city, city?.takeIf { side >= 92f }, smallDp)

        // Text sits a touch below centre to balance the badge's weight at the top-right.
        val padH = px(side * .22f)
        val cityInset = px(side * .0675f)
        v.setViewPadding(R.id.widget_shape_text, padH, px(side * .115f), padH, 0)
        v.setViewPadding(R.id.widget_shape_city, cityInset, 0, cityInset, 0)

        listOf(R.id.widget_shape_temp, R.id.widget_shape_condition, R.id.widget_shape_range, R.id.widget_shape_city)
            .forEach { ink(c, v, it, mood.ink) }

        val nightUi = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (condition != null) {
            WidgetIcons.bind(v, R.id.widget_shape_icon, condition, WidgetIconSet.WUJIE, light = !nightUi,
                sizePx = px(side * .155f).coerceIn(16, 192), bitmapBudget = budget)
        }

        v.setContentDescription(R.id.widget_shape_root, listOfNotNull(city, temperature, label,
            conditionText.takeIf { it != label },
            high?.takeUnless { stale }?.let { c.getString(R.string.widget_shape_high, it) },
            low?.takeUnless { stale }?.let { c.getString(R.string.widget_shape_low, it) }).joinToString("，"))
        if (interactive) runCatching {
            WidgetBinder.action(c, id, WidgetStyle.VISTA, "app", snapshot?.city)
        }.getOrNull()?.let { v.setOnClickPendingIntent(R.id.widget_shape_root, it) }
        return v
    }

    private fun text(v: RemoteViews, viewId: Int, value: String?, sizeDp: Float) {
        if (value.isNullOrEmpty()) { v.setViewVisibility(viewId, View.GONE); return }
        v.setViewVisibility(viewId, View.VISIBLE)
        v.setTextViewText(viewId, value)
        v.setTextViewTextSize(viewId, TypedValue.COMPLEX_UNIT_DIP, sizeDp)
    }

    private fun ink(c: Context, v: RemoteViews, viewId: Int, color: Int) {
        // API 31+: hand the launcher the resource so Material You / dark theme resolve on its side.
        if (Build.VERSION.SDK_INT >= 31) v.setColorStateList(viewId, "setTextColor", color)
        else v.setTextColor(viewId, c.getColor(color))
    }
}

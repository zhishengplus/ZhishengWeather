package com.zhisheng.weather.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.zhisheng.weather.R
import com.zhisheng.weather.data.LunarCalendar
import com.zhisheng.weather.data.lunar.CalendarWeekStart
import com.zhisheng.weather.model.*
import com.zhisheng.weather.ui.Fmt
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Shared by the launcher and editor: the preview is the actual widget. */
/** View ids for one forecast cell: generic ids for inflated cells, or a fixed slot in the shell XML. */
internal data class CellIds(val root: Int, val label: Int, val icon: Int, val temp: Int, val extra: Int,
                            val sublabel: Int = 0, val drop: Int = 0, val chart: Int = R.id.widget_cell_chart,
                            val condition: Int = 0) {
    companion object {
        val GENERIC = CellIds(R.id.widget_forecast_cell, R.id.widget_cell_label, R.id.widget_cell_icon, R.id.widget_cell_temp,
            R.id.widget_cell_extra, R.id.widget_cell_sublabel, R.id.widget_cell_drop)
    }
}

internal val HOUR_SLOTS = listOf(
    CellIds(R.id.widget_hour_0, R.id.widget_hour_0_label, R.id.widget_hour_0_icon, R.id.widget_hour_0_temp, R.id.widget_hour_0_extra),
    CellIds(R.id.widget_hour_1, R.id.widget_hour_1_label, R.id.widget_hour_1_icon, R.id.widget_hour_1_temp, R.id.widget_hour_1_extra),
    CellIds(R.id.widget_hour_2, R.id.widget_hour_2_label, R.id.widget_hour_2_icon, R.id.widget_hour_2_temp, R.id.widget_hour_2_extra),
    CellIds(R.id.widget_hour_3, R.id.widget_hour_3_label, R.id.widget_hour_3_icon, R.id.widget_hour_3_temp, R.id.widget_hour_3_extra),
    CellIds(R.id.widget_hour_4, R.id.widget_hour_4_label, R.id.widget_hour_4_icon, R.id.widget_hour_4_temp, R.id.widget_hour_4_extra),
    CellIds(R.id.widget_hour_5, R.id.widget_hour_5_label, R.id.widget_hour_5_icon, R.id.widget_hour_5_temp, R.id.widget_hour_5_extra),
)
internal val HOUR_GAPS = listOf(R.id.widget_hour_gap_0, R.id.widget_hour_gap_1, R.id.widget_hour_gap_2, R.id.widget_hour_gap_3, R.id.widget_hour_gap_4)
internal val DAY_SLOTS = listOf(
    CellIds(R.id.widget_day_0, R.id.widget_day_0_label, R.id.widget_day_0_icon, R.id.widget_day_0_temp, R.id.widget_day_0_extra,
        R.id.widget_day_0_sublabel, R.id.widget_day_0_drop, condition = R.id.widget_day_0_condition),
    CellIds(R.id.widget_day_1, R.id.widget_day_1_label, R.id.widget_day_1_icon, R.id.widget_day_1_temp, R.id.widget_day_1_extra,
        R.id.widget_day_1_sublabel, R.id.widget_day_1_drop, condition = R.id.widget_day_1_condition),
)

object WidgetBinder {
    private const val MINIMUM_NUMBER_SIZE_DP = 9f
    fun bind(context: Context, widgetId: Int, instance: WidgetInstance, config: WidgetConfig,
             snapshot: WidgetSnapshot?, hostWidth: Int, hostHeight: Int, now: Long = System.currentTimeMillis(), interactive: Boolean = true,
             previewBackground: Int? = null, livingSkyEnabled: Boolean = false,
             ambienceLevel: com.zhisheng.weather.data.AmbienceLevel = com.zhisheng.weather.data.AmbienceLevel.SUBTLE,
             bitmapBudget: WidgetBitmapBudget? = null, weekStart: CalendarWeekStart = CalendarWeekStart.MONDAY): RemoteViews {
        fun put(views: RemoteViews, id: Int, text: String) {
            views.setViewVisibility(id, if (text.isEmpty()) View.GONE else View.VISIBLE)
            views.setTextViewText(id, if (config.boldText) android.text.SpannableString(text).apply {
                setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else text)
        }
        fun fitText(c: Context, views: RemoteViews, id: Int, text: String, preferredSp: Float, widthDp: Float, heightDp: Float,
                    numberScale: Float? = null) = WidgetBinder.fitText(c, views, id, text, preferredSp, widthDp, heightDp,
            numberScale, if (numberScale == null) config.detailScale else 1f)
        if (instance.kind == WidgetKind.MONTH) return monthWidgetViews(context, instance, config, snapshot,
            hostWidth, hostHeight, now, interactive, previewBackground, livingSkyEnabled, ambienceLevel, bitmapBudget, weekStart)
        val basePalette = widgetPalette(context, instance.style, config, previewBackground)
        val sky = widgetSky(instance.style, snapshot, basePalette.isLight, livingSkyEnabled, ambienceLevel, now)
        val p = if (sky == null) basePalette else widgetPalette(context, instance.style, config, previewBackground, sky.contrastColors)
        val legible = config.protectText && config.opacity < 70
        // Two grid rows can be taller than two columns. NOW is a square card:
        // retain the launcher's slot, but center the visible card inside it.
        // Measure every text row against that card, not the larger host slot.
        val squareSide = minOf(hostWidth, hostHeight)
        val width = if (instance.kind == WidgetKind.NOW) squareSide else hostWidth
        val height = if (instance.kind == WidgetKind.NOW) squareSide else hostHeight
        val precipitationVisible = widgetPrecipitationVisible(instance.kind, config.showPrecipitation, height)
        val cardHeight = height
        val nominalNowInset = when {
            instance.kind != WidgetKind.NOW -> 0
            minOf(width, cardHeight) >= 160 -> 16
            minOf(width, cardHeight) >= 148 -> 12
            else -> 8
        }
        val nowMinimumContent = if (minOf(width, height) < 140) 89 else 122
        val nowInset = if (instance.kind == WidgetKind.NOW) {
            minOf(nominalNowInset, ((height - nowMinimumContent) / 2).coerceAtLeast(2))
        } else 0
        val compact = when (instance.kind) {
            WidgetKind.NOW -> minOf(width, cardHeight) < 140
            WidgetKind.BAND -> height < 160
            WidgetKind.WEEK -> height < 184
            WidgetKind.PULSE -> height < 72
            WidgetKind.MONTH -> error("Month widget uses its own layout")
            WidgetKind.SCENE -> height < 440
            WidgetKind.COMBO -> height - 64 < 160
        }
        // A typical four-row phone slot is about 340–430dp tall. It has room
        // for readable type, but not the extra hourly section of the tall layout.
        val roomyScene = instance.kind == WidgetKind.SCENE && compact && width >= 300 && height >= 340
        val weatherStrip = instance.kind == WidgetKind.BAND || instance.kind == WidgetKind.WEEK || instance.kind == WidgetKind.COMBO
        // Keep text away from the rounded corners even when a two-row slot uses
        // the compact layout. Reserve the header and forecast before adding
        // vertical breathing room, so shorter launcher slots still fit.
        val stripHorizontalInset = when {
            width >= 300 -> 24
            width >= 240 -> 18
            else -> 12
        }
        val stripMinimumContent = when {
            instance.kind == WidgetKind.BAND || instance.kind == WidgetKind.COMBO -> if (compact) 94 else 126
            instance.style == WidgetStyle.CLASSIC -> if (compact) 40 else 46
            compact -> 62 + if (height < 140) 30 else if (height >= 160 && android.os.Build.VERSION.SDK_INT >= 31) 66 else 54
            else -> 152
        }
        val stripVerticalInset = if (instance.kind == WidgetKind.COMBO)
            minOf(if (compact) 14 else 16, ((height - if (compact) 148 else 188) / 2).coerceAtLeast(6))
        else minOf(if (instance.kind == WidgetKind.BAND) 20 else 16,
            ((height - stripMinimumContent) / 2).coerceAtLeast(2))
        val calendar = instance.kind == WidgetKind.WEEK && instance.style == WidgetStyle.VISTA && config.showForecast
        // Each launcher gives a 4x2 slot different usable dimensions. Size the reading
        // from both axes; the native forecast column can still yield icon height at layout time.
        val calendarScale = if (calendar) minOf((width - stripHorizontalInset * 2) / 290f,
            (height - stripVerticalInset * 2) / 148f).coerceIn(.82f, 1.5f) else 1f
        val pulseInset = if (instance.kind == WidgetKind.PULSE && compact) ((height - 40) / 2).coerceIn(0, 8) else 0
        val classicCurrentWeek = instance.style == WidgetStyle.CLASSIC && instance.kind == WidgetKind.WEEK && !config.showForecast && !precipitationVisible
        // The forecast-free card reserves city/footer widths and gives all
        // remaining vertical room to the complete current temperature.
        val name = (if (classicCurrentWeek) "widget_classic_week_current" else
            "widget_${instance.style.key}_${instance.kind.name.lowercase(Locale.ROOT)}" +
                (if (roomyScene) "_roomy" else if (compact) "_compact" else "")) +
            if (legible) "_legible_${if (ColorUtils.calculateLuminance(p.ink) > .5) "light" else "dark"}" else ""
        val v = RemoteViews(context.packageName, context.resources.getIdentifier(name, "layout", context.packageName).takeIf { it != 0 } ?: layoutFor(instance.style, instance.kind))
        if (instance.kind == WidgetKind.NOW) {
            // Root padding constrains both background and content on Android 8+
            // without relying on the layout-size setters added in Android 12.
            val density = context.resources.displayMetrics.density
            val horizontalPx = ((hostWidth - width) * density / 2f).roundToInt()
            val verticalPx = ((hostHeight - height) * density / 2f).roundToInt()
            v.setViewPadding(R.id.widget_root, horizontalPx, verticalPx, horizontalPx, verticalPx)
        }
        val weather = snapshot?.weather
        val current = weather?.current
        val kind = instance.kind
        val style = instance.style
        val zone = cityZone(weather?.utcOffsetSeconds)
        val today = weather?.todayDaily(now)
        listOf(R.id.widget_time, R.id.widget_temp, R.id.widget_condition, R.id.widget_city,
            R.id.widget_metric_1, R.id.widget_metric_2, R.id.widget_metric_3,
            R.id.widget_metric_4, R.id.widget_metric_5, R.id.widget_metric_6).forEach { v.setTextColor(it, p.ink) }
        listOf(R.id.widget_date, R.id.widget_range, R.id.widget_secondary, R.id.widget_air,
            R.id.widget_lunar, R.id.widget_footer, R.id.widget_metric_label_1, R.id.widget_metric_label_2, R.id.widget_metric_label_3,
            R.id.widget_metric_label_4, R.id.widget_metric_label_5, R.id.widget_metric_label_6).forEach { v.setTextColor(it, p.muted) }
        if (kind == WidgetKind.SCENE) {
            listOf(R.id.widget_scene_hourly_title, R.id.widget_scene_day_title).forEach { v.setTextColor(it, p.muted) }
            v.setTextColor(R.id.widget_scene_briefing_text, p.ink)
        }
        v.setTextColor(R.id.widget_badge, p.accent)
        listOf(R.id.widget_edit, R.id.widget_pin).forEach { v.setInt(it, "setColorFilter", p.muted) }
        // SCENE's XML weights distribute the true remaining height on every API,
        // including when hourly data is absent or system font scale changes.
        if (kind == WidgetKind.NOW || (kind == WidgetKind.PULSE && compact)) {
            // RemoteViews.setViewPadding takes physical pixels, unlike XML's dp.
            val insetPx = ((if (kind == WidgetKind.NOW) nowInset else pulseInset) * context.resources.displayMetrics.density).roundToInt()
            v.setViewPadding(R.id.widget_content, insetPx, insetPx, insetPx, insetPx)
        }
        if (weatherStrip) {
            val density = context.resources.displayMetrics.density
            val horizontalPx = (stripHorizontalInset * density).roundToInt()
            val verticalPx = (stripVerticalInset * density).roundToInt()
            v.setViewPadding(R.id.widget_content, horizontalPx, verticalPx, horizontalPx, verticalPx)
        }
        val surfaceRes = when (style) {
            WidgetStyle.VISTA -> if (p.isLight) R.drawable.widget_vista_surface else R.drawable.widget_vista_surface_dark
            WidgetStyle.CLASSIC -> if (p.isLight) R.drawable.widget_classic_surface_light else R.drawable.widget_classic_surface
        }
        // GradientDrawable draws at the host's density and bounds. A dp-sized
        // bitmap was upscaled on high-density phones, blurring the card edges.
        if (sky != null && config.opacity > 0) {
            val image = WidgetSkyBitmap.of(sky)
            bitmapBudget?.record(image, image.allocationByteCount)
            v.setImageViewBitmap(R.id.widget_surface, image)
        }
        else v.setImageViewResource(R.id.widget_surface, surfaceRes)
        v.setInt(R.id.widget_surface, "setImageAlpha", config.opacity.coerceIn(0, 100) * 255 / 100)
        if (android.os.Build.VERSION.SDK_INT >= 31 && instance.style == WidgetStyle.VISTA && instance.kind == WidgetKind.WEEK) {
            val iconDp = if (calendar) 46f * calendarScale else if (!compact) 54f else if (height >= 160) 46f else 34f
            v.setViewLayoutWidth(R.id.widget_icon, iconDp, TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutHeight(R.id.widget_icon, iconDp, TypedValue.COMPLEX_UNIT_DIP)
        }
        val timeFormat = if (config.clock24) "HH:mm" else "h:mm"
        v.setCharSequence(R.id.widget_time, "setFormat12Hour", timeFormat)
        v.setCharSequence(R.id.widget_time, "setFormat24Hour", timeFormat)
        // Date stays plain text and follows the device clock. A second TextClock is
        // redrawn as another time by launchers that only accept time patterns.
        put(v, R.id.widget_date, Fmt.date(now, null))
        val clockSize = when (kind) { WidgetKind.PULSE -> 34f; WidgetKind.WEEK -> if (compact) 32f else 42f; WidgetKind.SCENE -> if (roomyScene) 40f else if (compact) 32f else 39f; else -> 46f }
        val tempSize = when (kind) { WidgetKind.PULSE -> 28f; WidgetKind.WEEK -> 28f; WidgetKind.MONTH -> error("Month widget uses its own layout"); WidgetKind.NOW -> 48f; WidgetKind.BAND, WidgetKind.COMBO -> 32f; WidgetKind.SCENE -> if (roomyScene) 40f else 34f }
        // A home-screen widget has very little horizontal room. Use the district/city
        // name as the visible label and keep the full street address for accessibility.
        put(v, R.id.widget_city, cityLabel(snapshot?.city) ?: if (config.locationMode == "located") "等待定位" else "选择地点")
        put(v, R.id.widget_temp, temperature(current?.temperature, config))
        // Measure the actual number before assigning a font size: -18° and 108°
        // must remain whole even when the launcher only gives a narrow two-cell slot.
        val padding = if (weatherStrip) stripHorizontalInset * 2 else if (kind == WidgetKind.NOW) nowInset * 2 else if (compact && kind == WidgetKind.PULSE) pulseInset * 2 else if (roomyScene) 28 else if (compact) 16 else if (kind == WidgetKind.PULSE) 20 else if (style == WidgetStyle.CLASSIC && kind != WidgetKind.SCENE) 28 else 32
        val verticalPadding = if (weatherStrip) stripVerticalInset * 2 else padding
        val combo = if (kind == WidgetKind.COMBO) comboLayoutMetrics(width, height, compact, padding, verticalPadding) else null
        if (combo != null && android.os.Build.VERSION.SDK_INT >= 31) {
            v.setViewLayoutHeight(R.id.widget_header, combo.headerHeight, TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutHeight(R.id.widget_forecast, combo.hourlyHeight, TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutHeight(R.id.widget_daily_forecast, combo.dailyHeight, TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutWidth(R.id.widget_icon, combo.heroIcon, TypedValue.COMPLEX_UNIT_DIP)
            v.setViewLayoutHeight(R.id.widget_icon, combo.heroIcon, TypedValue.COMPLEX_UNIT_DIP)
        }
        val tempWidth = when {
            calendar && config.showClock -> (width - padding) / 2.25f - 6f - (if (android.os.Build.VERSION.SDK_INT >= 31) 46f * calendarScale else if (compact) 34f else 54f)
            classicCurrentWeek -> (width - padding - 58).toFloat()
            !config.showClock && kind in listOf(WidgetKind.SCENE, WidgetKind.WEEK, WidgetKind.PULSE) -> (width - padding - 60).toFloat()
            else -> when (kind) {
            WidgetKind.NOW -> (width - padding - if (compact) 34 else 52).toFloat()
            WidgetKind.PULSE -> ((width - 32) / 2 - 49).toFloat()
            WidgetKind.WEEK -> (width - padding) / 2.55f - if (compact) 40 else 52
            WidgetKind.MONTH -> error("Month widget uses its own layout")
            WidgetKind.BAND, WidgetKind.COMBO -> if (compact) (width - padding) * .36f else 90f
            WidgetKind.SCENE -> (width - padding) / 2.05f - if (roomyScene) 54 else if (compact) 40 else 62
            else -> (width - padding) * .36f
            }
        }.toFloat()
        val tempHeight = when {
            classicCurrentWeek -> (height - verticalPadding - 60).coerceAtLeast(24).toFloat()
            roomyScene -> 48f
            kind == WidgetKind.NOW -> if (compact) 38f else 50f
            compact && (kind == WidgetKind.PULSE || kind == WidgetKind.BAND || kind == WidgetKind.COMBO) -> 23f
            kind == WidgetKind.PULSE -> 30f
            compact -> 30f
            else -> 42f
        }
        val extraReadingRoom = !config.showForecast && !precipitationVisible && kind == WidgetKind.WEEK && style == WidgetStyle.VISTA && android.os.Build.VERSION.SDK_INT >= 31
        val extraSceneRoom = !config.showForecast && kind == WidgetKind.SCENE && android.os.Build.VERSION.SDK_INT >= 31
        val baseSceneHero = if (roomyScene) 80f else if (compact) 60f else 82f
        val baseSceneTempRow = if (roomyScene) 54f else if (compact) 37f else 48f
        val sceneGrowth = if (kind == WidgetKind.SCENE && android.os.Build.VERSION.SDK_INT >= 31 && config.showForecast) {
            val spareHeight = height - (if (roomyScene) 340 else if (compact) 280 else 440)
            val largestScale = maxOf(config.textScale, if (config.showClock) config.effectiveClockScale else 1f)
            spareHeight.coerceIn(0, 32) * (largestScale - 1f).coerceIn(0f, 1f)
        } else 0f
        val sceneHeroHeight = if (extraSceneRoom) (height - padding - 24 - 24 -
            (if (height >= 250) if (roomyScene) 78 else if (compact) 66 else 70 else 0) -
            (if (height >= 280) 40 else 0)).toFloat().coerceAtLeast(baseSceneHero)
            else baseSceneHero + sceneGrowth
        val sceneTempRow = if (extraSceneRoom) sceneHeroHeight - 22f else baseSceneTempRow + sceneGrowth
        val requestedTempHeight = if (extraSceneRoom) sceneHeroHeight - 24f else if (extraReadingRoom) (height - verticalPadding - 44).coerceAtLeast(tempHeight.toInt()).toFloat() else tempHeight
        val alongsideClock = config.showClock && (kind == WidgetKind.PULSE || kind == WidgetKind.SCENE ||
            (kind == WidgetKind.WEEK && style == WidgetStyle.VISTA))
        val temperatureSp = if (calendar) 36f * calendarScale else tempSize
        val temperatureHeight = if (calendar) 43f * calendarScale else requestedTempHeight
        // Limit both the preferred size and the measured envelope on cramped launchers.
        val weatherProportion = if (alongsideClock) .80f else 1f
        val baseTempRoom = temperatureHeight * weatherProportion
        val tempRoom = if (kind == WidgetKind.SCENE) baseTempRoom + (sceneTempRow - baseTempRoom).coerceAtLeast(0f) *
            (config.textScale - 1f).coerceIn(0f, 1f) else baseTempRoom
        fitText(context, v, R.id.widget_temp, temperature(current?.temperature, config),
            combo?.tempSize ?: (temperatureSp * weatherProportion), combo?.tempWidth ?: tempWidth,
            combo?.tempHeight ?: tempRoom, config.textScale)
        val clockWidth = (width - padding) * when (kind) {
            WidgetKind.PULSE -> .51f
            WidgetKind.SCENE -> if (config.effectiveClockScale > 1.25f) 1.05f / 2.05f else .55f
            else -> .55f
        }
        val clockHeight = if (extraSceneRoom) sceneHeroHeight - 44f else if (extraReadingRoom) (height - verticalPadding - 38).coerceAtLeast(28).toFloat()
            else if (roomyScene) 48f else if (compact) (if (kind == WidgetKind.PULSE) 23f else 28f)
            else when (kind) { WidgetKind.PULSE -> 35f; WidgetKind.WEEK -> 46f; else -> 54f }
        fitText(context, v, R.id.widget_time, if (config.clock24) "23:59" else "12:59", if (calendar) 42f * calendarScale else clockSize,
            clockWidth - if (kind == WidgetKind.SCENE && config.effectiveClockScale > 1.25f) 2f else 0f,
            if (calendar) 46f * calendarScale else clockHeight + sceneGrowth, config.effectiveClockScale)
        put(v, R.id.widget_condition, current?.weatherText?.takeIf(String::isNotBlank) ?: current?.condition?.label ?: "暂无天气")
        put(v, R.id.widget_range, "${temperature(today?.low, config)} / ${temperature(today?.high, config)}")
        // NOW shows air quality in the lower reading; the legacy air TextView
        // remains hidden solely to keep old RemoteViews resource IDs stable.
        put(v, R.id.widget_air, "")
        // All widget layouts keep this 1sp legacy TextView only for RemoteViews ID
        // compatibility. Showing it draws a tiny line outside the visible card.
        put(v, R.id.widget_secondary, "")
        if (kind == WidgetKind.SCENE) {
            val briefing = weather?.let { Nowcast.briefing(it, config.tempUnit, now) }
            val summary = briefing?.text?.takeIf(String::isNotBlank)
                ?: weather?.forecastSummary?.takeIf(String::isNotBlank)
                ?: if (current != null) "留意接下来几小时的天气变化" else "打开应用，获取此地天气"
            // Keep both clauses; TextView wraps into its reserved two-line area.
            // An exceptionally long provider summary may ellipsize, while its
            // complete wording remains available to accessibility services.
            put(v, R.id.widget_scene_briefing_text, summary)
            v.setContentDescription(R.id.widget_scene_briefing_text, summary)
            // Target grid cells can become shorter than minHeight in landscape.
            // Drop secondary sections instead of cropping the current weather.
            v.setViewVisibility(R.id.widget_scene_briefing, if (compact && height < 280) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.widget_metrics, if (compact && height < 250) View.GONE else View.VISIBLE)
            val dayVisibility = if (compact && height < 180) View.GONE else View.VISIBLE
            v.setViewVisibility(R.id.widget_scene_day_title, dayVisibility)
            v.setViewVisibility(R.id.widget_forecast, dayVisibility)
            listOf(R.id.widget_scene_hourly_title, R.id.widget_scene_day_title).forEach {
                fitText(context, v, it, "未来天气趋势", if (roomyScene) 11f else 10f, (width - padding).toFloat(), if (roomyScene) 14f else 12f)
            }
            // Use a short measuring sample to cap line height without shrinking a
            // whole paragraph to one line; the native TextView still wraps/ellipsizes.
            fitText(context, v, R.id.widget_scene_briefing_text, "留意接下来的天气", if (roomyScene) 12f else if (compact) 11f else 12f,
                (width - padding).toFloat(), if (compact && !roomyScene) 17f else 18f)
            if (config.showWeatherGirl && briefing != null) {
                val res = when (briefing.emote) {
                    BriefingEmote.SUNNY -> R.drawable.weather_girl_emote_sunny
                    BriefingEmote.CLOUDY -> R.drawable.weather_girl_emote_cloudy
                    BriefingEmote.RAIN -> R.drawable.weather_girl_emote_rain
                    BriefingEmote.HOT -> R.drawable.weather_girl_emote_hot
                    BriefingEmote.COLD -> R.drawable.weather_girl_emote_cold
                    BriefingEmote.WIND -> R.drawable.weather_girl_emote_wind
                    BriefingEmote.NIGHT -> R.drawable.weather_girl_emote_night
                    BriefingEmote.ALERT -> R.drawable.weather_girl_emote_alert
                }
                v.setImageViewResource(R.id.widget_scene_girl, res)
                v.setViewVisibility(R.id.widget_scene_girl, View.VISIBLE)
            } else v.setViewVisibility(R.id.widget_scene_girl, View.GONE)
        }
        put(v, R.id.widget_badge, if (widgetStale(weather, now, config.intervalMinutes)) "待更新" else "")
        put(v, R.id.widget_footer, weather?.fetchedAt?.let { (if (widgetStale(weather, now, config.intervalMinutes)) "上次更新 " else "更新于 ") + time(it, zone) } ?: "等待天气数据")
        put(v, R.id.widget_lunar, if (config.showLunar) runCatching { LunarCalendar.dayLabel(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()) }.getOrNull().orEmpty() else "")
        run {
            val cityWidth = when (kind) {
                WidgetKind.PULSE -> (width - padding - 12) / 2.34f - if (compact) 39 else 49
                WidgetKind.WEEK -> if (classicCurrentWeek) (width - padding - 84).toFloat() else if (style == WidgetStyle.VISTA) (width - padding) / 2.55f - (if (compact) 40 else 52) else (width - padding) * .6f
                WidgetKind.NOW -> (width - padding - if (compact) 0 else 64).toFloat()
                WidgetKind.BAND, WidgetKind.COMBO -> (width - padding) * .36f
                else -> (width - padding).toFloat()
            }
            val detailHeight = combo?.let { (it.headerHeight * .24f).coerceIn(12f, 20f) } ?: (14f * calendarScale)
            fitText(context, v, R.id.widget_city, cityLabel(snapshot?.city) ?: "等待定位", if (roomyScene) 13f else 12f * calendarScale, cityWidth, if (roomyScene) 16f else detailHeight)
            fitText(context, v, R.id.widget_condition, current?.weatherText ?: current?.condition?.label ?: "暂无天气", 12f,
                if (kind == WidgetKind.BAND || kind == WidgetKind.COMBO) (width - padding) * .36f else if (kind == WidgetKind.NOW && !compact) (width - padding) * .42f else (width - padding).toFloat(), detailHeight)
            fitText(context, v, R.id.widget_range, "${temperature(today?.low, config)} / ${temperature(today?.high, config)}", 12f,
                if (kind == WidgetKind.NOW) (width - padding) * (if (compact) 1f else .58f) else (width - padding) * (if (kind == WidgetKind.BAND || kind == WidgetKind.COMBO) .36f else .45f), detailHeight, config.textScale)
            fitText(context, v, R.id.widget_date, "12月30日 周三", if (roomyScene) 13f else 12f * calendarScale, (width - padding) * (if (roomyScene) .51f else .55f), if (calendar) 16f * calendarScale else if (roomyScene) 17f else if (compact) 15f else 16f)
            fitText(context, v, R.id.widget_lunar, "八月二十一", 10f, (width - padding) * .55f, 12f)
            val updateText = weather?.fetchedAt?.let { (if (widgetStale(weather, now, config.intervalMinutes)) "上次 " else "更新 ") + time(it, zone) } ?: "待更新"
            put(v, R.id.widget_footer, updateText)
            fitText(context, v, R.id.widget_footer, updateText, if (roomyScene) 12f else if (kind == WidgetKind.NOW) 10f else 9f,
                if (classicCurrentWeek) 76f else if (kind == WidgetKind.WEEK) (width - padding) / 2.55f else if (kind == WidgetKind.NOW) 59f else (width - padding).toFloat(), if (roomyScene) 16f else 12f)
            if (compact && (kind == WidgetKind.BAND || kind == WidgetKind.COMBO)) v.setViewVisibility(R.id.widget_footer, View.GONE)
            val airLabel = if (weather?.aqi?.estimated == true) "空气估算" else "空气"
            val airReading = weather?.aqi?.let { air -> air.value?.let { air.level ?: it.toString() } } ?: "—"
            fitText(context, v, R.id.widget_air, "$airLabel $airReading", 11f, (width - padding) * .5f, 16f)
            v.setContentDescription(R.id.widget_air, weather?.aqi?.let {
                (if (it.value == null) "空气质量指数暂无数据"
                    else "空气${it.level ?: "未知"}，AQI ${Fmt.aqiValueLabel(it.value, it.estimated)}") +
                    if (it.estimated) "，${Fmt.AQI_ESTIMATION_LABEL}" else ""
            } ?: "空气质量暂无数据")
        }
        icon(context, v, R.id.widget_icon, WidgetIconSet.from(config.iconSet), weather?.let { phaseAwareCondition(current?.condition, it, now) }, p,
            combo?.heroIcon ?: 64f, ambient = sky?.palette, bitmapBudget = bitmapBudget)
        val labels = intArrayOf(R.id.widget_metric_label_1, R.id.widget_metric_label_2, R.id.widget_metric_label_3,
            R.id.widget_metric_label_4, R.id.widget_metric_label_5, R.id.widget_metric_label_6)
        val sceneMetrics = config.metrics.take(6)
        intArrayOf(R.id.widget_metric_1, R.id.widget_metric_2, R.id.widget_metric_3,
            R.id.widget_metric_4, R.id.widget_metric_5, R.id.widget_metric_6).forEachIndexed { index, id ->
            // The 2×2 card uses its lower area for two useful readings. Its air
            // toggle controls the second reading without adding another cramped row.
            val metric = if (kind == WidgetKind.NOW) when (index) {
                0 -> "feels"
                1 -> if (config.showAir) "air" else "humidity"
                else -> null
            } else if (kind == WidgetKind.SCENE) sceneMetrics.getOrNull(index) else config.metrics.getOrNull(index)
            val metricLabel = if (metric == "air" && weather?.aqi?.estimated == true) "空气估算"
                else metricLabels[metric].orEmpty()
            put(v, labels[index], metricLabel)
            val metricText = when (metric) {
                "feels" -> temperature(current?.feelsLike, config)
                "humidity" -> current?.humidity?.let { "${it.roundToInt()}%" } ?: "—"
                "wind" -> current?.windSpeed?.let(Fmt::windForce) ?: "—"
                "air" -> weather?.aqi?.let { air ->
                    val number = air.value?.toString()
                    // Long status words make a two-cell card illegible. The full
                    // status remains in the app and in this view's accessibility text.
                    val shortLevel = air.level?.takeIf { number != null && it.length <= 2 }
                    listOfNotNull(shortLevel, number).joinToString(" ").ifBlank { "—" }
                } ?: "—"
                "pressure" -> current?.pressure?.let { "${it.roundToInt()} hPa" } ?: "—"
                "uv" -> current?.uvIndex?.toString() ?: "—"
                "rain" -> weather?.hourly?.firstOrNull { it.timeMillis >= now - 30 * 60_000L }?.precipProb
                    ?.takeIf { it in 0..100 }?.let { "$it%" }
                    ?: today?.precipProbability?.takeIf { it in 0..100 }?.let { "$it%" } ?: "—"
                else -> ""
            }
            put(v, id, metricText)
            if (metric == "air") {
                v.setContentDescription(id, weather?.aqi?.let {
                    (if (it.value == null) "空气质量指数暂无数据"
                        else "空气${it.level ?: "未知"}，AQI ${Fmt.aqiValueLabel(it.value, it.estimated)}") +
                        if (it.estimated) "，${Fmt.AQI_ESTIMATION_LABEL}" else ""
                } ?: "空气质量暂无数据")
            } else v.setContentDescription(id, null)
            run {
                val metricWidth = if (kind == WidgetKind.NOW) (width - padding) / 2f - 26f else (width - padding) / 3f
                fitText(context, v, labels[index], metricLabel, if (roomyScene) 12f else 10f, metricWidth, if (roomyScene) 16f else 14f)
                val metricSize = if (kind == WidgetKind.SCENE) (if (roomyScene) 14f else 11f) else if (kind == WidgetKind.NOW) 13f else 14f
                fitText(context, v, id, metricText, metricSize, metricWidth,
                    if (kind == WidgetKind.SCENE) (if (roomyScene) 18f else 16f) else if (kind == WidgetKind.NOW) 16f else 19f, config.textScale)
            }
        }
        if (kind in listOf(WidgetKind.BAND, WidgetKind.WEEK, WidgetKind.SCENE, WidgetKind.COMBO)) {
            // 逐时天光 / 时日预报 use fixed slots from the layout XML. HyperOS reapplies
            // RemoteViews onto the existing tree and can keep stale addView children,
            // so those kinds only set text/images/visibility on stable ids.
            val staticSlots = kind == WidgetKind.BAND || kind == WidgetKind.COMBO
            if (!staticSlots) v.removeAllViews(R.id.widget_forecast)
            val hourlyData = weather?.hourly.orEmpty()
            val hours = if (kind == WidgetKind.SCENE)
                hourlyData.filter { it.timeMillis > now - 3_600_000L && it.timeMillis <= now + 6 * 3_600_000L }
                    .take(if (width < 300) 4 else 5)
            else hourlyData.filter { it.timeMillis >= now - 30 * 60_000L }.take(6)
            val availableDays = weather?.currentAndFutureDaily(now).orEmpty().take(5)
            val maxDays = when {
                kind == WidgetKind.SCENE && width < 300 -> 4
                kind == WidgetKind.WEEK && style == WidgetStyle.CLASSIC ->
                    ((height - verticalPadding - if (compact) 20 else 26) / 20).coerceIn(1, 5)
                kind == WidgetKind.WEEK -> {
                    // Five wide Fahrenheit ranges can be unreadable in a narrow
                    // launcher slot. Reserve readable text plus each cell's gap,
                    // then show as many complete days as the slot accommodates.
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                        textSize = MINIMUM_NUMBER_SIZE_DP * context.resources.displayMetrics.density
                    }
                    val widest = availableDays.maxOfOrNull { day ->
                        paint.measureText("${temperature(day.low, config)}/${temperature(day.high, config)}") /
                            context.resources.displayMetrics.density
                    } ?: 24f
                    ((width - padding) / (widest.coerceAtLeast(24f) + 10f)).toInt().coerceIn(1, 5)
                }
                else -> 5
            }
            val days = availableDays.take(maxDays)
            val sceneMode = SceneForecastMode.from(config.sceneForecast)
            val sceneHourly = kind == WidgetKind.SCENE && (sceneMode == SceneForecastMode.HOURLY ||
                (sceneMode == SceneForecastMode.ADAPTIVE && days.isEmpty() && hours.isNotEmpty()))
            val isHours = kind == WidgetKind.BAND || kind == WidgetKind.COMBO || sceneHourly
            val isRows = style == WidgetStyle.CLASSIC && kind == WidgetKind.WEEK
            if (kind == WidgetKind.SCENE) {
                val title = when {
                    sceneHourly && hours.isEmpty() -> "逐时预报 · 暂无数据"
                    sceneHourly -> "接下来几小时"
                    days.isEmpty() -> "逐日预报 · 暂无数据"
                    else -> "逐日预报"
                }
                v.setTextViewText(R.id.widget_scene_day_title, com.zhisheng.weather.i18n.uiText(title))
            }
            if (kind == WidgetKind.SCENE && !compact) {
                v.removeAllViews(R.id.widget_hourly_forecast)
                val sceneHours = hours.takeIf { config.showForecast && sceneMode == SceneForecastMode.ADAPTIVE && !sceneHourly }.orEmpty()
                val hourlyVisibility = if (sceneHours.isEmpty()) View.GONE else View.VISIBLE
                v.setViewVisibility(R.id.widget_scene_hourly_title, hourlyVisibility)
                v.setViewVisibility(R.id.widget_hourly_forecast, hourlyVisibility)
                sceneHours.forEach { h ->
                    val cell = RemoteViews(context.packageName, R.layout.widget_forecast_column)
                    put(cell, R.id.widget_cell_label, time(h.timeMillis, zone))
                    put(cell, R.id.widget_cell_temp, temperature(h.temperature, config))
                    put(cell, R.id.widget_cell_extra, h.precipProb?.takeIf { it in 0..100 }?.let { "$it%" }.orEmpty())
                    val cellWidth = (width - padding).toFloat() / sceneHours.size.coerceAtLeast(1)
                    // These four rows share a 70dp minimum, including a 30dp icon
                    // and three 1dp margins. Bound every text row at large font scale.
                    fitText(context, cell, R.id.widget_cell_label, time(h.timeMillis, zone), 10f, cellWidth - 2, 12f, config.textScale)
                    fitText(context, cell, R.id.widget_cell_temp, temperature(h.temperature, config), 11f, cellWidth - 8, 13f, config.textScale)
                    fitText(context, cell, R.id.widget_cell_extra, "100%", 10f, cellWidth - 2, 12f, config.textScale)
                    cell.setTextColor(R.id.widget_cell_label, p.muted)
                    cell.setTextColor(R.id.widget_cell_temp, p.ink)
                    cell.setTextColor(R.id.widget_cell_extra, p.accent)
                    icon(context, cell, R.id.widget_cell_icon, WidgetIconSet.from(config.iconSet),
                        weather?.let { phaseAwareCondition(h.condition, it, h.timeMillis) } ?: h.condition, p, 40f, bitmapBudget = bitmapBudget)
                    v.addView(R.id.widget_hourly_forecast, cell)
                }
            }
            val low = days.mapNotNull { it.low }.minOrNull()
            val high = days.mapNotNull { it.high }.maxOrNull()
            val count = (if (isHours) hours.size else days.size).coerceAtLeast(if (kind == WidgetKind.SCENE) 0 else 1)
            if (staticSlots) {
                HOUR_SLOTS.forEachIndexed { index, slot -> v.setViewVisibility(slot.root, if (index < count) View.VISIBLE else View.GONE) }
                HOUR_GAPS.forEachIndexed { index, gap ->
                    v.setViewVisibility(gap, if (kind == WidgetKind.COMBO && index < count - 1) View.VISIBLE else View.GONE)
                }
            }
            repeat(count) { index ->
                val ids = if (staticSlots) HOUR_SLOTS[index] else CellIds.GENERIC
                val cellLayout = when {
                    isRows -> if (compact) R.layout.widget_forecast_row_compact else R.layout.widget_forecast_row
                    kind == WidgetKind.COMBO && isHours ->
                        if (compact) R.layout.widget_forecast_combo_column_compact else R.layout.widget_forecast_combo_column
                    roomyScene -> R.layout.widget_forecast_scene_roomy
                    kind == WidgetKind.SCENE && compact -> R.layout.widget_forecast_scene_compact
                    kind == WidgetKind.SCENE -> R.layout.widget_forecast_scene
                    isHours -> if (compact) R.layout.widget_forecast_column_compact else R.layout.widget_forecast_column
                    calendar -> R.layout.widget_forecast_calendar_day
                    kind == WidgetKind.WEEK && compact -> R.layout.widget_forecast_week_compact
                    kind == WidgetKind.WEEK -> R.layout.widget_forecast_week
                    compact && index == 0 && count > 1 -> R.layout.widget_forecast_week_start_compact
                    compact && index == count - 1 && count > 1 -> R.layout.widget_forecast_week_end_compact
                    compact -> R.layout.widget_forecast_week_compact
                    index == 0 && count > 1 -> R.layout.widget_forecast_week_start
                    index == count - 1 && count > 1 -> R.layout.widget_forecast_week_end
                    else -> R.layout.widget_forecast_week
                }
                val cell = if (staticSlots) v else RemoteViews(context.packageName, cellLayout)
                if (kind == WidgetKind.WEEK && style == WidgetStyle.VISTA && compact && height < 140) {
                    cell.setViewVisibility(ids.icon, View.GONE)
                }
                if ((compact || calendar) && kind != WidgetKind.COMBO && android.os.Build.VERSION.SDK_INT >= 31) {
                    val iconSize = if (calendar) 38f * calendarScale else if (roomyScene) 34f else if (isRows) 18f else if (kind == WidgetKind.WEEK && style == WidgetStyle.VISTA && height >= 160) 36f else 24f
                    cell.setViewLayoutHeight(ids.icon, iconSize, TypedValue.COMPLEX_UNIT_DIP)
                    cell.setViewLayoutWidth(ids.icon, iconSize, TypedValue.COMPLEX_UNIT_DIP)
                }
                val hour = hours.getOrNull(index)
                val day = days.getOrNull(index)
                val cellLabel = if (isHours) hour?.let { time(it.timeMillis, zone) } ?: "—"
                    else day?.let {
                        val date = Instant.ofEpochMilli(it.dateMillis).atZone(zone)
                        val todayLabel = date.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                        if (kind == WidgetKind.SCENE) (if (todayLabel) "今天" else date.format(DateTimeFormatter.ofPattern("E", Locale.CHINA))) + " ${date.dayOfMonth}"
                        else if (todayLabel) "今天" else date.format(DateTimeFormatter.ofPattern("E", Locale.CHINA))
                    } ?: "—"
                val cellTemp = if (isHours) temperature(hour?.temperature, config)
                    else if (isRows) "${temperature(day?.low, config)} / ${temperature(day?.high, config)}"
                    else "${temperature(day?.low, config)}/${temperature(day?.high, config)}"
                // Date, artwork and temperature have their own aligned rows.
                put(cell, ids.label, cellLabel)
                fitText(context, cell, ids.label, cellLabel, if (isRows) 12f else if (calendar) 12f * calendarScale else 11f,
                    if (isRows) 42f else (width - padding).toFloat() / count - 2f, if (isRows) (if (compact) 16f else 20f) else 14f * calendarScale,
                    if (isHours) config.textScale else null)
                put(cell, ids.temp, cellTemp)
                val cellTempSp = if (calendar) 13f * calendarScale else 11f
                fitText(context, cell, ids.temp, cellTemp, cellTempSp,
                    if (isRows) 65f else (width - padding).toFloat() / count - 8f,
                    if (isRows) (if (compact) 16f else 20f) else if (calendar) 15f * calendarScale else 14f, config.textScale)
                val extra = if (kind == WidgetKind.COMBO) null
                    else if (isHours && !sceneHourly) hour?.precipProb?.takeIf { it in 0..100 }?.let { "$it%" }
                    else if (isRows) day?.precipProbability?.takeIf { it in 0..100 }?.let { "$it%" }
                    else null
                put(cell, ids.extra, extra.orEmpty())
                fitText(context, cell, ids.extra, "100%", 10f, if (isRows) 38f else (width - padding).toFloat() / count - 2f, 12f, config.textScale)
                if (kind == WidgetKind.COMBO || (compact && isHours)) cell.setViewVisibility(ids.extra, View.GONE)
                if (kind == WidgetKind.COMBO && combo != null) {
                    val cellWidth = (width - padding).toFloat() / count
                    fitText(context, cell, ids.label, cellLabel, combo.hourlyLabelSize, cellWidth - 2f, combo.hourlyLabelHeight, config.textScale)
                    fitText(context, cell, ids.temp, cellTemp, combo.hourlyTempSize, cellWidth - 8f, combo.hourlyTempHeight, config.textScale)
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        cell.setViewLayoutWidth(ids.icon, combo.hourlyIcon, TypedValue.COMPLEX_UNIT_DIP)
                        cell.setViewLayoutHeight(ids.icon, combo.hourlyIcon, TypedValue.COMPLEX_UNIT_DIP)
                    }
                }
                cell.setTextColor(ids.label, p.muted)
                cell.setTextColor(ids.temp, p.ink)
                cell.setTextColor(ids.extra, p.accent)
                icon(context, cell, ids.icon, WidgetIconSet.from(config.iconSet),
                    if (isHours) hour?.let { h -> weather?.let { phaseAwareCondition(h.condition, it, h.timeMillis) } ?: h.condition }
                    else day?.condition, p, if (kind == WidgetKind.COMBO) combo?.hourlyIcon ?: 40f else 40f, bitmapBudget = bitmapBudget)
                if (isRows) cell.setImageViewBitmap(ids.chart, rangeBar(context,
                    (width - padding - 42 - 18 - 65 - 20).coerceAtLeast(8), if (compact) 8 else 10,
                    day?.low, day?.high, low, high, p, bitmapBudget = bitmapBudget))
                if (!staticSlots) v.addView(R.id.widget_forecast, cell)
            }
        }
        // The final beta9 widget language deliberately has no alarm badge.
        // Apply display choices last, after put()/forecast binding, so reapply can
        // both hide and restore each section without resurrecting hidden children.
        if (kind in listOf(WidgetKind.PULSE, WidgetKind.WEEK, WidgetKind.SCENE)) {
            v.setViewVisibility(R.id.widget_clock_hit, if (config.showClock) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_time, if (config.showClock) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_date, if (config.showClock) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.widget_lunar, if (config.showClock && config.showLunar) View.VISIBLE else View.GONE)
        }
        if (kind == WidgetKind.COMBO) {
            val todayDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val nextDays = weather?.currentAndFutureDaily(now).orEmpty()
                .filter { Instant.ofEpochMilli(it.dateMillis).atZone(zone).toLocalDate().isAfter(todayDate) }
                .take(DAY_SLOTS.size)
            DAY_SLOTS.forEachIndexed { index, slot -> v.setViewVisibility(slot.root, if (index < nextDays.size) View.VISIBLE else View.GONE) }
            val nextDayPercents = nextDays.mapNotNull { it.precipProbability?.takeIf { p -> p in 0..100 }?.let { p -> "$p%" } }
            val ranges = nextDays.map { "${temperature(it.low, config)} / ${temperature(it.high, config)}" }
            val columnPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
            val widestRange = ranges.maxByOrNull { columnPaint.measureText(it) }.orEmpty()
            val widestPercent = nextDayPercents.maxByOrNull { columnPaint.measureText(it) }.orEmpty()
            fun columnWidth(text: String, sizePx: Float): Int {
                columnPaint.textSize = sizePx
                return kotlin.math.ceil(columnPaint.measureText(text).toDouble()).toInt()
            }
            nextDays.forEachIndexed { index, day ->
                val ids = DAY_SLOTS[index]
                val cell = v
                val date = Instant.ofEpochMilli(day.dateMillis).atZone(zone)
                val weekday = date.format(DateTimeFormatter.ofPattern("E", Locale.CHINA))
                val dateLabel = date.format(DateTimeFormatter.ofPattern("M/d", Locale.CHINA))
                val extra = day.precipProbability?.takeIf { it in 0..100 }?.let { "$it%" }.orEmpty()
                val metrics = combo ?: comboLayoutMetrics(width, height, compact, padding, verticalPadding)
                val rowHeight = metrics.dailyRowHeight - 4f
                val precipHeight = minOf(metrics.dailyPrecipHeight, rowHeight * .42f)
                val rangeHeight = minOf(metrics.dailyTempHeight, rowHeight - precipHeight)
                val dropSize = minOf(metrics.dailyDrop, precipHeight)
                put(cell, ids.label, weekday)
                fitText(context, cell, ids.label, weekday, metrics.dailyWeekdaySize, 84f, metrics.dailyWeekdayHeight)
                put(cell, ids.sublabel, dateLabel)
                fitText(context, cell, ids.sublabel, dateLabel, metrics.dailyDateSize, 84f, metrics.dailyDateHeight)
                val condition = day.condition?.takeUnless { it == WeatherCondition.UNKNOWN }
                val description = day.weatherText?.trim()?.takeIf(String::isNotEmpty) ?: condition?.label ?: "暂无天气"
                put(cell, ids.condition, description)
                fitText(context, cell, ids.condition, "多云转小雨", metrics.dailyWeekdaySize * .9f, 86f, metrics.dailyWeekdayHeight)
                cell.setTextColor(ids.condition, p.ink)
                put(cell, ids.temp, ranges[index])
                val tempPx = fitText(context, cell, ids.temp, widestRange, metrics.dailyTempSize, 96f, rangeHeight, config.textScale)
                put(cell, ids.extra, extra)
                val extraPx = fitText(context, cell, ids.extra, "100%", metrics.dailyPrecipSize, 36f, precipHeight, config.textScale)
                // Reserve the widest possible rain reading below the temperature, even if the next refresh is dry.
                val dropAndGapPx = ((dropSize + 3f) * context.resources.displayMetrics.density).roundToInt()
                cell.setInt(ids.temp, "setMinWidth", maxOf(columnWidth(widestRange, tempPx), dropAndGapPx + columnWidth("100%", extraPx)))
                cell.setInt(ids.extra, "setMinWidth", columnWidth(widestPercent, extraPx))
                cell.setTextColor(ids.label, p.ink)
                cell.setTextColor(ids.sublabel, ColorUtils.setAlphaComponent(p.ink, 158))
                cell.setTextColor(ids.temp, p.ink)
                cell.setTextColor(ids.extra, p.accent)
                // Keep both weather icons aligned when only one day reports a probability.
                val rainVisibility = when {
                    extra.isNotEmpty() -> View.VISIBLE
                    widestPercent.isNotEmpty() -> View.INVISIBLE
                    else -> View.GONE
                }
                cell.setViewVisibility(ids.extra, rainVisibility)
                cell.setViewVisibility(ids.drop, rainVisibility)
                cell.setInt(ids.drop, "setColorFilter", p.accent)
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    cell.setViewLayoutHeight(ids.root, metrics.dailyRowHeight, TypedValue.COMPLEX_UNIT_DIP)
                    cell.setViewLayoutWidth(ids.icon, metrics.dailyIcon, TypedValue.COMPLEX_UNIT_DIP)
                    cell.setViewLayoutHeight(ids.icon, metrics.dailyIcon, TypedValue.COMPLEX_UNIT_DIP)
                    cell.setViewLayoutWidth(ids.drop, dropSize, TypedValue.COMPLEX_UNIT_DIP)
                    cell.setViewLayoutHeight(ids.drop, dropSize, TypedValue.COMPLEX_UNIT_DIP)
                }
                icon(context, cell, ids.icon, WidgetIconSet.from(config.iconSet), day.condition, p,
                    metrics.dailyIcon, bitmapBudget = bitmapBudget)
                cell.setViewVisibility(ids.icon, if (condition == null) View.INVISIBLE else View.VISIBLE)
            }
            v.setViewVisibility(R.id.widget_daily_forecast, if (nextDays.isEmpty() || !config.showForecast) View.GONE else View.VISIBLE)
        }
        if (kind in listOf(WidgetKind.BAND, WidgetKind.WEEK, WidgetKind.SCENE, WidgetKind.COMBO)) {
            if (!config.showForecast) v.setViewVisibility(R.id.widget_forecast, View.GONE)
            else if (kind != WidgetKind.SCENE) v.setViewVisibility(R.id.widget_forecast, View.VISIBLE)
        }
        if (kind == WidgetKind.BAND || kind == WidgetKind.WEEK) {
            bindPrecipitation(context, v, config, weather, now, width - padding, precipitationVisible, p, bitmapBudget, compactStrip = true)
        }
        if (kind == WidgetKind.SCENE) {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                v.setViewLayoutHeight(R.id.widget_scene_hero, sceneHeroHeight, TypedValue.COMPLEX_UNIT_DIP)
                v.setViewLayoutHeight(R.id.widget_temperature_row, sceneTempRow, TypedValue.COMPLEX_UNIT_DIP)
            }
            if (!config.showForecast) {
                v.setViewVisibility(R.id.widget_scene_day_title, View.GONE)
                v.setViewVisibility(R.id.widget_scene_hourly_title, View.GONE)
                v.setViewVisibility(R.id.widget_hourly_forecast, View.GONE)
            }
            bindPrecipitation(context, v, config, weather, now, width - padding, precipitationVisible, p, bitmapBudget)
            // A shrunken 3-column host cannot fit the condition and the full
            // temperature range side by side. Keep current weather; the range
            // remains in the day forecast and in accessibility text.
            v.setViewVisibility(R.id.widget_range, if (width < 240) View.GONE else View.VISIBLE)
        }
        if (android.os.Build.VERSION.SDK_INT >= 31 && kind == WidgetKind.WEEK && style == WidgetStyle.VISTA) {
            if (extraReadingRoom) v.setViewLayoutHeight(R.id.widget_main_hero, (height - verticalPadding).toFloat(), TypedValue.COMPLEX_UNIT_DIP)
            else v.setViewLayoutHeight(R.id.widget_main_hero, android.view.ViewGroup.LayoutParams.WRAP_CONTENT.toFloat(), TypedValue.COMPLEX_UNIT_PX)
        }
        v.setViewVisibility(R.id.widget_alarm, View.GONE)
        v.setViewVisibility(R.id.widget_alarm_hit, View.GONE)
        put(v, R.id.widget_alarm_label, "")
        if (interactive) clicks(context, v, widgetId, style, config, snapshot?.city)
        v.setContentDescription(R.id.widget_root, "${snapshot?.city?.displayName.orEmpty()}，${temperature(current?.temperature, config)}，${current?.condition?.label ?: "天气待更新"}")
        return v
    }
    fun temperature(value: Double?, config: WidgetConfig): String = value?.takeIf(Double::isFinite)?.let {
        "${(if (config.tempUnit == "f") it * 1.8 + 32 else it).roundToInt()}°"
    } ?: "—"
    private fun cityLabel(city: City?): String? = city?.name?.takeIf(String::isNotBlank) ?: city?.displayName?.takeIf(String::isNotBlank)
    private fun time(t: Long, zone: ZoneId) = Instant.ofEpochMilli(t).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA))
    private fun put(v: RemoteViews, id: Int, text: String) { v.setViewVisibility(id, if (text.isEmpty()) View.GONE else View.VISIBLE); v.setTextViewText(id, text) }
    private fun icon(context: Context, v: RemoteViews, id: Int, iconSet: WidgetIconSet, condition: WeatherCondition?, p: WidgetPalette, sizeDp: Float = 64f,
                     ambient: com.zhisheng.weather.ui.components.NaturalLightPalette? = null, bitmapBudget: WidgetBitmapBudget? = null) {
        WidgetIcons.bind(v, id, condition, iconSet, p.isLight, (sizeDp * context.resources.displayMetrics.density).roundToInt(), ambient, bitmapBudget)
    }
    internal fun layoutFor(style: WidgetStyle, kind: WidgetKind): Int = when (style) {
        WidgetStyle.VISTA -> when (kind) { WidgetKind.MONTH -> R.layout.widget_month; WidgetKind.PULSE -> R.layout.widget_vista_pulse; WidgetKind.NOW -> R.layout.widget_vista_now; WidgetKind.BAND -> R.layout.widget_vista_band; WidgetKind.WEEK -> R.layout.widget_vista_week; WidgetKind.SCENE -> R.layout.widget_vista_scene; WidgetKind.COMBO -> R.layout.widget_vista_combo }
        WidgetStyle.CLASSIC -> when (kind) { WidgetKind.MONTH -> R.layout.widget_month; WidgetKind.PULSE -> R.layout.widget_classic_pulse; WidgetKind.NOW -> R.layout.widget_classic_now; WidgetKind.BAND -> R.layout.widget_classic_band; WidgetKind.WEEK -> R.layout.widget_classic_week; WidgetKind.SCENE -> R.layout.widget_classic_scene; WidgetKind.COMBO -> R.layout.widget_classic_combo }
    }
    fun action(c: Context, id: Int, style: WidgetStyle, action: String, city: City? = null, widgetHit: String? = null): PendingIntent {
        if (action == "app" || action == "almanac") return PendingIntent.getActivity(c, 0,
            widgetWeatherEntryIntent(c, id, action == "almanac", city?.locationKey, widgetHit),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (action == "none") return PendingIntent.getBroadcast(c, 0,
            Intent(c, FreshWidgetProvider::class.java).setAction("com.zhisheng.weather.widget.NO_OP")
                .setData(Uri.parse("zhisheng://widget/$id/none/${widgetHit ?: "body"}")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (action == "clock" || action == "alarm") {
            systemClockLaunchCandidates(c).firstOrNull()?.let { target ->
                // A user tap goes straight from the launcher to the clock, avoiding a transparent activity bounce.
                return PendingIntent.getActivity(c, "clock:$id:${widgetHit.orEmpty()}".hashCode(), target,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
        }
        val intent = Intent(c, WidgetLaunchActivity::class.java).setAction(action)
            .setData(Uri.parse("zhisheng://widget/$id/${style.key}/$action/${widgetHit ?: "body"}"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra("widget_style", style.key).putExtra("city", city?.locationKey)
            .apply { if (widgetHit != null) putExtra("widget_hit", widgetHit) }
        return PendingIntent.getActivity(c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun clicks(c: Context, v: RemoteViews, id: Int, style: WidgetStyle, cfg: WidgetConfig, city: City?) {
        val actions = mutableMapOf<String, PendingIntent>()
        fun set(view: Int, kind: String) {
            v.setOnClickPendingIntent(view, actions.getOrPut(kind) { action(c, id, style, kind, city) })
        }
        // Every weather/background hit target obeys the same user selection,
        // including the explicit no-op action.
        listOf(R.id.widget_root, R.id.widget_content, R.id.widget_surface,
            R.id.widget_weather_hit, R.id.widget_city_hit, R.id.widget_city,
            R.id.widget_icon, R.id.widget_temp, R.id.widget_condition, R.id.widget_forecast,
            R.id.widget_range, R.id.widget_footer, R.id.widget_air, R.id.widget_metrics,
            R.id.widget_metric_1, R.id.widget_metric_2, R.id.widget_metric_3,
            R.id.widget_metric_4, R.id.widget_metric_5, R.id.widget_metric_6,
            R.id.widget_metric_label_1, R.id.widget_metric_label_2, R.id.widget_metric_label_3,
            R.id.widget_metric_label_4, R.id.widget_metric_label_5, R.id.widget_metric_label_6,
            R.id.widget_metric_hit_1, R.id.widget_metric_hit_2, R.id.widget_metric_hit_3,
            R.id.widget_metric_hit_4, R.id.widget_metric_hit_5, R.id.widget_metric_hit_6,
            R.id.widget_scene_briefing, R.id.widget_scene_briefing_text, R.id.widget_scene_girl,
            R.id.widget_hourly_forecast, R.id.widget_daily_forecast, R.id.widget_scene_hourly_title, R.id.widget_scene_day_title).forEach { set(it, cfg.clickWeather) }
        set(R.id.widget_clock_hit, cfg.clickTime); set(R.id.widget_time, cfg.clickTime)
        set(R.id.widget_date, cfg.clickDate); set(R.id.widget_lunar, cfg.clickDate)
        set(R.id.widget_edit, "settings")
    }
    private fun fitText(c: Context, views: RemoteViews, id: Int, text: String, preferredSp: Float, widthDp: Float, heightDp: Float,
                        numberScale: Float? = null, detailScale: Float = 1f): Float {
        val metrics = c.resources.displayMetrics
        val paint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }
        // Fit the upper end once, leaving space for the full slider range. Fitting
        // each requested size independently cancels scaling whenever a row is full.
        // Keep the established 85..125% baseline. Expanding the slider to 200%
        // must not shrink every default 100% widget to reserve that upper bound.
        // Detail rows have fixed height. Measure their cap once at 150%, otherwise
        // CJK StaticLayout rounding changes the cap on each slider step and can
        // make a larger requested size render smaller than the preceding step.
        val maximumScale = if (numberScale != null) 1.25f else 1.5f
        var size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, preferredSp * maximumScale, metrics)
        paint.textSize = size
        val width = paint.measureText(text).coerceAtLeast(1f)
        // StaticLayout includes fallback CJK font metrics; Latin-only fontMetrics
        // underestimates Chinese date/condition rows at large system font sizes.
        val layout = android.text.StaticLayout.Builder.obtain(text, 0, text.length, paint, kotlin.math.ceil(width.toDouble()).toInt().coerceAtLeast(1))
            .setIncludePad(false).setMaxLines(1)
        if (android.os.Build.VERSION.SDK_INT >= 28) layout.setUseLineSpacingFromFallbacks(true)
        val height = layout.build().height.toFloat().coerceAtLeast(1f)
        val roomRatio = minOf((widthDp.coerceAtLeast(24f) * metrics.density - 1) / width, (heightDp * metrics.density - 1) / height).coerceAtLeast(.01f)
        val roomCap = size * roomRatio
        size *= minOf(1f, roomRatio)
        if (numberScale != null) {
            // Secondary numbers must not become microscopic just to preserve a
            // percentage. Interpolate from a readable floor to the measured cap;
            // primary numbers retain the full proportional range. Never exceed
            // the cap when an unusually narrow host or long value cannot fit.
            val small = maxOf(size * WidgetMinimumNumberScale / maximumScale,
                minOf(MINIMUM_NUMBER_SIZE_DP * metrics.density, size))
            val requestedScale = normalizedWidgetNumberScale(numberScale)
            val progress = (requestedScale.coerceAtMost(1.25f) - WidgetMinimumNumberScale) /
                (1.25f - WidgetMinimumNumberScale)
            size = small + (size - small) * progress
            if (requestedScale > 1.25f) size = minOf(roomCap, size * requestedScale / 1.25f)
        } else {
            size = minOf(size, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, preferredSp * detailScale, metrics))
            // Detail rows must stay readable instead of shrinking to a speck when
            // a host under-reports the slot. Floor at 9dp unless even that cannot
            // fit; the row ellipsizes instead of going microscopic.
            size = maxOf(size, minOf(MINIMUM_NUMBER_SIZE_DP * metrics.density, roomCap))
        }
        if (id == R.id.widget_city) {
            // Long administrative names should ellipsize at a readable size;
            // shrinking the complete name to two pixels is not a usable label.
            val heightCap = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, preferredSp * maximumScale, metrics) *
                ((heightDp * metrics.density - 1) / height).coerceAtLeast(.01f)
            size = maxOf(size, minOf(9f * metrics.density, heightCap))
        }
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_PX, size)
        return size
    }
    private fun bindPrecipitation(context: Context, views: RemoteViews, config: WidgetConfig, weather: WeatherData?, now: Long,
                                  widthDp: Int, visible: Boolean, palette: WidgetPalette, bitmapBudget: WidgetBitmapBudget?, compactStrip: Boolean = false) {
        views.setViewVisibility(R.id.widget_precip_section, if (visible) View.VISIBLE else View.GONE)
        if (!visible) return
        // Replace the strip forecast or scene briefing within its existing slot.
        // Do not append another section below the host boundary. It uses stored real samples only.
        if (compactStrip) views.setViewVisibility(R.id.widget_forecast, View.GONE)
        else views.setViewVisibility(R.id.widget_scene_briefing, View.GONE)
        val points = widgetMinuteSeries(weather, now)
        val source = weather?.rainMeta?.source ?: weather?.blockSources?.get("minutely")
        val title = if (points.isEmpty()) "短时降水暂无有效数据"
            else "短时降水 · ${source?.let(Nowcast::sourceLabel) ?: "来源未标注"} · mm/h"
        views.setTextViewText(R.id.widget_precip_title, title)
        views.setTextColor(R.id.widget_precip_title, palette.ink)
        fitText(context, views, R.id.widget_precip_title, title, 10f, widthDp.toFloat(), 14f, detailScale = config.detailScale)
        views.setViewVisibility(R.id.widget_precip_chart, if (points.isEmpty()) View.GONE else View.VISIBLE)
        views.setContentDescription(R.id.widget_precip_section, if (points.isEmpty()) title else
            "$title，${points.size}个预报采样，未来${((points.last().timeMillis - now) / 60_000).coerceAtLeast(0)}分钟；最高${points.maxOf { it.precip }}毫米每小时；不是雷达图")
        if (points.isEmpty()) return
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).roundToInt().coerceIn(32, 1400)
        val heightPx = (24 * density).roundToInt().coerceIn(16, 160)
        val bitmap = Bitmap.createBitmap(bitmapBudget?.dimension(widthPx, 32, 1400) ?: widthPx,
            bitmapBudget?.dimension(heightPx, 16, 160) ?: heightPx, Bitmap.Config.ARGB_8888)
        bitmapBudget?.record(bitmap, bitmap.allocationByteCount)
        bitmap.density = Bitmap.DENSITY_NONE
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = ColorUtils.setAlphaComponent(palette.muted, 70)
        val ceiling = Nowcast.precipChartCeiling(points).coerceAtLeast(.05f)
        val scale = density * (bitmapBudget?.scale ?: 1f)
        paint.textSize = 9f * scale
        val topLabel = String.format(java.util.Locale.US, if (ceiling < 1f) "%.2f" else "%.1f", ceiling)
        val labelWidth = paint.measureText(topLabel) + 4f * scale
        val plotWidth = (bitmap.width - labelWidth).coerceAtLeast(1f)
        canvas.drawLine(0f, bitmap.height - 2f, plotWidth, bitmap.height - 2f, paint)
        canvas.drawLine(0f, 1f, plotWidth, 1f, paint)
        paint.color = palette.muted
        canvas.drawText(topLabel, plotWidth + 3f * scale, -paint.fontMetrics.ascent, paint)
        canvas.drawText("0", plotWidth + 3f * scale, bitmap.height - paint.fontMetrics.descent, paint)
        val interval = (weather?.rainMeta?.intervalMinutes ?: 1).coerceIn(1, 60)
        val horizon = maxOf(interval * 60_000L, points.last().timeMillis - now + interval * 60_000L)
        paint.color = palette.accent
        for (point in points) {
            val left = ((point.timeMillis - now).coerceAtLeast(0) / horizon.toFloat() * plotWidth)
            val right = ((point.timeMillis - now + interval * 60_000L).coerceAtLeast(0) / horizon.toFloat() * plotWidth)
            val top = bitmap.height - 2f - point.precip / ceiling * (bitmap.height - 3f)
            val gap = density * (bitmapBudget?.scale ?: 1f)
            if (point.precip > 0) canvas.drawRect(left, top, (right - gap).coerceAtLeast(left + 1).coerceAtMost(plotWidth), bitmap.height - 2f, paint)
        }
        views.setImageViewBitmap(R.id.widget_precip_chart, bitmap)
    }
    private fun rangeBar(context: Context, widthDp: Int, heightDp: Int, low: Double?, high: Double?, min: Double?, max: Double?, p: WidgetPalette, current: Double? = null, bitmapBudget: WidgetBitmapBudget? = null): Bitmap {
        val density = context.resources.displayMetrics.density
        val widthPx = (widthDp * density).roundToInt().coerceIn(16, 1024)
        val heightPx = (heightDp * density).roundToInt().coerceIn(8, 64)
        val bmp = Bitmap.createBitmap(bitmapBudget?.dimension(widthPx, 16, 1024) ?: widthPx,
            bitmapBudget?.dimension(heightPx, 8, 64) ?: heightPx, Bitmap.Config.ARGB_8888)
        bitmapBudget?.record(bmp, bmp.allocationByteCount)
        bmp.density = Bitmap.DENSITY_NONE
        val c = Canvas(bmp); val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        c.scale(bmp.width / 240f, bmp.height / 20f)
        paint.color = ColorUtils.setAlphaComponent(p.muted, 40); c.drawRoundRect(3f, 7f, 237f, 13f, 3f, 3f, paint)
        if (low == null || high == null || min == null || max == null) return bmp
        fun x(v: Double) = (5 + ((v - min) / (max - min).coerceAtLeast(1.0)).coerceIn(0.0, 1.0) * 230).toFloat()
        paint.shader = LinearGradient(0f, 0f, 240f, 0f, Color.rgb(74, 173, 208), Color.rgb(239, 172, 92), Shader.TileMode.CLAMP)
        paint.alpha = 255
        c.drawRoundRect(x(low), 7f, maxOf(x(high), x(low) + 6f), 13f, 3f, 3f, paint)
        if (current != null) { paint.shader = null; paint.color = p.ink; c.drawCircle(x(current), 10f, 4f, paint) }
        return bmp
    }
}

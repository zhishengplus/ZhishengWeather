package com.zhisheng.weather.widget

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.zhisheng.weather.R
import com.zhisheng.weather.data.AmbienceLevel
import com.zhisheng.weather.data.lunar.Almanac
import com.zhisheng.weather.data.lunar.CalendarWeekStart
import com.zhisheng.weather.model.WeatherCondition
import com.zhisheng.weather.model.cityDate
import com.zhisheng.weather.ui.Fmt
import java.time.YearMonth
import kotlin.math.roundToInt

internal val monthDayIds = intArrayOf(
    R.id.month_day_0, R.id.month_day_1, R.id.month_day_2, R.id.month_day_3, R.id.month_day_4, R.id.month_day_5, R.id.month_day_6,
    R.id.month_day_7, R.id.month_day_8, R.id.month_day_9, R.id.month_day_10, R.id.month_day_11, R.id.month_day_12, R.id.month_day_13,
    R.id.month_day_14, R.id.month_day_15, R.id.month_day_16, R.id.month_day_17, R.id.month_day_18, R.id.month_day_19, R.id.month_day_20,
    R.id.month_day_21, R.id.month_day_22, R.id.month_day_23, R.id.month_day_24, R.id.month_day_25, R.id.month_day_26, R.id.month_day_27,
    R.id.month_day_28, R.id.month_day_29, R.id.month_day_30, R.id.month_day_31, R.id.month_day_32, R.id.month_day_33, R.id.month_day_34,
    R.id.month_day_35, R.id.month_day_36, R.id.month_day_37, R.id.month_day_38, R.id.month_day_39, R.id.month_day_40, R.id.month_day_41
)
private val rowIds = intArrayOf(R.id.month_row_0, R.id.month_row_1, R.id.month_row_2, R.id.month_row_3, R.id.month_row_4, R.id.month_row_5)
private val weekdayIds = intArrayOf(R.id.month_weekday_0, R.id.month_weekday_1, R.id.month_weekday_2, R.id.month_weekday_3, R.id.month_weekday_4, R.id.month_weekday_5, R.id.month_weekday_6)

internal fun monthWidgetViews(c: Context, instance: WidgetInstance, config: WidgetConfig, snapshot: WidgetSnapshot?,
                             width: Int, height: Int, now: Long, interactive: Boolean, backdrop: Int?,
                             livingSky: Boolean, ambience: AmbienceLevel, budget: WidgetBitmapBudget?, weekStart: CalendarWeekStart): RemoteViews {
    val style = instance.style
    val weather = snapshot?.weather
    val today = cityDate(now, weather?.utcOffsetSeconds)
    val month = YearMonth.from(today)
    val firstColumn = weekStart.leadingDays(month)
    val rows = (firstColumn + month.lengthOfMonth() + 6) / 7
    val lunar = if (today in Almanac.first..Almanac.last) Almanac.month(month, weekStart) else emptyList()
    val currentDay = lunar.getOrNull(firstColumn + today.dayOfMonth - 1)
    val density = c.resources.displayMetrics.density
    val fontScale = c.resources.configuration.fontScale
    val base = widgetPalette(c, style, config, backdrop)
    val sky = widgetSky(style, snapshot, base.isLight, livingSky, ambience, now)
    val palette = if (sky == null) base else widgetPalette(c, style, config, backdrop, sky.contrastColors)
    val layout = when {
        !config.protectText || config.opacity >= 70 -> R.layout.widget_month
        ColorUtils.calculateLuminance(palette.ink) > .5 -> R.layout.widget_month_legible_light
        else -> R.layout.widget_month_legible_dark
    }
    val views = RemoteViews(c.packageName, layout)
    val surface = when (style) {
        WidgetStyle.VISTA -> if (palette.isLight) R.drawable.widget_vista_surface else R.drawable.widget_vista_surface_dark
        WidgetStyle.CLASSIC -> if (palette.isLight) R.drawable.widget_classic_surface_light else R.drawable.widget_classic_surface
    }
    if (sky != null && config.opacity > 0) {
        val image = WidgetSkyBitmap.of(sky)
        budget?.record(image, image.allocationByteCount)
        views.setImageViewBitmap(R.id.widget_surface, image)
    } else views.setImageViewResource(R.id.widget_surface, surface)
    views.setInt(R.id.widget_surface, "setImageAlpha", config.opacity * 255 / 100)
    val inset = if (width >= 300 && height >= 250) 16 else 8
    val px = (inset * density).roundToInt()
    views.setViewPadding(R.id.widget_content, px, px, px, px)
    val compact = height < 240 || width < 260
    fun label(id: Int, value: String, color: Int, size: Float) {
        views.setTextViewText(id, if (config.boldText && value.isNotEmpty()) SpannableString(value).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        } else value)
        views.setTextColor(id, color)
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size)
    }
    val smallSize = (12f * config.detailScale * fontScale).coerceIn(10f, if (compact) 13f else 16f)
    // Reserve the weekday strip, subtitle and actual number of calendar rows before sizing the title.
    // Leave room above 100% so a large system font does not flatten the widget slider.
    val gridHeight = rows * (if (compact) 20f else 28f)
    val headingRoom = height - 2 * inset - 31f - gridHeight - 2f - smallSize * 1.3f
    val headerCap = (headingRoom / 1.25f).coerceIn(if (compact) 20f else 26f, if (compact) 26f else 42f)
    val baseHeader = minOf((if (compact) 20f else 26f) * fontScale, headerCap / 1.25f)
    val headerSize = (baseHeader * config.textScale).coerceIn(17f, headerCap)
    label(R.id.month_title, "${today.monthValue}月", palette.ink, headerSize)
    val occasion = currentDay?.term?.takeIf(String::isNotBlank) ?: currentDay?.festivals?.firstOrNull()
    val subtitle = listOfNotNull("${today.year}年", currentDay?.lunarDate?.takeIf { config.showLunar }, occasion).joinToString(" · ")
    label(R.id.month_subtitle, subtitle, palette.muted, smallSize)
    val stale = widgetStale(weather, now, config.intervalMinutes)
    val current = weather?.current
    val temp = current?.temperature?.takeIf(Double::isFinite)?.let { Fmt.temp(it, config.tempUnit) + "°" }
    val condition = current?.condition?.takeUnless { it == WeatherCondition.UNKNOWN }
    val showWeather = config.showForecast && (condition != null || temp != null)
    views.setViewVisibility(R.id.widget_weather_hit, if (showWeather) View.VISIBLE else View.GONE)
    views.setViewVisibility(R.id.widget_icon, if (condition != null) View.VISIBLE else View.GONE)
    if (showWeather) {
        if (condition != null) WidgetIcons.bind(views, R.id.widget_icon, condition, WidgetIconSet.from(config.iconSet),
            palette.isLight, (25 * density).roundToInt(), bitmapBudget = budget)
        label(R.id.widget_temp, temp.orEmpty(), palette.ink, headerSize * .82f)
        val city = snapshot?.city?.displayName.orEmpty()
        label(R.id.widget_city, listOfNotNull(city.takeIf(String::isNotBlank), "待更新".takeIf { stale }).joinToString(" · "), palette.muted, smallSize)
    }
    views.setInt(R.id.month_divider, "setBackgroundColor", ColorUtils.setAlphaComponent(palette.ink, 45))
    weekdayIds.forEachIndexed { i, id ->
        val day = weekStart.headers[i]
        views.setTextViewText(id, day.toString())
        views.setTextColor(id, if (day == '六' || day == '日') palette.accent else palette.muted)
    }
    rowIds.forEachIndexed { i, id -> views.setViewVisibility(id, if (i < rows) View.VISIBLE else View.GONE) }
    // A lunar caption is a second line inside a fixed-height day cell. The 28dp
    // budget is sized for the default system font; scale it with fontScale so a
    // large system font hides the caption instead of clipping two lines.
    val captionsFit = config.showLunar && (height - 2 * inset - 91) / rows >= 28f * fontScale && width >= 252
    val mark = if (style == WidgetStyle.CLASSIC) R.drawable.widget_month_today_classic else R.drawable.widget_month_today_vista
    for ((i, id) in monthDayIds.withIndex()) {
        val number = i - firstColumn + 1
        val valid = number in 1..month.lengthOfMonth()
        views.setViewVisibility(id, if (valid) View.VISIBLE else View.INVISIBLE)
        if (!valid) continue
        val date = month.atDay(number)
        val day = lunar.getOrNull(i)
        val selected = date == today
        val special = day?.term?.takeIf(String::isNotBlank) ?: day?.festivals?.firstOrNull { it.length <= 3 } ?: day?.shift
        val caption = if (captionsFit) special ?: day?.lunar else null
        val digits = number.toString()
        val ink = if (selected) Color.WHITE else palette.ink
        val text = SpannableString(if (caption.isNullOrEmpty()) digits else "$digits\n$caption").apply {
            setSpan(RelativeSizeSpan(config.textScale), 0, digits.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (selected || config.boldText) setSpan(StyleSpan(Typeface.BOLD), 0, digits.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (length > digits.length) {
                val start = digits.length + 1
                setSpan(RelativeSizeSpan(.64f * config.detailScale), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(if (selected) Color.WHITE else if (special != null) palette.accent else palette.muted),
                    start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        views.setTextViewText(id, text)
        views.setTextColor(id, if (!selected && !captionsFit && special != null) palette.accent else ink)
        views.setInt(id, "setBackgroundResource", if (selected) mark else 0)
        views.setContentDescription(id, listOfNotNull(if (selected) "今天" else null, "${date.year}年${date.monthValue}月${number}日",
            day?.lunarDate, day?.term?.takeIf(String::isNotBlank), day?.festivals?.firstOrNull(), day?.holiday).joinToString("，"))
        if (interactive) views.setOnClickPendingIntent(id, WidgetBinder.action(c, instance.id, style, "almanac", snapshot?.city, date.toString()))
    }
    if (interactive) {
        views.setOnClickPendingIntent(R.id.widget_root, WidgetBinder.action(c, instance.id, style, "almanac", snapshot?.city))
        views.setOnClickPendingIntent(R.id.widget_weather_hit, WidgetBinder.action(c, instance.id, style, config.clickWeather, snapshot?.city))
    }
    return views
}

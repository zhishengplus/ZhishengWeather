package com.zhisheng.weather.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.work.*
import com.zhisheng.weather.data.*
import com.zhisheng.weather.data.lunar.CalendarWeekStart
import com.zhisheng.weather.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

open class FreshWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        async { WidgetRefresh.schedule(context); WidgetRefresh.request(context); ids.forEach { WidgetRuntime.renderOne(context, it) } }
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        async { WidgetRuntime.renderOne(context, appWidgetId) }
    }
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetStore.delete(context, it) }
        WidgetRefresh.schedule(context)
    }
    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        oldWidgetIds.zip(newWidgetIds).forEach { (old, new) ->
            WidgetStore.save(context, new, WidgetStore.config(context, old)); WidgetStore.delete(context, old)
        }
        async { WidgetRefresh.schedule(context); WidgetRefresh.request(context, bindingsChanged = true); WidgetRuntime.renderAll(context) }
    }
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == WidgetRefresh.ACTION_REFRESH) WidgetRefresh.request(context, force = true)
        if (intent.action == WidgetRedrawAlarm.ACTION_REDRAW) {
            // Stored data only: advance hourly/daily slots across hour and day boundaries.
            async { WidgetRuntime.renderAll(context); WidgetRedrawAlarm.schedule(context) }
        }
        if (intent.action in setOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_DATE_CHANGED,
                Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_WALLPAPER_CHANGED)) {
            async { WidgetRefresh.schedule(context); WidgetRefresh.request(context); WidgetRuntime.renderAll(context); WidgetNotification.refresh(context) }
        }
    }
    private fun async(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { withTimeout(8_000) { block() } }
            catch (e: Exception) { android.util.Log.w("DesktopWeather", "Redraw deferred", e) }
            finally { pending.finish() }
        }
    }
}
class VistaPulseWidgetProvider : FreshWidgetProvider()
class VistaNowWidgetProvider : FreshWidgetProvider()
class VistaBandWidgetProvider : FreshWidgetProvider()
class VistaWeekWidgetProvider : FreshWidgetProvider()
class VistaMonthWidgetProvider : FreshWidgetProvider()
class VistaSceneWidgetProvider : FreshWidgetProvider()
class ClassicPulseWidgetProvider : FreshWidgetProvider()
class ClassicNowWidgetProvider : FreshWidgetProvider()
class ClassicBandWidgetProvider : FreshWidgetProvider()
class ClassicWeekWidgetProvider : FreshWidgetProvider()
class ClassicMonthWidgetProvider : FreshWidgetProvider()
class ClassicSceneWidgetProvider : FreshWidgetProvider()
class VistaComboWidgetProvider : FreshWidgetProvider()
class ClassicComboWidgetProvider : FreshWidgetProvider()
data class WidgetInstance(val id: Int, val style: WidgetStyle, val kind: WidgetKind)

object WidgetRuntime {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val renderLock = Mutex()
    private var started = false
    private val providers = mapOf(
        WidgetStyle.VISTA to mapOf(WidgetKind.PULSE to VistaPulseWidgetProvider::class.java, WidgetKind.NOW to VistaNowWidgetProvider::class.java,
            WidgetKind.BAND to VistaBandWidgetProvider::class.java, WidgetKind.WEEK to VistaWeekWidgetProvider::class.java, WidgetKind.SCENE to VistaSceneWidgetProvider::class.java,
            WidgetKind.MONTH to VistaMonthWidgetProvider::class.java,
            WidgetKind.COMBO to VistaComboWidgetProvider::class.java),
        WidgetStyle.CLASSIC to mapOf(WidgetKind.PULSE to ClassicPulseWidgetProvider::class.java, WidgetKind.NOW to ClassicNowWidgetProvider::class.java,
            WidgetKind.BAND to ClassicBandWidgetProvider::class.java, WidgetKind.WEEK to ClassicWeekWidgetProvider::class.java, WidgetKind.SCENE to ClassicSceneWidgetProvider::class.java,
            WidgetKind.MONTH to ClassicMonthWidgetProvider::class.java,
            WidgetKind.COMBO to ClassicComboWidgetProvider::class.java))
    fun providerFor(style: WidgetStyle, kind: WidgetKind): Class<out AppWidgetProvider> = providers.getValue(style).getValue(kind)
    fun instances(c: Context): List<WidgetInstance> = providers.flatMap { (style, kinds) ->
        kinds.flatMap { (kind, provider) -> AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, provider)).map { WidgetInstance(it, style, kind) } }
    }
    fun instance(c: Context, id: Int): WidgetInstance? {
        val provider = AppWidgetManager.getInstance(c).getAppWidgetInfo(id)?.provider
            ?: return instances(c).firstOrNull { it.id == id }
        return providers.entries.firstNotNullOfOrNull { (style, kinds) ->
            kinds.entries.firstOrNull { (_, klass) ->
                widgetProviderClassMatches(c.packageName, klass.name, provider.packageName, provider.className)
            }?.let { WidgetInstance(id, style, it.key) }
        }
    }
    internal fun hasBoundWidgets(c: Context) = instances(c).isNotEmpty() || ShapeWeatherWidget.ids(c).isNotEmpty()

    @Synchronized fun start(c: Context) {
        if (started) return
        started = true
        val ctx = c.applicationContext
        scope.launch {
            SettingsRepository.calendarWeekStart.drop(1).collect {
                renderBoundWidgets(ctx, kind = WidgetKind.MONTH)
            }
        }
        scope.launch { WidgetStore.migrateWeatherCache(ctx) }
        WidgetRedrawAlarm.registerScreenReceiver(ctx)
        scope.launch {
            SettingsRepository.moduleSources.drop(1).collect {
                renderAll(ctx); WidgetNotification.refresh(ctx); WidgetRefresh.request(ctx, force = true)
            }
        }
        scope.launch {
            combine(SettingsRepository.livingSky, SettingsRepository.ambience) { sky, level -> sky to level }
                .distinctUntilChanged().drop(1).catch { android.util.Log.w("DesktopWeather", "Sky preferences unavailable", it) }
                .collect { (sky, level) -> renderAll(ctx); WidgetRefresh.scheduleSky(ctx, sky, level) }
        }
        scope.launch {
            var previousContext: WidgetWeatherContext? = null
            combine(CityRepository.selectedCity, CityRepository.cities, CityRepository.locatedCityKey,
                SettingsRepository.sourcePref, SettingsRepository.tempUnit) { a, b, d, e, f ->
                listOf(a, b, d, e, f) to widgetWeatherContext(a, b, d, e, f)
            }.distinctUntilChanged().catch { android.util.Log.w("DesktopWeather", "Preferences unavailable", it) }
                .collect { (_, context) ->
                    val changed = previousContext != context
                    if (changed) {
                        val bindingsChanged = previousContext != null
                        previousContext = context
                        WidgetRefresh.schedule(ctx)
                        WidgetRefresh.request(ctx, bindingsChanged = bindingsChanged)
                    }
                    // The first context emission also redraws old launcher RemoteViews on upgrade.
                    renderAll(ctx)
                    WidgetNotification.refresh(ctx, runReminderChecks = changed)
                }
        }
    }
    suspend fun publishAndRender(c: Context, city: City, weather: WeatherData) {
        withContext(Dispatchers.IO) { WidgetStore.publish(c, city, weather) }
        scope.launch { renderBoundWidgets(c, city.locationKey); WidgetNotification.refresh(c) }
    }
    suspend fun city(c: Context, config: WidgetConfig): City? = resolveWidgetCity(config,
        CityRepository.selectedCity.first(), CityRepository.savedCities(), CityRepository.locatedCityKey.first())
    suspend fun snapshot(c: Context, config: WidgetConfig): WidgetSnapshot? {
        val city = city(c, config) ?: return null
        return snapshotForCity(c, city)
    }
    private suspend fun snapshotForCity(c: Context, city: City): WidgetSnapshot {
        val source = SettingsRepository.sourcePref.first()
        val own = WidgetStore.snapshot(c, city.locationKey)?.takeIf { WeatherRepository.cacheCompatible(it.weather, source) && com.zhisheng.weather.data.weatherCoordinatesMatch(city, it.weather) }
        val cached = WeatherCache.load(c, city.locationKey)?.data?.takeIf { WeatherRepository.cacheCompatible(it, source) && com.zhisheng.weather.data.weatherCoordinatesMatch(city, it) }
        val data = latestWeatherCache(listOfNotNull(own?.weather, cached), System.currentTimeMillis())
            ?: return WidgetSnapshot(city, WeatherData())
        return WidgetSnapshot(city, data)
    }
    suspend fun renderAll(c: Context) {
        renderBoundWidgets(c)
        WidgetRedrawAlarm.markRendered()
    }

    internal suspend fun renderBoundWidgets(c: Context, cityKey: String? = null, except: Set<Int> = emptySet(),
        kind: WidgetKind? = null): Set<Int> =
        renderLock.withLock {
            val rendered = mutableSetOf<Int>()
            for (item in instances(c)) {
                if (item.id in except || (kind != null && item.kind != kind)) continue
                try {
                    if (renderOneLocked(c, item, cityKey)) rendered += item.id
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) { android.util.Log.w("DesktopWeather", "Widget ${item.id} unavailable", e) }
            }
            // The 形色 shape widget follows the current city and lives outside the kind/style matrix.
            if (kind == null) try {
                rendered += ShapeWeatherWidget.render(c, cityKey = cityKey, except = except)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { android.util.Log.w("DesktopWeather", "Shape widgets unavailable", e) }
            rendered
        }
    suspend fun renderOne(c: Context, id: Int) {
        renderLock.withLock { instance(c, id)?.let { renderOneLocked(c, it) } }
    }

    // Resize callbacks and weather/configuration updates must not publish over
    // one another with dimensions captured by an older concurrent render.
    private suspend fun renderOneLocked(c: Context, instance: WidgetInstance, cityKey: String? = null): Boolean {
        val id = instance.id
        val config = WidgetStore.config(c, id, instance.style)
        val boundCity = city(c, config)
        if (cityKey != null && boundCity?.locationKey != cityKey) return false
        val data = boundCity?.let { snapshotForCity(c, it) }
        val weekStart = if (instance.kind == WidgetKind.MONTH) SettingsRepository.calendarWeekStart.first() else CalendarWeekStart.MONDAY
        val manager = AppWidgetManager.getInstance(c)
        val options = manager.getAppWidgetOptions(id)
        val sky = SettingsRepository.livingSky.first()
        val level = SettingsRepository.ambience.first()
        val now = System.currentTimeMillis()
        fun views(size: SizeF, budget: WidgetBitmapBudget) = WidgetBinder.bind(c, id, instance, config, data,
            size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1), now = now,
            livingSkyEnabled = sky, ambienceLevel = level, bitmapBudget = budget, weekStart = weekStart)
        val sizes = widgetExactSizes(options).ifEmpty {
            if (Build.VERSION.SDK_INT < 31) emptyList() else {
                // Some launchers omit exact sizes, or report the minimum instead
                // of the actual slot. Offer the host a ladder of real sizes so it
                // can pick the layout closest to the measured slot, including when
                // its orientation estimates are too tall, instead of falling back
                // to the too-small legacy minimums.
                val (wide, tall) = widgetLegacySizes(options, instance.kind)
                val ladder = when (instance.kind) {
                    WidgetKind.PULSE -> listOf(SizeF(180f, 40f), SizeF(250f, 40f), SizeF(344f, 76f), SizeF(410f, 76f))
                    WidgetKind.NOW -> listOf(SizeF(110f, 110f), SizeF(140f, 140f), SizeF(164f, 164f), SizeF(200f, 200f))
                    WidgetKind.BAND -> listOf(SizeF(250f, 120f), SizeF(300f, 150f), SizeF(344f, 174f), SizeF(410f, 200f))
                    WidgetKind.WEEK -> listOf(SizeF(200f, 100f), SizeF(250f, 140f), SizeF(300f, 165f),
                        SizeF(350f, 190f), SizeF(410f, 225f))
                    WidgetKind.SCENE -> listOf(SizeF(250f, 280f), SizeF(310f, 295f), SizeF(344f, 300f), SizeF(380f, 365f))
                    WidgetKind.COMBO -> listOf(SizeF(250f, 180f), SizeF(300f, 224f), SizeF(344f, 250f), SizeF(410f, 417f))
                    WidgetKind.MONTH -> listOf(SizeF(218f, 218f), SizeF(252f, 255f), SizeF(310f, 295f),
                        SizeF(344f, 310f), SizeF(380f, 365f))
                }
                (ladder + listOf(wide, tall)).distinct()
            }
        }
        val remote = budgetedWidgetViews(c) { budget ->
            if (Build.VERSION.SDK_INT >= 31 && sizes.isNotEmpty()) RemoteViews(sizes.associateWith { views(it, budget) })
            else {
                val (landscape, portrait) = widgetLegacySizes(options, instance.kind)
                RemoteViews(views(landscape, budget), views(portrait, budget))
            }
        }
        manager.updateAppWidget(id, remote)
        return true
    }
    suspend fun views(c: Context, id: Int, style: WidgetStyle, kind: WidgetKind, config: WidgetConfig, data: WidgetSnapshot?): RemoteViews {
        val weekStart = if (kind == WidgetKind.MONTH) SettingsRepository.calendarWeekStart.first() else CalendarWeekStart.MONDAY
        val sky = SettingsRepository.livingSky.first()
        val level = SettingsRepository.ambience.first()
        val now = System.currentTimeMillis()
        fun bind(size: SizeF, budget: WidgetBitmapBudget) = WidgetBinder.bind(c, id, WidgetInstance(id, style, kind), config, data,
            size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1), now = now, interactive = false,
            livingSkyEnabled = sky, ambienceLevel = level, bitmapBudget = budget, weekStart = weekStart)
        val reference = SizeF(kind.width.toFloat(), kind.height.toFloat())
        if (Build.VERSION.SDK_INT < 31) return budgetedWidgetViews(c) { bind(reference, it) }
        // Pin dialogs choose their own grid bounds before an ID/options bundle exists.
        // A single reference-width layout can therefore clip text in a narrower host.
        val provider = AppWidgetManager.getInstance(c).getInstalledProvidersForPackage(c.packageName, null)
            .orEmpty().firstOrNull { it.provider == ComponentName(c, providerFor(style, kind)) }
        val density = c.resources.displayMetrics.density
        val minWidth = provider?.minWidth?.takeIf { it > 0 }?.div(density) ?: reference.width
        val minHeight = provider?.minHeight?.takeIf { it > 0 }?.div(density) ?: reference.height
        val widths = listOf(minWidth, reference.width).distinct()
        val heights = listOf(minHeight, reference.height).distinct()
        return budgetedWidgetViews(c) { budget ->
            RemoteViews(widths.flatMap { width -> heights.map { height -> SizeF(width, height) } }
                .associateWith { bind(it, budget) })
        }
    }
}
object WidgetRefresh {
    const val ACTION_REFRESH = "com.zhisheng.weather.widget.REFRESH"
    private const val PERIODIC = "widget-beta9-refresh"
    private const val DEADLINE = "widget-weather-deadline"
    internal const val CACHE_CHECK = "widget-weather-cache-check"
    internal const val SKY_PERIODIC = "widget-living-sky-render"
    fun scheduleSky(c: Context, enabled: Boolean, level: AmbienceLevel) {
        val work = WorkManager.getInstance(c)
        if (!enabled || level == AmbienceLevel.OFF || WidgetRuntime.instances(c).none { it.style == WidgetStyle.VISTA }) {
            work.cancelUniqueWork(SKY_PERIODIC)
            return
        }
        // Local-only: dawn/dusk colours still advance when the weather service is offline.
        // WorkManager retains the OS's battery limits; there are no exact alarms or minute wakeups.
        work.enqueueUniquePeriodicWork(SKY_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<WidgetSkyWorker>(30, TimeUnit.MINUTES).build())
    }
    fun active(c: Context) = WidgetRuntime.hasBoundWidgets(c) ||
        com.zhisheng.weather.wallpaper.WeatherWallpaperUsage.active(c) ||
        WidgetStore.notification(c).let { it.enabled || it.alertsEnabled } || AutomationSettingsRepository.read(c).needsBackground
    fun schedule(c: Context) {
        WeatherReminderSchedule.schedule(c)
        WidgetRedrawAlarm.schedule(c)
        WidgetRuntime.scope.launch { scheduleSky(c, SettingsRepository.livingSky.first(), SettingsRepository.ambience.first()) }
        scheduleWeather(c)
    }
    internal fun scheduleWeather(c: Context, nextDueAt: Long? = null): Operation {
        val work = WorkManager.getInstance(c)
        val automation = AutomationSettingsRepository.read(c)
        val desktopIntervals = WidgetRuntime.instances(c).map { WidgetStore.config(c, it.id, it.style).intervalMinutes } +
            listOfNotNull(WidgetStore.notification(c).takeIf { it.enabled || it.alertsEnabled }?.config?.intervalMinutes) +
            listOfNotNull(WidgetConfig().intervalMinutes.takeIf { ShapeWeatherWidget.ids(c).isNotEmpty() })
        val interval = (desktopIntervals + listOfNotNull(automation.checkMinutes.takeIf { automation.needsBackground },
            60.takeIf { com.zhisheng.weather.wallpaper.WeatherWallpaperUsage.active(c) }))
            .minOrNull()?.coerceAtLeast(15)
        if (interval == null) {
            work.cancelUniqueWork("widget-beta9-now")
            work.cancelAllWorkByTag(DEADLINE)
            return work.cancelUniqueWork(PERIODIC)
        }
        val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(interval.toLong(), TimeUnit.MINUTES)
            .setConstraints(network)
        if (nextDueAt != null) {
            val now = System.currentTimeMillis()
            request.setNextScheduleTimeOverride(minOf(nextDueAt, now + interval * 60_000L))
            // A different city's cache can expire inside the mandatory 15-minute
            // spacing between periodic runs. Ask once at its real deadline instead.
            widgetDeadlineCheckDelay(nextDueAt, now)?.let { delay ->
                work.enqueueUniqueWork("$DEADLINE-$nextDueAt", ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<WidgetRefreshWorker>().addTag(DEADLINE).addTag(CACHE_CHECK)
                        .setConstraints(network).setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
            }
        }
        return work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request.build())
    }
    fun request(c: Context, force: Boolean = false, bindingsChanged: Boolean = false) {
        if (!active(c)) return
        WorkManager.getInstance(c).enqueueUniqueWork("widget-beta9-now", if (force || bindingsChanged) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<WidgetRefreshWorker>().addTag(CACHE_CHECK).setInputData(workDataOf("force" to force))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }
}
class WidgetSkyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        if (!SettingsRepository.livingSky.first() || SettingsRepository.ambience.first() == AmbienceLevel.OFF ||
            WidgetRuntime.instances(c).none { it.style == WidgetStyle.VISTA }) {
            WorkManager.getInstance(c).cancelUniqueWork(WidgetRefresh.SKY_PERIODIC)
            return Result.success()
        }
        WidgetRuntime.renderAll(c)
        return Result.success()
    }
}
class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private suspend fun targets(ctx: Context): List<Pair<City, Int>>? =
        readStableWidgetRefreshTargets(reminderDeliveryGate::contextVersion) {
            val selected = CityRepository.selectedCity.first()
            val cities = CityRepository.savedCities()
            val locatedKey = CityRepository.locatedCityKey.first()
            val configs = WidgetRuntime.instances(ctx).map { WidgetStore.config(ctx, it.id, it.style) }.toMutableList()
            WidgetStore.notification(ctx).takeIf { it.enabled || it.alertsEnabled }?.let { configs += it.config }
            if (ShapeWeatherWidget.ids(ctx).isNotEmpty()) configs += WidgetConfig()
            val automation = AutomationSettingsRepository.read(ctx)
            widgetRefreshTargets(configs, selected, cities, locatedKey,
                automation.checkMinutes.takeIf { automation.needsBackground }) +
                listOfNotNull(selected?.takeIf { com.zhisheng.weather.wallpaper.WeatherWallpaperUsage.active(ctx) }?.let { it to 60 })
        }

    override suspend fun doWork(): Result = lock.withLock {
        val ctx = applicationContext
        val pairs = targets(ctx) ?: return@withLock if (shouldRetryWidgetRefresh(true, runAttemptCount))
            Result.retry() else Result.success()
        if (pairs.isEmpty()) { WidgetRefresh.scheduleWeather(ctx); return@withLock Result.success() }
        val source = SettingsRepository.sourcePref.first()
        var failed = false
        val rendered = mutableSetOf<Int>()
        var nextDueAt = Long.MAX_VALUE
        pairs.groupBy { it.first.locationKey }.values.forEach { group ->
            val city = group.first().first
            val interval = group.minOf { it.second }
            val own = WidgetStore.snapshot(ctx, city.locationKey)?.weather?.takeIf { WeatherRepository.cacheCompatible(it, source) && com.zhisheng.weather.data.weatherCoordinatesMatch(city, it) }
            val cached = WeatherCache.load(ctx, city.locationKey)?.data?.takeIf { WeatherRepository.cacheCompatible(it, source) && com.zhisheng.weather.data.weatherCoordinatesMatch(city, it) }
            val existing = latestWeatherCache(listOfNotNull(own, cached), System.currentTimeMillis())
            val now = System.currentTimeMillis()
            val dueAt = widgetRefreshDueAt(existing?.fetchedAt, now, interval, inputData.getBoolean("force", false))
            if (dueAt > now) {
                nextDueAt = minOf(nextDueAt, dueAt)
                return@forEach
            }
            try {
                val data = withTimeout(25_000) { WeatherRepository.fetchWeather(city, source) }
                val published = publishWidgetRefresh(data, isCurrent = {
                    SettingsRepository.sourcePref.first() == source && WeatherRepository.cacheCompatible(data, source) &&
                        targets(ctx)?.let { isCurrentWidgetRefreshCity(city, it) } == true
                }, save = { WeatherCache.save(ctx, city.locationKey, data) },
                    publish = { WidgetStore.publish(ctx, city, data) })
                if (published) {
                    nextDueAt = minOf(nextDueAt, (data.fetchedAt ?: now) + interval * 60_000L)
                    // A slow second city must not hold the first city's new forecast off the desktop.
                    rendered += WidgetRuntime.renderBoundWidgets(ctx, city.locationKey)
                } else failed = true
            } catch (e: TimeoutCancellationException) { failed = true }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = true }
        }
        // Periodic redraw also advances local date/staleness labels. One-off cache
        // checks on launch/rebinding already have a dedicated redraw at the caller.
        if (failed || WidgetRefresh.CACHE_CHECK !in tags) WidgetRuntime.renderBoundWidgets(ctx, except = rendered)
        WidgetNotification.refresh(ctx); WeatherReminderSchedule.schedule(ctx)
        if (shouldRetryWidgetRefresh(failed, runAttemptCount)) return@withLock Result.retry()
        if (nextDueAt != Long.MAX_VALUE) WidgetRefresh.scheduleWeather(ctx, nextDueAt).await()
        Result.success()
    }
    companion object { private val lock = Mutex() }
}

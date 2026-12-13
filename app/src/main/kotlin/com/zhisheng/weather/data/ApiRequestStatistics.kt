package com.zhisheng.weather.data

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Request

/** Count completed request-header writes, not repository refreshes or provider billing units. */
object ApiRequestStatistics {
    private var file: AtomicFile? = null
    private val mutableCounts = MutableStateFlow(ApiRequestCounts())
    val counts: StateFlow<ApiRequestCounts> = mutableCounts.asStateFlow()
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "weather-request-counts").apply { isDaemon = true }
    }
    private var writing = false

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val storage = AtomicFile(File(context.applicationContext.noBackupFilesDir, "api-request-counts.properties"))
        val initial = ApiRequestCounts(startedAt = System.currentTimeMillis())
        mutableCounts.value = try {
            ApiRequestCounts.decode(storage.readFully())
        } catch (_: FileNotFoundException) {
            // FileNotFoundException also covers an existing but unreadable record.
            // AtomicFile can leave backup/new files after an interrupted write.
            val base = storage.baseFile
            initial.copy(incomplete = base.exists() || File(base.path + ".bak").exists() ||
                File(base.path + ".new").exists())
        } catch (_: Exception) {
            initial.copy(incomplete = true)
        }
        file = storage
    }

    @Synchronized
    private fun record(api: CountedApi) {
        val storage = file ?: return // Application initializes SettingsRepository before network work.
        mutableCounts.value = mutableCounts.value.record(api, System.currentTimeMillis())
        if (writing) return
        writing = true
        writer.execute { persistLatest(storage) }
    }

    private fun persistLatest(storage: AtomicFile) {
        while (true) {
            val snapshot = mutableCounts.value
            val saved = write(storage, snapshot)
            synchronized(this) {
                val newer = mutableCounts.value !== snapshot
                if (!saved) mutableCounts.value = mutableCounts.value.copy(incomplete = true)
                if (!newer) {
                    writing = false
                    return
                }
            }
        }
    }

    private fun write(storage: AtomicFile, snapshot: ApiRequestCounts): Boolean {
        var output: FileOutputStream? = null
        return try {
            output = storage.startWrite()
            output.write(ApiRequestCounts.encode(snapshot))
            storage.finishWrite(output)
            true
        } catch (_: Exception) {
            runCatching { storage.failWrite(output) }
            false
        }
    }

    /**
     * EventListener fires for each real network exchange (including auth retries/redirects),
     * never for a pure HTTP/disk cache hit. DNS/TLS failures before headers are sent do not count.
     * Radar image/CDN downloads are deliberately excluded from the API counters.
     */
    internal fun listener(api: CountedApi): EventListener = object : EventListener() {
        override fun requestHeadersEnd(call: Call, request: Request) {
            if (api == CountedApi.CAIYUN_RADAR &&
                (request.url.host != "api.caiyunapp.com" || request.url.encodedPath !in setOf(
                    "/v1/radar/images", "/v1/radar/forecast_images",
                ))) return
            // Statistics must never interrupt a weather request, including on a full disk.
            try { record(api) } catch (_: Exception) { /* Best-effort local accounting. */ }
        }
    }
}

package com.tradepulseai.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.Manifest
import android.content.pm.PackageManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** Checks public YouTube live metadata. It does NOT download or listen to stream audio. */
class LiveMonitorWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("tradepulse_local", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("youtube_api_key", "").orEmpty().trim()
        if (apiKey.isBlank()) return Result.failure()
        val rawCreators = prefs.getString("creators", "[]") ?: "[]"
        val creators = try { JSONArray(rawCreators) } catch (_: Exception) { JSONArray() }
        val active = JSONArray()
        val seen = prefs.getStringSet("seen_live_ids", emptySet())?.toMutableSet() ?: mutableSetOf()
        var anySuccess = false
        var failures = 0

        for (i in 0 until creators.length()) {
            try {
                val c = creators.getJSONObject(i)
                val name = c.optString("name", "Creator")
                val url = c.optString("channelUrl", "")
                var channelId = c.optString("channelId", "")
                if (channelId.isBlank()) {
                    channelId = resolveChannelId(url, apiKey) ?: continue
                    c.put("channelId", channelId)
                    creators.put(i, c)
                }
                val results = findLiveVideos(channelId, apiKey)
                anySuccess = true
                results.forEach { live ->
                    val item = JSONObject()
                        .put("creator", name)
                        .put("videoId", live.first)
                        .put("title", live.second)
                        .put("channelUrl", url)
                        .put("videoUrl", "https://www.youtube.com/watch?v=${live.first}")
                    active.put(item)
                    if (seen.add(live.first)) notifyLive(name, live.second, live.first)
                }
            } catch (e: Exception) {
                failures++
                // Keep monitoring other channels even if one channel/API request fails.
            }
        }
        val status = when {
            creators.length() == 0 -> "No channels configured"
            anySuccess && failures == 0 -> "Last check successful"
            anySuccess -> "Some channels could not be checked ($failures errors)"
            else -> "Check failed. Verify API key, channel URLs and quota."
        }
        prefs.edit().putString("creators", creators.toString())
            .putString("active_lives", active.toString())
            .putString("monitor_status", status)
            .putLong("last_monitor_check", System.currentTimeMillis())
            .putStringSet("seen_live_ids", seen.takeLastSet(500)).apply()
        return if (anySuccess || creators.length() == 0) Result.success() else Result.retry()
    }

    private fun resolveChannelId(channelUrl: String, key: String): String? {
        val handle = Regex("youtube\\.com/@([A-Za-z0-9._-]+)", RegexOption.IGNORE_CASE).find(channelUrl)?.groupValues?.get(1)
        val channel = Regex("youtube\\.com/channel/(UC[A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE).find(channelUrl)?.groupValues?.get(1)
        if (channel != null) return channel
        if (handle != null) {
            val json = getJson("https://www.googleapis.com/youtube/v3/channels?part=id&forHandle=${enc(handle)}&key=${enc(key)}")
            return json.optJSONArray("items")?.optJSONObject(0)?.optString("id")
        }
        return null // Supported input: youtube.com/@handle or youtube.com/channel/UC...
    }

    private fun findLiveVideos(channelId: String, key: String): List<Pair<String, String>> {
        val endpoint = "https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&eventType=live&maxResults=5&channelId=${enc(channelId)}&key=${enc(key)}"
        val items = getJson(endpoint).optJSONArray("items") ?: JSONArray()
        return (0 until items.length()).mapNotNull { i ->
            val item = items.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optJSONObject("id")?.optString("videoId").orEmpty()
            val title = item.optJSONObject("snippet")?.optString("title").orEmpty()
            if (id.isBlank()) null else id to title
        }
    }

    private fun getJson(address: String): JSONObject {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        return try {
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (connection.responseCode !in 200..299) throw IllegalStateException(json.optJSONObject("error")?.optString("message") ?: "YouTube API error")
            json
        } finally { connection.disconnect() }
    }

    private fun notifyLive(creator: String, title: String, videoId: String) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel("live", "Live stream alerts", NotificationManager.IMPORTANCE_DEFAULT))
        val n = NotificationCompat.Builder(applicationContext, "live")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("TradePulse AI · Live detected")
            .setContentText("$creator started a live: $title")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$creator\n$title\nOpen YouTube to view the stream. Transcript analysis still needs an available transcript input."))
            .setAutoCancel(true).build()
        manager.notify(videoId.hashCode(), n)
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}

private fun Set<String>.takeLastSet(limit: Int): Set<String> = toList().takeLast(limit).toSet()

object LiveMonitorScheduler {
    private const val UNIQUE = "tradepulse_youtube_live_monitor"
    fun start(context: Context) {
        context.getSharedPreferences("tradepulse_local", Context.MODE_PRIVATE).edit().putBoolean("monitor_enabled", true).apply()
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val immediate = OneTimeWorkRequestBuilder<LiveMonitorWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueue(immediate)
        // 3-hour interval: 10 channels use about 80 search.list requests/day, below the default 100/day search bucket.
        val periodic = PeriodicWorkRequestBuilder<LiveMonitorWorker>(3, TimeUnit.HOURS)
            .setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(UNIQUE, ExistingPeriodicWorkPolicy.UPDATE, periodic)
    }
    fun checkNow(context: Context) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val request = OneTimeWorkRequestBuilder<LiveMonitorWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueue(request)
    }
    fun stop(context: Context) {
        context.getSharedPreferences("tradepulse_local", Context.MODE_PRIVATE).edit().putBoolean("monitor_enabled", false).apply()
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
    }
}

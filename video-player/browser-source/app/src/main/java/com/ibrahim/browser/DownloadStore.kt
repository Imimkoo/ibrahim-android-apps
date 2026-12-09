package com.ibrahim.browser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class DownloadItem(
    val id: String,
    val url: String,
    val name: String,
    val mime: String,
    val status: String,
    val downloaded: Long = 0L,
    val total: Long = -1L,
    val speed: Long = 0L,
    val uri: String = "",
    val error: String = "",
    val canResume: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val progress: Int = -1
)

object DownloadStore {
    private const val PREFS = "ibrahim_downloads"
    private const val KEY = "items"

    @Synchronized
    fun all(context: Context): List<DownloadItem> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                DownloadItem(
                    id = item.optString("id"),
                    url = item.optString("url"),
                    name = item.optString("name", "ملف"),
                    mime = item.optString("mime", "application/octet-stream"),
                    status = item.optString("status", "queued"),
                    downloaded = item.optLong("downloaded", 0L),
                    total = item.optLong("total", -1L),
                    speed = item.optLong("speed", 0L),
                    uri = item.optString("uri"),
                    error = item.optString("error"),
                    canResume = item.optBoolean("canResume", true),
                    createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                    progress = item.optInt("progress", -1)
                )
            }.sortedByDescending { it.createdAt }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun find(context: Context, id: String): DownloadItem? = all(context).firstOrNull { it.id == id }

    @Synchronized
    fun save(context: Context, value: DownloadItem) {
        val values = all(context).filterNot { it.id == value.id }.toMutableList()
        values.add(value)
        val array = JSONArray()
        values.sortedBy { it.createdAt }.forEach { array.put(toJson(it)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    @Synchronized
    fun update(context: Context, id: String, transform: (DownloadItem) -> DownloadItem) {
        val existing = find(context, id) ?: return
        save(context, transform(existing))
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        val array = JSONArray()
        all(context).filterNot { it.id == id }.forEach { array.put(toJson(it)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    private fun toJson(item: DownloadItem) = JSONObject()
        .put("id", item.id)
        .put("url", item.url)
        .put("name", item.name)
        .put("mime", item.mime)
        .put("status", item.status)
        .put("downloaded", item.downloaded)
        .put("total", item.total)
        .put("speed", item.speed)
        .put("uri", item.uri)
        .put("error", item.error)
        .put("canResume", item.canResume)
        .put("createdAt", item.createdAt)
        .put("progress", item.progress)
}
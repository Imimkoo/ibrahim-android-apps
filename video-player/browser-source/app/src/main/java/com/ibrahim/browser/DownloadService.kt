package com.ibrahim.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

private data class PendingDownloadStream(val body: InputStream, val total: Long)

class DownloadService : Service() {
    companion object {
        private const val CHANNEL_ID = "ibrahim_downloads"
        private const val NOTIFICATION_ID = 7341
        private const val ACTION_ENQUEUE = "com.ibrahim.browser.download.ENQUEUE"
        private const val ACTION_STREAM = "com.ibrahim.browser.download.STREAM"
        private const val ACTION_PAUSE = "com.ibrahim.browser.download.PAUSE"
        private const val ACTION_RESUME = "com.ibrahim.browser.download.RESUME"
        private const val ACTION_CANCEL = "com.ibrahim.browser.download.CANCEL"
        private const val ACTION_YTDLP = "com.ibrahim.browser.download.YTDLP"
        private const val EXTRA_ID = "download_id"
        private const val EXTRA_URL = "download_url"
        private const val EXTRA_QUALITY = "download_quality"
        private val pendingStreams = ConcurrentHashMap<String, PendingDownloadStream>()

        fun enqueueUrl(context: Context, url: String, requestedName: String = ""): String {
            val id = UUID.randomUUID().toString()
            val inferredName = requestedName.trim().ifBlank {
                runCatching { URL(url).path.substringAfterLast('/').ifBlank { "download" } }.getOrDefault("download")
            }
            DownloadStore.save(context, DownloadItem(
                id = id, url = url, name = safeName(inferredName),
                mime = "application/octet-stream", status = "queued"
            ))
            start(context, ACTION_ENQUEUE, id)
            return id
        }

        fun enqueueStream(context: Context, url: String, name: String, mime: String, body: InputStream, total: Long) {
            val id = UUID.randomUUID().toString()
            DownloadStore.save(context, DownloadItem(
                id = id, url = url, name = safeName(name),
                mime = mime.ifBlank { "application/octet-stream" },
                status = "queued", total = total, canResume = false
            ))
            pendingStreams[id] = PendingDownloadStream(body, total)
            start(context, ACTION_STREAM, id)
        }

        fun enqueueYtDlp(context: Context, url: String, quality: String = "best"): String {
            val id = UUID.randomUUID().toString()
            DownloadStore.save(context, DownloadItem(
                id = id, url = url, name = "استخراج الفيديو...",
                mime = "video/*", status = "queued", canResume = false
            ))
            val intent = Intent(context, DownloadService::class.java)
                .setAction(ACTION_YTDLP)
                .putExtra(EXTRA_ID, id)
                .putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_QUALITY, quality)
            ContextCompat.startForegroundService(context, intent)
            return id
        }

        fun pause(context: Context, id: String) = start(context, ACTION_PAUSE, id)
        fun resume(context: Context, id: String) = start(context, ACTION_RESUME, id)
        fun cancel(context: Context, id: String) = start(context, ACTION_CANCEL, id)

        private fun start(context: Context, action: String, id: String) {
            val intent = Intent(context, DownloadService::class.java).setAction(action).putExtra(EXTRA_ID, id)
            ContextCompat.startForegroundService(context, intent)
        }

        private fun safeName(value: String): String {
            val cleaned = value.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .trim().take(120)
            return cleaned.ifBlank { "download" }
        }
    }

    private class Control {
        @Volatile var paused = false
        @Volatile var cancelled = false
        @Volatile var connection: HttpURLConnection? = null
        @Volatile var input: InputStream? = null
        @Volatile var ytdlp: Boolean = false
    }

    private val controls = ConcurrentHashMap<String, Control>()
    private val workers = Executors.newFixedThreadPool(2)
    private val partialDir by lazy { File(filesDir, "download-cache").apply { mkdirs() } }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification("مدير التنزيلات جاهز")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val id = intent?.getStringExtra(EXTRA_ID).orEmpty()
        when (intent?.action) {
            ACTION_ENQUEUE -> scheduleDirect(id)
            ACTION_STREAM -> {
                val source = pendingStreams.remove(id)
                if (source != null) scheduleStream(id, source)
                else fail(id, "مصدر التنزيل لم يعد متاحًا")
            }
            ACTION_YTDLP -> {
                val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
                val quality = intent?.getStringExtra(EXTRA_QUALITY).orEmpty().ifBlank { "best" }
                workers.execute { runYtDlp(id, url, quality) }
            }
            ACTION_PAUSE -> pauseTask(id)
            ACTION_RESUME -> resumeTask(id)
            ACTION_CANCEL -> cancelTask(id)
            else -> recoverPending()
        }
        updateNotification()
        stopIfIdle()
        return START_STICKY
    }

    private fun scheduleDirect(id: String) {
        val item = DownloadStore.find(this, id) ?: return
        if (item.status == "completed") return
        DownloadStore.update(this, id) { it.copy(status = "queued", error = "") }
        workers.execute { runDirect(id) }
    }

    private fun scheduleStream(id: String, source: PendingDownloadStream) {
        workers.execute { runStream(id, source.body, source.total) }
    }

    private fun runYtDlp(id: String, url: String, quality: String) {
        if (DownloadStore.find(this, id) == null) return
        val control = Control().apply { ytdlp = true }
        if (controls.putIfAbsent(id, control) != null) return
        val base = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        val outputDir = File(base, "Ibrahim-Media-Extract").apply { mkdirs() }
        val taskDir = File(outputDir, id).apply { mkdirs() }
        try {
            if (url.isBlank()) throw IllegalArgumentException("رابط الفيديو فارغ")
            YoutubeDL.getInstance().init(applicationContext)
            FFmpeg.getInstance().init(applicationContext)
            Aria2c.getInstance().init(applicationContext)
            if (control.cancelled) {
                DownloadStore.remove(this, id)
                return
            }

            val request = YoutubeDLRequest(url)
            request.addOption("--no-mtime")
            request.addOption("--no-playlist")
            request.addOption("--downloader", "libaria2c.so")
            request.addOption("--external-downloader-args", "aria2c:-c -x4 -s4 -k1M")
            request.addOption("-S", "vcodec:av01,res,br")
            when (quality) {
                "720" -> request.addOption("-f", "bestvideo[height<=720]+bestaudio/best[height<=720]/best")
                "480" -> request.addOption("-f", "bestvideo[height<=480]+bestaudio/best[height<=480]/best")
                else -> request.addOption("-f", "bv*+ba/b")
            }
            request.addOption("--merge-output-format", "mp4")
            request.addOption("-o", File(taskDir, "%(title).120B.%(ext)s").absolutePath)
            request.addOption("--print", "after_move:filepath")

            saveItem(id) { it.copy(name = "جارٍ استخراج الفيديو...", status = "downloading", progress = 0, error = "") }
            updateNotification()
            val response = YoutubeDL.getInstance().execute(request, id, true) { percent, eta, line ->
                if (!control.cancelled) {
                    val speedMatch = Regex("at\\s+([0-9.]+)(KiB|MiB|GiB)/s").find(line)
                    val speed = speedMatch?.let {
                        val factor = when (it.groupValues[2]) { "GiB" -> 1073741824.0; "MiB" -> 1048576.0; else -> 1024.0 }
                        (it.groupValues[1].toDoubleOrNull()?.times(factor) ?: 0.0).toLong()
                    } ?: 0L
                    saveItem(id) { it.copy(progress = percent.toInt().coerceIn(0, 100), speed = speed, status = "downloading") }
                    updateNotification()
                }
            }
            if (control.cancelled) {
                DownloadStore.remove(this, id)
                return
            }
            if (response.exitCode != 0) throw IllegalStateException(response.err.ifBlank { response.out.ifBlank { "فشل استخراج الفيديو" } })
            val printed = response.out.lineSequence().map { it.trim() }
                .firstOrNull { it.startsWith(taskDir.absolutePath) && File(it).isFile }
            val output = printed?.let { File(it) } ?: taskDir.listFiles()
                ?.filter { it.isFile }
                ?.maxByOrNull { it.lastModified() }
                ?: throw IllegalStateException("اكتمل الاستخراج لكن لم أجد الملف الناتج")
            val mime = android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(output.extension.lowercase()) ?: "video/mp4"
            val uri = publishFile(output, output.name, mime)
            saveItem(id) {
                it.copy(name = output.name, mime = mime, status = "completed",
                    downloaded = output.length(), total = output.length(), speed = 0L,
                    progress = 100, uri = uri.toString(), error = "")
            }
            output.delete()
            taskDir.deleteRecursively()
        } catch (error: Exception) {
            if (control.cancelled) DownloadStore.remove(this, id)
            else saveItem(id) { it.copy(status = "failed", speed = 0L, progress = -1, error = error.message ?: "تعذر تنزيل الفيديو") }
        } finally {
            taskDir.deleteRecursively()
            controls.remove(id)
            updateNotification()
            stopIfIdle()
        }
    }

    private fun runDirect(id: String) {
        val item = DownloadStore.find(this, id) ?: return
        if (item.status != "queued") return
        val control = Control()
        if (controls.putIfAbsent(id, control) != null) return
        if (DownloadStore.find(this, id)?.status != "queued") {
            controls.remove(id)
            return
        }
        val partial = File(partialDir, id + ".part")
        try {
            partial.parentFile?.mkdirs()
            var offset = if (partial.exists()) partial.length() else 0L
            val connection = (URL(item.url).openConnection() as HttpURLConnection).also {
                control.connection = it
                it.instanceFollowRedirects = true
                it.connectTimeout = 25000
                it.readTimeout = 30000
                it.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                it.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0L) it.setRequestProperty("Range", "bytes=" + offset + "-")
            }
            val response = connection.responseCode
            if (response !in 200..299) throw IllegalStateException("HTTP " + response)
            val append = offset > 0L && response == 206
            if (offset > 0L && !append) {
                partial.delete()
                offset = 0L
            }

            val responseMime = connection.contentType?.substringBefore(';')?.trim().orEmpty()
            val responseName = connection.getHeaderField("Content-Disposition")
                ?.let { Regex("filename\\*?=(?:UTF-8''|\\\")?([^\\\";]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
                ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            val finalName = responseName?.let { safeName(it) }?.takeIf { it.isNotBlank() } ?: item.name
            val finalMime = responseMime.ifBlank { item.mime }
            val length = connection.getHeaderFieldLong("Content-Length", -1L)
            val total = if (append && length > 0L) offset + length else length
            var downloaded = if (append) offset else 0L
            saveItem(id) { it.copy(name = finalName, mime = finalMime, status = "downloading", downloaded = downloaded, total = total, speed = 0L, error = "") }

            val input = connection.inputStream
            control.input = input
            input.use { source ->
                FileOutputStream(partial, append).use { target ->
                    val buffer = ByteArray(64 * 1024)
                    var lastBytes = downloaded
                    var lastTime = SystemClock.elapsedRealtime()
                    while (!control.cancelled && !control.paused) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        target.write(buffer, 0, count)
                        downloaded += count
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastTime >= 700L) {
                            val speed = ((downloaded - lastBytes) * 1000L / (now - lastTime)).coerceAtLeast(0L)
                            saveItem(id) { it.copy(downloaded = downloaded, total = total, speed = speed, status = "downloading") }
                            lastBytes = downloaded
                            lastTime = now
                            updateNotification()
                        }
                    }
                    target.flush()
                }
            }
            when {
                control.cancelled -> {
                    partial.delete()
                    DownloadStore.remove(this, id)
                }
                control.paused -> saveItem(id) { it.copy(status = "paused", downloaded = partial.length(), speed = 0L) }
                else -> finishDirect(item.copy(name = finalName, mime = finalMime), partial)
            }
        } catch (error: Exception) {
            when {
                control.cancelled -> {
                    partial.delete()
                    DownloadStore.remove(this, id)
                }
                control.paused -> saveItem(id) { it.copy(status = "paused", downloaded = partial.length(), speed = 0L) }
                else -> saveItem(id) { it.copy(status = "failed", downloaded = partial.length(), speed = 0L, error = error.message ?: "تعذر الاتصال") }
            }
        } finally {
            runCatching { control.input?.close() }
            control.connection?.disconnect()
            controls.remove(id)
            updateNotification()
            stopIfIdle()
        }
    }

    private fun finishDirect(item: DownloadItem, partial: File) {
        val uri = publishFile(partial, item.name, item.mime)
        saveItem(item.id) {
            it.copy(status = "completed", downloaded = partial.length(), total = partial.length(), speed = 0L, uri = uri.toString(), error = "")
        }
        partial.delete()
    }

    private fun runStream(id: String, body: InputStream, total: Long) {
        val control = Control()
        if (controls.putIfAbsent(id, control) != null) {
            runCatching { body.close() }
            return
        }
        control.input = body
        val item = DownloadStore.find(this, id) ?: run { controls.remove(id); body.close(); return }
        val partial = File(partialDir, id + ".part")
        try {
            var downloaded = 0L
            saveItem(id) { it.copy(status = "downloading", downloaded = 0L, total = total, speed = 0L, error = "") }
            body.use { source ->
                FileOutputStream(partial, false).use { target ->
                    val buffer = ByteArray(64 * 1024)
                    var lastBytes = 0L
                    var lastTime = SystemClock.elapsedRealtime()
                    while (!control.cancelled) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        target.write(buffer, 0, count)
                        downloaded += count
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastTime >= 700L) {
                            val speed = ((downloaded - lastBytes) * 1000L / (now - lastTime)).coerceAtLeast(0L)
                            saveItem(id) { it.copy(downloaded = downloaded, total = total, speed = speed) }
                            lastBytes = downloaded
                            lastTime = now
                            updateNotification()
                        }
                    }
                    target.flush()
                }
            }
            if (control.cancelled) {
                partial.delete()
                DownloadStore.remove(this, id)
            } else {
                val latest = DownloadStore.find(this, id) ?: item
                val uri = publishFile(partial, latest.name, latest.mime)
                saveItem(id) { it.copy(status = "completed", downloaded = partial.length(), total = partial.length(), speed = 0L, uri = uri.toString(), error = "") }
                partial.delete()
            }
        } catch (error: Exception) {
            partial.delete()
            if (control.cancelled) DownloadStore.remove(this, id)
            else saveItem(id) { it.copy(status = "failed", downloaded = 0L, speed = 0L, error = error.message ?: "تعذر حفظ الملف") }
        } finally {
            runCatching { body.close() }
            controls.remove(id)
            updateNotification()
            stopIfIdle()
        }
    }

    private fun publishFile(partial: File, name: String, mime: String): Uri {
        val safe = safeName(name)
        val type = mime.ifBlank { "application/octet-stream" }
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safe)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Ibrahim")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val destination = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذر إنشاء الملف في مجلد التنزيلات")
            try {
                val output = contentResolver.openOutputStream(destination)
                    ?: throw IllegalStateException("تعذر فتح ملف التنزيل")
                partial.inputStream().use { input -> output.use { input.copyTo(it) } }
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                contentResolver.update(destination, ready, null, null)
            } catch (error: Exception) {
                contentResolver.delete(destination, null, null)
                throw error
            }
            return destination
        }
        val folder = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IllegalStateException("مجلد التنزيلات غير متاح")
        if (!folder.exists()) folder.mkdirs()
        val destination = File(folder, safe)
        partial.copyTo(destination, overwrite = true)
        return FileProvider.getUriForFile(this, packageName + ".files", destination)
    }

    private fun pauseTask(id: String) {
        val item = DownloadStore.find(this, id) ?: return
        if (!item.canResume) return
        val control = controls[id]
        if (control != null) {
            control.paused = true
            control.connection?.disconnect()
            runCatching { control.input?.close() }
        } else if (item.status == "queued" || item.status == "downloading") {
            saveItem(id) { it.copy(status = "paused", speed = 0L) }
        }
    }

    private fun resumeTask(id: String) {
        val item = DownloadStore.find(this, id) ?: return
        if (!item.canResume || item.status == "completed") return
        saveItem(id) { it.copy(status = "queued", error = "", speed = 0L) }
        scheduleDirect(id)
    }

    private fun cancelTask(id: String) {
        val control = controls[id]
        if (control != null) {
            control.cancelled = true
            control.connection?.disconnect()
            runCatching { control.input?.close() }
            if (control.ytdlp) runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        } else {
            File(partialDir, id + ".part").delete()
            DownloadStore.remove(this, id)
        }
    }

    private fun recoverPending() {
        DownloadStore.all(this).filter { it.status == "queued" || it.status == "downloading" }.forEach { item ->
            if (item.canResume) scheduleDirect(item.id)
            else saveItem(item.id) { it.copy(status = "failed", speed = 0L, error = "أُعيد تشغيل التطبيق أثناء التنزيل؛ ابدأه من الصفحة مرة أخرى") }
        }
    }

    private fun fail(id: String, message: String) {
        saveItem(id) { it.copy(status = "failed", speed = 0L, error = message) }
    }

    private fun saveItem(id: String, transform: (DownloadItem) -> DownloadItem) {
        DownloadStore.update(this, id, transform)
    }

    private fun updateNotification() {
        val active = DownloadStore.all(this).filter { it.status == "downloading" || it.status == "queued" }
        val text = if (active.isEmpty()) "لا توجد تنزيلات نشطة" else active.size.toString() + " تنزيل نشط"
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(text)) }
    }

    private fun buildNotification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("إبراهيم · مدير التنزيلات")
            .setContentText(message)
            .setOngoing(message != "لا توجد تنزيلات نشطة")
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "تنزيلات إبراهيم", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopIfIdle() {
        val active = DownloadStore.all(this).any { it.status == "queued" || it.status == "downloading" }
        if (!active) {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
            stopSelf()
        }
    }

    override fun onDestroy() {
        workers.shutdownNow()
        super.onDestroy()
    }
}
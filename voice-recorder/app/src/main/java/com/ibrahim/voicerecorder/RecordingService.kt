package com.ibrahim.voicerecorder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Log
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicBoolean

class RecordingService : Service() {
    companion object {
        const val ACTION_START = "com.ibrahim.voicerecorder.START"
        const val ACTION_STOP = "com.ibrahim.voicerecorder.STOP"
        const val ACTION_PAUSE = "com.ibrahim.voicerecorder.PAUSE"
        const val EVENT_SAVED = "com.ibrahim.voicerecorder.RECORDING_SAVED"
        const val EVENT_PAUSED = "com.ibrahim.voicerecorder.RECORDING_PAUSED"
        const val EVENT_ERROR = "com.ibrahim.voicerecorder.RECORDING_ERROR"
        const val EXTRA_NAME = "recording_name"
        const val EXTRA_URI = "recording_uri"
        const val CHANNEL_ID = "voice_recording"
        private const val TAG = "VoiceRecorder"
    }
    private val running = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var completionEvent = EVENT_SAVED
    @Volatile private var currentName: String? = null
    @Volatile private var currentUri: Uri? = null
    @Volatile private var channel: FileChannel? = null
    @Volatile private var descriptor: ParcelFileDescriptor? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); createNotificationChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> { completionEvent = EVENT_PAUSED; stopRecording() }
            ACTION_STOP -> { completionEvent = EVENT_SAVED; stopRecording() }
            ACTION_START -> if (!running.get()) {
                val uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
                if (uri == null) { sendError("ملف التسجيل غير محدد"); stopSelf() }
                else startRecording(intent.getStringExtra(EXTRA_NAME) ?: "recording.wav", uri)
            }
        }
        return START_NOT_STICKY
    }

    private fun startRecording(name: String, uri: Uri) {
        currentName = name
        currentUri = uri
        completionEvent = EVENT_SAVED
        val sampleRate = 44100
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) { sendError("تعذّر تهيئة الميكروفون"); stopSelf(); return }
        try {
            val pfd = contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("المجلد المختار لا يسمح بالكتابة المباشرة")
            descriptor = pfd
            val ch = FileOutputStream(pfd.fileDescriptor).channel
            channel = ch
            if (ch.size() < 44L) {
                ch.position(0L)
                writeFully(ch, ByteBuffer.wrap(wavHeader(0)))
                ch.position(44L)
            } else {
                ch.position(ch.size())
            }

            val audio = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer * 2, 8192))
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                audio.release()
                throw IllegalStateException("الميكروفون غير جاهز")
            }
            recorder = audio
            startAsForeground()
            acquireWakeLock()
            running.set(true)
            audio.startRecording()
            Thread({
                val buffer = ByteArray(maxOf(minBuffer, 4096))
                try {
                    while (running.get()) {
                        val n = audio.read(buffer, 0, buffer.size)
                        if (n > 0) {
                            val b = ByteBuffer.wrap(buffer, 0, n)
                            writeFully(ch, b)
                        } else if (n < 0 && running.get()) {
                            throw IllegalStateException("حدث خطأ أثناء قراءة الصوت: $n")
                        }
                    }
                    ch.force(true)
                    val dataSize = (ch.size() - 44L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    ch.position(0L)
                    writeFully(ch, ByteBuffer.wrap(wavHeader(dataSize)))
                    ch.force(true)
                } catch (e: Exception) {
                    Log.e(TAG, "Recording failed", e)
                    sendError("تعذّر الكتابة إلى المجلد المختار. جرّب مجلدًا آخر في ذاكرة الهاتف.")
                } finally {
                    try { audio.release() } catch (_: Exception) {}
                    recorder = null
                    try { channel?.close() } catch (_: Exception) {}
                    channel = null
                    try { descriptor?.close() } catch (_: Exception) {}
                    descriptor = null
                    running.set(false)
                    sendBroadcast(Intent(completionEvent).setPackage(packageName).putExtra(EXTRA_NAME, currentName))
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }, "VoiceRecorder-Audio").start()
        } catch (e: Exception) {
            Log.e(TAG, "Could not start recording", e)
            sendError(e.message ?: "تعذّر بدء التسجيل")
            try { channel?.close() } catch (_: Exception) {}
            try { descriptor?.close() } catch (_: Exception) {}
            channel = null
            descriptor = null
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun writeFully(ch: FileChannel, b: ByteBuffer) {
        while (b.hasRemaining()) ch.write(b)
    }

    private fun wavHeader(dataSize: Int): ByteArray {
        val rate = 44100
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII)); b.putInt(36 + dataSize)
        b.put("WAVE".toByteArray(Charsets.US_ASCII)); b.put("fmt ".toByteArray(Charsets.US_ASCII))
        b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(rate); b.putInt(rate * 2)
        b.putShort(2); b.putShort(16); b.put("data".toByteArray(Charsets.US_ASCII)); b.putInt(dataSize)
        return b.array()
    }

    private fun stopRecording() {
        if (!running.get()) { if (completionEvent == EVENT_SAVED) stopSelf(); return }
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
    }
    private fun sendError(message: String) {
        sendBroadcast(Intent(EVENT_ERROR).setPackage(packageName).putExtra("error_message", message))
    }
    private fun startAsForeground() {
        val stopIntent = Intent(this, RecordingService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val openPending = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(this, CHANNEL_ID)
            else @Suppress("DEPRECATION") android.app.Notification.Builder(this)
        val notification = builder.setContentTitle("صَوْت | إبراهيم")
            .setContentText("التسجيل يُكتب مباشرة في مجلدك")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(openPending)
            .addAction(android.app.Notification.Action.Builder(null, "إنهاء وحفظ", stopPending).build()).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, notification)
    }
    private fun acquireWakeLock() {
        try {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VoiceRecorder:Recording").apply {
                setReferenceCounted(false); acquire(8 * 60 * 60 * 1000L)
            }
        } catch (e: Exception) { Log.w(TAG, "Could not acquire wake lock", e) }
    }
    private fun releaseWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
    }
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val c = NotificationChannel(CHANNEL_ID, "تسجيل الصوت", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(c)
        }
    }
    override fun onDestroy() {
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
        try { channel?.close() } catch (_: Exception) {}
        try { descriptor?.close() } catch (_: Exception) {}
        releaseWakeLock()
        super.onDestroy()
    }
}

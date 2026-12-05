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
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

class RecordingService : Service() {
    companion object {
        const val ACTION_START = "com.ibrahim.voicerecorder.START"
        const val ACTION_STOP = "com.ibrahim.voicerecorder.STOP"
        const val ACTION_PAUSE = "com.ibrahim.voicerecorder.PAUSE"
        const val EVENT_SAVED = "com.ibrahim.voicerecorder.RECORDING_SAVED"
        const val EVENT_PAUSED = "com.ibrahim.voicerecorder.RECORDING_PAUSED"
        const val EXTRA_NAME = "recording_name"
        const val CHANNEL_ID = "voice_recording"
        private const val TAG = "VoiceRecorder"
    }

    private val running = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var completionEvent = EVENT_SAVED
    @Volatile private var currentName: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var target: File? = null
    private var rawPart: File? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); createNotificationChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> { completionEvent = EVENT_PAUSED; stopRecording() }
            ACTION_STOP -> { completionEvent = EVENT_SAVED; stopRecording() }
            ACTION_START -> if (!running.get()) {
                startRecording(intent.getStringExtra(EXTRA_NAME) ?: "recording.wav")
            }
        }
        return START_NOT_STICKY
    }

    private fun startRecording(name: String) {
        val folder = File(getExternalFilesDir(Environment.DIRECTORY_MUSIC), "VoiceRecorder")
        if (!folder.exists() && !folder.mkdirs()) { stopSelf(); return }
        currentName = name
        completionEvent = EVENT_SAVED
        target = File(folder, name)
        rawPart = File(folder, name + ".part")
        rawPart?.delete()
        val sampleRate = 44100
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) { Log.e(TAG, "Invalid audio buffer"); stopSelf(); return }

        try {
            val audio = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer * 2, 8192))
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                audio.release()
                stopSelf()
                return
            }
            recorder = audio
            startAsForeground()
            acquireWakeLock()
            running.set(true)
            audio.startRecording()
            Thread({
                val buffer = ByteArray(maxOf(minBuffer, 4096))
                try {
                    rawPart?.outputStream()?.use { out ->
                        while (running.get()) {
                            val count = audio.read(buffer, 0, buffer.size)
                            if (count > 0) out.write(buffer, 0, count)
                            else if (count < 0 && running.get()) {
                                Log.e(TAG, "AudioRecord read error: $count")
                                break
                            }
                        }
                        out.flush()
                    }
                    val destination = target
                    val part = rawPart
                    if (destination != null && part != null && part.exists()) {
                        appendPcmToWave(destination, part)
                        part.delete()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Recording failed", e)
                } finally {
                    try { audio.release() } catch (_: Exception) {}
                    recorder = null
                    running.set(false)
                    sendBroadcast(Intent(completionEvent).setPackage(packageName)
                        .putExtra(EXTRA_NAME, currentName))
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }, "VoiceRecorder-Audio").start()
        } catch (e: Exception) {
            Log.e(TAG, "Could not start recording", e)
            running.set(false)
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopRecording() {
        if (!running.get()) {
            if (completionEvent == EVENT_SAVED) stopSelf()
            return
        }
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
    }

    private fun appendPcmToWave(wave: File, raw: File) {
        if (raw.length() == 0L) return
        RandomAccessFile(wave, "rw").use { raf ->
            if (raf.length() >= 44) raf.seek(raf.length())
            else {
                raf.setLength(0)
                raf.write(ByteArray(44))
                raf.seek(44)
            }
            FileInputStream(raw).use { input ->
                val buffer = ByteArray(16384)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    raf.write(buffer, 0, n)
                }
            }
            val dataLength = (raf.length() - 44).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            raf.seek(0)
            raf.write(wavHeader(dataLength))
        }
    }

    private fun wavHeader(dataSize: Int): ByteArray {
        val sampleRate = 44100
        val channels = 1
        val bits = 16
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII))
        b.putInt(36 + dataSize)
        b.put("WAVE".toByteArray(Charsets.US_ASCII))
        b.put("fmt ".toByteArray(Charsets.US_ASCII))
        b.putInt(16)
        b.putShort(1)
        b.putShort(channels.toShort())
        b.putInt(sampleRate)
        b.putInt(sampleRate * channels * bits / 8)
        b.putShort((channels * bits / 8).toShort())
        b.putShort(bits.toShort())
        b.put("data".toByteArray(Charsets.US_ASCII))
        b.putInt(dataSize)
        return b.array()
    }

    private fun startAsForeground() {
        val stopIntent = Intent(this, RecordingService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val openPending = PendingIntent.getActivity(this, 2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(this, CHANNEL_ID)
        else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(this)
        }
        val notification = builder.setContentTitle("مسجّل صوتي")
            .setContentText("التسجيل يعمل — اضغط للعودة للتطبيق")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openPending)
            .addAction(android.app.Notification.Action.Builder(null, "إنهاء وحفظ", stopPending).build())
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else startForeground(1, notification)
    }

    private fun acquireWakeLock() {
        try {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VoiceRecorder:Recording").apply {
                setReferenceCounted(false)
                acquire(8 * 60 * 60 * 1000L)
            }
        } catch (e: Exception) { Log.w(TAG, "Could not acquire wake lock", e) }
    }

    private fun releaseWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "تسجيل الصوت", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
        releaseWakeLock()
        super.onDestroy()
    }
}

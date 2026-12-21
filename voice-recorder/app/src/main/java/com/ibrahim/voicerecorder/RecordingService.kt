package com.ibrahim.voicerecorder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

class RecordingService : Service() {
    companion object {
        const val ACTION_START = "com.ibrahim.voicerecorder.START"
        const val ACTION_STOP = "com.ibrahim.voicerecorder.STOP"
        const val ACTION_PAUSE = "com.ibrahim.voicerecorder.PAUSE"
        const val EVENT_SAVED = "com.ibrahim.voicerecorder.RECORDING_SAVED"
        const val EVENT_PAUSED = "com.ibrahim.voicerecorder.RECORDING_PAUSED"
        const val EVENT_RESUMED = "com.ibrahim.voicerecorder.RECORDING_RESUMED"
        const val EVENT_ERROR = "com.ibrahim.voicerecorder.RECORDING_ERROR"
        const val EVENT_LEVEL = "com.ibrahim.voicerecorder.RECORDING_LEVEL"
        const val EXTRA_LEVEL = "recording_input_level"
        const val EXTRA_NAME = "recording_name"
        const val EXTRA_URI = "recording_uri"
        const val EXTRA_FORMAT = "recording_format"
        const val EXTRA_BITRATE = "recording_bitrate"
        const val CHANNEL_ID = "voice_recording"
        private const val TAG = "VoiceRecorder"
        private const val SAMPLE_RATE = 44100
        private const val METER_INTERVAL_MS = 80L
    }

    private val running = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var completionEvent = EVENT_SAVED
    @Volatile private var currentName: String? = null
    @Volatile private var currentUri: Uri? = null
    @Volatile private var channel: FileChannel? = null
    @Volatile private var descriptor: ParcelFileDescriptor? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var lastMeterBroadcastAt = 0L

    @Volatile private var aacMode = false
    @Volatile private var aacPaused = false
    @Volatile private var aacStopping = false
    @Volatile private var aacAudio: AudioRecord? = null
    @Volatile private var aacEncoder: MediaCodec? = null
    @Volatile private var aacChannel: FileChannel? = null
    @Volatile private var aacDescriptor: ParcelFileDescriptor? = null
    @Volatile private var aacThread: Thread? = null
    @Volatile private var aacBitrate = 96000

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); createNotificationChannel() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                if (aacMode && aacEncoder != null) pauseAac()
                else { completionEvent = EVENT_PAUSED; stopWavRecording() }
            }
            ACTION_STOP -> {
                if (aacMode && aacEncoder != null) stopAac()
                else { completionEvent = EVENT_SAVED; stopWavRecording() }
            }
            ACTION_START -> {
                val mode = intent.getStringExtra(EXTRA_FORMAT) ?: "wav"
                if (mode == "aac" && aacMode && aacEncoder != null && aacPaused) resumeAac()
                else if (mode == "aac" && aacEncoder == null && !running.get()) {
                    val uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
                    if (uri == null) { sendError("ملف التسجيل غير محدد"); stopSelf() }
                    else startAacRecording(intent.getStringExtra(EXTRA_NAME) ?: "recording.aac", uri, intent.getIntExtra(EXTRA_BITRATE, 96000))
                } else if (mode != "aac" && !running.get()) {
                    val uri = intent.getStringExtra(EXTRA_URI)?.let(Uri::parse)
                    if (uri == null) { sendError("ملف التسجيل غير محدد"); stopSelf() }
                    else startWavRecording(intent.getStringExtra(EXTRA_NAME) ?: "recording.wav", uri)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startWavRecording(name: String, uri: Uri) {
        currentName = name
        currentUri = uri
        completionEvent = EVENT_SAVED
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) { sendError("تعذّر تهيئة الميكروفون"); stopSelf(); return }
        try {
            val pfd = contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("المجلد المختار لا يسمح بالكتابة المباشرة")
            descriptor = pfd
            val ch = FileOutputStream(pfd.fileDescriptor).channel
            channel = ch
            if (ch.size() < 44L) {
                ch.position(0L); writeFully(ch, ByteBuffer.wrap(wavHeader(0))); ch.position(44L)
            } else ch.position(ch.size())
            val audio = AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer * 2, 8192))
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                audio.release(); throw IllegalStateException("الميكروفون غير جاهز")
            }
            recorder = audio
            startAsForeground(); acquireWakeLock(); running.set(true); audio.startRecording()
            Thread({
                val buffer = ByteArray(maxOf(minBuffer, 4096))
                try {
                    while (running.get()) {
                        val n = audio.read(buffer, 0, buffer.size)
                        if (n > 0) {
                            publishAudioLevel(buffer, n)
                            writeFully(ch, ByteBuffer.wrap(buffer, 0, n))
                        }
                        else if (n < 0 && running.get()) throw IllegalStateException("حدث خطأ أثناء قراءة الصوت: $n")
                    }
                    ch.force(true)
                    val dataSize = (ch.size() - 44L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    ch.position(0L); writeFully(ch, ByteBuffer.wrap(wavHeader(dataSize))); ch.force(true)
                } catch (e: Exception) {
                    Log.e(TAG, "WAV recording failed", e)
                    sendError("تعذّر الكتابة إلى المجلد المختار. جرّب مجلدًا آخر في ذاكرة الهاتف.")
                } finally {
                    try { audio.release() } catch (_: Exception) {}
                    recorder = null
                    try { channel?.close() } catch (_: Exception) {}
                    channel = null
                    try { descriptor?.close() } catch (_: Exception) {}
                    descriptor = null
                    running.set(false)
                    publishMeterSilence()
                    sendBroadcast(Intent(completionEvent).setPackage(packageName).putExtra(EXTRA_NAME, currentName))
                    releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
                }
            }, "VoiceRecorder-WAV").start()
        } catch (e: Exception) {
            Log.e(TAG, "Could not start WAV recording", e)
            sendError(e.message ?: "تعذّر بدء التسجيل")
            try { channel?.close() } catch (_: Exception) {}
            try { descriptor?.close() } catch (_: Exception) {}
            channel = null; descriptor = null
            releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }

    private fun startAacRecording(name: String, uri: Uri, bitrate: Int) {
        currentName = name; currentUri = uri
        aacBitrate = bitrate.coerceIn(64000, 128000)
        aacPaused = false; aacStopping = false; aacMode = true
        try {
            val pfd = contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("المجلد المختار لا يسمح بالكتابة المباشرة")
            aacDescriptor = pfd
            val fileChannel = FileOutputStream(pfd.fileDescriptor).channel
            aacChannel = fileChannel
            fileChannel.position(fileChannel.size())
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) throw IllegalStateException("تعذّر تهيئة الميكروفون")
            val audio = AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer * 2, 8192))
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                audio.release(); throw IllegalStateException("الميكروفون غير جاهز")
            }
            aacAudio = audio
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, aacBitrate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start(); aacEncoder = encoder
            startAsForeground(); acquireWakeLock(); audio.startRecording()
            aacThread = Thread({ encodeAacStream() }, "VoiceRecorder-AAC").apply { start() }
        } catch (e: Exception) {
            Log.e(TAG, "Could not start AAC recording", e)
            cleanupAac(); aacMode = false
            sendError(e.message ?: "تعذّر بدء تسجيل AAC")
            stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
        }
    }

    private fun encodeAacStream() {
        val audio = aacAudio
        val encoder = aacEncoder
        val out = aacChannel
        if (audio == null || encoder == null || out == null) { finishAac("مكوّنات التسجيل المضغوط غير جاهزة"); return }
        val pcm = ByteArray(8192)
        val info = MediaCodec.BufferInfo()
        var totalPcmBytes = 0L
        var eosQueued = false
        var done = false
        var failure: String? = null
        try {
            while (!done) {
                if (aacStopping && !eosQueued) {
                    val inputIndex = encoder.dequeueInputBuffer(10000)
                    if (inputIndex >= 0) {
                        val pts = totalPcmBytes * 1_000_000L / (SAMPLE_RATE * 2L)
                        encoder.queueInputBuffer(inputIndex, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eosQueued = true
                    }
                } else if (aacPaused && !aacStopping && !eosQueued) {
                    audio.read(pcm, 0, pcm.size, AudioRecord.READ_BLOCKING)
                } else if (!eosQueued) {
                    val inputIndex = encoder.dequeueInputBuffer(10000)
                    if (inputIndex >= 0) {
                        val input = encoder.getInputBuffer(inputIndex) ?: throw IllegalStateException("مدخل مشفّر الصوت غير متاح")
                        input.clear()
                        val readSize = minOf(input.remaining(), pcm.size) and -2
                        val n = audio.read(pcm, 0, readSize, AudioRecord.READ_BLOCKING)
                        if (n > 0) {
                            val safeN = n and -2
                            publishAudioLevel(pcm, safeN)
                            input.put(pcm, 0, safeN)
                            val pts = totalPcmBytes * 1_000_000L / (SAMPLE_RATE * 2L)
                            encoder.queueInputBuffer(inputIndex, 0, safeN, pts, 0)
                            totalPcmBytes += safeN
                        } else if (aacStopping) {
                            val pts = totalPcmBytes * 1_000_000L / (SAMPLE_RATE * 2L)
                            encoder.queueInputBuffer(inputIndex, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eosQueued = true
                        } else encoder.queueInputBuffer(inputIndex, 0, 0, totalPcmBytes * 1_000_000L / (SAMPLE_RATE * 2L), 0)
                    }
                }

                var outputIndex = encoder.dequeueOutputBuffer(info, if (eosQueued) 10000 else 0)
                while (outputIndex >= 0) {
                    if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        val buffer = encoder.getOutputBuffer(outputIndex) ?: throw IllegalStateException("مخرج مشفّر الصوت غير متاح")
                        val payload = ByteArray(info.size)
                        val duplicate = buffer.duplicate()
                        duplicate.position(info.offset); duplicate.limit(info.offset + info.size); duplicate.get(payload)
                        writeFully(out, ByteBuffer.wrap(adtsHeader(payload.size)))
                        writeFully(out, ByteBuffer.wrap(payload))
                    }
                    val isEnd = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    encoder.releaseOutputBuffer(outputIndex, false)
                    if (isEnd) { done = true; break }
                    outputIndex = encoder.dequeueOutputBuffer(info, 0)
                }
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) Log.i(TAG, "AAC output format: " + encoder.outputFormat)
            }
            out.force(true)
        } catch (e: Exception) {
            Log.e(TAG, "AAC recording failed", e)
            failure = "تعذّر إنشاء ملف AAC. جرّب مجلدًا آخر أو اختر WAV."
        } finally {
            finishAac(failure)
        }
    }

    private fun adtsHeader(payloadSize: Int): ByteArray {
        val frameLength = payloadSize + 7
        if (frameLength > 8191) throw IllegalStateException("إطار AAC أكبر من المسموح")
        val profile = 1
        val frequencyIndex = 4
        val channelConfig = 1
        return byteArrayOf(
            0xFF.toByte(), 0xF1.toByte(),
            ((profile shl 6) or (frequencyIndex shl 2) or (channelConfig shr 2)).toByte(),
            (((channelConfig and 3) shl 6) or (frameLength shr 11)).toByte(),
            ((frameLength and 0x7FF) shr 3).toByte(),
            ((((frameLength and 7) shl 5) or 0x1F)).toByte(),
            0xFC.toByte()
        )
    }

    private fun pauseAac() {
        if (aacEncoder == null || aacPaused || aacStopping) return
        aacPaused = true
        publishMeterSilence()
        sendBroadcast(Intent(EVENT_PAUSED).setPackage(packageName).putExtra(EXTRA_NAME, currentName))
    }

    private fun resumeAac() {
        if (aacEncoder == null || !aacPaused || aacStopping) return
        aacPaused = false
        publishMeterSilence()
        sendBroadcast(Intent(EVENT_RESUMED).setPackage(packageName).putExtra(EXTRA_NAME, currentName))
    }

    private fun stopAac() {
        if (aacEncoder != null) aacStopping = true
    }

    private fun finishAac(error: String?) {
        cleanupAac()
        aacMode = false; aacPaused = false; aacStopping = false
        publishMeterSilence()
        releaseWakeLock(); stopForeground(STOP_FOREGROUND_REMOVE)
        if (error == null) sendBroadcast(Intent(EVENT_SAVED).setPackage(packageName).putExtra(EXTRA_NAME, currentName))
        else sendError(error)
        stopSelf()
    }

    private fun cleanupAac() {
        try { aacAudio?.stop() } catch (_: Exception) {}
        try { aacAudio?.release() } catch (_: Exception) {}
        aacAudio = null
        try { aacEncoder?.stop() } catch (_: Exception) {}
        try { aacEncoder?.release() } catch (_: Exception) {}
        aacEncoder = null
        try { aacChannel?.force(true) } catch (_: Exception) {}
        try { aacChannel?.close() } catch (_: Exception) {}
        aacChannel = null
        try { aacDescriptor?.close() } catch (_: Exception) {}
        aacDescriptor = null
        aacThread = null
    }

    private fun writeFully(ch: FileChannel, b: ByteBuffer) { while (b.hasRemaining()) ch.write(b) }

    private fun wavHeader(dataSize: Int): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII)); b.putInt(36 + dataSize)
        b.put("WAVE".toByteArray(Charsets.US_ASCII)); b.put("fmt ".toByteArray(Charsets.US_ASCII))
        b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(SAMPLE_RATE); b.putInt(SAMPLE_RATE * 2)
        b.putShort(2); b.putShort(16); b.put("data".toByteArray(Charsets.US_ASCII)); b.putInt(dataSize)
        return b.array()
    }

    private fun stopWavRecording() {
        if (!running.get()) { if (completionEvent == EVENT_SAVED) stopSelf(); return }
        running.set(false)
        try { recorder?.stop() } catch (_: Exception) {}
    }

    private fun publishAudioLevel(pcm: ByteArray, length: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastMeterBroadcastAt < METER_INTERVAL_MS) return
        lastMeterBroadcastAt = now
        var sumSquares = 0.0
        var peak = 0
        var count = 0
        var index = 0
        while (index + 1 < length) {
            val sample = ((pcm[index + 1].toInt() shl 8) or (pcm[index].toInt() and 0xFF)).toShort().toInt()
            val magnitude = abs(sample)
            if (magnitude > peak) peak = magnitude
            sumSquares += sample.toDouble() * sample.toDouble()
            count++
            index += 4
        }
        val rms = if (count == 0) 0.0 else sqrt(sumSquares / count) / 32768.0
        val level = max(rms * 3.2, peak / 32768.0 * 0.65).toFloat().coerceIn(0f, 1f)
        sendBroadcast(Intent(EVENT_LEVEL).setPackage(packageName).putExtra(EXTRA_LEVEL, level))
    }

    private fun publishMeterSilence() {
        lastMeterBroadcastAt = 0L
        sendBroadcast(Intent(EVENT_LEVEL).setPackage(packageName).putExtra(EXTRA_LEVEL, 0f))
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
            .setContentText("صَوْت يسجّل الآن")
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
        if (aacEncoder != null) {
            aacStopping = true
            try { aacAudio?.stop() } catch (_: Exception) {}
        }
        releaseWakeLock()
        super.onDestroy()
    }
}

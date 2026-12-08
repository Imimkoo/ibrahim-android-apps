package com.ibrahim.player

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.Locale

class PlayerActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_QUEUE = "com.ibrahim.player.QUEUE"
        const val EXTRA_INDEX = "com.ibrahim.player.INDEX"
    }

    private lateinit var libVlc: LibVLC
    private lateinit var player: MediaPlayer
    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var topBar: LinearLayout
    private lateinit var bottomPanel: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var playButton: MaterialButton
    private lateinit var seekBar: SeekBar
    private lateinit var elapsedView: TextView
    private lateinit var durationView: TextView
    private lateinit var queue: ArrayList<String>
    private var index = 0
    private var repairMode = false
    private var repeatOne = false
    private var landscapeLocked = false
    private var isScrubbing = false
    private var currentSubtitleDelayUs = 0L
    private var currentAudioDelayUs = 0L
    private var resumeOverride: Long? = null
    private var resumeApplied = false
    private var controlsVisible = true
    private var aspectMode = 0
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("ibrahim_player", MODE_PRIVATE) }
    private val progressTask = object : Runnable {
        override fun run() {
            if (::player.isInitialized && !player.isReleased && player.hasMedia()) {
                val length = player.length
                val time = player.time.coerceAtLeast(0L)
                if (!isScrubbing && length > 0) {
                    seekBar.progress = ((time.toDouble() / length.toDouble()) * seekBar.max).toInt().coerceIn(0, seekBar.max)
                }
                elapsedView.text = formatTime(time)
                durationView.text = formatTime(length)
                if (player.isPlaying) playButton.text = "Ⅱ" else playButton.text = "▶"
            }
            handler.postDelayed(this, 450)
        }
    }
    private val hideChromeTask = Runnable { setChromeVisible(false) }

    private val subtitlePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val uri = result.data?.data ?: return@registerForActivityResult
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            try {
                val extension = (uri.lastPathSegment?.substringAfterLast('.', "srt") ?: "srt").take(5)
                val local = File(cacheDir, "external-subtitle.$extension")
                contentResolver.openInputStream(uri)?.use { input ->
                    local.outputStream().use { output -> input.copyTo(output) }
                }
                val ok = player.addSlave(IMedia.Slave.Type.Subtitle, local.absolutePath, true)
                Toast.makeText(this, if (ok) "تم تحميل ملف الترجمة" else "تعذر تحميل ملف الترجمة", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this, "تعذر فتح ملف الترجمة", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        queue = intent.getStringArrayListExtra(EXTRA_QUEUE) ?: arrayListOf(intent.data?.toString().orEmpty()).filter { it.isNotBlank() }.toCollection(ArrayList())
        index = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (queue.size - 1).coerceAtLeast(0))
        if (queue.isEmpty()) {
            finish()
            return
        }

        libVlc = LibVLC(this, arrayListOf(
            "--no-video-title-show",
            "--no-sub-autodetect-file",
            "--avcodec-hw=any",
            "--file-caching=450",
            "--network-caching=900"
        ))
        player = MediaPlayer(libVlc)
        setContentView(buildPlayerUi())
        player.attachViews(videoLayout, null, false, false)
        player.setEventListener(MediaPlayer.EventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    handler.post {
                        playButton.text = "Ⅱ"
                        applyResumePoint()
                        scheduleHideChrome()
                    }
                }
                MediaPlayer.Event.Paused -> handler.post { playButton.text = "▶" }
                MediaPlayer.Event.EndReached -> handler.post { onPlaybackEnded() }
                MediaPlayer.Event.EncounteredError -> handler.post { showRecoveryDialog() }
            }
        })
        playCurrent()
        handler.post(progressTask)
        enterImmersiveMode()
    }

    private fun buildPlayerUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        videoLayout = VLCVideoLayout(this)
        root.addView(videoLayout, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        videoLayout.setOnClickListener { toggleChrome() }

        val chrome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(12))
            isClickable = false
        }
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = panelBackground()
            setPadding(dp(10), dp(4), dp(8), dp(4))
        }
        val back = actionButton("‹", 22).apply { setOnClickListener { finish() } }
        titleView = TextView(this).apply {
            textSize = 13f
            maxLines = 1
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(back, LinearLayout.LayoutParams(dp(42), dp(42)))
        topBar.addView(titleView, LinearLayout.LayoutParams(0, dp(42), 1f))
        val tools = actionButton("⋮", 21).apply { setOnClickListener { showToolsMenu() } }
        topBar.addView(tools, LinearLayout.LayoutParams(dp(42), dp(42)))

        val spacer = Space(this)
        bottomPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(13), dp(10), dp(13), dp(10))
        }
        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        elapsedView = TextView(this).apply {
            text = "00:00"
            textSize = 11f
            setTextColor(Color.WHITE)
        }
        durationView = TextView(this).apply {
            text = "00:00"
            textSize = 11f
            gravity = Gravity.END
            setTextColor(Color.rgb(174, 186, 207))
        }
        timeRow.addView(elapsedView, LinearLayout.LayoutParams(0, dp(20), 1f))
        timeRow.addView(durationView, LinearLayout.LayoutParams(0, dp(20), 1f))
        bottomPanel.addView(timeRow)

        seekBar = SeekBar(this).apply {
            max = 1000
            progress = 0
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar?) { isScrubbing = true; handler.removeCallbacks(hideChromeTask) }
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val length = if (::player.isInitialized) player.length else 0L
                    if (length > 0) player.time = (length * ((seekBar?.progress ?: 0).toDouble() / this@PlayerActivity.seekBar.max)).toLong()
                    isScrubbing = false
                    scheduleHideChrome()
                }
            })
        }
        bottomPanel.addView(seekBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)))

        val transport = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        transport.addView(actionButton("↶ 15", 12).apply { setOnClickListener { seekBy(-15_000L) } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        transport.addView(actionButton("|◀", 17).apply { setOnClickListener { previous() } }, LinearLayout.LayoutParams(0, dp(48), 0.8f))
        playButton = actionButton("▶", 21).apply {
            cornerRadius = dp(22)
            setBackgroundColor(Color.rgb(142, 184, 255))
            setTextColor(Color.rgb(12, 29, 51))
            setOnClickListener { togglePlayPause() }
        }
        transport.addView(playButton, LinearLayout.LayoutParams(dp(58), dp(48)).apply { marginStart = dp(5); marginEnd = dp(5) })
        transport.addView(actionButton("▶|", 17).apply { setOnClickListener { next() } }, LinearLayout.LayoutParams(0, dp(48), 0.8f))
        transport.addView(actionButton("30 ↷", 12).apply { setOnClickListener { seekBy(30_000L) } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottomPanel.addView(transport)

        val toolsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, 0)
        }
        toolsRow.addView(smallButton("الصوت") { showAudioTracks() }, LinearLayout.LayoutParams(0, dp(38), 1f))
        toolsRow.addView(smallButton("الترجمة") { showSubtitleTracks() }, LinearLayout.LayoutParams(0, dp(38), 1f))
        toolsRow.addView(smallButton("السرعة") { chooseSpeed() }, LinearLayout.LayoutParams(0, dp(38), 1f))
        toolsRow.addView(smallButton("ملء") { cycleAspect() }, LinearLayout.LayoutParams(0, dp(38), 1f))
        bottomPanel.addView(toolsRow)

        chrome.addView(topBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
        chrome.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))
        chrome.addView(bottomPanel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(chrome, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.setOnClickListener { toggleChrome() }
        return root
    }

    private fun playCurrent(positionOverride: Long? = null) {
        if (queue.isEmpty()) return
        if (::player.isInitialized && !player.isReleased) {
            try { player.stop() } catch (_: Exception) { }
        }
        resumeApplied = false
        titleView.text = Uri.parse(queue[index]).lastPathSegment?.substringAfterLast('/') ?: "فيديو ${index + 1}"
        resumeOverride = positionOverride
        val media = Media(libVlc, Uri.parse(queue[index]))
        media.setHWDecoderEnabled(true, false)
        media.addOption(":file-caching=450")
        media.addOption(":network-caching=900")
        if (repairMode) {
            media.addOption(":avcodec-error-resilience=2")
            media.addOption(":avcodec-skip-frame=1")
            media.addOption(":avcodec-skiploopfilter=4")
        }
        player.media = media
        media.release()
        player.play()
        seekBar.progress = 0
        currentSubtitleDelayUs = 0L
        currentAudioDelayUs = 0L
        playButton.text = "Ⅱ"
        setChromeVisible(true)
    }

    private fun applyResumePoint() {
        if (resumeApplied) return
        resumeApplied = true
        val uri = queue.getOrNull(index) ?: return
        val saved = resumeOverride ?: prefs.getLong(positionKey(uri), 0L)
        handler.postDelayed({
            if (!isFinishing && !player.isReleased && saved > 8_000L && player.length > saved + 15_000L) {
                player.time = saved
            }
        }, 550)
    }

    private fun savePosition() {
        if (!::player.isInitialized || player.isReleased || queue.isEmpty()) return
        val time = player.time
        if (time > 0) prefs.edit().putLong(positionKey(queue[index]), time).apply()
    }

    private fun positionKey(uri: String) = "position_" + uri.hashCode().toString()

    private fun togglePlayPause() {
        if (player.isPlaying) player.pause() else player.play()
        scheduleHideChrome()
    }

    private fun seekBy(delta: Long) {
        val length = player.length
        val nextTime = (player.time + delta).coerceIn(0L, length.coerceAtLeast(0L))
        player.time = nextTime
        scheduleHideChrome()
    }

    private fun next() {
        if (index < queue.lastIndex) {
            savePosition()
            index++
            playCurrent()
        } else if (repeatOne) {
            playCurrent(0L)
        } else {
            Toast.makeText(this, "انتهت قائمة التشغيل", Toast.LENGTH_SHORT).show()
            player.pause()
            setChromeVisible(true)
        }
    }

    private fun previous() {
        if (player.time > 4_000L) {
            player.time = 0L
            return
        }
        if (index > 0) {
            savePosition()
            index--
            playCurrent()
        }
    }

    private fun onPlaybackEnded() {
        if (repeatOne) playCurrent(0L) else next()
    }

    private fun showToolsMenu() {
        val items = arrayOf(
            "مسارات الصوت",
            "مسارات الترجمة",
            "تحميل ملف ترجمة خارجي",
            "سرعة التشغيل",
            "نسبة وأبعاد الصورة",
            if (repairMode) "إيقاف وضع تحمّل التلف" else "تفعيل وضع تحمّل التلف",
            "تأخير الترجمة",
            "تأخير الصوت",
            "قفل / تدوير الشاشة",
            if (repeatOne) "إيقاف تكرار الفيديو" else "تكرار الفيديو",
            "صورة داخل صورة"
        )
        AlertDialog.Builder(this)
            .setTitle("أدوات التشغيل")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showAudioTracks()
                    1 -> showSubtitleTracks()
                    2 -> chooseExternalSubtitle()
                    3 -> chooseSpeed()
                    4 -> cycleAspect()
                    5 -> toggleRepairMode()
                    6 -> adjustSubtitleDelay()
                    7 -> adjustAudioDelay()
                    8 -> toggleOrientationLock()
                    9 -> { repeatOne = !repeatOne; Toast.makeText(this, if (repeatOne) "التكرار مفعل" else "التكرار متوقف", Toast.LENGTH_SHORT).show() }
                    10 -> enterPip()
                }
            }.show()
    }

    private fun showAudioTracks() {
        val tracks = try { player.audioTracks?.filter { it.id != -1 } ?: emptyList() } catch (_: Exception) { emptyList() }
        if (tracks.isEmpty()) {
            Toast.makeText(this, "لا توجد مسارات صوت متعددة", Toast.LENGTH_SHORT).show()
            return
        }
        val names = tracks.map { it.name?.toString()?.takeIf(String::isNotBlank) ?: "مسار ${it.id}" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("مسار الصوت").setItems(names) { _, which ->
            player.setAudioTrack(tracks[which].id)
        }.show()
    }

    private fun showSubtitleTracks() {
        val tracks = try { player.spuTracks?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }
        val names = mutableListOf("إيقاف الترجمة")
        val ids = mutableListOf(-1)
        tracks.forEach {
            names.add(it.name?.toString()?.takeIf(String::isNotBlank) ?: "ترجمة ${it.id}")
            ids.add(it.id)
        }
        names.add("تحميل ملف ترجمة من الهاتف…")
        AlertDialog.Builder(this).setTitle("الترجمة").setItems(names.toTypedArray()) { _, which ->
            when {
                which == names.lastIndex -> chooseExternalSubtitle()
                else -> player.setSpuTrack(ids[which])
            }
        }.show()
    }

    private fun chooseExternalSubtitle() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/x-subrip", "text/plain", "application/octet-stream"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        subtitlePicker.launch(intent)
    }

    private fun chooseSpeed() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
        val labels = speeds.map { String.format(Locale.US, "%.2gx", it) }.toTypedArray()
        AlertDialog.Builder(this).setTitle("سرعة التشغيل").setItems(labels) { _, which ->
            player.setRate(speeds[which])
            Toast.makeText(this, labels[which], Toast.LENGTH_SHORT).show()
        }.show()
    }

    private fun cycleAspect() {
        aspectMode = (aspectMode + 1) % 4
        when (aspectMode) {
            0 -> player.setAspectRatio(null)
            1 -> player.setAspectRatio("16:9")
            2 -> player.setAspectRatio("4:3")
            3 -> player.setAspectRatio("fill")
        }
        Toast.makeText(this, arrayOf("الأصل", "16:9", "4:3", "ملء الشاشة")[aspectMode], Toast.LENGTH_SHORT).show()
    }

    private fun toggleRepairMode() {
        savePosition()
        repairMode = !repairMode
        val current = player.time.coerceAtLeast(0L)
        playCurrent(current)
        Toast.makeText(this, if (repairMode) "وضع تحمّل التلف مفعل — قد تُتخطى بعض الإطارات" else "وضع التشغيل العادي", Toast.LENGTH_LONG).show()
    }

    private fun showRecoveryDialog() {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle("تعذّر فك جزء من الفيديو")
            .setMessage("قد يكون الملف تالفًا جزئيًا أو يحتوي على مسار غير مدعوم. جرّب وضع التحمّل لتجاوز بعض الإطارات غير القابلة للفك، أو انتقل للمقطع التالي.")
            .setPositiveButton("إعادة المحاولة بوضع التحمّل") { _, _ ->
                val current = player.time.coerceAtLeast(0L)
                repairMode = true
                playCurrent(current)
            }
            .setNeutralButton("الفيديو التالي") { _, _ -> next() }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun adjustSubtitleDelay() {
        val options = arrayOf("تقديم 0.25 ثانية", "تأخير 0.25 ثانية", "إعادة الضبط")
        AlertDialog.Builder(this).setTitle("مزامنة الترجمة").setItems(options) { _, which ->
            currentSubtitleDelayUs = when (which) {
                0 -> currentSubtitleDelayUs - 250_000L
                1 -> currentSubtitleDelayUs + 250_000L
                else -> 0L
            }
            player.setSpuDelay(currentSubtitleDelayUs)
            Toast.makeText(this, "تأخير الترجمة: ${currentSubtitleDelayUs / 1000} ms", Toast.LENGTH_SHORT).show()
        }.show()
    }

    private fun adjustAudioDelay() {
        val options = arrayOf("تقديم 50 ms", "تأخير 50 ms", "إعادة الضبط")
        AlertDialog.Builder(this).setTitle("مزامنة الصوت").setItems(options) { _, which ->
            currentAudioDelayUs = when (which) {
                0 -> currentAudioDelayUs - 50_000L
                1 -> currentAudioDelayUs + 50_000L
                else -> 0L
            }
            player.setAudioDelay(currentAudioDelayUs)
            Toast.makeText(this, "تأخير الصوت: ${currentAudioDelayUs / 1000} ms", Toast.LENGTH_SHORT).show()
        }.show()
    }

    private fun toggleOrientationLock() {
        landscapeLocked = !landscapeLocked
        requestedOrientation = if (landscapeLocked) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        Toast.makeText(this, if (landscapeLocked) "تدوير الشاشة مقفول على الوضع الأفقي" else "التدوير التلقائي مفعل", Toast.LENGTH_SHORT).show()
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                enterPictureInPictureMode(params)
            } catch (_: Exception) {
                Toast.makeText(this, "صورة داخل صورة غير متاحة حاليًا", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "الميزة تتطلب Android 8 أو أحدث", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            topBar.visibility = View.GONE
            bottomPanel.visibility = View.GONE
        } else {
            topBar.visibility = View.VISIBLE
            bottomPanel.visibility = View.VISIBLE
        }
    }

    private fun toggleChrome() {
        if (controlsVisible) setChromeVisible(false) else {
            setChromeVisible(true)
            scheduleHideChrome()
        }
    }

    private fun setChromeVisible(visible: Boolean) {
        controlsVisible = visible
        if (::topBar.isInitialized) topBar.visibility = if (visible) View.VISIBLE else View.GONE
        if (::bottomPanel.isInitialized) bottomPanel.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) enterImmersiveMode()
    }

    private fun scheduleHideChrome() {
        handler.removeCallbacks(hideChromeTask)
        handler.postDelayed(hideChromeTask, 4_500)
    }

    private fun panelBackground(): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.argb(218, 13, 17, 25))
            cornerRadius = dp(17).toFloat()
            setStroke(dp(1), Color.argb(70, 150, 170, 200))
        }

    private fun actionButton(label: String, size: Int): MaterialButton =
        MaterialButton(this).apply {
            text = label
            textSize = size.toFloat()
            setTextColor(Color.WHITE)
            cornerRadius = dp(14)
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(3), 0, dp(3), 0)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(20, 255, 255, 255))
        }

    private fun smallButton(label: String, action: () -> Unit): MaterialButton =
        MaterialButton(this).apply {
            text = label
            textSize = 10f
            setTextColor(Color.rgb(216, 226, 242))
            cornerRadius = dp(11)
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(1), 0, dp(1), 0)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(30, 151, 178, 219))
            setOnClickListener { action() }
        }

    private fun enterImmersiveMode() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun formatTime(ms: Long): String {
        if (ms < 0) return "--:--"
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    override fun onPause() {
        savePosition()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) {
            try {
                player.stop()
                player.detachViews()
                player.release()
            } catch (_: Exception) { }
        }
        if (::libVlc.isInitialized) {
            try { libVlc.release() } catch (_: Exception) { }
        }
        super.onDestroy()
    }
}

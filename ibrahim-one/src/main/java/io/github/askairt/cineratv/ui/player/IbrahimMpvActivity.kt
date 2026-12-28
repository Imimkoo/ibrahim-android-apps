package io.github.askairt.cineratv.ui.player

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import `is`.xyz.mpv.BaseMPVView
import `is`.xyz.mpv.MPVLib
import org.json.JSONObject
import java.util.Locale

class IbrahimMpvActivity : ComponentActivity() {
  companion object {
    const val EXTRA_URL = "ibrahim.mpg.url"
    const val EXTRA_PAGE_URL = "ibrahim.mpg.page_url"
    const val EXTRA_TITLE = "ibrahim.mpg.title"
    const val EXTRA_HEADERS = "ibrahim.mpg.headers"
    const val EXTRA_POSITION = "ibrahim.mpg.position"
    const val EXTRA_RESULT_POSITION = "ibrahim.mpg.result_position"
    const val EXTRA_RESULT_DURATION = "ibrahim.mpg.result_duration"
    private const val TITLE_ID = 0x1B2A
  }

  private lateinit var mpvView: IbrahimMpvView
  private lateinit var position: TextView
  private lateinit var duration: TextView
  private lateinit var playButton: TextView
  private lateinit var status: TextView
  private lateinit var seekBar: SeekBar
  private var pageUrl: String = ""
  private var userSeeking = false
  private var isPaused = false
  private var totalSeconds = 0.0
  private var firstFrame = false
  private var websiteFallbackStarted = false
  private val handler = Handler(Looper.getMainLooper())
  private val prefs by lazy { getSharedPreferences("ibrahim_buffer", MODE_PRIVATE) }

  private val observer = object : MPVLib.EventObserver {
    override fun eventProperty(property: String) {}
    override fun eventProperty(property: String, value: Long) {}
    override fun eventProperty(property: String, value: Boolean) {
      when (property) {
        "pause" -> handler.post {
          isPaused = value
          playButton.text = if (value) "▶" else "Ⅱ"
        }
        "paused-for-cache" -> handler.post {
          status.text = if (value) "جارٍ تحميل البفر…" else ""
        }
      }
    }
    override fun eventProperty(property: String, value: Double) {
      if (property == "time-pos") handler.post { updatePosition(value) }
      if (property == "duration") handler.post { totalSeconds = value; updateDuration() }
    }
    override fun eventProperty(property: String, value: String) {
      if (property == "media-title") handler.post {
        findViewById<TextView>(TITLE_ID)?.text =
          value.ifBlank { intent.getStringExtra(EXTRA_TITLE).orEmpty() }
      }
    }
    override fun event(eventId: Int) {
      if (eventId == MPVLib.MpvEvent.MPV_EVENT_PLAYBACK_RESTART) {
        handler.post { firstFrame = true; status.text = "" }
      }
      if (eventId == MPVLib.MpvEvent.MPV_EVENT_END_FILE) {
        handler.post { status.text = "انتهى الفيديو أو تعذر فتح المصدر"; showWebsiteButton() }
      }
    }
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    hideSystemBars()

    val url = intent.getStringExtra(EXTRA_URL).orEmpty()
    pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty().ifBlank { url }
    if (url.isBlank()) {
      Toast.makeText(this, "رابط الفيديو غير متاح", Toast.LENGTH_LONG).show()
      finish()
      return
    }

    val ahead = prefs.getInt("ahead", 60).coerceIn(15, 180)
    val resume = prefs.getInt("resume", 5).coerceIn(1, 20)
    val headers = runCatching {
      JSONObject(intent.getStringExtra(EXTRA_HEADERS).orEmpty())
    }.getOrDefault(JSONObject())

    val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
    mpvView = IbrahimMpvView(this, ahead, resume, headers)
    mpvView.playFile(url)
    root.addView(mpvView, FrameLayout.LayoutParams(-1, -1))

    val overlay = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(16), dp(10), dp(16), dp(8))
      setBackgroundColor(0x88000000.toInt())
    }
    val top = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
    }
    top.addView(control("‹", 28f).apply { setOnClickListener { finish() } }, LinearLayout.LayoutParams(dp(44), dp(40)))
    val title = TextView(this).apply {
      id = TITLE_ID
      text = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Ibrahim One" }
      setTextColor(Color.WHITE)
      textSize = 15f
      typeface = Typeface.DEFAULT_BOLD
      maxLines = 1
    }
    top.addView(title, LinearLayout.LayoutParams(0, dp(40), 1f))
    top.addView(control("الموقع", 12f).apply { setOnClickListener { openWebsite() } })
    overlay.addView(top)
    overlay.addView(LinearLayout(this), LinearLayout.LayoutParams(-1, 0, 1f))

    status = TextView(this).apply {
      setTextColor(Color.WHITE)
      textSize = 12f
      gravity = Gravity.CENTER
    }
    overlay.addView(status, LinearLayout.LayoutParams(-1, dp(22)))

    val controls = LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
    }
    playButton = control("Ⅱ", 21f).apply {
      setOnClickListener {
        isPaused = !isPaused
        MPVLib.setPropertyBoolean("pause", isPaused)
        text = if (isPaused) "▶" else "Ⅱ"
      }
    }
    controls.addView(playButton, LinearLayout.LayoutParams(dp(44), dp(40)))
    controls.addView(control("−10", 11f).apply {
      setOnClickListener { MPVLib.command(arrayOf("seek", "-10", "relative")) }
    }, LinearLayout.LayoutParams(dp(42), dp(40)))
    position = TextView(this).apply { setTextColor(Color.WHITE); textSize = 10f; text = "0:00" }
    controls.addView(position)
    seekBar = SeekBar(this).apply {
      max = 1000
      setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(bar: SeekBar?) { userSeeking = true }
        override fun onStopTrackingTouch(bar: SeekBar?) {
          userSeeking = false
          if (totalSeconds > 0 && bar != null) {
            val target = totalSeconds * bar.progress / 1000.0
            MPVLib.command(arrayOf("seek", target.toString(), "absolute"))
          }
        }
        override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {}
      })
    }
    controls.addView(seekBar, LinearLayout.LayoutParams(0, dp(40), 1f))
    duration = TextView(this).apply { setTextColor(Color.WHITE); textSize = 10f; text = "0:00" }
    controls.addView(duration)
    controls.addView(control("+10", 11f).apply {
      setOnClickListener { MPVLib.command(arrayOf("seek", "10", "relative")) }
    }, LinearLayout.LayoutParams(dp(42), dp(40)))
    controls.addView(control("Buffer", 11f).apply {
      setOnClickListener { showBufferPanel() }
    }, LinearLayout.LayoutParams(dp(64), dp(40)))
    overlay.addView(controls)
    root.addView(overlay, FrameLayout.LayoutParams(-1, dp(112), Gravity.BOTTOM))
    setContentView(root)

    MPVLib.addObserver(observer)
    val mpvConfig = filesDir.resolve("mpv").apply { mkdirs() }
    mpvView.initialize(mpvConfig.absolutePath, cacheDir.absolutePath)

    val startAt = intent.getLongExtra(EXTRA_POSITION, 0L)
    if (startAt > 0L) handler.postDelayed({
      MPVLib.command(arrayOf("seek", (startAt / 1000.0).toString(), "absolute"))
    }, 1100L)

    handler.postDelayed({
      if (!firstFrame && !isFinishing && pageUrl.isNotBlank()) {
        status.text = "تعذر بدء البث المباشر؛ يتم فتح مشغل الموقع"
        openWebsite()
      } else if (!firstFrame && !isFinishing) {
        status.text = "المصدر لم يبدأ بعد"
        showWebsiteButton()
      }
    }, 18_000L)
    handler.post(progressTicker)
  }

  private fun showWebsiteButton() {
    if (pageUrl.isBlank() || isFinishing) return
    val button = control("فتح مشغل الموقع الأصلي", 13f).apply {
      tag = "ibrahim_web_fallback"
      setOnClickListener { openWebsite() }
    }
    val root = findViewById<FrameLayout>(android.R.id.content)
    if (root.findViewWithTag<android.view.View>("ibrahim_web_fallback") == null) {
      root.addView(button, FrameLayout.LayoutParams(-2, dp(48), Gravity.CENTER))
    }
  }

  private fun openWebsite() {
    if (pageUrl.isBlank() || websiteFallbackStarted || isFinishing) return
    websiteFallbackStarted = true
    runCatching { MPVLib.setPropertyBoolean("pause", true) }
    startActivity(android.content.Intent(this, IbrahimWebPlayerActivity::class.java).apply {
      putExtra(IbrahimWebPlayerActivity.EXTRA_URL, pageUrl)
      putExtra(IbrahimWebPlayerActivity.EXTRA_TITLE, intent.getStringExtra(EXTRA_TITLE).orEmpty())
    })
    finish()
  }

  private fun showBufferPanel() {
    val aheadBar = SeekBar(this).apply {
      max = 11
      progress = ((prefs.getInt("ahead", 60).coerceIn(15, 180) - 15) / 15).coerceIn(0, 11)
    }
    val resumeBar = SeekBar(this).apply {
      max = 19
      progress = prefs.getInt("resume", 5).coerceIn(1, 20) - 1
    }
    val aheadLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f }
    val resumeLabel = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f; setPadding(0, dp(12), 0, 0) }
    fun aheadValue(): Int = 15 + aheadBar.progress * 15
    fun resumeValue(): Int = resumeBar.progress + 1
    aheadLabel.text = "البفر الأمامي: " + aheadValue() + " ثانية"
    resumeLabel.text = "الاستئناف بعد التقطيع: " + resumeValue() + " ثانية"
    aheadBar.setOnSeekBarChangeListener(simpleChange { aheadLabel.text = "البفر الأمامي: " + aheadValue() + " ثانية" })
    resumeBar.setOnSeekBarChangeListener(simpleChange { resumeLabel.text = "الاستئناف بعد التقطيع: " + resumeValue() + " ثانية" })

    val body = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(20), dp(8), dp(20), dp(6))
      addView(aheadLabel)
      addView(aheadBar)
      addView(resumeLabel)
      addView(resumeBar)
    }

    android.app.AlertDialog.Builder(this)
      .setTitle("التحكم في البفر")
      .setView(body)
      .setNegativeButton("إلغاء", null)
      .setPositiveButton("تطبيق") { _, _ ->
        val ahead = aheadValue()
        val resume = resumeValue()
        prefs.edit().putInt("ahead", ahead).putInt("resume", resume).apply()
        MPVLib.setPropertyDouble("cache-secs", ahead.toDouble())
        MPVLib.setPropertyDouble("demuxer-readahead-secs", ahead.toDouble())
        MPVLib.setPropertyDouble("cache-pause-wait", resume.toDouble())
        Toast.makeText(this, "تم تطبيق إعدادات البفر", Toast.LENGTH_SHORT).show()
      }
      .show()
  }

  private fun simpleChange(action: () -> Unit) = object : SeekBar.OnSeekBarChangeListener {
    override fun onStartTrackingTouch(bar: SeekBar?) {}
    override fun onStopTrackingTouch(bar: SeekBar?) {}
    override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
      if (fromUser) action()
    }
  }

  private val progressTicker = object : Runnable {
    override fun run() {
      if (!isFinishing && ::mpvView.isInitialized) {
        val current = MPVLib.getPropertyDouble("time-pos") ?: 0.0
        val total = MPVLib.getPropertyDouble("duration") ?: totalSeconds
        if (total > 0.0) {
          totalSeconds = total
          if (!userSeeking) seekBar.progress = ((current / total) * 1000.0).toInt().coerceIn(0, 1000)
          updateDuration()
        }
        updatePosition(current)
        handler.postDelayed(this, 450L)
      }
    }
  }

  private fun updatePosition(seconds: Double) { position.text = formatTime(seconds) }
  private fun updateDuration() { duration.text = formatTime(totalSeconds) }

  private fun formatTime(value: Double): String {
    val seconds = value.toLong().coerceAtLeast(0L)
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
  }

  private fun control(label: String, size: Float) = TextView(this).apply {
    text = label
    textSize = size
    setTextColor(Color.WHITE)
    gravity = Gravity.CENTER
    setPadding(dp(5), 0, dp(5), 0)
    setBackgroundColor(0x33000000)
    isClickable = true
    isFocusable = true
  }

  private fun hideSystemBars() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowInsetsControllerCompat(window, window.decorView).let { controller ->
      controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
      controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
  }

  private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

  override fun onDestroy() {
    handler.removeCallbacks(progressTicker)
    if (::mpvView.isInitialized) {
      val current = runCatching { MPVLib.getPropertyDouble("time-pos") ?: 0.0 }.getOrDefault(0.0)
      val total = runCatching { MPVLib.getPropertyDouble("duration") ?: 0.0 }.getOrDefault(0.0)
      setResult(RESULT_OK, android.content.Intent().apply {
        putExtra(EXTRA_RESULT_POSITION, (current * 1000.0).toLong().coerceAtLeast(0L))
        putExtra(EXTRA_RESULT_DURATION, (total * 1000.0).toLong().coerceAtLeast(0L))
      })
      MPVLib.removeObserver(observer)
      runCatching { mpvView.destroy() }
    }
    super.onDestroy()
  }

  private class IbrahimMpvView(
    context: android.content.Context,
    private val ahead: Int,
    private val resume: Int,
    private val headers: JSONObject
  ) : BaseMPVView(context, null) {
    override fun initOptions() {
      MPVLib.setOptionString("profile", "fast")
      MPVLib.setOptionString("vo", "gpu")
      MPVLib.setOptionString("hwdec", "auto-safe")
      MPVLib.setOptionString("cache", "yes")
      MPVLib.setOptionString("cache-secs", ahead.toString())
      MPVLib.setOptionString("demuxer-readahead-secs", ahead.toString())
      MPVLib.setOptionString("cache-pause", "yes")
      MPVLib.setOptionString("cache-pause-wait", resume.toString())
      MPVLib.setOptionString("cache-pause-initial", "yes")
      MPVLib.setOptionString("demuxer-max-bytes", "256MiB")
      MPVLib.setOptionString("demuxer-max-back-bytes", "64MiB")
      MPVLib.setOptionString("audio-display", "no")
      val fields = mutableListOf<String>()
      val keys = headers.keys()
      while (keys.hasNext()) {
        val key = keys.next()
        val value = headers.optString(key).replace(",", "%2C")
        if (key.isNotBlank() && value.isNotBlank()) fields.add(key + ": " + value)
      }
      if (fields.isNotEmpty()) MPVLib.setOptionString("http-header-fields", fields.joinToString(","))
    }

    override fun postInitOptions() {
      MPVLib.observeProperty("time-pos", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
      MPVLib.observeProperty("duration", MPVLib.MpvFormat.MPV_FORMAT_DOUBLE)
      MPVLib.observeProperty("pause", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
      MPVLib.observeProperty("paused-for-cache", MPVLib.MpvFormat.MPV_FORMAT_FLAG)
      MPVLib.observeProperty("media-title", MPVLib.MpvFormat.MPV_FORMAT_STRING)
    }

    override fun observeProperties() {}
  }
}

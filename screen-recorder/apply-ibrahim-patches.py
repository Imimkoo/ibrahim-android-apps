#!/usr/bin/env python3
"""Apply the Ibrahim profile to a pinned OpenRecorder checkout."""
from pathlib import Path
import sys

ROOT = Path(sys.argv[1]).resolve()

def replace_once(relative, old, new):
    path = ROOT / relative
    source = path.read_text(encoding="utf-8")
    count = source.count(old)
    if count != 1:
        raise SystemExit(f"{relative}: expected one match, got {count}")
    path.write_text(source.replace(old, new, 1), encoding="utf-8")

replace_once("app/src/main/java/com/openrecorder/app/RecordingOptions.java",
"""    static final int VIDEO_BITRATE_AUTO = 0;
    static final int VIDEO_BITRATE_4_MBPS = 4_000_000;
    static final int VIDEO_BITRATE_8_MBPS = 8_000_000;
    static final int VIDEO_BITRATE_16_MBPS = 16_000_000;
    static final int VIDEO_BITRATE_24_MBPS = 24_000_000;
    static final int DEFAULT_VIDEO_BITRATE = VIDEO_BITRATE_AUTO;""",
"""    static final int VIDEO_BITRATE_AUTO = 0;
    static final int VIDEO_BITRATE_350_KBPS = 350_000;
    static final int VIDEO_BITRATE_500_KBPS = 500_000;
    static final int VIDEO_BITRATE_750_KBPS = 750_000;
    static final int VIDEO_BITRATE_1_MBPS = 1_000_000;
    static final int VIDEO_BITRATE_1_5_MBPS = 1_500_000;
    static final int VIDEO_BITRATE_2_MBPS = 2_000_000;
    static final int VIDEO_BITRATE_4_MBPS = 4_000_000;
    static final int VIDEO_BITRATE_8_MBPS = 8_000_000;
    static final int VIDEO_BITRATE_16_MBPS = 16_000_000;
    static final int VIDEO_BITRATE_24_MBPS = 24_000_000;
    static final int DEFAULT_VIDEO_BITRATE = VIDEO_BITRATE_500_KBPS;""")
replace_once("app/src/main/java/com/openrecorder/app/RecordingOptions.java",
"""        if (value == VIDEO_BITRATE_4_MBPS
                || value == VIDEO_BITRATE_8_MBPS
                || value == VIDEO_BITRATE_16_MBPS
                || value == VIDEO_BITRATE_24_MBPS) {""",
"""        if (value == VIDEO_BITRATE_350_KBPS
                || value == VIDEO_BITRATE_500_KBPS
                || value == VIDEO_BITRATE_750_KBPS
                || value == VIDEO_BITRATE_1_MBPS
                || value == VIDEO_BITRATE_1_5_MBPS
                || value == VIDEO_BITRATE_2_MBPS
                || value == VIDEO_BITRATE_4_MBPS
                || value == VIDEO_BITRATE_8_MBPS
                || value == VIDEO_BITRATE_16_MBPS
                || value == VIDEO_BITRATE_24_MBPS) {""")
replace_once("app/src/main/java/com/openrecorder/app/RecordingOptions.java",
             "static final int DEFAULT_VIDEO_RESOLUTION = VIDEO_RESOLUTION_NATIVE;",
             "static final int DEFAULT_VIDEO_RESOLUTION = VIDEO_RESOLUTION_720P;")
replace_once("app/src/main/java/com/openrecorder/app/RecordingOptions.java",
             "static final int DEFAULT_VIDEO_FRAME_RATE = VIDEO_FRAME_RATE_AUTO;",
             "static final int DEFAULT_VIDEO_FRAME_RATE = VIDEO_FRAME_RATE_30_FPS;")
replace_once("app/src/main/java/com/openrecorder/app/RecordingOptions.java",
             "static final int DEFAULT_VIDEO_CODEC = VIDEO_CODEC_H264;",
             "static final int DEFAULT_VIDEO_CODEC = VIDEO_CODEC_H265;")

replace_once("app/src/main/java/com/openrecorder/app/VideoEncodingProfile.java",
"""    private static final int MAX_AUTOMATIC_VIDEO_BIT_RATE = 24_000_000;
    private static final int BASE_FRAME_RATE = RecordingOptions.VIDEO_FRAME_RATE_30_FPS;
    // Automatic bitrate is 0.10 bits per visible pixel per frame.
    // Black bars are excluded, and fixed bitrate choices are passed through unchanged.
    private static final int AUTOMATIC_BITRATE_DIVISOR = 10;""",
"""    private static final int MIN_AUTOMATIC_VIDEO_BIT_RATE = 250_000;
    private static final int MAX_AUTOMATIC_VIDEO_BIT_RATE = 2_000_000;
    private static final int BASE_FRAME_RATE = RecordingOptions.VIDEO_FRAME_RATE_30_FPS;
    // Initial screen-content profile: 0.0125 bits per visible pixel per frame.
    // Black bars are excluded; actual size varies with movement, detail, and audio.
    private static final int AUTOMATIC_BITRATE_DIVISOR = 80;""")
replace_once("app/src/main/java/com/openrecorder/app/VideoEncodingProfile.java",
"""        long automaticBitrate = (long) contentWidth
                * contentHeight
                * bitrateFrameRate
                / AUTOMATIC_BITRATE_DIVISOR;
        return (int) Math.min(MAX_AUTOMATIC_VIDEO_BIT_RATE, automaticBitrate);""",
"""        long automaticBitrate = (long) contentWidth
                * contentHeight
                * bitrateFrameRate
                / AUTOMATIC_BITRATE_DIVISOR;
        return (int) Math.max(
                MIN_AUTOMATIC_VIDEO_BIT_RATE,
                Math.min(MAX_AUTOMATIC_VIDEO_BIT_RATE, automaticBitrate));""")

replace_once("app/src/main/java/com/openrecorder/app/VideoTrackRecorder.java",
"""            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate);""",
"""            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            MediaCodecInfo.EncoderCapabilities encoderCapabilities =
                    codecInfo.getCapabilitiesForType(mimeType).getEncoderCapabilities();
            if (encoderCapabilities != null
                    && encoderCapabilities.isBitrateModeSupported(
                            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) {
                format.setInteger(
                        MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
            }
            format.setInteger(MediaFormat.KEY_FRAME_RATE, frameRate);""")

replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
"""        val VIDEO_BITRATES = listOf(
            RecordingOptions.VIDEO_BITRATE_AUTO,
            RecordingOptions.VIDEO_BITRATE_4_MBPS,""",
"""        val VIDEO_BITRATES = listOf(
            RecordingOptions.VIDEO_BITRATE_AUTO,
            RecordingOptions.VIDEO_BITRATE_350_KBPS,
            RecordingOptions.VIDEO_BITRATE_500_KBPS,
            RecordingOptions.VIDEO_BITRATE_750_KBPS,
            RecordingOptions.VIDEO_BITRATE_1_MBPS,
            RecordingOptions.VIDEO_BITRATE_1_5_MBPS,
            RecordingOptions.VIDEO_BITRATE_2_MBPS,
            RecordingOptions.VIDEO_BITRATE_4_MBPS,""")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
"""        listOf(
            context.getString(R.string.video_bitrate_auto),
            context.getString(R.string.video_bitrate_4),""",
"""        listOf(
            context.getString(R.string.video_bitrate_auto),
            context.getString(R.string.video_bitrate_350),
            context.getString(R.string.video_bitrate_500),
            context.getString(R.string.video_bitrate_750),
            context.getString(R.string.video_bitrate_1000),
            context.getString(R.string.video_bitrate_1500),
            context.getString(R.string.video_bitrate_2000),
            context.getString(R.string.video_bitrate_4),""")
# Preserve the full English resource catalogue and make Arabic the default UI.
english_strings = ROOT / "app/src/main/res/values-en/strings.xml"
english_strings.parent.mkdir(parents=True, exist_ok=True)
english_content = (ROOT / "app/src/main/res/values/strings.xml").read_text(encoding="utf-8")

def replace_english_once(old, new):
    global english_content
    count = english_content.count(old)
    if count != 1:
        raise SystemExit(f"English strings: expected one match, got {count}: {old[:80]}")
    english_content = english_content.replace(old, new, 1)

replace_english_once(
    '<string name="app_name">Open Recorder</string>',
    '<string name="app_name">Ibrahim Screen Recorder</string>')
replace_english_once(
    '<string name="video_bitrate_auto">Automatic</string>',
    '<string name="video_bitrate_auto">Auto (resolution-based)</string>')
replace_english_once(
    '    <string name="video_bitrate_4">4 Mbps</string>',
    '''    <string name="video_bitrate_350">Maximum space saving — 350 kbps</string>
    <string name="video_bitrate_500">Space saver — 500 kbps</string>
    <string name="video_bitrate_750">Economy — 750 kbps</string>
    <string name="video_bitrate_1000">Balanced — 1 Mbps</string>
    <string name="video_bitrate_1500">Higher quality — 1.5 Mbps</string>
    <string name="video_bitrate_2000">High quality — 2 Mbps</string>
    <string name="video_bitrate_4">4 Mbps</string>''')
replace_english_once(
    '    <string name="theme_label">Theme</string>',
    '''    <string name="language_label">App language</string>
    <string name="language_arabic">العربية</string>
    <string name="language_english">English</string>
    <string name="theme_label">Theme</string>''')
replace_english_once(
    '    <string name="audio_both">Microphone and internal audio</string>',
    '''    <string name="audio_both">Microphone and internal audio</string>
    <string name="audio_source_help">Choose what to record. Some apps block internal audio capture, even when this option is selected.</string>''')
replace_english_once(
    '    <string name="video_bitrate_auto">Auto (resolution-based)</string>',
    '    <string name="video_bitrate_auto">Auto (resolution-based)</string>\n    <string name="video_bitrate_help">Lower bitrates save storage but can make small text and fast movement less clear.</string>')
replace_english_once(
    '<string name="github_url" translatable="false">https://github.com/NoneBaiano/OpenRecorder</string>',
    '<string name="github_url" translatable="false">https://github.com/Imimkoo/ibrahim-android-apps/tree/ibrahim-screen-recorder/screen-recorder</string>')
english_strings.write_text(english_content, encoding="utf-8")

arabic_strings_source = Path(__file__).with_name("strings-ar.xml")
if not arabic_strings_source.is_file():
    raise SystemExit("Missing screen-recorder/strings-ar.xml")
(ROOT / "app/src/main/res/values/strings.xml").write_text(
    arabic_strings_source.read_text(encoding="utf-8"),
    encoding="utf-8",
)

locale_config = ROOT / "app/src/main/res/xml/locales_config.xml"
locale_config.parent.mkdir(parents=True, exist_ok=True)
locale_config.write_text(
    '<?xml version="1.0" encoding="utf-8"?>\n'
    '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n'
    '    <locale android:name="ar" />\n'
    '    <locale android:name="en" />\n'
    '</locale-config>\n',
    encoding="utf-8",
)

replace_once("app/src/test/java/com/openrecorder/app/VideoEncodingProfileTest.java",
             "assertEquals(7_581_600, layout.videoBitrate);",
             "assertEquals(947_700, layout.videoBitrate);")
replace_once("app/src/test/java/com/openrecorder/app/VideoEncodingProfileTest.java",
             "assertEquals(5_103_360, letterboxed.videoBitrate);",
             "assertEquals(637_920, letterboxed.videoBitrate);")
replace_once("app/src/test/java/com/openrecorder/app/VideoEncodingProfileTest.java",
"""        assertEquals(7_581_600, nativeBitrate);
        assertEquals(5_103_360, fullHdBitrate);
        assertEquals(2_265_600, hdBitrate);
        assertEquals(1_009_428, sdBitrate);""",
"""        assertEquals(947_700, nativeBitrate);
        assertEquals(637_920, fullHdBitrate);
        assertEquals(283_200, hdBitrate);
        assertEquals(250_000, sdBitrate);""")
replace_once("app/src/test/java/com/openrecorder/app/VideoEncodingProfileTest.java",
"""        assertEquals(2_265_600, at30Fps.videoBitrate);
        assertEquals(4_531_200, at60Fps.videoBitrate);
        assertEquals(9_062_400, at120Fps.videoBitrate);""",
"""        assertEquals(283_200, at30Fps.videoBitrate);
        assertEquals(566_400, at60Fps.videoBitrate);
        assertEquals(1_132_800, at120Fps.videoBitrate);""")
replace_once("app/src/test/java/com/openrecorder/app/VideoEncodingProfileTest.java",
             "public void automaticBitrateIsCappedAt24Mbps() {",
             "public void automaticBitrateIsCappedAt2Mbps() {")
replace_once("app/src/test/java/com/openrecorder/app/VideoEncodingProfileTest.java",
             "assertEquals(24_000_000, layout.videoBitrate);",
             "assertEquals(2_000_000, layout.videoBitrate);")
replace_once("app/src/test/java/com/openrecorder/app/RecordingOptionsTest.java",
             "RecordingOptions.VIDEO_RESOLUTION_NATIVE,\n                RecordingOptions.DEFAULT_VIDEO_RESOLUTION",
             "RecordingOptions.VIDEO_RESOLUTION_720P,\n                RecordingOptions.DEFAULT_VIDEO_RESOLUTION")
replace_once("app/src/test/java/com/openrecorder/app/RecordingOptionsTest.java",
             "RecordingOptions.VIDEO_FRAME_RATE_AUTO,\n                RecordingOptions.DEFAULT_VIDEO_FRAME_RATE",
             "RecordingOptions.VIDEO_FRAME_RATE_30_FPS,\n                RecordingOptions.DEFAULT_VIDEO_FRAME_RATE")
replace_once("app/src/test/java/com/openrecorder/app/RecordingOptionsTest.java",
             "RecordingOptions.VIDEO_CODEC_H264,\n                RecordingOptions.DEFAULT_VIDEO_CODEC",
             "RecordingOptions.VIDEO_CODEC_H265,\n                RecordingOptions.DEFAULT_VIDEO_CODEC")
replace_once("app/src/test/java/com/openrecorder/app/RecordingOptionsTest.java",
             "RecordingOptions.VIDEO_BITRATE_AUTO,\n                RecordingOptions.DEFAULT_VIDEO_BITRATE",
             "RecordingOptions.VIDEO_BITRATE_500_KBPS,\n                RecordingOptions.DEFAULT_VIDEO_BITRATE")
print("Ibrahim Arabic-first low-space profile applied successfully.")

replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "import android.content.ActivityNotFoundException",
             "import android.content.ActivityNotFoundException\nimport android.content.Context\nimport android.content.res.Configuration")
replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "import java.util.concurrent.ExecutorService",
             "import java.util.Locale\nimport java.util.concurrent.ExecutorService")
replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "class MainActivity : ComponentActivity() {",
             """class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        val language = newBase.getSharedPreferences(
            "recorder_preferences",
            Context.MODE_PRIVATE,
        ).getString("app_language", "ar") ?: "ar"
        val locale = Locale.forLanguageTag(if (language == "en") "en" else "ar")
        Locale.setDefault(locale)
        val configuration = Configuration(newBase.resources.configuration)
        configuration.setLocale(locale)
        super.attachBaseContext(newBase.createConfigurationContext(configuration))
    }
""")
replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "selectedThemeIndex = appState.selectedThemeMode,",
             "selectedThemeIndex = appState.selectedThemeMode,\n                            selectedLanguageIndex = if (recorderPreferences.loadAppLanguage() == \"en\") 1 else 0,")
replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "onThemeSelected = { index ->",
             """onLanguageSelected = { index ->
                                val language = if (index == 1) "en" else "ar"
                                if (recorderPreferences.loadAppLanguage() != language) {
                                    recorderPreferences.saveAppLanguage(language)
                                    recreate()
                                }
                            },
                            onThemeSelected = { index ->""")

replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "    selectedThemeIndex: Int,",
             "    selectedThemeIndex: Int,\n    selectedLanguageIndex: Int,")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "    onThemeSelected: (Int) -> Unit,",
             "    onThemeSelected: (Int) -> Unit,\n    onLanguageSelected: (Int) -> Unit,")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "    val themeOptions = remember(context) {",
             """    val languageOptions = remember(context) {
        listOf(
            context.getString(R.string.language_arabic),
            context.getString(R.string.language_english),
        )
    }
    val themeOptions = remember(context) {""")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "                            onSelected = onThemeSelected,\n                        )\n                        SliderPreference(",
             """                            onSelected = onThemeSelected,
                        )
                        SelectablePreference(
                            title = stringResource(R.string.language_label),
                            items = languageOptions,
                            selectedIndex = selectedLanguageIndex,
                            enabled = true,
                            predictiveBackEnabled = enablePredictiveBack,
                            dismissRequestKey = popupDismissRequestKey,
                            onExpandedChange = { settingsPopupExpanded = it },
                            onSelected = onLanguageSelected,
                        )
                        SliderPreference(""")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "                            onSelected = onAudioSelected,\n                        )",
             """                            onSelected = onAudioSelected,
                        )
                        Text(
                            text = stringResource(R.string.audio_source_help),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )""")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "                            onSelected = onVideoBitrateSelected,\n                        )",
             """                            onSelected = onVideoBitrateSelected,
                        )
                        Text(
                            text = stringResource(R.string.video_bitrate_help),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )""")

replace_once("app/src/main/kotlin/com/openrecorder/app/RecorderPreferences.kt",
             "    fun loadThemeMode(): Int = ThemeMode.normalize(",
             """    fun loadAppLanguage(): String =
        if (preferences.getString(KEY_APP_LANGUAGE, "ar") == "en") "en" else "ar"

    fun saveAppLanguage(value: String) {
        preferences.edit()
            .putString(KEY_APP_LANGUAGE, if (value == "en") "en" else "ar")
            .apply()
    }

    fun loadThemeMode(): Int = ThemeMode.normalize(""")
replace_once("app/src/main/kotlin/com/openrecorder/app/RecorderPreferences.kt",
             """    fun loadAudioSource(): AudioSource = AudioSource.fromOrdinal(
        preferences.getInt(KEY_AUDIO_SOURCE, AudioSource.NONE.ordinal),
    )

    fun saveAudioSource(value: AudioSource) {
        preferences.edit().putInt(KEY_AUDIO_SOURCE, value.ordinal).apply()
    }""",
             """    fun loadAudioSource(): AudioSource {
        val stored = preferences.getInt(KEY_AUDIO_SOURCE, AudioSource.MICROPHONE.ordinal)
        val initialized = preferences.getBoolean(KEY_AUDIO_SOURCE_MIGRATED, false)
        val source = if (!initialized && stored == AudioSource.NONE.ordinal) {
            AudioSource.MICROPHONE
        } else {
            AudioSource.fromOrdinal(stored)
        }
        preferences.edit()
            .putInt(KEY_AUDIO_SOURCE, source.ordinal)
            .putBoolean(KEY_AUDIO_SOURCE_MIGRATED, true)
            .apply()
        return source
    }

    fun saveAudioSource(value: AudioSource) {
        preferences.edit()
            .putInt(KEY_AUDIO_SOURCE, value.ordinal)
            .putBoolean(KEY_AUDIO_SOURCE_MIGRATED, true)
            .apply()
    }""")
replace_once("app/src/main/kotlin/com/openrecorder/app/RecorderPreferences.kt",
             '        const val KEY_AUDIO_SOURCE = "audio_source"',
             '        const val KEY_AUDIO_SOURCE = "audio_source"\n        const val KEY_AUDIO_SOURCE_MIGRATED = "audio_source_migrated"\n        const val KEY_APP_LANGUAGE = "app_language"')

replace_once("app/src/main/AndroidManifest.xml",
             "<application\n",
             '<application\n        android:localeConfig="@xml/locales_config"\n')


# Update the upstream test to reflect the selected 720p default fallback.
replace_once("app/src/test/java/com/openrecorder/app/VideoEncodingProfileTest.java",
             "assertLayout(layout, 886, 1920, 886, 1920);",
             "assertLayout(layout, 590, 1280, 590, 1280);")

# Add a native floating control bar and a full-screen annotation layer.
overlay_source = r'''package com.openrecorder.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

internal class RecorderOverlayController(
    private val context: Context,
    private val onPauseToggle: Runnable,
    private val onStop: Runnable,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private var controls: LinearLayout? = null
    private var controlsParams: WindowManager.LayoutParams? = null
    private var drawingRoot: FrameLayout? = null
    private var drawingView: AnnotationView? = null
    private var pauseButton: Button? = null
    private var paused = false

    fun show() {
        if (controls != null || !Settings.canDrawOverlays(context)) return
        val density = context.resources.displayMetrics.density
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * density).toInt(), (5 * density).toInt(), (8 * density).toInt(), (5 * density).toInt())
            setBackgroundColor(Color.argb(230, 20, 24, 32))
        }
        val handle = TextView(context).apply {
            text = "⠿"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding((6 * density).toInt(), 0, (8 * density).toInt(), 0)
        }
        val status = TextView(context).apply {
            text = "● REC"
            textSize = 12f
            setTextColor(Color.rgb(255, 90, 90))
            setPadding(0, 0, (8 * density).toInt(), 0)
        }
        pauseButton = makeButton(if (paused) "استئناف" else "إيقاف مؤقت") {
            onPauseToggle.run()
        }
        val penButton = makeButton("قلم") { toggleDrawing() }
        val stopButton = makeButton("إنهاء") { onStop.run() }
        bar.addView(handle)
        bar.addView(status)
        bar.addView(pauseButton)
        bar.addView(penButton)
        bar.addView(stopButton)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (72 * density).toInt()
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - downX).toInt()
                    params.y = startY + (event.rawY - downY).toInt()
                    try { windowManager.updateViewLayout(bar, params) } catch (_: Exception) {}
                    true
                }
                else -> true
            }
        }
        try {
            windowManager.addView(bar, params)
            controls = bar
            controlsParams = params
        } catch (_: Exception) {
            controls = null
            controlsParams = null
        }
    }

    fun setPaused(value: Boolean) {
        paused = value
        pauseButton?.post {
            pauseButton?.text = if (value) "استئناف" else "إيقاف مؤقت"
        }
    }

    fun dismiss() {
        removeDrawing()
        controls?.let { view ->
            try { windowManager.removeView(view) } catch (_: Exception) {}
        }
        controls = null
        controlsParams = null
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 11f
            minWidth = 0
            minimumWidth = 0
            setPadding(8, 0, 8, 0)
            setOnClickListener { action() }
        }

    private fun toggleDrawing() {
        if (drawingRoot != null) {
            removeDrawing()
            return
        }
        val density = context.resources.displayMetrics.density
        val root = FrameLayout(context)
        val canvas = AnnotationView(context)
        drawingView = canvas
        root.addView(canvas, FrameLayout.LayoutParams(-1, -1))
        val tools = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(6, 4, 6, 4)
            setBackgroundColor(Color.argb(225, 25, 28, 36))
        }
        tools.addView(makeButton("أحمر") { canvas.setColor(Color.RED) })
        tools.addView(makeButton("أصفر") { canvas.setColor(Color.YELLOW) })
        tools.addView(makeButton("أخضر") { canvas.setColor(Color.GREEN) })
        tools.addView(makeButton("تراجع") { canvas.undo() })
        tools.addView(makeButton("مسح") { canvas.clear() })
        tools.addView(makeButton("إغلاق القلم") { removeDrawing() })
        val toolParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        toolParams.topMargin = (42 * density).toInt()
        root.addView(tools, toolParams)
        val params = WindowManager.LayoutParams(
            -1,
            -1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        try {
            windowManager.addView(root, params)
            drawingRoot = root
        } catch (_: Exception) {
            drawingRoot = null
            drawingView = null
        }
    }

    private fun removeDrawing() {
        drawingRoot?.let { view ->
            try { windowManager.removeView(view) } catch (_: Exception) {}
        }
        drawingRoot = null
        drawingView = null
    }

    private class AnnotationView(context: Context) : View(context) {
        private data class Stroke(val path: Path, val paint: Paint)
        private val strokes = mutableListOf<Stroke>()
        private var currentPath: Path? = null
        private var currentColor = Color.RED
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = currentColor
            style = Paint.Style.STROKE
            strokeWidth = 7f * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun setColor(color: Int) {
            currentColor = color
            paint.color = color
        }

        fun undo() {
            if (strokes.isNotEmpty()) {
                strokes.removeAt(strokes.lastIndex)
                invalidate()
            }
        }

        fun clear() {
            strokes.clear()
            currentPath = null
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            strokes.forEach { canvas.drawPath(it.path, it.paint) }
            currentPath?.let { canvas.drawPath(it, paint) }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    currentPath = Path().apply { moveTo(event.x, event.y) }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    currentPath?.lineTo(event.x, event.y)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    currentPath?.let { path ->
                        val savedPaint = Paint(paint)
                        strokes.add(Stroke(path, savedPaint))
                    }
                    currentPath = null
                    invalidate()
                    return true
                }
            }
            return true
        }
    }
}
'''
(ROOT / "app/src/main/kotlin/com/openrecorder/app/RecorderOverlayController.kt").write_text(
    overlay_source, encoding="utf-8")

replace_once("app/src/main/AndroidManifest.xml",
             '<uses-permission android:name="android.permission.RECORD_AUDIO" />',
             '<uses-permission android:name="android.permission.RECORD_AUDIO" />\n    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />')

replace_once("app/src/main/java/com/openrecorder/app/RecordingService.java",
             "    private AudioSource audioSource = AudioSource.NONE;",
             "    private AudioSource audioSource = AudioSource.NONE;\n    private RecorderOverlayController overlayController;")

replace_once("app/src/main/java/com/openrecorder/app/RecordingService.java",
             """                setRecordingState(RecordingState.RECORDING);
                notificationManager.notify(
                        NOTIFICATION_ID,
                        createRecordingNotification(false));""",
             """                setRecordingState(RecordingState.RECORDING);
                mainHandler.post(() -> {
                    if (recorder == pendingRecorder && !stopping.get() && !finished.get()) {
                        overlayController = new RecorderOverlayController(
                                this,
                                () -> {
                                    if (paused) executor.execute(this::resumeRecording);
                                    else executor.execute(this::pauseRecording);
                                },
                                this::stopAndSave);
                        overlayController.show();
                    }
                });
                notificationManager.notify(
                        NOTIFICATION_ID,
                        createRecordingNotification(false));""")

replace_once("app/src/main/java/com/openrecorder/app/RecordingService.java",
             "            paused = true;\n            setRecordingState(RecordingState.PAUSED);",
             "            paused = true;\n            if (overlayController != null) overlayController.setPaused(true);\n            setRecordingState(RecordingState.PAUSED);")
replace_once("app/src/main/java/com/openrecorder/app/RecordingService.java",
             "            paused = false;\n            setRecordingState(RecordingState.RECORDING);",
             "            paused = false;\n            if (overlayController != null) overlayController.setPaused(false);\n            setRecordingState(RecordingState.RECORDING);")
replace_once("app/src/main/java/com/openrecorder/app/RecordingService.java",
             """        if (finished.get() || !stopping.compareAndSet(false, true)) {
            return;
        }

        Runnable scheduledStart = pendingStart;""",
             """        if (finished.get() || !stopping.compareAndSet(false, true)) {
            return;
        }
        mainHandler.post(() -> {
            if (overlayController != null) {
                overlayController.dismiss();
                overlayController = null;
            }
        });

        Runnable scheduledStart = pendingStart;""")
replace_once("app/src/main/java/com/openrecorder/app/RecordingService.java",
             """    public void onDestroy() {
        unregisterReceiver(screenOffReceiver);""",
             """    public void onDestroy() {
        if (overlayController != null) {
            overlayController.dismiss();
            overlayController = null;
        }
        unregisterReceiver(screenOffReceiver);""")

replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "import android.provider.MediaStore",
             "import android.provider.MediaStore\nimport android.provider.Settings")
replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             """    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),""",
             """    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (!Settings.canDrawOverlays(this)) {
            showToast(R.string.overlay_permission_denied, Toast.LENGTH_LONG)
        }
        ensureAudioPermissionAndRequestCapture()
    }

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),""")
replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             """            state.recordingState == RecordingState.IDLE -> {
                ensureAudioPermissionAndRequestCapture()
            }""",
             """            state.recordingState == RecordingState.IDLE -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                    overlayPermissionLauncher.launch(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName"),
                        ),
                    )
                } else {
                    ensureAudioPermissionAndRequestCapture()
                }
            }""")

replace_once("app/src/main/res/values/strings.xml",
             '    <string name="audio_source_help">',
             '    <string name="overlay_permission_denied">لم يتم منح صلاحية الظهور فوق التطبيقات؛ سيعمل التسجيل من الإشعار دون أدوات الرسم العائمة.</string>\n    <string name="audio_source_help">')
replace_english_once(
    '    <string name="audio_source_help">',
    '    <string name="overlay_permission_denied">Overlay permission was not granted. Recording will still work from the notification, without floating drawing tools.</string>\n    <string name="audio_source_help">')

# Give the studio its own Android identity so it installs beside the earlier prototype.
replace_once("app/build.gradle",
             "applicationId 'com.openrecorder.app'",
             "applicationId 'com.ibrahim.screenrecorder'")
replace_once("app/build.gradle",
             "versionCode 10005",
             "versionCode 20001")
replace_once("app/build.gradle",
             "versionName '1.0.5'",
             "versionName '2.0.0'")

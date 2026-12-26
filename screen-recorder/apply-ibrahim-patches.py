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
    static final int DEFAULT_VIDEO_BITRATE = VIDEO_BITRATE_500_KBPS;""",
"""    static final int VIDEO_BITRATE_AUTO = 0;
    static final int VIDEO_BITRATE_500_KBPS = 500_000;
    static final int VIDEO_BITRATE_750_KBPS = 750_000;
    static final int VIDEO_BITRATE_1_MBPS = 1_000_000;
    static final int VIDEO_BITRATE_1_5_MBPS = 1_500_000;
    static final int VIDEO_BITRATE_2_MBPS = 2_000_000;
    static final int VIDEO_BITRATE_4_MBPS = 4_000_000;
    static final int VIDEO_BITRATE_8_MBPS = 8_000_000;
    static final int VIDEO_BITRATE_16_MBPS = 16_000_000;
    static final int VIDEO_BITRATE_24_MBPS = 24_000_000;
    static final int DEFAULT_VIDEO_BITRATE = VIDEO_BITRATE_AUTO;""")
replace_once("app/src/main/java/com/openrecorder/app/RecordingOptions.java",
"""        if (value == VIDEO_BITRATE_4_MBPS
                || value == VIDEO_BITRATE_8_MBPS
                || value == VIDEO_BITRATE_16_MBPS
                || value == VIDEO_BITRATE_24_MBPS) {""",
"""        if (value == VIDEO_BITRATE_500_KBPS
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
    '''    <string name="video_bitrate_500">Space saver — 500 kbps</string>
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
    '    <string name="video_bitrate_auto">Auto (resolution-based)</string>\\n    <string name="video_bitrate_help">Lower bitrates save storage but can make small text and fast movement less clear.</string>')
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
    '<?xml version="1.0" encoding="utf-8"?>\\n'
    '<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\\n'
    '    <locale android:name="ar" />\\n'
    '    <locale android:name="en" />\\n'
    '</locale-config>\\n',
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
             "RecordingOptions.VIDEO_RESOLUTION_1080P,\n                RecordingOptions.DEFAULT_VIDEO_RESOLUTION")
replace_once("app/src/test/java/com/openrecorder/app/RecordingOptionsTest.java",
             "RecordingOptions.VIDEO_FRAME_RATE_AUTO,\n                RecordingOptions.DEFAULT_VIDEO_FRAME_RATE",
             "RecordingOptions.VIDEO_FRAME_RATE_30_FPS,\n                RecordingOptions.DEFAULT_VIDEO_FRAME_RATE")
replace_once("app/src/test/java/com/openrecorder/app/RecordingOptionsTest.java",
             "RecordingOptions.VIDEO_CODEC_H264,\n                RecordingOptions.DEFAULT_VIDEO_CODEC",
             "RecordingOptions.VIDEO_CODEC_H265,\n                RecordingOptions.DEFAULT_VIDEO_CODEC")
replace_once("app/src/test/java/com/openrecorder/app/RecordingOptionsTest.java",
             "RecordingOptions.VIDEO_BITRATE_AUTO,\\n                RecordingOptions.DEFAULT_VIDEO_BITRATE",
             "RecordingOptions.VIDEO_BITRATE_500_KBPS,\\n                RecordingOptions.DEFAULT_VIDEO_BITRATE")
print("Ibrahim Arabic-first low-space profile applied successfully.")

replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "import android.content.ActivityNotFoundException",
             "import android.content.ActivityNotFoundException\\nimport android.content.Context\\nimport android.content.res.Configuration")
replace_once("app/src/main/kotlin/com/openrecorder/app/MainActivity.kt",
             "import java.util.concurrent.ExecutorService",
             "import java.util.Locale\\nimport java.util.concurrent.ExecutorService")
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
             "selectedThemeIndex = appState.selectedThemeMode,\\n                            selectedLanguageIndex = if (recorderPreferences.loadAppLanguage() == \\"en\\") 1 else 0,")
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
             "    selectedThemeIndex: Int,\\n    selectedLanguageIndex: Int,")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "    onThemeSelected: (Int) -> Unit,",
             "    onThemeSelected: (Int) -> Unit,\\n    onLanguageSelected: (Int) -> Unit,")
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
             "                            onSelected = onThemeSelected,\\n                        )\\n                        SliderPreference(",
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
             "                            onSelected = onAudioSelected,\\n                        )",
             """                            onSelected = onAudioSelected,
                        )
                        Text(
                            text = stringResource(R.string.audio_source_help),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )""")
replace_once("app/src/main/kotlin/com/openrecorder/app/SettingsScreen.kt",
             "                            onSelected = onVideoBitrateSelected,\\n                        )",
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
             '        const val KEY_AUDIO_SOURCE = "audio_source"\\n        const val KEY_AUDIO_SOURCE_MIGRATED = "audio_source_migrated"\\n        const val KEY_APP_LANGUAGE = "app_language"')

replace_once("app/src/main/AndroidManifest.xml",
             "<application\\n",
             '<application\\n        android:localeConfig="@xml/locales_config"\\n')

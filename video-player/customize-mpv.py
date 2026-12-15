#!/usr/bin/env python3
from pathlib import Path
import re
import shutil
import sys

root = Path(sys.argv[1]).resolve()
overrides = Path(sys.argv[2]).resolve()

def read(rel):
    p = root / rel
    if not p.is_file():
        raise SystemExit(f"Required upstream file missing: {rel}")
    return p.read_text(encoding="utf-8")

def write(rel, data):
    p = root / rel
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(data, encoding="utf-8")

# Keep the upstream Java/Kotlin namespace (the libmpv JNI bridge relies on it),
# while assigning Ibrahim Player its own Android installation identity.
gradle_file = "app/build.gradle"
gradle = read(gradle_file)
if "applicationId 'com.ibrahim.player.mpv'" not in gradle:
    gradle, count = re.subn(
        r"(defaultConfig\s*\{)",
        r"\1\n        applicationId 'com.ibrahim.player.mpv'",
        gradle,
        count=1,
    )
    if count != 1:
        raise SystemExit("Could not set the custom application ID safely")
gradle = re.sub(r"versionCode\s+\d+", "versionCode 3", gradle, count=1)
gradle = re.sub(r'versionName\s+"[^"]+"', 'versionName "1.1.0"', gradle, count=1)
write(gradle_file, gradle)

manifest_file = "app/src/main/AndroidManifest.xml"
manifest = read(manifest_file)
manifest = manifest.replace('@mipmap/mpv_launcher_icon', '@drawable/ibrahim_launcher')
manifest = manifest.replace('android:label="@string/mpv_activity"', 'android:label="@string/mpv_activity"')
write(manifest_file, manifest)

# Install the authored home screen, iconography and palette.
for source, destination in [
    ("fragment_main_screen.xml", "app/src/main/res/layout/fragment_main_screen.xml"),
    ("player.xml", "app/src/main/res/layout/player.xml"),
    ("ibrahim_logo.xml", "app/src/main/res/drawable/ibrahim_logo.xml"),
    ("ibrahim_launcher.xml", "app/src/main/res/drawable/ibrahim_launcher.xml"),
    ("ibrahim_player_panel.xml", "app/src/main/res/drawable/ibrahim_player_panel.xml"),
    ("ibrahim_player_top_bar.xml", "app/src/main/res/drawable/ibrahim_player_top_bar.xml"),
    ("ibrahim_player_icon_button.xml", "app/src/main/res/drawable/ibrahim_player_icon_button.xml"),
    ("ibrahim_player_play_button.xml", "app/src/main/res/drawable/ibrahim_player_play_button.xml"),
    ("ibrahim_player_chip.xml", "app/src/main/res/drawable/ibrahim_player_chip.xml"),
    ("colors.xml", "app/src/main/res/values/colors.xml"),
    ("strings-ar.xml", "app/src/main/res/values-ar/strings.xml"),
    ("arrays-ar.xml", "app/src/main/res/values-ar/arrays.xml"),
    ("arrays-ar.xml", "app/src/main/res/values-ar/arrays.xml"),
]:
    destination_path = root / destination
    destination_path.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(overrides / source, destination_path)

# Install the actual launcher library into the pinned upstream application.
library_source = overrides / "IbrahimLibrary.kt"
library_destination = root / "app/src/main/java/is/xyz/mpv/IbrahimLibrary.kt"
library_destination.parent.mkdir(parents=True, exist_ok=True)
shutil.copy2(library_source, library_destination)

fragment_file = "app/src/main/java/is/xyz/mpv/MainScreenFragment.kt"
fragment = read(fragment_file)
fragment = fragment.replace(
    "class MainScreenFragment : Fragment(R.layout.fragment_main_screen) {",
    "class MainScreenFragment : Fragment(R.layout.fragment_main_screen) {\n    private lateinit var ibrahimLibrary: IbrahimLibrary"
)
fragment = fragment.replace(
    "        onConfigurationChanged(view.resources.configuration)",
    "        ibrahimLibrary = IbrahimLibrary(this, binding.root)\n        ibrahimLibrary.start()\n        onConfigurationChanged(view.resources.configuration)"
)
# The upstream optional "remember last source" switch is removed from the
# simplified Ibrahim home screen. Persist the last source automatically.
fragment = fragment.replace(
    "        if (!binding.switch1.isChecked)\n            return\n        binding.switch1.isChecked = false\n",
    ""
)
fragment = fragment.replace(
    "    override fun onResume()",
    "    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {\n        super.onRequestPermissionsResult(requestCode, permissions, grantResults)\n        if (requestCode == 4173 && ::ibrahimLibrary.isInitialized) ibrahimLibrary.onPermissionResult()\n    }\n\n    override fun onResume()"
)
fragment = fragment.replace(
    "    override fun onResume() {\n        super.onResume()",
    "    override fun onResume() {\n        super.onResume()\n        if (::ibrahimLibrary.isInitialized) ibrahimLibrary.onResume()"
)
if "ibrahimLibrary.start()" not in fragment:
    raise SystemExit("Could not safely attach Ibrahim video library to upstream launcher")
write(fragment_file, fragment)

manifest_file = "app/src/main/AndroidManifest.xml"
manifest = read(manifest_file)
permission_block = """    <uses-permission android:name="android.permission.READ_MEDIA_VIDEO" />
    <uses-permission android:name="android.permission.READ_MEDIA_VISUAL_USER_SELECTED" />
    <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32" />
"""
if "android.permission.READ_MEDIA_VIDEO" not in manifest:
    manifest = manifest.replace("<application", permission_block + "\n    <application", 1)
write(manifest_file, manifest)

# Ensure the non-Arabic locale has Ibrahim branding too.
strings_file = "app/src/main/res/values/strings.xml"
strings = read(strings_file)
strings = strings.replace('<string name="mpv_activity">mpv</string>',
                          '<string name="mpv_activity">Ibrahim Player</string>')
strings = strings.replace('<string name="label_share_intent">Play in mpv</string>',
                          '<string name="label_share_intent">Play in Ibrahim Player</string>')
strings = strings.replace('<string name="pref_header_about_mpv">About mpv</string>',
                          '<string name="pref_header_about_mpv">About Ibrahim Player</string>')
write(strings_file, strings)

# Darken the file browser theme and align its controls with the blue accent.
styles_file = "app/src/main/res/values/styles.xml"
styles = read(styles_file)
styles = styles.replace('<item name="colorPrimary">@color/primary</item>',
                        '<item name="colorPrimary">@color/primary</item>')
needle = '<style name="FilePickerTheme" parent="Theme.AppCompat">'
if needle not in styles:
    raise SystemExit("File picker theme anchor not found")
# The custom home screen uses Material 3 buttons. The upstream AppCompat-only
# picker theme causes a runtime InflateException as soon as the launcher opens.
styles = styles.replace(
    needle,
    '<style name="FilePickerTheme" parent="Theme.Material3.Dark.NoActionBar">',
    1
)
needle = '<style name="FilePickerTheme" parent="Theme.Material3.Dark.NoActionBar">'
styles = styles.replace(
    needle,
    needle + '\n        <item name="android:windowBackground">#0B111C</item>'
              '\n        <item name="android:textColorPrimary">#F4F7FD</item>'
              '\n        <item name="android:textColorSecondary">#AAB8CC</item>'
              '\n        <item name="android:statusBarColor">#0B111C</item>'
              '\n        <item name="android:navigationBarColor">#0B111C</item>',
    1
)
write(styles_file, styles)

# Make the current video title visible in the controls panel by default.
pref_ui_file = "app/src/main/res/xml/pref_ui.xml"
pref_ui = read(pref_ui_file)
match = re.search(r'<SwitchPreferenceCompat\b[^>]*android:key="display_media_title"[^>]*/>', pref_ui, re.S)
if not match:
    raise SystemExit("Could not find the upstream display_media_title preference")
pref_tag = match.group(0)
if 'android:defaultValue="false"' in pref_tag:
    pref_ui = pref_ui[:match.start()] + pref_tag.replace('android:defaultValue="false"', 'android:defaultValue="true"') + pref_ui[match.end():]
write(pref_ui_file, pref_ui)

# Build-time assertions: fail loudly if upstream changes invalidate the patch.
assert "com.ibrahim.player.mpv" in read(gradle_file)
assert '@drawable/ibrahim_launcher' in read(manifest_file)
layout = read("app/src/main/res/layout/fragment_main_screen.xml")
required_ids = ("video_grid", "video_search", "video_sort", "video_filter_group", "refresh_library")
missing_ids = [view_id for view_id in required_ids if f'@+id/{view_id}' not in layout]
if missing_ids:
    raise SystemExit("Ibrahim library layout is missing required view IDs: " + ", ".join(missing_ids))
assert (root / "app/src/main/jniLibs/arm64-v8a").is_dir()
print("Ibrahim Player branding and home-screen customization applied.")

# Add a live diagnostics panel that reads properties from the running MPV engine.
mpv_activity_file = "app/src/main/java/is/xyz/mpv/MPVActivity.kt"
mpv_activity = read(mpv_activity_file)
if "private fun toggleIbrahimDiagnostics()" not in mpv_activity:
    mpv_activity = mpv_activity.replace(
        "            topMenuBtn.setOnClickListener { openTopMenu() }",
        "            topMenuBtn.setOnClickListener { openTopMenu() }" + chr(10) + "            diagnosticsBtn.setOnClickListener { toggleIbrahimDiagnostics() }"
    )
    marker = "    private fun updateStats() {"
    diagnostics_code = '''
    private var ibrahimCpuLastMs = 0L
    private var ibrahimWallLastMs = 0L
    private val ibrahimDiagnosticsTick = object : Runnable {
        override fun run() {
            if (binding.diagnosticsPanel.visibility != View.VISIBLE) return
            updateIbrahimDiagnostics()
            eventUiHandler.postDelayed(this, 1000L)
        }
    }

    private fun toggleIbrahimDiagnostics() {
        val panel = binding.diagnosticsPanel
        if (panel.visibility == View.VISIBLE) {
            panel.visibility = View.GONE
            eventUiHandler.removeCallbacks(ibrahimDiagnosticsTick)
        } else {
            panel.visibility = View.VISIBLE
            ibrahimCpuLastMs = android.os.Process.getElapsedCpuTime()
            ibrahimWallLastMs = android.os.SystemClock.elapsedRealtime()
            updateIbrahimDiagnostics()
            eventUiHandler.postDelayed(ibrahimDiagnosticsTick, 1000L)
        }
    }

    private fun updateIbrahimDiagnostics() {
        if (isFinishing) return
        val codec = MPVLib.getPropertyString("video-codec")
            ?: MPVLib.getPropertyString("video-codec-name") ?: "غير متاح"
        val hwdec = MPVLib.getPropertyString("hwdec-current")
        val decodePath = when {
            hwdec.isNullOrBlank() -> "غير متاح"
            hwdec == "no" -> "برمجي"
            else -> "عتادي: " + hwdec
        }
        val decoderName = MPVLib.getPropertyString("current-tracks/video/decoder-desc")
            ?: MPVLib.getPropertyString("video-decoder") ?: "غير متاح من المحرك"
        val fps = MPVLib.getPropertyDouble("estimated-vf-fps")
            ?: player.estimatedVfFps.takeIf { it > 0 }?.toDouble()
        val drops = MPVLib.getPropertyInt("decoder-frame-drop-count")
            ?: MPVLib.getPropertyInt("frame-drop-count")
        val w = MPVLib.getPropertyInt("video-params/w")
        val h = MPVLib.getPropertyInt("video-params/h")
        val speed = MPVLib.getPropertyDouble("speed") ?: 1.0
        val cpuNow = android.os.Process.getElapsedCpuTime()
        val wallNow = android.os.SystemClock.elapsedRealtime()
        val wallDelta = (wallNow - ibrahimWallLastMs).coerceAtLeast(1L)
        val cpuDelta = (cpuNow - ibrahimCpuLastMs).coerceAtLeast(0L)
        val cpuPct = (cpuDelta.toDouble() / wallDelta.toDouble() /
            Runtime.getRuntime().availableProcessors() * 100.0).coerceIn(0.0, 100.0)
        ibrahimCpuLastMs = cpuNow
        ibrahimWallLastMs = wallNow
        val ramMb = android.os.Debug.getPss() / 1024
        val resolution = if (w != null && h != null) w.toString() + "×" + h else "غير متاح"
        val fpsText = fps?.let { String.format(java.util.Locale.US, "%.2f إطار/ث", it) } ?: "غير متاح"
        val dropText = drops?.toString() ?: "غير متاح"
        binding.diagnosticsPanel.text = "تشخيص التشغيل المباشر\\n" +
            "الترميز: " + codec + "\\n" +
            "مسار الفك: " + decodePath + "\\n" +
            "اسم المفكك: " + decoderName + "\\n" +
            "الدقة: " + resolution + "\\n" +
            "معدل الإطارات: " + fpsText + "\\n" +
            "الإطارات المتروكة: " + dropText + "\\n" +
            "سرعة التشغيل: " + String.format(java.util.Locale.US, "%.2f×", speed) + "\\n" +
            "استهلاك المعالج: " + String.format(java.util.Locale.US, "%.1f%%", cpuPct) + "\\n" +
            "ذاكرة التطبيق: " + ramMb + " MB\\n\\n" +
            "قد لا يكشف المحرك اسم المفكك الداخلي في كل الترميزات."
    }

'''
    if marker not in mpv_activity:
        raise SystemExit("MPVActivity diagnostics insertion point missing")
    mpv_activity = mpv_activity.replace(marker, diagnostics_code + marker)
    if "diagnosticsBtn.setOnClickListener" not in mpv_activity:
        raise SystemExit("Could not attach diagnostics button")
    write(mpv_activity_file, mpv_activity)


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
gradle = re.sub(r"versionCode\s+\d+", "versionCode 2", gradle, count=1)
gradle = re.sub(r'versionName\s+"[^"]+"', 'versionName "1.0.1"', gradle, count=1)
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
]:
    destination_path = root / destination
    destination_path.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(overrides / source, destination_path)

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
assert 'مشغّل الفيديو' in read("app/src/main/res/layout/fragment_main_screen.xml")
assert (root / "app/src/main/jniLibs/arm64-v8a").is_dir()
print("Ibrahim Player branding and home-screen customization applied.")

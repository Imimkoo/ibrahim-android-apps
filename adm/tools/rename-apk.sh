#!/usr/bin/env bash
set -euo pipefail

# Personal UI customization:
# - application label: Ibrahim ADM
# - Arabic app locale (Android 13+)
# - one-time Arabic welcome screen
# Does not patch advertising, billing, Pro entitlements, DRM, or integrity checks.

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 input.apk 'Ibrahim ADM'"
  exit 2
fi

INPUT="$(realpath "$1")"
APP_LABEL="$2"
WORK="${WORK_DIR:-$PWD/adm-work}"
OUT="${OUTPUT_APK:-$PWD/Ibrahim-ADM-customized.apk}"
APKEDITOR_JAR="${APKEDITOR_JAR:-${RUNNER_TEMP:-/tmp}/APKEditor.jar}"
ANDROID_JAR="${ANDROID_JAR:-${ANDROID_HOME:-}/platforms/android-35/android.jar}"
BUILD_TOOLS="${BUILD_TOOLS:-${ANDROID_HOME:-}/build-tools/35.0.0}"

command -v java >/dev/null || { echo "Missing Java"; exit 1; }
command -v javac >/dev/null || { echo "Missing javac"; exit 1; }
command -v zipalign >/dev/null || { echo "Missing Android build-tools (zipalign)"; exit 1; }
command -v apksigner >/dev/null || { echo "Missing Android build-tools (apksigner)"; exit 1; }
[[ -f "$APKEDITOR_JAR" ]] || { echo "APKEditor JAR not found: $APKEDITOR_JAR"; exit 1; }
[[ -f "$ANDROID_JAR" ]] || { echo "Android platform android.jar not found: $ANDROID_JAR"; exit 1; }
[[ -x "$BUILD_TOOLS/d8" ]] || { echo "D8 compiler not found: $BUILD_TOOLS/d8"; exit 1; }
[[ -f "$INPUT" ]] || { echo "Input APK not found: $INPUT"; exit 1; }

rm -rf "$WORK"
mkdir -p "$WORK"

echo "Decoding ADM resources and manifest with APKEditor..."
java -Xmx4g -jar "$APKEDITOR_JAR" d -t xml -dex -i "$INPUT" -o "$WORK/decoded"

# Inspect ADM-owned source call sites before changing ad visibility.
# Read-only decompilation; it does not modify the APK.
if [[ -n "\${JADX_BIN:-}" && -x "\${JADX_BIN}" ]]; then
  echo "Decompiling ADM code for ad placement analysis..."
  if "$JADX_BIN" --no-res --show-bad-code -d "$WORK/jadx" "$INPUT" >/dev/null 2>&1; then
    python3 - "$WORK/jadx/sources/com/dv/get" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
pattern = re.compile(
    r"Appodeal|AppLovin|MobileAds|InterstitialAd|RewardedAd|"
    r"AdView|BannerView|NativeAd|Mrec|loadAd|showAd|cache\\(",
    re.IGNORECASE,
)
if not root.exists():
    print("ADM package source folder not found in JADX output:", root)
    raise SystemExit(0)
files = sorted(root.rglob("*.java"))
count = 0
print("=== ADM-owned ad initialization / display call sites ===")
for path in files:
    try:
        lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
    except OSError:
        continue
    found = [i for i, line in enumerate(lines) if pattern.search(line)]
    if not found:
        continue
    print("CLASS:", path.relative_to(root))
    shown = set()
    for i in found:
        for n in range(max(0, i - 2), min(len(lines), i + 3)):
            if n not in shown:
                print(f"{n + 1}: {lines[n][:260]}")
                shown.add(n)
        count += 1
        if count >= 120:
            break
    if count >= 120:
        break
if count == 0:
    print("No explicit ad SDK calls found in com.dv.get; check other ADM-owned packages.")
print("=== End ADM-owned ad call site report ===")
PY
  else
    echo "JADX could not decompile this source variant; continuing normal build."
  fi
else
  echo "JADX not configured; skipping ADM-owned ad call site analysis."
fi

[[ -f "$WORK/decoded/AndroidManifest.xml" ]] || {
  echo "APKEditor did not produce AndroidManifest.xml."
  exit 1
}

# Print the real ad configuration, not only SDK classes. Read-only.
python3 - "$WORK/decoded" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(sys.argv[1])
manifest_path = root / "AndroidManifest.xml"
android = "{http://schemas.android.com/apk/res/android}"
print("=== App advertising configuration ===")
try:
    app = ET.parse(manifest_path).getroot().find("application")
    for item in app.findall("meta-data"):
        name = item.get(android + "name", "")
        if re.search(r"ad|appodeal|applovin|mobileads", name, re.I):
            print("manifest-meta:", name,
                  "value=", item.get(android + "value"),
                  "resource=", item.get(android + "resource"))
except Exception as exc:
    print("manifest metadata inspection failed:", exc)

for path in sorted(root.rglob("*.xml")):
    if path.name == "AndroidManifest.xml":
        continue
    try:
        raw = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        continue
    for line in raw.splitlines():
        if re.search(r"appodeal|applovin|ca-app-pub-|ad.?unit|ad.?key|advertis", line, re.I):
            print(f"resource {path.relative_to(root)}:", line.strip()[:240])

for dex in sorted((root / "dex").glob("classes*.dex")):
    try:
        raw = dex.read_bytes()
    except OSError:
        continue
    chunks = [x.decode("ascii", "ignore") for x in re.findall(rb"[ -~]{5,}", raw)]
    selected = set()
    for value in chunks:
        if re.search(r"appodeal|applovin|ca-app-pub-|ad.?unit|ad.?key|"
                     r"com/dv/|com\.dv\.|com/appodeal/", value, re.I):
            selected.add(value[:240])
    print(f"DEX {dex.name}: {len(raw)} bytes; {len(selected)} relevant strings")
    for value in sorted(selected)[:100]:
        print("dex-config:", value)
    ids = sorted(set(re.findall(
        r"ca-app-pub-[0-9]{8,20}/[0-9]{5,25}", "\\n".join(chunks)
    )))
    for value in ids:
        print("admob-unit-id:", value)
print("=== End app advertising configuration ===")
PY

# Read-only inventory of advertising SDKs and placements already in the APK.
# This diagnostic does not remove, disable, or alter advertising code.
python3 - "$WORK/decoded" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
needles = re.compile(
    r"admob|google.{0,16}ads|facebook.{0,16}ads|applovin|unityads|"
    r"ironsource|startapp|yandex.{0,16}ads|inmobi|adview|adunit|"
    r"ad_unit|native.?ad|interstitial|banner.?ad|adsdk|advertis|promotion",
    re.IGNORECASE,
)
hits = set()
for path in root.rglob("*"):
    if not path.is_file() or path.suffix.lower() not in {
        ".dex", ".xml", ".json", ".txt", ".html", ".js"
    }:
        continue
    try:
        raw = path.read_bytes()
    except OSError:
        continue
    for chunk in re.findall(rb"[ -~]{5,}", raw):
        value = chunk.decode("ascii", "ignore")
        if needles.search(value):
            hits.add(f"{path.relative_to(root)} :: {value[:220]}")
            if len(hits) >= 180:
                break
    if len(hits) >= 180:
        break

print("=== Existing advertising SDK / placement inventory (read-only) ===")
if hits:
    for item in sorted(hits):
        print(item)
else:
    print("No recognizable advertising SDK or placement strings found in decoded files.")
print("=== End advertising inventory; no advertising code was changed ===")
PY

python3 - "$WORK/decoded" "$WORK/original-launcher.txt" "$APP_LABEL" <<'PY'
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(sys.argv[1])
manifest_path = root / "AndroidManifest.xml"
launcher_out = Path(sys.argv[2])
label = sys.argv[3]

ANDROID_URI = "http://schemas.android.com/apk/res/android"
ANDROID = "{" + ANDROID_URI + "}"
ET.register_namespace("android", ANDROID_URI)

tree = ET.parse(manifest_path)
manifest = tree.getroot()

package = manifest.get("package")
if package != "com.dv.adm":
    raise SystemExit(f"Unexpected package identity: {package!r}")

if manifest.get(ANDROID + "versionCode") != "140044":
    raise SystemExit("Unexpected ADM version code; expected 140044.")

application = manifest.find("application")
if application is None:
    raise SystemExit("Manifest has no application element.")

def full_class_name(name):
    if not name:
        raise SystemExit("Launcher component has no android:name.")
    if name.startswith("."):
        return package + name
    if "." not in name:
        return package + "." + name
    return name

launchers = []
for component in list(application):
    if component.tag.rsplit("}", 1)[-1] not in ("activity", "activity-alias"):
        continue
    for intent_filter in list(component):
        if intent_filter.tag.rsplit("}", 1)[-1] != "intent-filter":
            continue
        actions = {
            child.get(ANDROID + "name")
            for child in list(intent_filter)
            if child.tag.rsplit("}", 1)[-1] == "action"
        }
        categories = {
            child.get(ANDROID + "name")
            for child in list(intent_filter)
            if child.tag.rsplit("}", 1)[-1] == "category"
        }
        if "android.intent.action.MAIN" in actions and "android.intent.category.LAUNCHER" in categories:
            launchers.append((component, intent_filter))

if not launchers:
    raise SystemExit("No original launcher component was found.")

# Some ADM builds expose both an Activity and an activity-alias as launchers.
# Prefer a concrete Activity, then remove launcher filters from all old
# components so the new welcome activity becomes the sole launcher entry.
concrete = [item for item in launchers if item[0].tag.rsplit("}", 1)[-1] == "activity"]
chosen = concrete[0] if concrete else launchers[0]
original_component, _ = chosen
original_launcher = full_class_name(original_component.get(ANDROID + "name"))
launcher_out.write_text(original_launcher, encoding="utf-8")

for component, intent_filter in launchers:
    component.remove(intent_filter)
print("Found launcher components:")
for component, _ in launchers:
    print(" -", component.tag.rsplit("}", 1)[-1], component.get(ANDROID + "name"))
print("Using original launcher:", original_launcher)

application.set(ANDROID + "label", label)

# Keep the original launcher activity intact; route the launcher icon through
# a small first-run activity that opens the original screen after confirmation.
welcome = ET.Element("activity", {
    ANDROID + "name": ".IbrahimWelcomeActivity",
    ANDROID + "exported": "true",
    ANDROID + "label": label,
})
intent_filter = ET.SubElement(welcome, "intent-filter")
ET.SubElement(intent_filter, "action", {
    ANDROID + "name": "android.intent.action.MAIN",
})
ET.SubElement(intent_filter, "category", {
    ANDROID + "name": "android.intent.category.LAUNCHER",
})
application.append(welcome)

tree.write(manifest_path, encoding="utf-8", xml_declaration=True)
print("Original launcher:", original_launcher)
print("Added one-time welcome launcher.")
PY

ORIGINAL_LAUNCHER="$(cat "$WORK/original-launcher.txt")"

echo "Compiling the one-time Arabic welcome activity..."
mkdir -p "$WORK/welcome-src/com/dv/adm" "$WORK/welcome-classes" "$WORK/welcome-dex"
cat > "$WORK/welcome-src/com/dv/adm/IbrahimWelcomeActivity.java" <<'JAVA'
package com.dv.adm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import java.lang.reflect.Method;

public final class IbrahimWelcomeActivity extends Activity {
    private static final String PREFS = "ibrahim_adm_customization";
    private static final String WELCOME_DONE = "welcome_done";
    private static final String ARABIC_SET = "arabic_locale_set";
    private static final String ORIGINAL_LAUNCHER = "__ORIGINAL_LAUNCHER__";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        final SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        if (!prefs.getBoolean(ARABIC_SET, false)) {
            prefs.edit().putBoolean(ARABIC_SET, true).apply();
            setArabicAppLocale();
        }

        if (prefs.getBoolean(WELCOME_DONE, false)) {
            openOriginalScreen(prefs, false);
            return;
        }

        new AlertDialog.Builder(this)
            .setTitle("مرحبًا إبراهيم")
            .setMessage("كل الحب ❤️")
            .setCancelable(false)
            .setPositiveButton("ابدأ العمل", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    openOriginalScreen(prefs, true);
                }
            })
            .show();
    }

    private void setArabicAppLocale() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        try {
            Object manager = getSystemService("locale");
            if (manager == null) return;
            Class<?> managerClass = Class.forName("android.app.LocaleManager");
            Method setter = managerClass.getMethod("setApplicationLocales", LocaleList.class);
            setter.invoke(manager, LocaleList.forLanguageTags("ar"));
        } catch (Exception ignored) {
            // The welcome itself remains Arabic; the app will use its resource fallback.
        }
    }

    private void openOriginalScreen(SharedPreferences prefs, boolean markDone) {
        try {
            Intent intent = new Intent();
            intent.setClassName(getPackageName(), ORIGINAL_LAUNCHER);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(intent);
            if (markDone) {
                prefs.edit().putBoolean(WELCOME_DONE, true).apply();
            }
            finish();
        } catch (Exception error) {
            new AlertDialog.Builder(this)
                .setTitle("تعذر فتح ADM")
                .setMessage("لم أتمكن من فتح الشاشة الرئيسية. أعد تشغيل التطبيق.")
                .setPositiveButton("حسنًا", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .show();
        }
    }
}
JAVA

ORIGINAL_LAUNCHER="$ORIGINAL_LAUNCHER" python3 - "$WORK/welcome-src/com/dv/adm/IbrahimWelcomeActivity.java" <<'PY'
import os, sys
from pathlib import Path
p = Path(sys.argv[1])
s = p.read_text(encoding="utf-8")
name = os.environ["ORIGINAL_LAUNCHER"]
if not name or "__ORIGINAL_LAUNCHER__" not in s:
    raise SystemExit("Could not insert original launcher name.")
p.write_text(s.replace("__ORIGINAL_LAUNCHER__", name), encoding="utf-8")
PY

javac -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR" \
  -d "$WORK/welcome-classes" \
  "$WORK/welcome-src/com/dv/adm/IbrahimWelcomeActivity.java"

"$BUILD_TOOLS/d8" --min-api 29 --lib "$ANDROID_JAR" \
  --output "$WORK/welcome-dex" \
  $(find "$WORK/welcome-classes" -type f -name '*.class' | sort)

[[ -f "$WORK/welcome-dex/classes.dex" ]] || {
  echo "D8 did not produce classes.dex for the welcome activity."
  exit 1
}

# APKEditor -dex preserves raw DEX files inside the decoded package tree.
# Insert the welcome class beside ADM's original DEX files, after their highest index.
mapfile -t ORIGINAL_DEX_FILES < <(find "$WORK/decoded" -type f -name 'classes*.dex' | sort)
if [[ ${#ORIGINAL_DEX_FILES[@]} -eq 0 ]]; then
  echo "Could not locate the original ADM DEX files after APKEditor decode."
  find "$WORK/decoded" -maxdepth 6 -type f | head -n 160
  exit 1
fi

DEX_DIR="$(dirname "${ORIGINAL_DEX_FILES[0]}")"
MAX_DEX=1
for dex_file in "${ORIGINAL_DEX_FILES[@]}"; do
  if [[ "$(dirname "$dex_file")" != "$DEX_DIR" ]]; then
    echo "Original ADM DEX files are in multiple locations; refusing an ambiguous insert."
    printf '%s\n' "${ORIGINAL_DEX_FILES[@]}"
    exit 1
  fi
  base="$(basename "$dex_file")"
  if [[ "$base" == "classes.dex" ]]; then
    number=1
  else
    number="$(sed -E 's/^classes([0-9]+)\.dex$/\1/' <<< "$base")"
  fi
  if [[ "$number" =~ ^[0-9]+$ ]] && (( number > MAX_DEX )); then
    MAX_DEX="$number"
  fi
done

NEXT_DEX=$((MAX_DEX + 1))
cp "$WORK/welcome-dex/classes.dex" "$DEX_DIR/classes${NEXT_DEX}.dex"
echo "Original ADM DEX files:"
printf ' - %s\n' "${ORIGINAL_DEX_FILES[@]}"
echo "Added welcome activity as $DEX_DIR/classes${NEXT_DEX}.dex"

echo "Rebuilding standalone APK..."
java -Xmx4g -jar "$APKEDITOR_JAR" b -i "$WORK/decoded" -o "$WORK/rebuilt-unsigned.apk"
zipalign -f -p 4 "$WORK/rebuilt-unsigned.apk" "$WORK/aligned.apk"

KEYSTORE="${KEYSTORE:-$PWD/adm-test-key.jks}"
ALIAS="${KEY_ALIAS:-admtest}"
STOREPASS="${KEYSTORE_PASSWORD:-changeit}"
KEYPASS="${KEY_PASSWORD:-$STOREPASS}"

if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$STOREPASS" -keypass "$KEYPASS" \
    -dname "CN=Ibrahim ADM Test,O=Personal,C=EG"
  echo "WARNING: this run generated a temporary test key. Keep the keystore private for future updates."
fi

apksigner sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" \
  --ks-pass "pass:$STOREPASS" --key-pass "pass:$KEYPASS" \
  --out "$OUT" "$WORK/aligned.apk"
apksigner verify --verbose "$OUT"

echo "Verifying final APK with APKEditor..."
java -Xmx4g -jar "$APKEDITOR_JAR" d -t xml -dex -i "$OUT" -o "$WORK/final-check"

APP_LABEL="$APP_LABEL" python3 - "$WORK/final-check/AndroidManifest.xml" "$WORK/final-check" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

android = "{http://schemas.android.com/apk/res/android}"
root = ET.parse(sys.argv[1]).getroot()
if root.get("package") != "com.dv.adm":
    raise SystemExit("Final APK package identity check failed.")
if root.get(android + "versionCode") != "140044":
    raise SystemExit("Final APK version code check failed.")

application = root.find("application")
if application is None or application.get(android + "label") != os.environ["APP_LABEL"]:
    raise SystemExit("Final APK application label verification failed.")

activities = [
    x for x in list(application)
    if x.tag.rsplit("}", 1)[-1] == "activity"
    and x.get(android + "name") == ".IbrahimWelcomeActivity"
]
if len(activities) != 1:
    raise SystemExit("Final APK welcome activity is missing.")
decoded_root = Path(sys.argv[2])
arabic_values = [
    p for p in decoded_root.rglob("*")
    if p.is_dir() and p.name.startswith("values-ar")
]
if not arabic_values:
    raise SystemExit("Final APK Arabic translation resources are missing.")

print("Final APK verified: package com.dv.adm, version 140044, label " + os.environ["APP_LABEL"])
print("Welcome activity and Arabic translation resources are present.")
PY

echo "Created: $OUT"
echo "Paid Pro features, advertising, billing, DRM, and license checks were not modified."
echo "A re-signed APK cannot update the developer-signed ADM installation."

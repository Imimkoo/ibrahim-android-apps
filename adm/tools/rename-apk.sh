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

# Inspect the app launcher class first. A full decompile of a multi-dex
# commercial package can stop on unrelated SDK code, so restrict this pass
# to the app-owned entry activity and keep the actual diagnostic output.
if [[ -n "${JADX_BIN:-}" && -x "${JADX_BIN}" ]]; then
  echo "Inspecting ADM launcher class with JADX..."
  JADX_LOG="$WORK/jadx-main.log"
  if timeout 150s "$JADX_BIN" --no-res --show-bad-code \
      --decompilation-mode simple --threads-count 2 \
      --single-class com.dv.get.Main \
      -d "$WORK/jadx-main" "$INPUT" >"$JADX_LOG" 2>&1; then
    echo "JADX single-class analysis succeeded."
  else
    echo "JADX single-class analysis returned a diagnostic; continuing with any output."
    tail -n 100 "$JADX_LOG" || true
  fi

  python3 - "$WORK/jadx-main" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
pattern = re.compile(
    r"Appodeal|AppLovin|MobileAds|InterstitialAd|RewardedAd|"
    r"AdView|BannerView|NativeAd|Mrec|loadAd|showAd|cache\(",
    re.IGNORECASE,
)
files = sorted(root.rglob("*.java")) if root.exists() else []
print("=== ADM launcher class source / ad call sites ===")
if not files:
    print("No Java source emitted for the launcher class.")
for path in files:
    lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
    print("CLASS:", path.relative_to(root))
    matched = [i for i, line in enumerate(lines) if pattern.search(line)]
    if not matched:
        print("No direct ad SDK call in this class.")
    shown = set()
    for i in matched:
        for n in range(max(0, i - 3), min(len(lines), i + 4)):
            if n not in shown:
                print(f"{n + 1}: {lines[n][:260]}")
                shown.add(n)
print("=== End launcher class report ===")

# Print the app's own manifest components and DEX class descriptors. These
# identify the classes that own the drawer, settings screens, and ad startup.
import xml.etree.ElementTree as ET
manifest = root.parent / "decoded" / "AndroidManifest.xml"
if manifest.exists():
    android = "{http://schemas.android.com/apk/res/android}"
    try:
        app = ET.parse(manifest).getroot().find("application")
        if app is not None:
            print("APP-APPLICATION-CLASS:", app.get(android + "name"))
            for item in list(app):
                kind = item.tag.rsplit("}", 1)[-1]
                name = item.get(android + "name", "")
                if kind in ("activity", "activity-alias", "service", "receiver", "provider") and name.startswith("com.dv."):
                    print("APP-COMPONENT:", kind, name)
    except Exception as exc:
        print("Manifest component scan failed:", exc)

classes = set()
for dex in sorted((root.parent / "decoded" / "dex").glob("classes*.dex")):
    raw = dex.read_bytes()
    for value in re.findall(rb"Lcom/dv/get(?:/[A-Za-z0-9_$]+)+;", raw):
        classes.add(value.decode("ascii").strip("L;").replace("/", "."))
print("=== APP-OWNED DEX CLASS DESCRIPTORS ===")
for name in sorted(classes)[:260]:
    print("APP-CLASS:", name)
print("APP-CLASS-COUNT:", len(classes))
PY

  # Inspect the app-level Application, settings screen, and drawer classes.
  # Each pass targets one app-owned class so unrelated SDK failures do not
  # prevent inspection of the code we need to change.
  for TARGET_CLASS in \
      com.dv.get.AApp \
      com.dv.get.Web \
      com.dv.get.Main \
      com.dv.get.Pref \
      com.appodeal.ads.Appodeal \
      com.appodeal.ads.i \
      defpackage.ap5; do
      com.dv.get.all.support.drawer.a \
      com.dv.get.all.support.drawer.b \
      com.dv.get.all.MyActivity \
      defpackage.ig0 \
      defpackage.ag3 \
      defpackage.o23 \
      com.dv.get.AProp; do
    TARGET_SAFE="${TARGET_CLASS//./_}"
    TARGET_DIR="$WORK/jadx-target-$TARGET_SAFE"
    TARGET_LOG="$WORK/jadx-target-$TARGET_SAFE.log"
    echo "Inspecting ADM class: $TARGET_CLASS"
    if timeout 45s "$JADX_BIN" --no-res --show-bad-code \
        --decompilation-mode simple --threads-count 2 \
        --single-class "$TARGET_CLASS" \
        -d "$TARGET_DIR" "$INPUT" >"$TARGET_LOG" 2>&1; then
      echo "JADX class extraction succeeded: $TARGET_CLASS"
    else
      echo "JADX class extraction returned diagnostics: $TARGET_CLASS"
      tail -n 12 "$TARGET_LOG" || true
    fi

    python3 - "$TARGET_CLASS" "$TARGET_DIR" <<'PY'
import re
import sys
from pathlib import Path

target, root = sys.argv[1], Path(sys.argv[2])
pattern = re.compile(
    r"Appodeal|AppLovin|MobileAds|Interstitial|Rewarded|Banner|NativeAd|"
    r"adType|adunit|adUnit|adsEnabled|showAd|hideAd|loadAd|cache\(|"
    r"onCreate|onResume|onPause|onStart|onStop|Drawer|menu|"
    r"ads|advertis|initialize|init\(",
    re.IGNORECASE,
)
files = sorted(root.rglob("*.java")) if root.exists() else []
print("=== TARGET CLASS REPORT:", target, "===")
if not files:
    print("No source file emitted.")
for path in files:
    lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
    print("SOURCE:", path.relative_to(root), "lines:", len(lines))
    found = [i for i, line in enumerate(lines) if pattern.search(line)]
    shown = set()
    for i in found[:90]:
        for n in range(max(0, i - 2), min(len(lines), i + 3)):
            if n not in shown:
                print(f"{n + 1}: {lines[n][:260]}")
                shown.add(n)
print("=== END TARGET CLASS REPORT ===")
PY
  done

  # Inspect the browser class' Appodeal type import and all of its uses.
  WEB_SOURCE="$WORK/jadx-target-com_dv_get_Web/sources/com/dv/get/Web.java"
  if [[ -f "$WEB_SOURCE" ]]; then
    python3 - "$WEB_SOURCE" <<'PY'
import re
import sys
from pathlib import Path

path = Path(sys.argv[1])
lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
print("=== WEB CLASS: FIELD TYPES, METHODS AND AD-RELATED LOGIC ===")
print("SOURCE LINES:", len(lines))
print("--- Class header and fields ---")
for n, line in enumerate(lines[:300], 1):
    if n <= 60 or re.search(r"^\s*(public|private|protected)\s+(static\s+)?(final\s+)?[A-Za-z_$][\w.$<>?\[\]]*\s+[A-Za-z_$][\w$]*\s*(=|;)", line):
        print(f"{n}: {line[:260]}")
print("--- All method declarations ---")
for n, line in enumerate(lines, 1):
    if re.search(r"^\s*(public|private|protected)\s+(static\s+)?[^=;]+\([^;]*\)\s*(throws [^{]+)?\{?\s*$", line):
        print(f"{n}: {line[:260]}")
print("--- Appodeal type and ad-related references ---")
pattern = re.compile(
    r"com\.appodeal|\bi\s+[A-Za-z_$][\w$]*|\bi\s*\.|"
    r"Appodeal|banner|adUnit|adunit|loadAd|showAd|cacheAd|"
    r"Interstitial|Rewarded|NativeAd|AdView|Mrec",
    re.IGNORECASE,
)
found = [i for i, line in enumerate(lines) if pattern.search(line)]
shown = set()
for i in found:
    for n in range(max(0, i - 2), min(len(lines), i + 3)):
        if n not in shown:
            print(f"{n + 1}: {lines[n][:280]}")
            shown.add(n)
print("--- END WEB CLASS REPORT ---")
PY
  else
    echo "Web.java source unavailable for the targeted class report."
  fi

  # A full-pass decompile may fail on unrelated SDK methods, but JADX often
  # leaves useful app-owned sources behind. Always inspect partial output.
  echo "Running a best-effort full DEX source scan for app-owned ad call sites..."
  FULL_DIR="$WORK/jadx-full"
  FULL_LOG="$WORK/jadx-full.log"
  timeout 150s "$JADX_BIN" --no-res --show-bad-code \
      --decompilation-mode simple --threads-count 2 \
      -d "$FULL_DIR" "$INPUT" >"$FULL_LOG" 2>&1 || true
  echo "Full JADX log tail:"
  tail -n 24 "$FULL_LOG" || true

  python3 - "$FULL_DIR" <<'PY'
import re
import sys
from pathlib import Path

root = Path(sys.argv[1])
pattern = re.compile(
    r"Appodeal|com\.google\.android\.gms\.ads|MobileAds|AdView|"
    r"AdLoader|AdRequest|AppLovin|MaxAd|InterstitialAd|RewardedAd|"
    r"NativeAd|Mrec|adView|adUnit|loadAd|show\(",
    re.IGNORECASE,
)
files = []
if root.exists():
    for p in root.rglob("*.java"):
        rel = p.relative_to(root).as_posix()
        if rel.startswith(("sources/defpackage/", "sources/com/dv/get/")):
            files.append(p)
hits = 0
print("=== APP-OWNED AD SDK REFERENCES (FULL/PARTIAL DEX SCAN) ===")
for path in sorted(files):
    try:
        lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
    except OSError:
        continue
    indexes = [i for i, line in enumerate(lines) if pattern.search(line)]
    if not indexes:
        continue
    print("OWNER CLASS:", path.relative_to(root))
    shown = set()
    for i in indexes:
        for n in range(max(0, i - 3), min(len(lines), i + 4)):
            if n not in shown:
                print(f"{n + 1}: {lines[n][:260]}")
                shown.add(n)
        hits += 1
        if hits >= 160:
            break
    if hits >= 160:
        break
if hits == 0:
    print("No direct Appodeal/AdMob/AppLovin show calls found in the main app source folders.")
print("=== END APP-OWNED AD SDK REFERENCES ===")
PY
else
  echo "JADX not configured; skipping ADM-owned ad call site analysis."
fi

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

# Read-only inspection of the actual advertising IDs and initialization hints.
python3 - "$WORK/decoded" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(sys.argv[1])
android = "{http://schemas.android.com/apk/res/android}"
print("=== APP AD CONFIGURATION (READ ONLY) ===")
manifest = root / "AndroidManifest.xml"
try:
    app = ET.parse(manifest).getroot().find("application")
    if app is not None:
        for meta in app.findall("meta-data"):
            name = meta.get(android + "name", "")
            value = meta.get(android + "value", "")
            resource = meta.get(android + "resource", "")
            if re.search(r"ad|appodeal|applovin|mobileads|advertis", name, re.I):
                print("MANIFEST-META:", name, "VALUE:", value, "RESOURCE:", resource)
except Exception as exc:
    print("Manifest metadata scan failed:", exc)

text_pattern = re.compile(
    r"appodeal|app.?key|ad.?unit|ca-app-pub|admob|applovin|"
    r"adsdk|advertis|interstitial|rewarded|native.?ad|banner.?ad",
    re.I,
)
for path in sorted((root / "resources").rglob("*.xml")) if (root / "resources").exists() else []:
    try:
        text = path.read_text(encoding="utf-8", errors="ignore")
    except OSError:
        continue
    for n, line in enumerate(text.splitlines(), 1):
        if text_pattern.search(line):
            print(f"RESOURCE {path.relative_to(root)}:{n}:", line.strip()[:240])

for dex in sorted((root / "dex").glob("classes*.dex")) if (root / "dex").exists() else []:
    try:
        raw = dex.read_bytes()
    except OSError:
        continue
    strings = [x.decode("ascii", "ignore") for x in re.findall(rb"[ -~]{5,}", raw)]
    printed = set()
    for value in strings:
        if text_pattern.search(value):
            printed.add(value[:240])
    for value in sorted(printed)[:80]:
        print("DEX-CONFIG", dex.name + ":", value)
    unit_ids = sorted(set(re.findall(
        r"ca-app-pub-[0-9]{8,20}/[0-9]{5,25}", "\n".join(strings)
    )))
    for value in unit_ids:
        print("ADMOB-AD-UNIT:", value)
    keys = sorted(set(re.findall(r"(?i)\b[a-f0-9]{32}\b", "\n".join(strings))))
    for value in keys[:30]:
        print("DEX-32HEX-CANDIDATE:", value)
print("=== END APP AD CONFIGURATION ===")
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

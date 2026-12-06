#!/usr/bin/env bash
set -euo pipefail

# Resource-only app-label customization.
# Requires Java, APKEditor 1.4.9, and Android build-tools (zipalign + apksigner).
# Does not patch ads, billing, subscriptions, DRM, or integrity checks.

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 input.apk 'Ibrahim ADM'"
  exit 2
fi

INPUT="$(realpath "$1")"
APP_LABEL="$2"
WORK="${WORK_DIR:-$PWD/adm-work}"
OUT="${OUTPUT_APK:-$PWD/Ibrahim-ADM-resource-only.apk}"
APKEDITOR_JAR="${APKEDITOR_JAR:-${RUNNER_TEMP:-/tmp}/APKEditor.jar}"

command -v java >/dev/null || { echo "Missing Java"; exit 1; }
command -v zipalign >/dev/null || { echo "Missing Android build-tools (zipalign)"; exit 1; }
command -v apksigner >/dev/null || { echo "Missing Android build-tools (apksigner)"; exit 1; }
[[ -f "$APKEDITOR_JAR" ]] || { echo "APKEditor JAR not found: $APKEDITOR_JAR"; exit 1; }
[[ -f "$INPUT" ]] || { echo "Input APK not found: $INPUT"; exit 1; }

rm -rf "$WORK"
mkdir -p "$WORK"

echo "Decoding resources with APKEditor..."
java -Xmx4g -jar "$APKEDITOR_JAR" d -t xml -i "$INPUT" -o "$WORK/decoded" -dex

[[ -f "$WORK/decoded/AndroidManifest.xml" ]] || {
  echo "APKEditor did not produce AndroidManifest.xml."
  exit 1
}

APP_LABEL="$APP_LABEL" python3 - "$WORK/decoded" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(sys.argv[1])
manifest_path = root / "AndroidManifest.xml"
manifest = ET.parse(manifest_path).getroot()

if manifest.get("package") != "com.dv.adm":
    raise SystemExit(f"Unexpected package identity: {manifest.get('package')!r}")

android_ns = "{http://schemas.android.com/apk/res/android}"
version_code = manifest.get(android_ns + "versionCode")
if version_code != "140044":
    raise SystemExit(f"Unexpected ADM version code: {version_code!r}; expected 140044")

changed = []
for path in root.rglob("*.xml"):
    if path == manifest_path:
        continue
    try:
        tree = ET.parse(path)
    except (ET.ParseError, OSError):
        continue

    dirty = False
    for node in tree.getroot().iter():
        if node.tag.rsplit("}", 1)[-1] == "string" and node.get("name") == "app_name":
            node.text = os.environ["APP_LABEL"]
            dirty = True

    if dirty:
        tree.write(path, encoding="utf-8", xml_declaration=True)
        changed.append(str(path))

if not changed:
    raise SystemExit("Could not find an app_name string resource; stopping without guessing.")

print("Updated app label in:")
for path in changed:
    print(" -", path)
PY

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

echo "Re-checking the final signed APK..."
java -Xmx4g -jar "$APKEDITOR_JAR" d -t xml -i "$OUT" -o "$WORK/final-check" -dex
APP_LABEL="$APP_LABEL" python3 - "$WORK/final-check" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(sys.argv[1])
manifest = ET.parse(root / "AndroidManifest.xml").getroot()
android_ns = "{http://schemas.android.com/apk/res/android}"

if manifest.get("package") != "com.dv.adm":
    raise SystemExit("Final APK package identity check failed.")
if manifest.get(android_ns + "versionCode") != "140044":
    raise SystemExit("Final APK version code check failed.")

found = False
for path in root.rglob("*.xml"):
    if path.name == "AndroidManifest.xml":
        continue
    try:
        tree = ET.parse(path)
    except (ET.ParseError, OSError):
        continue
    for node in tree.getroot().iter():
        if node.tag.rsplit("}", 1)[-1] == "string" and node.get("name") == "app_name":
            if (node.text or "").strip() == os.environ["APP_LABEL"]:
                found = True

if not found:
    raise SystemExit("Final APK app label verification failed.")
print("Final APK verified: package com.dv.adm, version 140044, label " + os.environ["APP_LABEL"])
PY

echo "Created: $OUT"
echo "A re-signed APK cannot update the developer-signed ADM installation."

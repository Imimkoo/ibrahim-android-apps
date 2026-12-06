#!/usr/bin/env bash
set -euo pipefail

# Resource-safe app label customization for a personal test APK.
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

echo "Decoding ADM resources and manifest with APKEditor..."
java -Xmx4g -jar "$APKEDITOR_JAR" d -t xml -dex -i "$INPUT" -o "$WORK/decoded"

[[ -f "$WORK/decoded/AndroidManifest.xml" ]] || {
  echo "APKEditor did not produce AndroidManifest.xml."
  exit 1
}

APP_LABEL="$APP_LABEL" python3 - "$WORK/decoded/AndroidManifest.xml" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
android_uri = "http://schemas.android.com/apk/res/android"
android_ns = "{" + android_uri + "}"
ET.register_namespace("android", android_uri)

tree = ET.parse(path)
manifest = tree.getroot()

if manifest.get("package") != "com.dv.adm":
    raise SystemExit(f"Unexpected package identity: {manifest.get('package')!r}")

version_code = manifest.get(android_ns + "versionCode")
if version_code != "140044":
    raise SystemExit(f"Unexpected ADM version code: {version_code!r}; expected 140044")

application = manifest.find("application")
if application is None:
    raise SystemExit("The Android manifest does not contain an application element.")

old_label = application.get(android_ns + "label", "(not set)")
application.set(android_ns + "label", os.environ["APP_LABEL"])
tree.write(path, encoding="utf-8", xml_declaration=True)
print(f"Changed application label from {old_label!r} to {os.environ['APP_LABEL']!r}")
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

echo "Verifying final APK with APKEditor..."
java -Xmx4g -jar "$APKEDITOR_JAR" d -t xml -dex -i "$OUT" -o "$WORK/final-check"

APP_LABEL="$APP_LABEL" python3 - "$WORK/final-check/AndroidManifest.xml" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET

android_ns = "{http://schemas.android.com/apk/res/android}"
root = ET.parse(sys.argv[1]).getroot()

if root.get("package") != "com.dv.adm":
    raise SystemExit("Final APK package identity check failed.")
if root.get(android_ns + "versionCode") != "140044":
    raise SystemExit("Final APK version code check failed.")

application = root.find("application")
if application is None or application.get(android_ns + "label") != os.environ["APP_LABEL"]:
    raise SystemExit("Final APK application label verification failed.")

print("Final APK verified: package com.dv.adm, version 140044, label " + os.environ["APP_LABEL"])
PY

echo "Created: $OUT"
echo "A re-signed APK cannot update the developer-signed ADM installation."

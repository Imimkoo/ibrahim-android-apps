#!/usr/bin/env bash
set -euo pipefail

# Resource-only rename workflow for a locally supplied APK.
# Requires: Java, apktool, Android build-tools (zipalign + apksigner).
# Does not patch ads, billing, subscriptions, DRM, or integrity checks.

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 input.apk 'Ibrahim ADM'"
  exit 2
fi

INPUT="$(realpath "$1")"
APP_LABEL="$2"
WORK="${WORK_DIR:-$PWD/adm-work}"
OUT="${OUTPUT_APK:-$PWD/Ibrahim-ADM-resource-only.apk}"

command -v apktool >/dev/null || { echo "Missing apktool"; exit 1; }
command -v zipalign >/dev/null || { echo "Missing Android build-tools (zipalign)"; exit 1; }
command -v apksigner >/dev/null || { echo "Missing Android build-tools (apksigner)"; exit 1; }
[[ -f "$INPUT" ]] || { echo "Input APK not found: $INPUT"; exit 1; }

rm -rf "$WORK"
mkdir -p "$WORK"
apktool d -f "$INPUT" -o "$WORK/decoded"

STRINGS="$WORK/decoded/res/values/strings.xml"
if [[ -f "$STRINGS" ]] && grep -q 'name="app_name"' "$STRINGS"; then
  APP_LABEL="$APP_LABEL" python3 - "$STRINGS" <<'PY'
import os, sys, xml.etree.ElementTree as ET
p=sys.argv[1]
tree=ET.parse(p)
root=tree.getroot()
found=False
for node in root.findall("string"):
    if node.get("name") == "app_name":
        node.text=os.environ["APP_LABEL"]
        found=True
if not found:
    raise SystemExit("app_name was not found")
tree.write(p, encoding="utf-8", xml_declaration=True)
PY
else
  echo "No straightforward app_name resource found. Inspect manifest/resources manually; stopping safely."
  exit 1
fi

apktool b "$WORK/decoded" -o "$WORK/rebuilt-unsigned.apk"
zipalign -f -p 4 "$WORK/rebuilt-unsigned.apk" "$WORK/aligned.apk"

KEYSTORE="${KEYSTORE:-$PWD/adm-test-key.jks}"
ALIAS="${KEY_ALIAS:-admtest}"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias "$ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -storepass changeit -keypass changeit -dname "CN=Ibrahim ADM Test,O=Personal,C=EG"
  echo "WARNING: replace the test keystore password and keep the keystore private."
fi
apksigner sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --ks-pass pass:changeit --key-pass pass:changeit --out "$OUT" "$WORK/aligned.apk"
apksigner verify --verbose "$OUT"
echo "Created: $OUT"
echo "A re-signed APK will not update over the official signed installation."

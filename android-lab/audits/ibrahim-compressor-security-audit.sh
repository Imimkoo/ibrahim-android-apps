#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${1:?APK path required}"
EXPECTED_PACKAGE="${2:?Expected package required}"
REPORT_PATH="${3:?Report path required}"

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
BUILD_TOOLS_VERSION="${ANDROID_BUILD_TOOLS_VERSION:-37.0.0}"
BUILD_TOOLS="$SDK_ROOT/build-tools/$BUILD_TOOLS_VERSION"
AAPT="$BUILD_TOOLS/aapt"
APKSIGNER="$BUILD_TOOLS/apksigner"

mkdir -p "$(dirname "$REPORT_PATH")"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

{
  echo "Ibrahim Compressor APK static security audit"
  echo "APK: $APK_PATH"
  echo "Expected package: $EXPECTED_PACKAGE"
  echo
} > "$REPORT_PATH"

test -s "$APK_PATH"
unzip -t "$APK_PATH" > "$TMP/zip-check.txt"
echo "PASS: ZIP/APK structure is valid." >> "$REPORT_PATH"

"$APKSIGNER" verify --verbose --print-certs "$APK_PATH" > "$TMP/signature.txt" 2>&1
echo "PASS: APK signature verifies." >> "$REPORT_PATH"
grep -E 'Signer #[0-9]+ certificate SHA-256 digest|Signer #[0-9]+ certificate DN' "$TMP/signature.txt" >> "$REPORT_PATH" || true

BADGING="$("$AAPT" dump badging "$APK_PATH")"
ACTUAL_PACKAGE="$(printf '%s\n' "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n 1)"
APP_LABEL="$(printf '%s\n' "$BADGING" | sed -n "s/^application-label:'\(.*\)'/\1/p" | head -n 1)"

if [[ "$ACTUAL_PACKAGE" != "$EXPECTED_PACKAGE" ]]; then
  echo "FAIL: Package mismatch: $ACTUAL_PACKAGE" | tee -a "$REPORT_PATH"
  exit 1
fi
if [[ "$APP_LABEL" != "Ibrahim Compressor" ]]; then
  echo "FAIL: Unexpected app label: $APP_LABEL" | tee -a "$REPORT_PATH"
  exit 1
fi

{
  echo "PASS: Application ID is $ACTUAL_PACKAGE."
  echo "PASS: Application label is $APP_LABEL."
  echo
  echo "Declared permissions:"
} >> "$REPORT_PATH"

PERMISSIONS="$("$AAPT" dump permissions "$APK_PATH")"
printf '%s\n' "$PERMISSIONS" | sed -n "s/.*name='\([^']*\)'.*/\1/p" | sort -u > "$TMP/permissions.txt"

ALLOWED_PERMISSIONS="$TMP/allowed-permissions.txt"
cat > "$ALLOWED_PERMISSIONS" <<'EOF'
android.permission.FOREGROUND_SERVICE
android.permission.FOREGROUND_SERVICE_MEDIA_PROCESSING
android.permission.POST_NOTIFICATIONS
android.permission.POST_PROMOTED_NOTIFICATIONS
EOF

cat "$TMP/permissions.txt" >> "$REPORT_PATH"
echo >> "$REPORT_PATH"

RISKY_PERMISSION_PATTERN='(INTERNET|READ_SMS|SEND_SMS|RECEIVE_SMS|READ_CONTACTS|WRITE_CONTACTS|READ_CALL_LOG|WRITE_CALL_LOG|ACCESS_FINE_LOCATION|ACCESS_COARSE_LOCATION|ACCESS_BACKGROUND_LOCATION|SYSTEM_ALERT_WINDOW|REQUEST_INSTALL_PACKAGES|MANAGE_EXTERNAL_STORAGE|READ_PHONE_STATE|RECORD_AUDIO|CAMERA|BIND_ACCESSIBILITY_SERVICE)'
if grep -E "$RISKY_PERMISSION_PATTERN" "$TMP/permissions.txt" > "$TMP/risky-permissions.txt"; then
  echo "FAIL: Unexpected high-risk permission(s) detected:" | tee -a "$REPORT_PATH"
  cat "$TMP/risky-permissions.txt" | tee -a "$REPORT_PATH"
  exit 1
fi

comm -23 "$TMP/permissions.txt" "$ALLOWED_PERMISSIONS" > "$TMP/unreviewed-permissions.txt"
if [[ -s "$TMP/unreviewed-permissions.txt" ]]; then
  echo "FAIL: Permission(s) outside the explicitly reviewed allow-list:" | tee -a "$REPORT_PATH"
  cat "$TMP/unreviewed-permissions.txt" | tee -a "$REPORT_PATH"
  exit 1
fi

{
  echo "PASS: No INTERNET, SMS, contacts, call-log, location, accessibility, overlay, install-package, broad-storage, phone-state, camera, or microphone permission is declared."
  echo "PASS: All declared permissions are limited to foreground processing and notifications."
  echo
} >> "$REPORT_PATH"

mapfile -t DEX_FILES < <(unzip -Z1 "$APK_PATH" | grep -E '^classes([0-9]+)?\.dex$' | sort -V)
if [[ "${#DEX_FILES[@]}" -eq 0 ]]; then
  echo "FAIL: No DEX bytecode found." | tee -a "$REPORT_PATH"
  exit 1
fi

: > "$TMP/dex-strings.txt"
for dex in "${DEX_FILES[@]}"; do
  unzip -p "$APK_PATH" "$dex" | strings -a >> "$TMP/dex-strings.txt"
done

TRACKER_PATTERN='(com\.google\.firebase|com\.google\.android\.gms\.measurement|com\.google\.android\.gms\.ads|com\.facebook\.ads|com\.appsflyer|com\.adjust\.|com\.mixpanel|com\.segment\.|io\.sentry|com\.amplitude|com\.onesignal|com\.bugsnag|com\.flurry|com\.kochava|com\.branch\.io)'
if grep -Eio "$TRACKER_PATTERN" "$TMP/dex-strings.txt" | sort -fu > "$TMP/tracker-markers.txt"; then
  echo "FAIL: Known analytics/advertising/tracking SDK marker(s) found in DEX strings:" | tee -a "$REPORT_PATH"
  cat "$TMP/tracker-markers.txt" | tee -a "$REPORT_PATH"
  exit 1
fi

DYNAMIC_CODE_PATTERN='(dalvik/system/DexClassLoader|dalvik/system/PathClassLoader|InMemoryDexClassLoader|DexFile\.loadDex)'
if grep -E "$DYNAMIC_CODE_PATTERN" "$TMP/dex-strings.txt" > "$TMP/dynamic-code-markers.txt"; then
  echo "FAIL: Dynamic DEX loading marker(s) found; requires manual review:" | tee -a "$REPORT_PATH"
  head -n 30 "$TMP/dynamic-code-markers.txt" | tee -a "$REPORT_PATH"
  exit 1
fi

{
  echo "PASS: No known analytics, advertising, or tracking SDK package markers found in DEX strings."
  echo "PASS: No common dynamic DEX loading markers found."
  echo
  echo "Network URL strings found in DEX (review list only):"
} >> "$REPORT_PATH"
grep -Eo 'https?://[^[:space:]"<>]+' "$TMP/dex-strings.txt" | sed 's/[),;}]$//' | sort -fu | head -n 100 >> "$REPORT_PATH" || true

{
  echo
  echo "Static audit result: PASS"
  echo "Limit: This scan cannot prove the absence of every malicious behaviour. It checks APK integrity, package/label, declared permissions, common tracker SDK markers, and common dynamic DEX loading markers."
  echo "Runtime test and source review are separate checks."
} >> "$REPORT_PATH"

echo "Static security audit passed: $REPORT_PATH"

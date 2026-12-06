#!/usr/bin/env bash
set -euo pipefail

# Personal UI customization:
# - application label: Ibrahim ADM
# - Arabic app locale (Android 13+)
# - Arabic welcome screen and an in-app About menu item
# - removes the app-level AdMob application ID metadata; dormant SDK libraries remain bundled.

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

[[ -f "$WORK/decoded/AndroidManifest.xml" ]] || {
  echo "APKEditor did not produce AndroidManifest.xml."
  exit 1
}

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
application.set(ANDROID + "name", ".IbrahimAdmApplication")

# Remove ad application metadata so the app does not initialize an AdMob app
# from the bundled manifest. No active app-owned ad placements were present
# in the inspected ADM code; SDK libraries may remain as dormant dependencies.
for meta in list(application.findall("meta-data")):
    key = meta.get(ANDROID + "name", "")
    if key in ("com.google.android.gms.ads.APPLICATION_ID",
               "com.google.android.gms.ads.flag.DELAY_APP_MEASUREMENT_INIT",
               "com.google.android.gms.ads.flag.OPTIMIZE_INITIALIZATION",
               "com.google.android.gms.ads.flag.OPTIMIZE_AD_LOADING"):
        application.remove(meta)
        print("Removed advertising manifest metadata:", key)

# Add a native About screen reachable from the app icon's long-press shortcut.
about = ET.Element("activity", {
    ANDROID + "name": ".IbrahimAboutActivity",
    ANDROID + "exported": "false",
    ANDROID + "label": "حول",
})
application.append(about)

# Keep the original ADM Application as the superclass so its startup behavior remains intact.
# The replacement application adds one item to ADM's own main options menu.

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

echo "Compiling Arabic welcome and About activities..."
mkdir -p "$WORK/welcome-src/com/dv/adm" "$WORK/welcome-src/com/dv/get" "$WORK/welcome-classes" "$WORK/welcome-dex"
cat > "$WORK/welcome-src/com/dv/adm/IbrahimAboutActivity.java" <<'JAVA'
package com.dv.adm;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class IbrahimAboutActivity extends Activity {
    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        final int pageColor = Color.rgb(246, 248, 251);
        getWindow().setStatusBarColor(pageColor);
        getWindow().setNavigationBarColor(pageColor);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        );

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(dp(24), dp(24), dp(24), dp(24));
        page.setBackgroundColor(pageColor);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(28), dp(36), dp(28), dp(36));
        GradientDrawable cardBackground = new GradientDrawable();
        cardBackground.setColor(Color.WHITE);
        cardBackground.setCornerRadius(dp(22));
        cardBackground.setStroke(dp(1), Color.rgb(230, 235, 242));
        card.setBackground(cardBackground);
        card.setElevation(dp(4));
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        TextView heading = new TextView(this);
        heading.setText("حول");
        heading.setTextColor(Color.rgb(28, 39, 54));
        heading.setTextSize(27);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        heading.setTextDirection(View.TEXT_DIRECTION_RTL);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        TextView message = new TextView(this);
        message.setText("كل الحب صنع من ابراهيم");
        message.setTextColor(Color.rgb(70, 82, 98));
        message.setTextSize(20);
        message.setGravity(Gravity.CENTER);
        message.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(-1, -2);
        messageParams.topMargin = dp(22);
        card.addView(message, messageParams);

        page.addView(card, new LinearLayout.LayoutParams(-1, -2));
        setContentView(page);
        setTitle("حول");
    }
}
JAVA


cat > "$WORK/welcome-src/com/dv/adm/IbrahimAdmApplication.java" <<'JAVA'
package com.dv.adm;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.Window;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.InvocationTargetException;
import java.util.WeakHashMap;

public final class IbrahimAdmApplication extends com.dv.get.AApp {
    private static final int ABOUT_ITEM_ID = 0x494241;
    private static final WeakHashMap<Activity, Boolean> INSTALLED = new WeakHashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) {
                installAboutMenu(activity);
            }
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityResumed(Activity activity) {}
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            @Override public void onActivityDestroyed(Activity activity) {
                synchronized (INSTALLED) { INSTALLED.remove(activity); }
            }
        });
    }

    private static void installAboutMenu(final Activity activity) {
        if (!"com.dv.get.Main".equals(activity.getClass().getName())) return;
        synchronized (INSTALLED) {
            if (INSTALLED.containsKey(activity)) return;
            final Window window = activity.getWindow();
            final Window.Callback original = window.getCallback();
            if (original == null) return;

            Window.Callback wrapped = (Window.Callback) Proxy.newProxyInstance(
                Window.Callback.class.getClassLoader(),
                new Class<?>[] { Window.Callback.class },
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        String name = method.getName();
                        if (args != null && args.length >= 2
                            && args[0] instanceof Integer
                            && ((Integer) args[0]).intValue() == Window.FEATURE_OPTIONS_PANEL
                            && args[1] instanceof Menu) {
                            Menu menu = (Menu) args[1];
                            if ("onCreatePanelMenu".equals(name) || "onPreparePanel".equals(name)) {
                                invokeDelegate(original, method, args);
                                ensureAboutItem(menu);
                                return Boolean.TRUE;
                            }
                        }

                        if ("onMenuItemSelected".equals(name) && args != null
                            && args.length >= 2 && args[0] instanceof Integer
                            && ((Integer) args[0]).intValue() == Window.FEATURE_OPTIONS_PANEL
                            && args[1] instanceof MenuItem
                            && ((MenuItem) args[1]).getItemId() == ABOUT_ITEM_ID) {
                            activity.startActivity(new Intent(activity, IbrahimAboutActivity.class));
                            return Boolean.TRUE;
                        }

                        return invokeDelegate(original, method, args);
                    }
                }
            );
            window.setCallback(wrapped);
            INSTALLED.put(activity, Boolean.TRUE);
        }
    }

    private static Object invokeDelegate(Window.Callback original, Method method, Object[] args)
            throws Throwable {
        try {
            return method.invoke(original, args);
        } catch (InvocationTargetException error) {
            throw error.getCause();
        }
    }

    private static void ensureAboutItem(Menu menu) {
        MenuItem about = menu.findItem(ABOUT_ITEM_ID);
        if (about == null) {
            about = menu.add(Menu.NONE, ABOUT_ITEM_ID, Menu.NONE, "حول");
            about.setIcon(android.R.drawable.ic_menu_info_details);
            about.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        }
    }
}
JAVA

# Compile-time stub only. The real ADM AApp implementation stays in the original DEX.
cat > "$WORK/welcome-src/com/dv/get/AApp.java" <<'JAVA'
package com.dv.get;
public class AApp extends android.app.Application {}
JAVA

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
  "$WORK/welcome-src/com/dv/adm/IbrahimWelcomeActivity.java" \
  "$WORK/welcome-src/com/dv/adm/IbrahimAboutActivity.java" \
  "$WORK/welcome-src/com/dv/adm/IbrahimAdmApplication.java" \
  "$WORK/welcome-src/com/dv/get/AApp.java"

# Drop the compile-time stub so the original ADM AApp class is resolved at runtime.
rm -f "$WORK/welcome-classes/com/dv/get/AApp.class"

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
about = [
    x for x in list(application)
    if x.tag.rsplit("}", 1)[-1] == "activity"
    and x.get(android + "name") == ".IbrahimAboutActivity"
]
if len(about) != 1:
    raise SystemExit("Final APK About activity is missing.")
if application.get(android + "name") != ".IbrahimAdmApplication":
    raise SystemExit("Final APK custom Application hook is missing.")
custom_dex = Path(sys.argv[2]) / "dex" / "classes5.dex"
if not custom_dex.is_file():
    raise SystemExit("Final APK custom DEX file is missing.")
dex_bytes = custom_dex.read_bytes()
for required in (b"IbrahimAdmApplication", b"IbrahimAboutActivity", "كل الحب صنع من ابراهيم".encode("utf-8"), "حول".encode("utf-8")):
    if required not in dex_bytes:
        raise SystemExit("Final APK is missing required About menu/page code: " + required.decode("utf-8", "replace"))
for meta in list(application.findall("meta-data")):
    if meta.get(android + "name") == "com.google.android.gms.ads.APPLICATION_ID":
        raise SystemExit("AdMob application ID metadata was not removed.")
decoded_root = Path(sys.argv[2])
arabic_values = [
    p for p in decoded_root.rglob("*")
    if p.is_dir() and p.name.startswith("values-ar")
]
if not arabic_values:
    raise SystemExit("Final APK Arabic translation resources are missing.")

print("Final APK verified: package com.dv.adm, version 140044, label " + os.environ["APP_LABEL"])
print("Welcome activity, in-app About menu hook, and Arabic translation resources are present.")
PY

echo "Created: $OUT"
echo "Removed AdMob initialization metadata and added an in-app About entry to ADM's main options menu."
echo "Dormant advertising SDK libraries may remain bundled; static inspection found no active app-owned ad initialization or placements."
echo "Paid Pro features, billing, DRM, and license checks were not modified."
echo "A re-signed APK cannot update the developer-signed ADM installation."

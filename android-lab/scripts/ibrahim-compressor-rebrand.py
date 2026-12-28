#!/usr/bin/env python3
"""Apply the Ibrahim Compressor identity to the pinned open-source Android project."""

from __future__ import annotations

import re
import sys
from pathlib import Path

PROJECT = Path(sys.argv[1]).resolve()
APP = PROJECT / "app"
JAVA = APP / "src" / "main" / "java"
STRINGS_ROOT = APP / "src" / "main" / "res"
CHANGES: list[str] = []


def read(path: Path) -> str:
    if not path.is_file():
        raise SystemExit(f"Required source file is missing: {path.relative_to(PROJECT)}")
    return path.read_text(encoding="utf-8")


def write(path: Path, before: str, after: str, label: str) -> None:
    if before == after:
        raise SystemExit(f"No change was produced for {label}")
    path.write_text(after, encoding="utf-8", newline="\n")
    CHANGES.append(label)


def replace_once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"Expected exactly one occurrence of {label}; found {count}")
    return text.replace(old, new, 1)


# Application ID: keep the upstream Kotlin namespace intact.
path = APP / "build.gradle.kts"
before = read(path)
after = replace_once(
    before,
    'applicationId = "compressedge.joshattic.us"',
    'applicationId = "com.ibrahim.compressor"',
    "applicationId",
)
write(path, before, after, "applicationId -> com.ibrahim.compressor")

# Gradle root project identity.
path = PROJECT / "settings.gradle.kts"
before = read(path)
after = replace_once(
    before,
    'rootProject.name = "Compressor Edge"',
    'rootProject.name = "Ibrahim Compressor"',
    "Gradle root project name",
)
write(path, before, after, "Gradle root project name")

# Rebrand all shipped Android string resources, including Arabic.
values_dirs = sorted(p for p in STRINGS_ROOT.glob("values*") if p.is_dir())
if not values_dirs:
    raise SystemExit("No Android values resource directories were found.")

for values_dir in values_dirs:
    path = values_dir / "strings.xml"
    if not path.exists():
        continue
    before = read(path)
    after = before.replace("Compressor Edge", "Ibrahim Compressor")

    is_arabic = values_dir.name == "values-ar"
    app_name = "ضغط إبراهيم" if is_arabic else "Ibrahim Compressor"

    def set_string(xml: str, key: str, value: str, required: bool = True) -> str:
        pattern = re.compile(
            rf'(<string\s+name="{re.escape(key)}">)(.*?)(</string>)',
            re.DOTALL,
        )
        updated, count = pattern.subn(lambda m: m.group(1) + value + m.group(3), xml, count=1)
        if required and count != 1:
            raise SystemExit(f"{path.relative_to(PROJECT)}: expected string '{key}' exactly once; found {count}")
        return updated

    after = set_string(after, "app_name", app_name)
    after = set_string(after, "title_compressor", app_name)

    if is_arabic:
        after = set_string(after, "buy_coffee", "تحديثات مشروع ضغط إبراهيم", required=False)
        after = set_string(after, "buy_me_a_coffee", "تحديثات المشروع", required=False)
    else:
        after = set_string(after, "buy_coffee", "Ibrahim Compressor project updates", required=False)
        after = set_string(after, "buy_me_a_coffee", "Project Updates", required=False)

    if after != before:
        write(path, before, after, f"localized strings: {values_dir.name}")

# Orange/red launcher background, keeping the upstream compression glyph.
path = STRINGS_ROOT / "drawable" / "ic_launcher_background.xml"
before = read(path)
after = before.replace("#FF9716F9", "#FFFF7900").replace("#FF3601A8", "#FFE33B1F")
if after == before:
    raise SystemExit("Launcher gradient colors were not found")
write(path, before, after, "launcher gradient")

# The privacy policy remains inherited from the upstream source; only its brand
# and contact destination are changed. The actual APK audit is a separate check.
path = PROJECT / "PRIVACY.md"
before = read(path)
after = before.replace("Compressor Edge", "Ibrahim Compressor")
after = after.replace(
    "https://github.com/JoshAtticus/CompressorEdge",
    "https://github.com/Imimkoo/ibrahim-android-apps",
)
write(path, before, after, "privacy policy identity/contact")

# Update visible in-app name, saved-video folder and all upstream project links.
for path in JAVA.rglob("*.kt"):
    before = read(path)
    after = before.replace(
        "https://github.com/JoshAtticus/CompressorEdge/issues",
        "https://github.com/Imimkoo/ibrahim-android-apps/issues",
    )
    after = after.replace(
        "https://github.com/JoshAtticus/CompressorEdge",
        "https://github.com/Imimkoo/ibrahim-android-apps",
    )
    after = after.replace(
        "https://buymeacoffee.com/joshatticus",
        "https://github.com/Imimkoo/ibrahim-android-apps/releases",
    )
    after = after.replace("App: Compressor Edge", "App: Ibrahim Compressor")
    after = after.replace('"/Compressor Edge"', '"/Ibrahim Compressor"')

    if path.name == "InfoDialog.kt":
        after = replace_once(
            after,
            'Text("Compressor Edge ${state.appInfoVersion}"',
            'Text("${stringResource(R.string.title_compressor)} ${state.appInfoVersion}"',
            "in-app info dialog app title",
        )

    if after != before:
        write(path, before, after, f"Kotlin branding/links: {path.relative_to(PROJECT)}")

# Guard against missed brand strings in resources and app source.
leftovers: list[str] = []
for root in (APP / "src" / "main", PROJECT / "settings.gradle.kts", PROJECT / "PRIVACY.md"):
    files = [root] if root.is_file() else (p for p in root.rglob("*") if p.is_file())
    for item in files:
        try:
            data = item.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            continue
        if "Compressor Edge" in data:
            leftovers.append(str(item.relative_to(PROJECT)))

if leftovers:
    raise SystemExit("Old app identity remains in: " + ", ".join(leftovers[:30]))

print("Ibrahim Compressor source rebrand completed.")
for item in CHANGES:
    print(f"  PASS: {item}")
print(f"Total changed files: {len(CHANGES)}")

#!/usr/bin/env python3
"""Apply the Ibrahim One integration to a clean Hikari checkout."""

from pathlib import Path
import re
import shutil
import sys

workspace = Path(__file__).resolve().parent
hikari = Path(sys.argv[1]).resolve()
if not (hikari / "app/src/main/java/com/hikari/app/HikariApp.kt").is_file():
    raise SystemExit("The target directory is not a Hikari Android checkout")

def replace_once(path: Path, old: str, new: str, label: str) -> None:
    content = path.read_text(encoding="utf-8")
    count = content.count(old)
    if count != 1:
        raise SystemExit(f"Expected one match for {label}, found {count}")
    path.write_text(content.replace(old, new, 1), encoding="utf-8")

bootstrap_src = workspace / "AdultCatalogBootstrap.kt"
bootstrap_dst = hikari / "app/src/main/java/com/hikari/app/AdultCatalogBootstrap.kt"
bootstrap_dst.parent.mkdir(parents=True, exist_ok=True)
shutil.copy2(bootstrap_src, bootstrap_dst)

app_gradle = hikari / "app/build.gradle.kts"
replace_once(
    app_gradle,
    'applicationId = "com.hikari.app"',
    'applicationId = "com.ibrahim.one"',
    "independent Android package id",
)

strings = hikari / "app/src/main/res/values/strings.xml"
replace_once(
    strings,
    '<string name="app_name">Hikari</string>',
    '<string name="app_name">Ibrahim One</string>',
    "launcher app name",
)

hikari_app = hikari / "app/src/main/java/com/hikari/app/HikariApp.kt"
source = hikari_app.read_text(encoding="utf-8")
repo_pattern = re.compile(
    r"        private val DEFAULT_EXTENSION_REPOS = listOf\([\s\S]*?\n        \)\n\n"
    r"        /\*\* Community CloudStream extensions[\s\S]*?"
    r"        private val ERROR_REPO = Cs3Repo\([\s\S]*?\n        \)",
    re.MULTILINE,
)
replacement = "        private val DEFAULT_EXTENSION_REPOS = emptyList<Cs3Repo>()"
source, count = repo_pattern.subn(replacement, source, count=1)
if count != 1:
    raise SystemExit("Could not isolate Hikari's default extension repositories")

# Do not seed Hikari's anime/general-purpose extension repositories.
source = source.replace("                    store.addCs3Repo(ERROR_REPO)\n", "")
source = source.replace(
    "            runCatching { store.seedCs3Repo(ERROR_REPO) }\n",
    "            // Ibrahim One installs its curated adult video providers directly.\n",
)

anchor = (
    "            runCatching {\n"
    "                com.hikari.app.nuvio.NuvioPluginManager.applyPatchesToInstalled(this@HikariApp)\n"
    "            }\n"
    "            providers.refresh()"
)
insert = (
    "            runCatching {\n"
    "                com.hikari.app.nuvio.NuvioPluginManager.applyPatchesToInstalled(this@HikariApp)\n"
    "            }\n"
    "            runCatching {\n"
    "                store.setNsfwEnabled(true)\n"
    "                store.setDiscoveryRows(false)\n"
    "                store.setExploreGenres(false)\n"
    "                store.setStreamingRow(false)\n"
    "                val firstRun = !getSharedPreferences(\"ibrahim_one\", MODE_PRIVATE)\n"
    "                    .getBoolean(\"player_engine_seeded\", false)\n"
    "                if (firstRun) {\n"
    "                    store.setPlayerEngine(\"mpv\")\n"
    "                    getSharedPreferences(\"ibrahim_one\", MODE_PRIVATE).edit()\n"
    "                        .putBoolean(\"player_engine_seeded\", true).apply()\n"
    "                }\n"
    "            }\n"
    "            runCatching {\n"
    "                val installed = AdultCatalogBootstrap.install(this@HikariApp, store)\n"
    "                Logs.log(\"AdultSources\", \"source bootstrap completed; changed provider rows: \" + installed)\n"
    "            }.onFailure { Logs.log(\"AdultSources\", \"source bootstrap failed: \" + it.message) }\n"
    "            providers.refresh()"
)
if source.count(anchor) != 1:
    raise SystemExit("Could not find the provider startup refresh point")
source = source.replace(anchor, insert, 1)
hikari_app.write_text(source, encoding="utf-8")

mpv_file = hikari / "app/src/main/java/com/hikari/app/player/MpvEngine.kt"
replace_once(
    mpv_file,
    '"cache-secs" to "40"',
    '"cache-secs" to savedBufferSeconds().toString()',
    "MPV cache duration default",
)
replace_once(
    mpv_file,
    '"demuxer-readahead-secs" to "24"',
    '"demuxer-readahead-secs" to (savedBufferSeconds() * 3 / 5).coerceAtLeast(8).toString()',
    "MPV readahead default",
)

mpv_content = mpv_file.read_text(encoding="utf-8")
mpv_anchor = "    fun setGlslShaders(files: List<String>) {\n"
mpv_insert = (
    "    private fun savedBufferSeconds(): Int =\n"
    "        app.getSharedPreferences(\"ibrahim_one_player\", 0)\n"
    "            .getInt(\"buffer_seconds\", 40).coerceIn(15, 120)\n\n"
    "    /** Applies to the in-app MPV player; website-owned players keep their own buffering policy. */\n"
    "    fun setBufferSeconds(seconds: Int) {\n"
    "        val value = seconds.coerceIn(15, 120)\n"
    "        app.getSharedPreferences(\"ibrahim_one_player\", 0).edit()\n"
    "            .putInt(\"buffer_seconds\", value).apply()\n"
    "        if (!created || destroyed) return\n"
    "        mpvCalls.execute {\n"
    "            val m = mpv ?: return@execute\n"
    "            runCatching { m.setPropertyString(\"cache-secs\", value.toString()) }\n"
    "            runCatching { m.setPropertyString(\"demuxer-readahead-secs\", (value * 3 / 5).coerceAtLeast(8).toString()) }\n"
    "        }\n"
    "    }\n\n"
    "    fun setGlslShaders(files: List<String>) {\n"
)
if mpv_content.count(mpv_anchor) != 1:
    raise SystemExit("Could not find the MPV setter insertion point")
mpv_file.write_text(mpv_content.replace(mpv_anchor, mpv_insert, 1), encoding="utf-8")

player_file = hikari / "app/src/main/java/com/hikari/app/player/PlayerActivity.kt"
player_content = player_file.read_text(encoding="utf-8")
player_anchor = (
    "            applyControlLayout()\n"
    "        }\n"
    "        lifecycleScope.launch {\n"
)
player_insert = (
    "            applyControlLayout()\n"
    "            addIbrahimBufferControl()\n"
    "        }\n"
    "        lifecycleScope.launch {\n"
)
if player_content.count(player_anchor) != 1:
    raise SystemExit("Could not find the player control initialisation point")
player_content = player_content.replace(player_anchor, player_insert, 1)

method_anchor = (
    "    /** Puts every button in its configured slot. Buttons the player itself hides\n"
)
buffer_methods = (
    "    private fun bufferDp(value: Int): Int =\n"
    "        (value * resources.displayMetrics.density + 0.5f).toInt()\n\n"
    "    private fun addIbrahimBufferControl() {\n"
    "        val container = findViewById<ViewGroup>(R.id.player_pills) ?: return\n"
    "        if (container.findViewWithTag<View>(\"ibrahim_one_buffer_control\") != null) return\n"
    "        val button = TextView(this).apply {\n"
    "            tag = \"ibrahim_one_buffer_control\"\n"
    "            text = \"البفر\"\n"
    "            textSize = 12f\n"
    "            gravity = Gravity.CENTER\n"
    "            setTextColor(0xFFFFFFFF.toInt())\n"
    "            setPadding(bufferDp(13), 0, bufferDp(13), 0)\n"
    "            background = GradientDrawable().apply {\n"
    "                shape = GradientDrawable.RECTANGLE\n"
    "                cornerRadius = bufferDp(18).toFloat()\n"
    "                setColor(0xFF252B38.toInt())\n"
    "            }\n"
    "            isClickable = true\n"
    "            isFocusable = true\n"
    "            contentDescription = \"التحكم في بفر المشغل الداخلي\"\n"
    "            setOnClickListener { showIbrahimBufferDialog() }\n"
    "        }\n"
    "        val params = LinearLayout.LayoutParams(\n"
    "            ViewGroup.LayoutParams.WRAP_CONTENT, bufferDp(36)\n"
    "        ).apply { marginEnd = bufferDp(6) }\n"
    "        container.addView(button, params)\n"
    "    }\n\n"
    "    private fun showIbrahimBufferDialog() {\n"
    "        val values = intArrayOf(15, 30, 60, 120)\n"
    "        val labels = arrayOf(\n"
    "            \"15 ثانية — سريع\", \"30 ثانية — متوازن\",\n"
    "            \"60 ثانية — كبير\", \"120 ثانية — أقصى\"\n"
    "        )\n"
    "        val prefs = getSharedPreferences(\"ibrahim_one_player\", Context.MODE_PRIVATE)\n"
    "        val current = prefs.getInt(\"buffer_seconds\", 40)\n"
    "        val selected = values.indices.minByOrNull { kotlin.math.abs(values[it] - current) } ?: 1\n"
    "        android.app.AlertDialog.Builder(this)\n"
    "            .setTitle(\"التحكم في البفر\")\n"
    "            .setSingleChoiceItems(labels, selected) { dialog, which ->\n"
    "                val seconds = values[which]\n"
    "                prefs.edit().putInt(\"buffer_seconds\", seconds).apply()\n"
    "                mpv?.setBufferSeconds(seconds)\n"
    "                Toast.makeText(\n"
    "                    this,\n"
    "                    \"تم ضبط بفر المشغل الداخلي. مشغل الموقع يتحكم في بفره بنفسه.\",\n"
    "                    Toast.LENGTH_LONG\n"
    "                ).show()\n"
    "                dialog.dismiss()\n"
    "            }\n"
    "            .setNegativeButton(\"إغلاق\", null)\n"
    "            .show()\n"
    "    }\n\n"
    "    /** Puts every button in its configured slot. Buttons the player itself hides\n"
)
if player_content.count(method_anchor) != 1:
    raise SystemExit("Could not find the player control helper insertion point")
player_file.write_text(player_content.replace(method_anchor, buffer_methods, 1), encoding="utf-8")

print("Ibrahim One source integration applied.")
print("Independent package: com.ibrahim.one")
print("Adult-only bootstrap, native MPV buffer control, and site WebView fallback retained.")

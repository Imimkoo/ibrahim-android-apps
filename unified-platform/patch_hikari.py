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

method_anchor = "    private fun applyControlLayout() {"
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
)
if player_content.count(method_anchor) != 1:
    raise SystemExit("Could not find the player control helper insertion point")
player_file.write_text(player_content.replace(method_anchor, buffer_methods + method_anchor, 1), encoding="utf-8")

print("Ibrahim One source integration applied.")
print("Independent package: com.ibrahim.one")
print("Adult-only bootstrap, native MPV buffer control, and site WebView fallback retained.")


# Simplify Hikari's multi-section discovery UI into one YouTube-like video feed.
home_file = hikari / "app/src/main/java/com/hikari/app/ui/screens/HomeScreen.kt"
home_content = home_file.read_text(encoding="utf-8")

home_helper = r'''
@Composable
private fun IbrahimOneTopBar(onSearch: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Ibrahim One",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.weight(1f))
        Box(
            Modifier.size(42.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f))
                .clickable(onClick = onSearch),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Search, contentDescription = "بحث", modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun IbrahimOneVideoCard(
    item: MediaItem,
    sourceName: String,
    onClick: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF141820))
                .clickable(onClick = onClick),
        ) {
            AsyncImage(
                model = Artwork.tvHeroModel(item).first ?: Artwork.model(item),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    sourceName.firstOrNull()?.uppercase() ?: "▶",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    sourceName.ifBlank { "Video source" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
    }
}
'''
home_anchor = "@Composable\nfun HomeScreen(nav: NavHostController) {"
if home_content.count(home_anchor) != 1:
    raise SystemExit("Could not find Hikari HomeScreen insertion point")
home_content = home_content.replace(home_anchor, home_helper + "\n" + home_anchor, 1)

active_old = '''        val activeHomeTpl = if (!tvHome && homeStudioCfg.studioHubEnabled) {
            homeStudioCfg.homeUiTemplate
        } else com.hikari.app.customization.HomeUiTemplate.CLASSIC'''
active_new = '''        val activeHomeTpl = if (!tvHome) {
            com.hikari.app.customization.HomeUiTemplate.MAGAZINE_FEED
        } else com.hikari.app.customization.HomeUiTemplate.CLASSIC'''
if home_content.count(active_old) != 1:
    raise SystemExit("Could not set Ibrahim One's single-feed home mode")
home_content = home_content.replace(active_old, active_new, 1)

rows_anchor = '''    val uniqueRows = remember(rows) {
        rows.distinctBy { it.key.ifBlank { "\${it.providerName}|\${it.title}" } }
    }
'''
rows_new = rows_anchor + '''    val unifiedFeedItems = remember(uniqueRows) {
        uniqueRows.flatMap { it.items }
            .filterNot { isReadMediaItem(it) }
            .distinctBy { it.uniqueId }
    }
'''
if home_content.count(rows_anchor) != 1:
    raise SystemExit("Could not find unique catalog rows for the unified feed")
home_content = home_content.replace(rows_anchor, rows_new, 1)

topbar_old = '''                    HomeTemplateTopBar(
                        template = activeHomeTpl,
                        providerLabel = tplProviderLabel,
                        onPickProvider = { showPicker = true },
                        onSearch = openSearch,
                        onSettings = openSettings,
                    )'''
if home_content.count(topbar_old) != 1:
    raise SystemExit("Could not replace the template top bar")
home_content = home_content.replace(topbar_old, "                    IbrahimOneTopBar(onSearch = openSearch)", 1)

hero_comment = "// Every full-page Home layout opens with the same real,"
hero_pos = home_content.find(hero_comment)
if hero_pos < 0:
    raise SystemExit("Could not locate the full-page hero banner block")
hero_if = home_content.find("if (featured.isNotEmpty())", hero_pos)
if hero_if < 0:
    raise SystemExit("Could not locate the featured banner condition")
home_content = home_content[:hero_if] + "if (false && featured.isNotEmpty())" + home_content[hero_if + len("if (featured.isNotEmpty())"):]

feed_pattern = re.compile(
    r"com\.hikari\.app\.customization\.HomeUiTemplate\.MAGAZINE_FEED -> \{\n[\s\S]*?\n                    \}\n                    com\.hikari\.app\.customization\.HomeUiTemplate\.CINEMA_WALL -> \{",
    re.MULTILINE,
)
feed_replacement = '''com.hikari.app.customization.HomeUiTemplate.MAGAZINE_FEED -> {
                        items(unifiedFeedItems, key = { "ibrahim-feed-\${it.uniqueId}" }) { media ->
                            val sourceName = providers.firstOrNull {
                                it.config.id == media.providerId
                            }?.config?.name.orEmpty()
                            IbrahimOneVideoCard(
                                item = media,
                                sourceName = sourceName,
                                onClick = { playMedia(media) },
                            )
                        }
                    }
                    com.hikari.app.customization.HomeUiTemplate.CINEMA_WALL -> {'''
home_content, feed_count = feed_pattern.subn(feed_replacement, home_content, count=1)
if feed_count != 1:
    raise SystemExit("Could not replace the magazine layout with a flat video feed")

pill_old = "        if (!TvMode.current() && !premHome) {"
pill_new = "        if (!TvMode.current() && !premHome && activeHomeTpl == com.hikari.app.customization.HomeUiTemplate.CLASSIC) {"
if home_content.count(pill_old) != 1:
    raise SystemExit("Could not disable the extra provider overlay on Ibrahim One home")
home_content = home_content.replace(pill_old, pill_new, 1)
home_file.write_text(home_content, encoding="utf-8")

# Keep navigation deliberately small: Home and Search only.
nav_file = hikari / "app/src/main/java/com/hikari/app/ui/navigation/AppNav.kt"
nav_content = nav_file.read_text(encoding="utf-8")
tabs_pattern = re.compile(r"val BottomTabs = listOf\([\s\S]*?\n\)", re.MULTILINE)
tabs_replacement = '''val BottomTabs = listOf(
    BottomTab(Routes.HOME, "الرئيسية", Icons.Filled.Home),
    BottomTab(Routes.SEARCH, "بحث", Icons.Filled.Search),
)'''
nav_content, tabs_count = tabs_pattern.subn(tabs_replacement, nav_content, count=1)
if tabs_count != 1:
    raise SystemExit("Could not simplify the bottom navigation")
nav_file.write_text(nav_content, encoding="utf-8")

print("Ibrahim One YouTube-like feed applied: flat vertical video cards, direct autoplay, Home/Search navigation.")

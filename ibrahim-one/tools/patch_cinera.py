#!/usr/bin/env python3
"""Apply Ibrahim One's independent UI/player integration to a pinned Cinera source tree."""
from __future__ import annotations
import re
import shutil
import sys
from pathlib import Path

if len(sys.argv) != 3:
    raise SystemExit("usage: patch_cinera.py <cineratv-root> <ibrahim-one-root>")

cinera = Path(sys.argv[1]).resolve()
ibrahim = Path(sys.argv[2]).resolve()
app = cinera / "app"
java = app / "src/main/java"
if not (app / "build.gradle.kts").is_file():
    raise SystemExit("Cinera source tree is missing app/build.gradle.kts")

source_java = ibrahim / "src/main/java"
for rel in (
    "io/github/askairt/cineratv/ui/screens/IbrahimFeedScreen.kt",
    "io/github/askairt/cineratv/data/provider/IbrahimAdultCatalog.kt",
    "io/github/askairt/cineratv/ui/player/IbrahimMpvActivity.kt",
    "io/github/askairt/cineratv/ui/player/IbrahimWebPlayerActivity.kt",
    "is/xyz/mpv/MPVLib.kt",
    "is/xyz/mpv/BaseMPVView.kt",
):
    src = source_java / rel
    if not src.is_file():
        raise SystemExit("Missing Ibrahim source file: " + str(src))
    dst = java / rel
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(src, dst)

def replace_once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)
    if count != 1:
        raise SystemExit(label + ": expected exactly one match, found " + str(count))
    return text.replace(old, new, 1)

# Replace the five-tab cinema shell with one direct video feed.
cinera_app = java / "io/github/askairt/cineratv/ui/CineraApp.kt"
s = cinera_app.read_text(encoding="utf-8")
s = replace_once(
    s,
    "import io.github.askairt.cineratv.ui.screens.HomeScreen\n",
    "import io.github.askairt.cineratv.ui.screens.IbrahimFeedScreen\n",
    "home screen import",
)
s, n = re.subn(
    r"private val TopDestinations = listOf\([\s\S]*?\n\)",
    'private val TopDestinations = listOf(\n  NavDestinationItem(ROUTE_HOME, "Home", Icons.Filled.Home, "nav_home")\n)',
    s,
    count=1,
)
if n != 1:
    raise SystemExit("Could not reduce navigation to the Home destination")
home_pattern = re.compile(r"    composable\(ROUTE_HOME\)\s*\{\s*HomeScreen\([\s\S]*?\n    \}", re.M)
s, n = home_pattern.subn(
    "    composable(ROUTE_HOME) {\n      IbrahimFeedScreen(onOpenProviderDetail = onOpenProviderDetail)\n    }",
    s,
    count=1,
)
if n != 1:
    raise SystemExit("Could not replace the existing Home route")
start = s.find("  // First-run gate:")
end = s.find("  if (resolvedStart == null)", start)
if start < 0 or end < 0:
    raise SystemExit("Could not locate first-run onboarding gate")
s = s[:start] + "  // Ibrahim One starts directly in the unified source feed.\n  val resolvedStart = ROUTE_HOME\n\n" + s[end:]
provider_detail_call = "        onOpenDetail = onOpenDetail\n      )"
if s.count(provider_detail_call) != 2:
    raise SystemExit("Expected two DetailScreen calls when wiring provider recommendations")
s = s.replace(
    provider_detail_call,
    "        onOpenDetail = onOpenDetail,\n"
    "        onOpenProviderDetail = onOpenProviderDetail\n"
    "      )",
)
cinera_app.write_text(s, encoding="utf-8")

# A tap on a video card should start playback automatically. Try the first
# playable stream from that exact provider; use its site player when no direct
# stream can be resolved.
detail_screen = java / "io/github/askairt/cineratv/ui/screens/DetailScreen.kt"
ds = detail_screen.read_text(encoding="utf-8")
ds = replace_once(
    ds,
    "import io.github.askairt.cineratv.ui.viewmodel.DetailViewModel\n",
    "import io.github.askairt.cineratv.ui.viewmodel.DetailViewModel\n"
    "import io.github.askairt.cineratv.ui.player.IbrahimWebPlayerActivity\n"
    "import io.github.askairt.cineratv.data.provider.IbrahimAdultCatalog\n",
    "web player and adult catalog detail imports",
)
ds = replace_once(
    ds,
    "  onOpenDetail: ((MediaType, String) -> Unit)? = null,\n",
    "  onOpenDetail: ((MediaType, String) -> Unit)? = null,\n"
    "  onOpenProviderDetail: ((String, String) -> Unit)? = null,\n",
    "provider recommendation navigation callback",
)
ds = replace_once(
    ds,
    "  val isProvider = providerName != null\n",
    "  val isProvider = providerName != null\n"
    "  var autoPlaybackTriggered by remember(providerName, providerUrl) { mutableStateOf(false) }\n"
    "  var autoStreamStarted by remember(providerName, providerUrl) { mutableStateOf(false) }\n",
    "automatic provider playback state",
)
detail_loader = """  LaunchedEffect(mediaType, mediaId, providerName, providerUrl) {
    if (providerName != null && providerUrl != null) {
      viewModel.loadProvider(providerName, providerUrl)
    } else {
      viewModel.load(mediaType, mediaId)
    }
  }
"""
auto_play = """  LaunchedEffect(providerName, providerUrl, uiState.detail) {
    val loaded = uiState.detail
    if (
      providerName != null &&
      providerUrl != null &&
      loaded?.providerName == providerName &&
      loaded.providerUrl == providerUrl &&
      !autoPlaybackTriggered
    ) {
      autoPlaybackTriggered = true
      val firstEpisode = loaded.episodes.firstOrNull()
      if (firstEpisode != null) {
        viewModel.openStreamPickerForEpisode(firstEpisode)
      } else {
        viewModel.openStreamPickerForMovie()
      }
    }
  }

  LaunchedEffect(providerName, providerUrl, uiState.streamQuery) {
    if (providerName == null || providerUrl == null || !autoPlaybackTriggered || autoStreamStarted) {
      return@LaunchedEffect
    }
    val query = uiState.streamQuery
    val stream = query.streams.firstOrNull {
      it.kind == StreamKind.DIRECT_HTTP || it.kind == StreamKind.MAGNET_OR_TORRENT
    }
    if (stream != null) {
      autoStreamStarted = true
      val request = viewModel.buildPlaybackRequest(stream)
      if (request != null) {
        viewModel.dismissStreamPicker()
        onStartPlayback(request)
      }
    } else if (query.finished) {
      autoStreamStarted = true
      val title = uiState.detail?.title.orEmpty()
      context.startActivity(Intent(context, IbrahimWebPlayerActivity::class.java).apply {
        putExtra(IbrahimWebPlayerActivity.EXTRA_URL, providerUrl)
        putExtra(IbrahimWebPlayerActivity.EXTRA_TITLE, title)
      })
    }
  }
"""
ds = replace_once(ds, detail_loader, detail_loader + auto_play, "automatic first playable stream")
related_block = """          if (uiState.similarItems.isNotEmpty() && onOpenDetail != null) {
            item(key = "detail_similar_titles") {
              SimilarTitlesSection(
                isSeries = detail.type == MediaType.SERIES,
                items = uiState.similarItems,
                horizontalPad = pad,
                onOpenDetail = onOpenDetail
              )
            }
          }
          if (providerName != null && providerUrl != null && onOpenProviderDetail != null) {
            item(key = "ibrahim_related_videos") {
              IbrahimProviderRecommendationsSection(
                providerName = providerName,
                providerUrl = providerUrl,
                title = uiState.detail?.title.orEmpty(),
                horizontalPad = pad,
                onOpenProviderDetail = onOpenProviderDetail
              )
            }
          }
        }

        // Stream Sources sidebar. Kept composed while hidden so the slide-out
"""
ds = replace_once(
    ds,
    """          if (uiState.similarItems.isNotEmpty() && onOpenDetail != null) {
            item(key = "detail_similar_titles") {
              SimilarTitlesSection(
                isSeries = detail.type == MediaType.SERIES,
                items = uiState.similarItems,
                horizontalPad = pad,
                onOpenDetail = onOpenDetail
              )
            }
          }
        }

        // Stream Sources sidebar. Kept composed while hidden so the slide-out
""",
    related_block,
    "related video item inside detail LazyColumn",
)
detail_screen.write_text(ds, encoding="utf-8")
related_function = r'''
@Composable
private fun IbrahimProviderRecommendationsSection(
  providerName: String,
  providerUrl: String,
  title: String,
  horizontalPad: Dp,
  onOpenProviderDetail: (String, String) -> Unit
) {
  var videos by remember(providerName, providerUrl, title) {
    mutableStateOf<List<IbrahimAdultCatalog.RelatedVideo>>(emptyList())
  }
  var loading by remember(providerName, providerUrl, title) { mutableStateOf(true) }

  LaunchedEffect(providerName, providerUrl, title) {
    loading = true
    videos = IbrahimAdultCatalog.searchRelated(
      title = title,
      currentProvider = providerName,
      excludeUrl = providerUrl
    )
    loading = false
  }

  if (loading || videos.isNotEmpty()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = horizontalPad, vertical = 10.dp)
    ) {
      Text(
        text = "فيديوهات مشابهة",
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground
      )
      if (loading && videos.isEmpty()) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          Text(
            text = "جارٍ البحث في بقية المصادر…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
      if (videos.isNotEmpty()) {
        LazyRow(
          contentPadding = PaddingValues(top = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          items(videos, key = { it.providerName + "|" + it.pageUrl }) { video ->
            Column(
              modifier = Modifier
                .width(176.dp)
                .clickable { onOpenProviderDetail(video.providerName, video.pageUrl) }
            ) {
              Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
              ) {
                AsyncImage(
                  model = video.posterUrl,
                  contentDescription = video.title,
                  modifier = Modifier.fillMaxWidth().height(100.dp),
                  contentScale = ContentScale.Crop
                )
              }
              Spacer(Modifier.height(6.dp))
              Text(
                text = video.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
              )
              Text(
                text = video.providerName,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.primary
              )
            }
          }
        }
      }
    }
  }
}
'''
with detail_screen.open("a", encoding="utf-8") as handle:
    handle.write("\n" + related_function)

# Present the Ibrahim identity and register the native/browser activities.
strings = app / "src/main/res/values/strings.xml"
ss = strings.read_text(encoding="utf-8")
ss = replace_once(ss, '<string name="app_name">Cinera TV</string>', '<string name="app_name">Ibrahim One</string>', "application label")
strings.write_text(ss, encoding="utf-8")

manifest = app / "src/main/AndroidManifest.xml"
ms = manifest.read_text(encoding="utf-8")
activities = """
        <activity
            android:name="io.github.askairt.cineratv.ui.player.IbrahimMpvActivity"
            android:configChanges="orientation|screenSize|keyboardHidden"
            android:exported="false"
            android:screenOrientation="sensorLandscape" />
        <activity
            android:name="io.github.askairt.cineratv.ui.player.IbrahimWebPlayerActivity"
            android:configChanges="orientation|screenSize|keyboardHidden"
            android:exported="false" />
"""
if "IbrahimMpvActivity" not in ms:
    ms = replace_once(ms, "    </application>", activities + "    </application>", "manifest activities insertion")
manifest.write_text(ms, encoding="utf-8")

# The target phone uses arm64. The build also drops NextLib's FFmpeg JNI stack
# because libmpv brings its own bundled FFmpeg stack.
gradle = app / "build.gradle.kts"
gs = gradle.read_text(encoding="utf-8")
gs = replace_once(gs, 'applicationId = "io.github.askairt.cineratv"', 'applicationId = "com.ibrahim.one"', "application id")
gs = replace_once(gs, "    targetSdk = 36\n", '    targetSdk = 36\n    ndk { abiFilters += "arm64-v8a" }\n', "arm64 ABI filter")
gs = replace_once(gs, 'include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")', 'include("arm64-v8a")', "ABI split")
gs = gs.replace("  implementation(libs.nextlib.media3ext)\n", "")
gradle.write_text(gs, encoding="utf-8")

player_screen = java / "io/github/askairt/cineratv/ui/screens/PlayerScreen.kt"
ps = player_screen.read_text(encoding="utf-8")
ps = ps.replace("import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary\n", "")
ps = ps.replace("import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory\n", "")
ps = replace_once(
    ps,
    "import io.github.askairt.cineratv.ui.player.ExternalPlayerHelper\n",
    "import io.github.askairt.cineratv.ui.player.ExternalPlayerHelper\n"
    "import io.github.askairt.cineratv.ui.player.IbrahimMpvActivity\n"
    "import org.json.JSONObject\n",
    "MPV imports",
)
ps = replace_once(
    ps,
    "val renderersFactory = NextRenderersFactory(context)",
    "val renderersFactory = DefaultRenderersFactory(context)",
    "renderer factory",
)
ps, n = re.subn(
    r'    android\.util\.Log\.i\(\s*"CineraPlayer",\s*"NextLib FFmpeg available=.*?\n    \)\n',
    '    android.util.Log.i("IbrahimPlayer", "libmpv is the primary playback engine")\n',
    ps,
    count=1,
)
if n != 1:
    raise SystemExit("Could not remove NextLib FFmpeg log reference")
ps = replace_once(
    ps,
    "  var loadedUrlKey by remember { mutableStateOf<String?>(null) }\n",
    "  var loadedUrlKey by remember { mutableStateOf<String?>(null) }\n"
    "  var mpvHandedOffUrl by remember { mutableStateOf<String?>(null) }\n",
    "MPV handoff state",
)
ps = replace_once(
    ps,
    """  val exitPlayer: () -> Unit = {
    hidePlayerForExit()
    onExit()
  }
""",
    """  val exitPlayer: () -> Unit = {
    hidePlayerForExit()
    onExit()
  }

  val mpvLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult()
  ) { result ->
    val pos = result.data?.getLongExtra(IbrahimMpvActivity.EXTRA_RESULT_POSITION, 0L) ?: 0L
    val dur = result.data?.getLongExtra(IbrahimMpvActivity.EXTRA_RESULT_DURATION, 0L) ?: 0L
    if (pos > 0L) viewModel.saveProgress(pos, dur)
    if (!exiting) exitPlayer()
  }
""",
    "MPV activity result launcher",
)
ps = replace_once(
    ps,
    "    exoPlayer.playWhenReady = if (waitForDirectBuffer) false else wasPlaying\n",
    "    exoPlayer.playWhenReady = false\n",
    "disable competing Media3 playback",
)
old_buffer = """    if (!isSameVideo && (uiState.isMagnetPlayback || isDecoderSwitch)) {
      directBufferReady = true
      directOverlayReleased = true
    } else if (!isSameVideo) {
      directBufferReady = false
      directOverlayReleased = false
      directBufferProgress = 0f
      directBufferedAheadMs = 0L
      directBufferTargetMs = DIRECT_BUFFER_FALLBACK_MS
    }
"""
new_buffer = """    if (!isSameVideo) {
      // MPV owns buffering and playback; keep the legacy Media3 overlay released.
      directBufferReady = true
      directOverlayReleased = true
      directBufferProgress = 1f
      directBufferedAheadMs = 0L
      directBufferTargetMs = DIRECT_BUFFER_FALLBACK_MS
    }
"""
ps = replace_once(ps, old_buffer, new_buffer, "disable Media3 prebuffer loop")
handoff = """  // Hand the resolved direct URL to the integrated libmpv player.
  // The original provider page is retained for the in-app website-player fallback.
  LaunchedEffect(uiState.resolvedStreamUrl, uiState.request) {
    val streamUrl = uiState.resolvedStreamUrl ?: return@LaunchedEffect
    val request = uiState.request ?: return@LaunchedEffect
    if (mpvHandedOffUrl == streamUrl) return@LaunchedEffect
    mpvHandedOffUrl = streamUrl
    exoPlayer.pause()
    val headersJson = JSONObject().apply {
      request.headers.forEach { (key, value) -> put(key, value) }
    }
    val launch = Intent(context, IbrahimMpvActivity::class.java).apply {
      putExtra(IbrahimMpvActivity.EXTRA_URL, streamUrl)
      putExtra(IbrahimMpvActivity.EXTRA_PAGE_URL, request.detailProviderUrl.orEmpty())
      putExtra(IbrahimMpvActivity.EXTRA_TITLE, request.title)
      putExtra(IbrahimMpvActivity.EXTRA_HEADERS, headersJson.toString())
      putExtra(IbrahimMpvActivity.EXTRA_POSITION, maxOf(uiState.resumePositionMs, request.startPositionMs))
    }
    mpvLauncher.launch(launch)
  }

"""
ps = replace_once(ps, "  // Language preferences are live:", handoff + "  // Language preferences are live:", "MPV handoff effect")
player_screen.write_text(ps, encoding="utf-8")

notice = cinera / "THIRD_PARTY_NOTICES_IBRAHIM.md"
notice.write_text(
    "# Ibrahim One third-party notices\n\n"
    "- Cinera TV source engine: GPL-3.0, https://github.com/askairt/cineratv\n"
    "- CloudStream provider runtime: see the upstream notices shipped in Cinera.\n"
    "- mpv-android wrapper and Android integration: MIT, https://github.com/mpv-android/mpv-android\n"
    "- libmpv: GPL-2.0-or-later; retain upstream license and corresponding source notices.\n"
    "- Adult provider packages are downloaded at runtime from their published repositories after SHA-256 verification. "
    "Each package retains its own license and repository attribution.\n\n"
    "No website protections are bypassed. Unsupported direct streams use the source website player in WebView where permitted.\n",
    encoding="utf-8",
)

print("Patched independent Ibrahim One application sources.")
print("Package: com.ibrahim.one")
print("Primary player: libmpv; fallback: embedded provider WebView")
print("Source runtime: CloudStream extensions; one-feed home UI")

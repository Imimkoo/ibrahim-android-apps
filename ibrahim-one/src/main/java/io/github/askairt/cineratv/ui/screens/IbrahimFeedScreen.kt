package io.github.askairt.cineratv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.askairt.cineratv.data.provider.IbrahimAdultCatalog
import io.github.askairt.cineratv.data.provider.CloudStreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private data class IbrahimFeedVideo(
  val title: String,
  val poster: String?,
  val provider: String,
  val pageUrl: String
)

@Composable
fun IbrahimFeedScreen(
  onOpenProviderDetail: (String, String) -> Unit,
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  val prefs = remember(context) { context.getSharedPreferences("ibrahim_one", 0) }
  var ageAccepted by remember { mutableStateOf(prefs.getBoolean("age_confirmed", false)) }
  var query by remember { mutableStateOf("") }
  var videos by remember { mutableStateOf<List<IbrahimFeedVideo>>(emptyList()) }
  var loading by remember { mutableStateOf(false) }
  var status by remember { mutableStateOf("يتم تجهيز المصادر…") }
  var refreshKey by remember { mutableIntStateOf(0) }

  LaunchedEffect(ageAccepted, query, refreshKey) {
    if (!ageAccepted) return@LaunchedEffect
    delay(if (query.isBlank()) 250L else 450L)
    loading = true
    status = if (query.isBlank()) "جارٍ تحميل الفيديوهات من المصادر…" else "جارٍ البحث في جميع المصادر…"
    videos = withContext(Dispatchers.IO) { loadUnifiedFeed(query.trim()) }
    loading = false
    status = when {
      videos.isNotEmpty() -> videos.size.toString() + " فيديو من المصادر النشطة"
      query.isNotBlank() -> "لا توجد نتائج لهذه العبارة"
      else -> "لم تُرجع المصادر فيديوهات حالياً"
    }
  }

  LaunchedEffect(ageAccepted) {
    if (!ageAccepted) return@LaunchedEffect
    status = "جارٍ فحص وتثبيت إضافات المصادر…"
    val result = IbrahimAdultCatalog.installAndLoad(context)
    status = "تم تحميل " + result.loadedProviders + " مزوداً من " + result.acceptedPackages + " إضافة مقبولة"
    refreshKey++
  }

  if (!ageAccepted) {
    AlertDialog(
      onDismissRequest = { },
      title = { Text("للبالغين فقط") },
      text = { Text("هذا التطبيق يعرض مصادر مصنّفة للبالغين فقط. بالمتابعة تؤكد أن عمرك 18 عاماً أو أكثر، وأنك ستستخدم المصادر القانونية والرضائية فقط.") },
      confirmButton = {
        Button(onClick = {
          prefs.edit().putBoolean("age_confirmed", true).apply()
          ageAccepted = true
        }) { Text("أؤكد أن عمري 18 سنة أو أكثر") }
      },
      dismissButton = {
        TextButton(onClick = { (context as? android.app.Activity)?.finish() }) { Text("خروج") }
      }
    )
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .padding(horizontal = 14.dp)
  ) {
    androidx.compose.foundation.layout.Row(
      modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("IBRAHIM ONE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text("الفيديوهات", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
      }
      IconButton(onClick = { refreshKey++ }) {
        Icon(Icons.Filled.Refresh, contentDescription = "تحديث")
      }
    }

    OutlinedTextField(
      value = query,
      onValueChange = { query = it },
      modifier = Modifier.fillMaxWidth(),
      singleLine = true,
      shape = RoundedCornerShape(16.dp),
      label = { Text("ابحث في كل المصادر") }
    )
    Spacer(Modifier.height(8.dp))
    Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))

    if (loading && videos.isEmpty()) {
      Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
      ) {
        items(videos, key = { it.provider + "|" + it.pageUrl }) { video ->
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { onOpenProviderDetail(video.provider, video.pageUrl) }
          ) {
            Surface(
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surfaceVariant
            ) {
              AsyncImage(
                model = video.poster,
                contentDescription = video.title,
                modifier = Modifier.fillMaxWidth().height(205.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop
              )
            }
            Spacer(Modifier.height(7.dp))
            Text(
              video.title,
              style = MaterialTheme.typography.titleMedium,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
              fontWeight = FontWeight.SemiBold
            )
            Text(
              video.provider,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }
      }
    }
  }
}

private suspend fun loadUnifiedFeed(query: String): List<IbrahimFeedVideo> = withContext(Dispatchers.IO) {
  val providers = CloudStreamResolver.enabledProviders()
  if (providers.isEmpty()) return@withContext emptyList()

  coroutineScope {
    providers.map { api ->
      async(Dispatchers.IO) {
        runCatching {
          val hits = if (query.isNotBlank()) {
            withTimeoutOrNull(12_000L) { api.search(query, 1)?.items.orEmpty() }.orEmpty()
          } else {
            val pageRows = api.mainPage
              .filter { it.name.isNotBlank() || it.data.isNotBlank() }
              .take(3)
            pageRows.flatMap { page ->
              withTimeoutOrNull(10_000L) {
                api.getMainPage(1, com.lagradost.cloudstream3.MainPageRequest(page.name, page.data, page.horizontalImages))
                  ?.items?.flatMap { it.list }.orEmpty()
              }.orEmpty()
            }
          }
          hits.mapNotNull { item ->
            val url = item.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
              ?: return@mapNotNull null
            IbrahimFeedVideo(item.name.ifBlank { api.name }, item.posterUrl, api.name, url)
          }
        }.getOrDefault(emptyList())
      }
    }.awaitAll().flatten().distinctBy { it.pageUrl }.take(500)
  }
}

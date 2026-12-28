package io.github.askairt.cineratv.data.provider

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.PluginManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest

/**
 * Installs only extensions explicitly tagged [Adult] + NSFW by the upstream
 * index. Downloads are SHA-256 verified before being loaded by CloudStream.
 * This metadata filter is not a guarantee of legality or availability for every
 * third-party website; unsupported or unsafe entries are skipped.
 */
object IbrahimAdultCatalog {
  private const val TAG = "IbrahimAdultCatalog"
  private const val REPO_URL =
    "https://raw.githubusercontent.com/admknight/CloudstreamExtensions/refs/heads/builds/repo.json"
  private const val INDEX_URL =
    "https://raw.githubusercontent.com/admknight/CloudstreamExtensions/refs/heads/builds/plugins.json"
  private const val SOFIE_REPO_URL =
    "https://raw.githubusercontent.com/Sofie99/cloudstream-extensions-sofie/refs/heads/builds/repo.json"
  private const val SOFIE_INDEX_URL =
    "https://raw.githubusercontent.com/Sofie99/cloudstream-extensions-sofie/refs/heads/builds/plugins.json"
  private const val MAX_PACKAGE_BYTES = 10 * 1024 * 1024
  private const val PREFS_NAME = "ibrahim_one"
  private const val PATHS_KEY = "adult_plugin_paths"
  private val pathLock = Any()
  @Volatile private var allowedPluginPaths: Set<String> = emptySet()

  fun enabledAdultProviders(): List<MainAPI> {
    val allowed = synchronized(pathLock) { allowedPluginPaths }
    if (allowed.isEmpty()) return emptyList()
    return CloudStreamResolver.enabledProviders().filter { api ->
      api.sourcePlugin?.let { it in allowed } == true
    }
  }

  data class RelatedVideo(
    val title: String,
    val posterUrl: String?,
    val providerName: String,
    val pageUrl: String
  )

  /**
   * Query the current adult source first, then the other verified adult providers.
   * Each provider is isolated by a timeout so one slow website cannot stall the list.
   */
  suspend fun searchRelated(
    title: String,
    currentProvider: String,
    excludeUrl: String,
    limit: Int = 36
  ): List<RelatedVideo> = withContext(Dispatchers.IO) {
    val query = title.trim()
    if (query.length < 2) return@withContext emptyList()
    val providers = enabledAdultProviders()
      .sortedBy { if (it.name == currentProvider) 0 else 1 }
      .take(80)

    val searchLimit = Semaphore(8)
    val results = coroutineScope {
      providers.map { api ->
        async(Dispatchers.IO) {
          searchLimit.withPermit {
            withTimeoutOrNull(9_000L) {
            runCatching { api.search(query, 1)?.items.orEmpty() }
              .getOrDefault(emptyList())
              .mapNotNull { item ->
                val page = item.url.trim()
                if ((!page.startsWith("https://") && !page.startsWith("http://")) || page == excludeUrl) {
                  null
                } else {
                  RelatedVideo(
                    title = item.name.ifBlank { api.name },
                    posterUrl = item.posterUrl,
                    providerName = api.name,
                    pageUrl = page
                  )
                }
              }
            }.orEmpty()
          }
        }
      }.awaitAll().flatten()
    }

    results.distinctBy { it.pageUrl }.take(limit)
  }

  data class InstallResult(
    val acceptedPackages: Int,
    val loadedProviders: Int,
    val failedPackages: Int
  )

  private val blocked = Regex(
    "(incest|revenge\\s*porn|non[- ]?consensual|leaked?\\s*(private|intimate)|underage|child\\s*sexual|loli|shota|schoolgirl|schoolboy)",
    RegexOption.IGNORE_CASE
  )

  private data class PackageSpec(
    val metadata: JSONObject,
    val repositoryUrl: String
  )

  private data class PreparedPackage(
    val file: File,
    val internalName: String,
    val packageUrl: String
  )

  private suspend fun fetchIndex(url: String): JSONArray? = withContext(Dispatchers.IO) {
    runCatching {
      val connection = URL(url).openConnection().apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "IbrahimOne/1.0 Android")
      }
      connection.getInputStream().use { input ->
        JSONArray(input.bufferedReader().use { it.readText() })
      }
    }.getOrNull()
  }

  suspend fun installAndLoad(context: Context): InstallResult = withContext(Dispatchers.IO) {
    CloudStreamHost.boot(context)
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    synchronized(pathLock) {
      allowedPluginPaths = prefs.getStringSet(PATHS_KEY, mutableSetOf<String>()).orEmpty().toSet()
    }

    val mainIndex = fetchIndex(INDEX_URL)
    if (mainIndex == null) {
      Log.w(TAG, "Primary adult catalogue fetch failed")
      CloudStreamHost.loadInstalled(context)
      return@withContext InstallResult(0, enabledAdultProviders().size, 0)
    }

    val mainEntries = buildList {
      for (i in 0 until mainIndex.length()) {
        val item = mainIndex.optJSONObject(i) ?: continue
        if (isAllowed(item, requireAdultPrefix = true)) add(item)
      }
    }.distinctBy { it.optString("internalName").ifBlank { it.optString("url") } }

    val knownNames = mainEntries.map { it.optString("internalName").lowercase() }.toSet()

    // Supplemental repository: active NSFW extensions with published SHA-256 hashes.
    // Names already supplied by the primary index are deliberately not installed twice.
    val supplementalIndex = fetchIndex(SOFIE_INDEX_URL)
    val supplementalEntries = if (supplementalIndex == null) {
      emptyList()
    } else {
      buildList {
        for (i in 0 until supplementalIndex.length()) {
          val item = supplementalIndex.optJSONObject(i) ?: continue
          if (isAllowed(item, requireAdultPrefix = false)) add(item)
        }
      }.filterNot { it.optString("internalName").lowercase() in knownNames }
        .distinctBy { it.optString("internalName").ifBlank { it.optString("url") } }
    }

    val specs = mainEntries.map { PackageSpec(it, REPO_URL) } +
      supplementalEntries.map { PackageSpec(it, SOFIE_REPO_URL) }

    runCatching { ProviderCatalog.addRepository(context, REPO_URL) }
    if (supplementalEntries.isNotEmpty()) {
      runCatching { ProviderCatalog.addRepository(context, SOFIE_REPO_URL) }
    }

    val semaphore = Semaphore(4)
    val prepared = coroutineScope {
      specs.map { spec ->
        async(Dispatchers.IO) {
          semaphore.withPermit {
            preparePackage(context, spec.metadata, spec.repositoryUrl)
          }
        }
      }.awaitAll()
    }

    var loaded = 0
    var failed = 0
    val allowedPaths = linkedSetOf<String>()
    for (item in prepared) {
      if (item == null) {
        failed++
        continue
      }
      val success = runCatching {
        PluginManager.loadPlugin(context, item.file, item.internalName, item.packageUrl)
      }.getOrElse {
        Log.w(TAG, "Plugin load failed: " + item.internalName, it)
        false
      }
      if (success) {
        loaded++
        allowedPaths.add(item.file.absolutePath)
      } else {
        failed++
      }
    }

    CloudStreamHost.loadInstalled(context)
    synchronized(pathLock) { allowedPluginPaths = allowedPaths.toSet() }
    prefs.edit().putStringSet(PATHS_KEY, allowedPaths).apply()

    val visibleProviders = enabledAdultProviders().size
    Log.i(
      TAG,
      "Accepted " + specs.size +
        " packages (primary=" + mainEntries.size +
        ", supplemental=" + supplementalEntries.size +
        "); loaded=" + loaded +
        "; adult providers=" + visibleProviders +
        "; failed=" + failed
    )
    InstallResult(specs.size, visibleProviders, failed)
  }

  private fun isAllowed(item: JSONObject, requireAdultPrefix: Boolean): Boolean {
    if (item.optInt("status", 0) != 1) return false
    val name = item.optString("name").trim()
    if (requireAdultPrefix && !name.startsWith("[Adult]", ignoreCase = true)) return false
    val types = item.optJSONArray("tvTypes") ?: return false
    if ((0 until types.length()).none { types.optString(it).equals("NSFW", true) }) return false
    val url = item.optString("url").trim()
    if (!url.startsWith("https://", true)) return false
    if (item.optString("jarUrl").isNotBlank()) return false
    val hash = item.optString("fileHash").removePrefix("sha256-")
    if (!hash.matches(Regex("(?i)^[a-f0-9]{64}$"))) return false
    if (blocked.containsMatchIn(name + " " + item.optString("description"))) return false
    return true
  }

  private fun preparePackage(
    context: Context,
    item: JSONObject,
    repositoryUrl: String
  ): PreparedPackage? {
    val internalName = item.optString("internalName").trim().ifBlank {
      item.optString("name").removePrefix("[Adult]").trim()
    }.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { return null }
    val url = item.optString("url").trim()
    val expected = item.optString("fileHash").removePrefix("sha256-").lowercase()
    val target = PluginManager.getPluginPath(context, internalName, repositoryUrl)
    target.parentFile?.mkdirs()

    if (!target.isFile || sha256(target.readBytes()) != expected) {
      val connection = URL(url).openConnection().apply {
        connectTimeout = 15_000
        readTimeout = 45_000
        setRequestProperty("User-Agent", "IbrahimOne/1.0 Android")
      }
      val bytes = connection.getInputStream().use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
          val count = input.read(buffer)
          if (count < 0) break
          total += count
          if (total > MAX_PACKAGE_BYTES) throw IllegalStateException("Plugin exceeds 10 MiB")
          output.write(buffer, 0, count)
        }
        output.toByteArray()
      }
      if (bytes.isEmpty() || sha256(bytes) != expected) {
        Log.w(TAG, "Checksum mismatch: " + item.optString("name"))
        return null
      }
      val temporary = File(target.parentFile, target.name + ".download")
      temporary.writeBytes(bytes)
      if (target.exists() && !target.delete()) {
        temporary.delete()
        return null
      }
      if (!temporary.renameTo(target)) {
        temporary.delete()
        return null
      }
    }
    return PreparedPackage(target, internalName, url)
  }

  private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
      .joinToString("") { "%02x".format(it) }
}

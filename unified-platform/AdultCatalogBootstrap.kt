package com.hikari.app

import android.content.Context
import com.hikari.app.cs3.Cs3MangaProvider
import com.hikari.app.cs3.Cs3PluginManager
import com.hikari.app.data.AppStore
import com.hikari.app.data.Logs
import com.hikari.app.data.ProviderConfig
import com.hikari.app.data.ProviderType
import com.hikari.app.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Installs active, explicitly adult-tagged CloudStream providers on first
 * launch and refreshes them when their upstream SHA-256 changes.
 */
object AdultCatalogBootstrap {
    private const val PLUGINS_URL =
        "https://raw.githubusercontent.com/admknight/CloudstreamExtensions/refs/heads/builds/plugins.json"

    private val blockedTerms = Regex(
        "(incest|ifsa|revenge\\s*porn|non[- ]?consensual|leaked?\\s*(?:private|intimate)|underage|child\\s*sexual|loli|shota|schoolgirl|schoolboy|barely\\s*legal)",
        RegexOption.IGNORE_CASE,
    )

    suspend fun install(context: Context, store: AppStore): Int = withContext(Dispatchers.IO) {
        val manifestText = Http.fetchStringRobust(
            PLUGINS_URL,
            headers = emptyMap(),
            readTimeoutSec = 45,
        ).getOrNull() ?: run {
            Logs.log("AdultSources", "catalogue fetch failed; keeping installed providers")
            return@withContext 0
        }

        val manifest = runCatching { JSONArray(manifestText) }.getOrNull() ?: run {
            Logs.log("AdultSources", "catalogue JSON was invalid")
            return@withContext 0
        }

        val candidates = buildList {
            for (i in 0 until manifest.length()) {
                val entry = manifest.optJSONObject(i) ?: continue
                if (isAllowedEntry(entry)) add(entry)
            }
        }.take(100)

        val oldProviders = store.providers()
        val oldBySource = oldProviders
            .filter { it.type == ProviderType.CS3 && !it.extra.isNullOrBlank() }
            .groupBy { it.extra!! }

        val semaphore = Semaphore(3)
        val results = coroutineScope {
            candidates.map { entry ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        installOne(context, entry, oldBySource)
                    }
                }
            }.awaitAll()
        }

        val changed = results.flatten()
        if (changed.isNotEmpty()) {
            val changedSources = changed.mapNotNull { it.extra }.toSet()
            store.updateProviders { current ->
                current.filterNot {
                    it.type == ProviderType.CS3 &&
                        !it.extra.isNullOrBlank() &&
                        it.extra in changedSources
                } + changed
            }
        }

        Logs.log(
            "AdultSources",
            "catalogue checked: " + candidates.size +
                " active adult entries; installed/updated " + changed.size + " provider row(s)",
        )
        changed.size
    }

    private fun isAllowedEntry(entry: JSONObject): Boolean {
        if (entry.optInt("status", 0) != 1) return false
        val name = entry.optString("name").trim()
        if (!name.startsWith("[Adult]", ignoreCase = true)) return false

        val types = entry.optJSONArray("tvTypes") ?: return false
        if ((0 until types.length()).none {
                types.optString(it).equals("NSFW", ignoreCase = true)
            }) return false

        val url = entry.optString("url").trim()
        if (!url.startsWith("https://", ignoreCase = true)) return false

        // The Hikari CS3 loader consumes normal .cs3 packages. Skip entries
        // that declare a separate external JAR rather than guessing at it.
        if (entry.optString("jarUrl").isNotBlank()) return false

        val description = entry.optString("description")
        if (blockedTerms.containsMatchIn(name) || blockedTerms.containsMatchIn(description)) return false

        val expected = entry.optString("fileHash").removePrefix("sha256-")
        return expected.matches(Regex("(?i)[0-9a-f]{64}"))
    }

    private suspend fun installOne(
        context: Context,
        entry: JSONObject,
        oldBySource: Map<String, List<ProviderConfig>>,
    ): List<ProviderConfig> {
        val sourceUrl = entry.optString("url").trim()
        val expectedHash = entry.optString("fileHash").removePrefix("sha256-").lowercase()
        val existing = oldBySource[sourceUrl].orEmpty().firstOrNull()
        val oldFile = existing?.url?.takeIf { it.isNotBlank() }?.let { File(it) }

        if (oldFile?.isFile == true &&
            runCatching { sha256(oldFile.readBytes()) == expectedHash }.getOrDefault(false)
        ) {
            return emptyList()
        }

        val bytes = Http.fetchBytesCancellable(
            sourceUrl,
            headers = emptyMap(),
            readTimeoutSec = 60,
            callTimeoutSec = 120,
        ) ?: return emptyList()

        if (bytes.isEmpty() || bytes.size > 10 * 1024 * 1024) return emptyList()
        if (sha256(bytes) != expectedHash) {
            Logs.log("AdultSources", "checksum mismatch; skipped " + entry.optString("name"))
            return emptyList()
        }

        val rawName = entry.optString("internalName")
            .ifBlank { entry.optString("name").removePrefix("[Adult]").trim() }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "adult-provider" }

        val stableId = shortHash(sourceUrl)
        val directory = File(context.filesDir, "cs3").apply { mkdirs() }
        val target = File(directory, "adult-" + stableId + ".cs3")
        val temporary = File(directory, "adult-" + stableId + ".tmp")
        val backup = File(directory, "adult-" + stableId + ".bak")

        runCatching { temporary.delete() }
        if (!runCatching { temporary.writeBytes(bytes) }.isSuccess) return emptyList()

        val trial = runCatching {
            Cs3PluginManager.reload(context, temporary)
        }.getOrDefault(emptyList())

        val videoApis = trial.filterNot { api ->
            runCatching { Cs3MangaProvider.isMangaApi(api) }.getOrDefault(false)
        }
        if (videoApis.isEmpty()) {
            runCatching { temporary.delete() }
            return emptyList()
        }

        runCatching { backup.delete() }
        if (target.exists() && !target.renameTo(backup)) {
            runCatching { temporary.delete() }
            return emptyList()
        }
        if (!temporary.renameTo(target)) {
            if (backup.exists()) backup.renameTo(target)
            runCatching { temporary.delete() }
            return emptyList()
        }

        val finalApis = runCatching {
            Cs3PluginManager.reload(context, target)
        }.getOrDefault(emptyList()).filterNot { api ->
            runCatching { Cs3MangaProvider.isMangaApi(api) }.getOrDefault(false)
        }

        if (finalApis.isEmpty()) {
            runCatching { target.delete() }
            if (backup.exists()) backup.renameTo(target)
            return emptyList()
        }

        runCatching { backup.delete() }
        val displayName = entry.optString("name")
            .removePrefix("[Adult]")
            .trim()
            .ifBlank { rawName }
        val iconUrl = entry.optString("iconUrl").takeIf { it.isNotBlank() }

        return finalApis.mapIndexed { index, api ->
            ProviderConfig(
                id = "cs3|" + target.name.hashCode() + "|" + index,
                name = api.name.ifBlank { displayName },
                type = ProviderType.CS3,
                url = target.absolutePath,
                iconUrl = iconUrl,
                extra = sourceUrl,
                nsfw = true,
                lang = runCatching { api.lang }.getOrNull()?.trim()?.takeIf { it.isNotBlank() },
            )
        }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun shortHash(value: String): String = sha256(value.toByteArray()).take(12)
}

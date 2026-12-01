package dev.sonder.mobile.playback

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class AutoEqEntry(
    val name: String,
    val source: String,
    val rig: String?,
    val path: String,
) {
    fun parametricEqUrl(resultsBase: String = RESULTS_BASE_URL): String? {
        if (path.isEmpty() || path.contains('?') || path.contains('#') || path.contains('\\')) {
            return null
        }
        val segments = path.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        val folder = segments.lastOrNull() ?: return null
        return "$resultsBase/$path/${folder}%20ParametricEQ.txt"
    }

    companion object {
        const val RESULTS_BASE_URL =
            "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
    }
}

/**
 * Pure AutoEQ `INDEX.md` parser and search engine matching `sonder-autoeq`.
 */
object AutoEqIndex {
    fun parseIndex(text: String): List<AutoEqEntry> =
        text.lineSequence().mapNotNull(::parseLine).toList()

    private fun parseLine(raw: String): AutoEqEntry? {
        val line = raw.trim()
        if (!line.startsWith("- [")) return null
        val afterPrefix = line.removePrefix("- [")
        val linkSplit = afterPrefix.indexOf("](./")
        if (linkSplit <= 0) return null
        val name = afterPrefix.substring(0, linkSplit).trim()
        val rest = afterPrefix.substring(linkSplit + 4)
        val byIndex = rest.lastIndexOf(") by ")
        if (byIndex <= 0) return null
        val path = rest.substring(0, byIndex)
        val credit = rest.substring(byIndex + 5)
        val (source, rig) = if (" on " in credit) {
            val idx = credit.indexOf(" on ")
            credit.substring(0, idx).trim() to credit.substring(idx + 4).trim().ifEmpty { null }
        } else {
            credit.trim() to null
        }
        if (name.isEmpty() || path.isEmpty()) return null
        return AutoEqEntry(name = name, source = source, rig = rig, path = path)
    }

    private fun compact(s: String): String =
        buildString(s.length) {
            for (c in s) {
                if (c.isLetterOrDigit()) append(c.lowercaseChar())
            }
        }

    private fun sourceRank(source: String): Int = when (source) {
        "oratory1990" -> 0
        "crinacle" -> 1
        else -> 2
    }

    fun search(entries: List<AutoEqEntry>, query: String, limit: Int = 25): List<AutoEqEntry> {
        if (limit <= 0) return emptyList()
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val compactQuery = compact(query)
        if (words.isEmpty() && compactQuery.isEmpty()) {
            return entries.take(limit)
        }

        val scored = entries.mapNotNull { entry ->
            val lowerName = entry.name.lowercase()
            val compactName = compact(entry.name)
            val allWords = words.all { it in lowerName }
            val compactMatch = compactQuery.isNotEmpty() && compactQuery in compactName
            if (!allWords && !compactMatch) return@mapNotNull null

            val exact = compactName == compactQuery
            val starts = compactName.startsWith(compactQuery)
            val score = when {
                exact -> 0
                starts -> 1
                allWords -> 2
                else -> 3
            }
            Triple(score, sourceRank(entry.source), entry)
        }

        return scored.sortedWith(
            compareBy<Triple<Int, Int, AutoEqEntry>> { it.first }
                .thenBy { it.second }
                .thenBy { it.third.name.lowercase() },
        ).take(limit).map { it.third }
    }
}

class AutoEqRepository(context: Context) {
    private val cacheFile = File(File(context.cacheDir, "autoeq"), "INDEX.md")
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedEntries: List<AutoEqEntry>? = null

    suspend fun search(query: String, limit: Int = 25): Result<List<AutoEqEntry>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val entries = loadIndex()
                AutoEqIndex.search(entries, query, limit)
            }
        }

    suspend fun fetchParametricEq(entry: AutoEqEntry): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = entry.parametricEqUrl()
                    ?: error("Invalid AutoEQ path for ${entry.name}")
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("AutoEQ HTTP ${resp.code} for ${entry.name}")
                    }
                    resp.body?.string() ?: error("Empty AutoEQ response")
                }
            }
        }

    private fun loadIndex(): List<AutoEqEntry> {
        cachedEntries?.let { return it }
        val maxAgeMs = 7L * 24 * 3600 * 1000
        if (cacheFile.exists() && System.currentTimeMillis() - cacheFile.lastModified() < maxAgeMs) {
            val parsed = AutoEqIndex.parseIndex(cacheFile.readText())
            if (parsed.isNotEmpty()) {
                cachedEntries = parsed
                return parsed
            }
        }

        val url = "${AutoEqEntry.RESULTS_BASE_URL}/INDEX.md"
        val fetched = runCatching {
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("AutoEQ index HTTP ${resp.code}")
                resp.body?.string() ?: error("Empty AutoEQ index")
            }
        }

        val text = fetched.getOrElse { err ->
            if (cacheFile.exists()) {
                cacheFile.readText()
            } else {
                throw err
            }
        }

        if (fetched.isSuccess) {
            runCatching {
                cacheFile.parentFile?.mkdirs()
                cacheFile.writeText(text)
            }
        }

        val parsed = AutoEqIndex.parseIndex(text)
        cachedEntries = parsed
        return parsed
    }
}

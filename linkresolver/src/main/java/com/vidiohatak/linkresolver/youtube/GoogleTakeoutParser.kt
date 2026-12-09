package com.vidiohatak.linkresolver.youtube

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.TakeoutImportItem

/**
 * Parses Google Takeout YouTube exports (watch-history.json, playlist CSV files, subscriptions.csv, or plain URL lists).
 */
class GoogleTakeoutParser {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val listAdapter = moshi.adapter<List<Any?>>(
        Types.newParameterizedType(List::class.java, Any::class.java)
    )
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun parse(content: String, fileName: String = "takeout"): List<TakeoutImportItem> {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return emptyList()

        return when {
            trimmed.startsWith("[") -> parseTakeoutJsonArray(trimmed, fileName)
            trimmed.startsWith("{") -> parseTakeoutJsonObject(trimmed, fileName)
            fileName.endsWith(".csv", ignoreCase = true) || looksLikeCsv(trimmed) -> parseTakeoutCsv(trimmed, fileName)
            else -> parsePlainText(trimmed, fileName)
        }.distinctBy { it.url }
    }

    private fun parseTakeoutJsonArray(raw: String, sourceName: String): List<TakeoutImportItem> {
        val array = runCatching { listAdapter.fromJson(raw) }.getOrNull() ?: return emptyList()
        return parseElementsList(array, sourceName)
    }

    private fun parseElementsList(array: List<Any?>, sourceName: String): List<TakeoutImportItem> {
        val out = mutableListOf<TakeoutImportItem>()
        for (entry in array) {
            when (entry) {
                is Map<*, *> -> {
                    val rawUrl = (entry["titleUrl"] as? String).orEmpty()
                        .ifBlank { (entry["url"] as? String).orEmpty() }
                        .ifBlank { (entry["link"] as? String).orEmpty() }
                    val url = Formatters.cleanUrl(rawUrl)
                    if (url.startsWith("http", ignoreCase = true)) {
                        val title = (entry["title"] as? String).orEmpty()
                            .removePrefix("Watched ")
                            .removePrefix("تمت مشاهدة ")
                            .ifBlank { url }
                        val time = (entry["time"] as? String)?.takeIf { it.isNotBlank() }
                        out.add(TakeoutImportItem(url = url, title = title, sourceListName = sourceName, timestampHint = time))
                    }
                }
                is String -> {
                    Formatters.extractFirstUrl(entry)?.let { url ->
                        out.add(TakeoutImportItem(url = url, title = url, sourceListName = sourceName))
                    }
                }
            }
        }
        return out
    }

    private fun parseTakeoutJsonObject(raw: String, sourceName: String): List<TakeoutImportItem> {
        val obj = runCatching { mapAdapter.fromJson(raw) }.getOrNull() ?: return emptyList()
        val candidates = listOf("items", "videos", "links", "playlists", "subscriptions")
        for (key in candidates) {
            val arr = obj[key] as? List<*>
            if (arr != null) {
                return parseElementsList(arr, sourceName)
            }
        }
        return parsePlainText(raw, sourceName)
    }

    private fun parseTakeoutCsv(raw: String, sourceName: String): List<TakeoutImportItem> {
        val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return emptyList()
        val out = mutableListOf<TakeoutImportItem>()
        lines.forEachIndexed { index, line ->
            val url = Formatters.extractFirstUrl(line)
            if (url != null) {
                val cols = line.split(',')
                val title = cols.firstOrNull { !it.contains("http", ignoreCase = true) && it.isNotBlank() }
                    ?.trim('"', ' ')
                    ?.ifBlank { url } ?: url
                out.add(TakeoutImportItem(url = url, title = title, sourceListName = sourceName))
            } else if (index > 0) {
                val firstCol = line.split(',').firstOrNull()?.trim('"', ' ') ?: ""
                if (Regex("""^[A-Za-z0-9_-]{11}$""").matches(firstCol)) {
                    val ytUrl = "https://www.youtube.com/watch?v=$firstCol"
                    out.add(TakeoutImportItem(url = ytUrl, title = "YouTube Video $firstCol", sourceListName = sourceName))
                }
            }
        }
        return out
    }

    private fun parsePlainText(raw: String, sourceName: String): List<TakeoutImportItem> {
        return Formatters.extractAllUrls(raw).map { url ->
            TakeoutImportItem(url = url, title = url, sourceListName = sourceName)
        }
    }

    private fun looksLikeCsv(raw: String): Boolean {
        val firstLine = raw.lineSequence().firstOrNull().orEmpty().lowercase()
        return firstLine.contains("video id") || firstLine.contains("channel id") || firstLine.contains("playlist")
    }
}

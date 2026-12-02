package com.tosuite.kagetv.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

const val MAX_SEARCH_ENTRIES_PER_SERVER = 10

@Serializable
data class SearchResultEntry(
    val query: String,
    val items: List<EmbyItem> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
private data class SearchHistoryData(
    val byServer: Map<String, List<SearchResultEntry>> = emptyMap()
)

/**
 * Pure helper to upsert a search result entry at the top of a server's list,
 * deduplicating by case-insensitive query and capping at [maxEntries].
 */
fun upsertSearchEntry(
    existing: List<SearchResultEntry>,
    query: String,
    items: List<EmbyItem>,
    maxEntries: Int = MAX_SEARCH_ENTRIES_PER_SERVER,
    nowMs: Long = System.currentTimeMillis()
): List<SearchResultEntry> {
    val clean = query.trim()
    if (clean.isBlank()) return existing
    val filtered = existing.filterNot { it.query.equals(clean, ignoreCase = true) }
    val next = listOf(SearchResultEntry(query = clean, items = items, updatedAtMs = nowMs)) + filtered
    return next.take(maxEntries)
}

class SearchHistoryStore(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val file: File
        get() = File(context.filesDir, "search_history.json")

    private var cache: SearchHistoryData = loadFromDisk()

    fun reload() {
        cache = loadFromDisk()
    }

    private fun loadFromDisk(): SearchHistoryData {
        if (!file.exists()) return SearchHistoryData()
        return runCatching {
            json.decodeFromString<SearchHistoryData>(file.readText())
        }.getOrElse { SearchHistoryData() }
    }

    private fun saveToDisk(data: SearchHistoryData) {
        cache = data
        runCatching {
            val tmp = File(context.filesDir, "search_history.json.tmp")
            tmp.writeText(json.encodeToString(data))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(data))
                tmp.delete()
            }
        }
    }

    fun getEntries(serverKey: String): List<SearchResultEntry> {
        if (serverKey.isBlank()) return emptyList()
        return cache.byServer[serverKey].orEmpty()
    }

    fun saveEntry(serverKey: String, query: String, items: List<EmbyItem>): List<SearchResultEntry> {
        if (serverKey.isBlank()) return emptyList()
        val updated = upsertSearchEntry(getEntries(serverKey), query, items)
        val nextMap = cache.byServer.toMutableMap()
        nextMap[serverKey] = updated
        saveToDisk(SearchHistoryData(byServer = nextMap))
        return updated
    }

    fun deleteEntry(serverKey: String, query: String): List<SearchResultEntry> {
        if (serverKey.isBlank()) return emptyList()
        val updated = getEntries(serverKey).filterNot { it.query.equals(query, ignoreCase = true) }
        val nextMap = cache.byServer.toMutableMap()
        nextMap[serverKey] = updated
        saveToDisk(SearchHistoryData(byServer = nextMap))
        return updated
    }
}

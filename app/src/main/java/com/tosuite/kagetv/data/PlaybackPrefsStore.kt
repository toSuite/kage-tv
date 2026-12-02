package com.tosuite.kagetv.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class PlaybackPrefsData(
    val items: Map<String, PlaybackTrackPref> = emptyMap(),
    val series: Map<String, PlaybackTrackPref> = emptyMap()
)

class PlaybackPrefsStore(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val file: File
        get() = File(context.filesDir, "playback_prefs.json")

    private var cache: PlaybackPrefsData = loadFromDisk()

    fun reload() {
        cache = loadFromDisk()
    }

    private fun loadFromDisk(): PlaybackPrefsData {
        if (!file.exists()) return PlaybackPrefsData()
        return runCatching {
            json.decodeFromString<PlaybackPrefsData>(file.readText())
        }.getOrElse { PlaybackPrefsData() }
    }

    private fun saveToDisk(data: PlaybackPrefsData) {
        cache = data
        runCatching {
            val tmp = File(context.filesDir, "playback_prefs.json.tmp")
            tmp.writeText(json.encodeToString(data))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(data))
                tmp.delete()
            }
        }
    }

    private fun key(serverKey: String, id: String): String = "$serverKey|$id"

    fun getItemPref(serverKey: String, itemId: String): PlaybackTrackPref? {
        if (itemId.isBlank()) return null
        return cache.items[key(serverKey, itemId)]
    }

    fun getSeriesPref(serverKey: String, seriesId: String): PlaybackTrackPref? {
        if (seriesId.isBlank()) return null
        return cache.series[key(serverKey, seriesId)]
    }

    fun savePref(
        serverKey: String,
        itemId: String,
        seriesId: String,
        pref: PlaybackTrackPref
    ) {
        if (itemId.isBlank()) return
        val nextItems = cache.items.toMutableMap()
        nextItems[key(serverKey, itemId)] = pref
        val prunedItems = if (nextItems.size > 200) {
            nextItems.entries
                .sortedByDescending { it.value.updatedAtMs }
                .take(200)
                .associate { it.key to it.value }
        } else {
            nextItems
        }

        val nextSeries = cache.series.toMutableMap()
        if (seriesId.isNotBlank()) {
            nextSeries[key(serverKey, seriesId)] = pref
        }
        val prunedSeries = if (nextSeries.size > 100) {
            nextSeries.entries
                .sortedByDescending { it.value.updatedAtMs }
                .take(100)
                .associate { it.key to it.value }
        } else {
            nextSeries
        }

        saveToDisk(PlaybackPrefsData(items = prunedItems, series = prunedSeries))
    }
}

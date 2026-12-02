package com.tosuite.kagetv.data

import android.content.Context
import android.os.Build
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class LibraryFilter(
    val sortIdx: Int = 0,
    val sortDesc: Boolean = true,
    val minYear: Int = 0,
    val maxYear: Int = 0,
    val genre: String = "",
    val listView: Boolean = false
)

@Serializable
data class ServerConfig(
    val name: String = "",
    val url: String = "",
    val username: String = "",
    val userId: String = "",
    val token: String = "",
    val serverId: String = "",
    val userAgent: String = "",
    val libraryFilters: Map<String, LibraryFilter> = emptyMap()
) {
    fun displayName(): String = name.trim().ifEmpty { url }
}

@Serializable
data class AppConfig(
    val deviceId: String = UUID.randomUUID().toString(),
    val deviceName: String = Build.MODEL ?: "AndroidTV",
    val clientName: String = "kage-tv",
    val clientVersion: String = "0.1.0",
    val userAgent: String = "kage-tv/0.1.0",
    val language: String = "auto", // "auto", "zh", "en"
    val autoPlayNext: Boolean = true,
    val heartbeatSec: Int = 10,
    val activeServer: String = "",
    val geminiApiKey: String = "",
    val servers: List<ServerConfig> = emptyList()
) {
    fun currentServer(): ServerConfig? {
        if (servers.isEmpty()) return null
        return servers.firstOrNull { it.displayName() == activeServer || it.url == activeServer }
            ?: servers.first()
    }

    fun getLibraryFilter(serverKey: String, libraryId: String): LibraryFilter {
        val srv = servers.firstOrNull { it.displayName() == serverKey } ?: return LibraryFilter()
        return srv.libraryFilters[libraryId] ?: LibraryFilter()
    }

    fun withLibraryFilter(serverKey: String, libraryId: String, filter: LibraryFilter): AppConfig {
        val updated = servers.map { s ->
            if (s.displayName() == serverKey) {
                val map = s.libraryFilters.toMutableMap()
                map[libraryId] = filter
                s.copy(libraryFilters = map)
            } else s
        }
        return copy(servers = updated)
    }

    fun upsertServer(server: ServerConfig, editIndex: Int = -1): AppConfig {
        val list = servers.toMutableList()
        if (editIndex in list.indices) {
            list[editIndex] = server
        } else {
            val existingIdx = list.indexOfFirst {
                it.displayName() == server.displayName() || (it.url == server.url && it.username == server.username)
            }
            if (existingIdx >= 0) {
                list[existingIdx] = server
            } else {
                list.add(server)
            }
        }
        return copy(servers = list, activeServer = server.displayName())
    }

    fun removeServer(displayName: String): AppConfig {
        val remaining = servers.filterNot { it.displayName() == displayName }
        val nextActive = if (activeServer == displayName) {
            remaining.firstOrNull()?.displayName().orEmpty()
        } else activeServer
        return copy(servers = remaining, activeServer = nextActive)
    }
}

class ConfigStore(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val file: File
        get() = File(context.filesDir, "config.json")

    fun load(): AppConfig {
        if (!file.exists()) {
            val fresh = AppConfig()
            save(fresh)
            return fresh
        }
        return runCatching {
            json.decodeFromString<AppConfig>(file.readText())
        }.getOrElse {
            AppConfig()
        }
    }

    fun save(cfg: AppConfig) {
        runCatching {
            val tmp = File(context.filesDir, "config.json.tmp")
            tmp.writeText(json.encodeToString(cfg))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(cfg))
                tmp.delete()
            }
        }
    }
}

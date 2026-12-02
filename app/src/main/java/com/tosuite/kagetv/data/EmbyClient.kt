package com.tosuite.kagetv.data

import android.content.Context
import com.tosuite.kagetv.KageApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.util.Calendar
import java.util.concurrent.TimeUnit

data class SortOption(val labelKey: String, val sortBy: String)

val LIBRARY_SORT_OPTIONS = listOf(
    SortOption("sort_date_added", "DateCreated,SortName"),
    SortOption("sort_year", "PremiereDate,ProductionYear,SortName"),
    SortOption("sort_rating", "CommunityRating,SortName"),
    SortOption("sort_name", "SortName"),
    SortOption("sort_random", "Random")
)

data class YearPreset(val labelKey: String, val minYear: Int, val maxYear: Int)

fun buildYearPresets(currentYear: Int = Calendar.getInstance().get(Calendar.YEAR)): List<YearPreset> = listOf(
    YearPreset("year_all", 0, 0),
    YearPreset("year_recent3", (currentYear - 2).coerceAtLeast(2000), currentYear),
    YearPreset("year_2020s", 2020, currentYear.coerceAtLeast(2020)),
    YearPreset("year_2010s", 2010, 2019),
    YearPreset("year_2000s", 2000, 2009),
    YearPreset("year_1990s", 1990, 1999),
    YearPreset("year_pre1990", 0, 1989)
)

val YEAR_PRESETS: List<YearPreset> by lazy { buildYearPresets() }

class EmbyClient(
    private val context: Context,
    private val cfg: AppConfig,
    private val srv: ServerConfig
) {
    companion object {
        val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        val sharedJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    val baseUrl: String = srv.url.trimEnd('/')
    val userAgent: String = srv.userAgent.ifBlank { cfg.userAgent }
    val token: String = srv.token
    val userId: String = srv.userId

    val httpClient: OkHttpClient = sharedHttpClient
    private val json: Json = sharedJson

    @Volatile
    private var imagePrefix: String = "/emby"

    init {
        KageApplication.activeUserAgent = userAgent
        KageApplication.activeToken = token
        KageApplication.activeAuthHeader = authHeader()
    }

    private val cacheRoot: File by lazy {
        val hash = sha256("$baseUrl|$userId").take(12)
        File(File(context.cacheDir, "api_cache"), hash).apply { mkdirs() }
    }
    private val itemMemCache = java.util.concurrent.ConcurrentHashMap<String, EmbyItem>()

    private fun authHeader(): String {
        val base = """MediaBrowser Client="${cfg.clientName}", Device="${cfg.deviceName}", DeviceId="${cfg.deviceId}", Version="${cfg.clientVersion}""""
        return if (token.isNotBlank()) """$base, Token="$token"""" else base
    }

    private fun sha256(s: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(ns: String, key: String): File {
        val dir = File(cacheRoot, ns).apply { mkdirs() }
        return File(dir, "${sha256(key)}.json")
    }

    private inline fun <reified T> readCache(ns: String, key: String, ttlMs: Long): T? {
        val f = cacheFile(ns, key)
        if (!f.exists()) return null
        if (System.currentTimeMillis() - f.lastModified() > ttlMs) return null
        return runCatching { json.decodeFromString<T>(f.readText()) }.getOrNull()
    }

    private inline fun <reified T> writeCache(ns: String, key: String, value: T) {
        runCatching {
            cacheFile(ns, key).writeText(json.encodeToString(value))
        }
    }

    fun clearCache(namespace: String = "") {
        if (namespace.isBlank() || namespace == "item") {
            itemMemCache.clear()
        }
        runCatching {
            if (namespace.isBlank()) {
                cacheRoot.deleteRecursively()
                cacheRoot.mkdirs()
            } else {
                File(cacheRoot, namespace).deleteRecursively()
            }
        }
    }

    private suspend fun requestRaw(
        method: String,
        path: String,
        query: Map<String, String> = emptyMap(),
        bodyJson: String? = null,
        tryEmbyPrefix: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        val candidates = if (tryEmbyPrefix && !path.startsWith("/emby/")) {
            listOf("/emby$path", path)
        } else {
            listOf(path)
        }
        var lastError: Exception? = null
        for (p in candidates) {
            val urlBuilder = (baseUrl + p).toHttpUrlOrNull()?.newBuilder()
                ?: throw IllegalArgumentException("Invalid server URL: $baseUrl")
            query.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            val reqBuilder = Request.Builder()
                .url(urlBuilder.build())
                .header("User-Agent", userAgent)
                .header("X-Emby-Authorization", authHeader())
                .header("Accept", "application/json")
            if (token.isNotBlank()) {
                reqBuilder.header("X-Emby-Token", token)
            }
            val reqBody = bodyJson?.toRequestBody("application/json; charset=utf-8".toMediaType())
                ?: if (method == "POST") "".toRequestBody("application/json".toMediaType()) else null
            reqBuilder.method(method, reqBody)

            try {
                var retryWithoutPrefix = false
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        imagePrefix = if (p.startsWith("/emby/")) "/emby" else ""
                        return@withContext text
                    }
                    if (resp.code == 404 && p.startsWith("/emby/")) {
                        lastError = RuntimeException("HTTP ${resp.code}: $text")
                        retryWithoutPrefix = true
                    } else {
                        throw RuntimeException("HTTP ${resp.code}: ${text.take(180)}")
                    }
                }
                if (retryWithoutPrefix) continue
            } catch (e: Exception) {
                lastError = e
                if (p.startsWith("/emby/")) continue
                throw e
            }
        }
        throw lastError ?: RuntimeException("Request failed")
    }

    suspend fun authenticate(username: String, password: String): AuthResponse {
        val payload = """{"Username":${json.encodeToString(username)},"Pw":${json.encodeToString(password)}}"""
        val raw = requestRaw("POST", "/Users/AuthenticateByName", bodyJson = payload)
        return json.decodeFromString(raw)
    }

    suspend fun getResume(limit: Int = 20): List<EmbyItem> {
        val ttl = 30_000L
        readCache<ItemsResponse>("resume", "resume_$limit", ttl)?.let { return it.items }
        val raw = requestRaw(
            "GET",
            "/Users/$userId/Items/Resume",
            mapOf(
                "Limit" to limit.toString(),
                "Recursive" to "true",
                "MediaTypes" to "Video",
                "Fields" to "Overview,UserData,MediaSources,Genres,OriginalTitle"
            )
        )
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("resume", "resume_$limit", res)
        return res.items
    }

    suspend fun getLibraries(): List<EmbyItem> {
        val ttl = 7L * 24 * 3600 * 1000
        readCache<ItemsResponse>("views", "views", ttl)?.let { return it.items }
        val raw = requestRaw("GET", "/Users/$userId/Views")
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("views", "views", res)
        return res.items
    }

    suspend fun getItemCounts(): ItemCountsResponse {
        val ttl = 30L * 60 * 1000
        readCache<ItemCountsResponse>("counts", "counts", ttl)?.let { return it }
        val raw = requestRaw("GET", "/Items/Counts", mapOf("UserId" to userId))
        val res = json.decodeFromString<ItemCountsResponse>(raw)
        writeCache("counts", "counts", res)
        return res
    }

    suspend fun getLibraryItems(
        libraryId: String,
        filter: LibraryFilter,
        startIndex: Int,
        limit: Int = 50
    ): ItemsResponse {
        val sortOpt = LIBRARY_SORT_OPTIONS.getOrElse(filter.sortIdx) { LIBRARY_SORT_OPTIONS.first() }
        val sortOrder = if (filter.sortDesc) "Descending" else "Ascending"
        val cacheKey = "v2|$libraryId|${sortOpt.sortBy}|$sortOrder|${filter.minYear}|${filter.maxYear}|${filter.genre}|$startIndex|$limit"
        val ttl = 10L * 60 * 1000
        if (sortOpt.sortBy != "Random") {
            readCache<ItemsResponse>("libpage", cacheKey, ttl)?.let { return it }
        }
        val query = mutableMapOf(
            "ParentId" to libraryId,
            "SortBy" to sortOpt.sortBy,
            "SortOrder" to sortOrder,
            "StartIndex" to startIndex.toString(),
            "Limit" to limit.toString(),
            "Recursive" to "true",
            "IncludeItemTypes" to "Movie,Series,Video,BoxSet",
            "Fields" to "Overview,UserData,Genres,OriginalTitle,ProductionYear,PremiereDate,CommunityRating,RecursiveItemCount,ChildCount"
        )
        if (filter.genre.isNotBlank()) {
            query["Genres"] = filter.genre
        }
        if (filter.minYear > 0 || filter.maxYear > 0) {
            val from = if (filter.minYear > 0) filter.minYear else 1900
            val to = if (filter.maxYear > 0) filter.maxYear else 2030
            query["Years"] = (from..to).joinToString(",")
        }
        val raw = requestRaw("GET", "/Users/$userId/Items", query)
        val res = json.decodeFromString<ItemsResponse>(raw)
        if (sortOpt.sortBy != "Random") {
            writeCache("libpage", cacheKey, res)
        }
        return res
    }

    suspend fun getGenres(libraryId: String): List<String> {
        val ttl = 7L * 24 * 3600 * 1000
        readCache<ItemsResponse>("genres", libraryId, ttl)?.let { return it.items.map { i -> i.name } }
        val raw = requestRaw(
            "GET",
            "/Genres",
            mapOf("UserId" to userId, "ParentId" to libraryId, "Recursive" to "true")
        )
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("genres", libraryId, res)
        return res.items.map { it.name }.filter { it.isNotBlank() }
    }

    suspend fun search(keyword: String, limit: Int = 40): List<EmbyItem> {
        val key = keyword.trim().lowercase()
        val ttl = 3L * 24 * 3600 * 1000
        readCache<ItemsResponse>("search", "$key|$limit", ttl)?.let { return it.items }
        val raw = requestRaw(
            "GET",
            "/Users/$userId/Items",
            mapOf(
                "SearchTerm" to keyword.trim(),
                "Recursive" to "true",
                "IncludeItemTypes" to "Movie,Series,BoxSet,Video",
                "Limit" to limit.toString(),
                "Fields" to "Overview,UserData,Genres,OriginalTitle,ProductionYear,CommunityRating"
            )
        )
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("search", "$key|$limit", res)
        return res.items
    }

    suspend fun getFavorites(limit: Int = 200): List<EmbyItem> {
        val ttl = 60_000L
        readCache<ItemsResponse>("favorites", "fav_$limit", ttl)?.let { return it.items }
        val raw = requestRaw(
            "GET",
            "/Users/$userId/Items",
            mapOf(
                "Filters" to "IsFavorite",
                "Recursive" to "true",
                "IncludeItemTypes" to "Movie,Series,Episode,Video",
                "Limit" to limit.toString(),
                "Fields" to "Overview,UserData,Genres,OriginalTitle,ProductionYear,CommunityRating,RecursiveItemCount"
            )
        )
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("favorites", "fav_$limit", res)
        return res.items
    }

    suspend fun setFavorite(itemId: String, favorite: Boolean) {
        val method = if (favorite) "POST" else "DELETE"
        requestRaw(method, "/Users/$userId/FavoriteItems/$itemId")
        clearCache("favorites")
    }

    fun getCachedItem(itemId: String): EmbyItem? {
        itemMemCache[itemId]?.let { return it }
        val ttl = 7L * 24 * 3600 * 1000
        return readCache<EmbyItem>("item", itemId, ttl)?.also { itemMemCache[itemId] = it }
    }

    suspend fun getItem(itemId: String): EmbyItem {
        getCachedItem(itemId)?.let { return it }
        val raw = requestRaw("GET", "/Users/$userId/Items/$itemId")
        val res = json.decodeFromString<EmbyItem>(raw)
        itemMemCache[itemId] = res
        writeCache("item", itemId, res)
        return res
    }

    suspend fun getSeasons(seriesId: String): List<EmbyItem> {
        val ttl = 7L * 24 * 3600 * 1000
        readCache<ItemsResponse>("seasons", seriesId, ttl)?.let { return it.items }
        val raw = requestRaw("GET", "/Shows/$seriesId/Seasons", mapOf("UserId" to userId, "Fields" to "UserData"))
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("seasons", seriesId, res)
        return res.items
    }

    suspend fun getCollectionItems(parentId: String): List<EmbyItem> {
        val ttl = 30L * 60 * 1000
        readCache<ItemsResponse>("collection", parentId, ttl)?.let { return it.items }
        val raw = requestRaw(
            "GET",
            "/Users/$userId/Items",
            mapOf(
                "ParentId" to parentId,
                "SortBy" to "PremiereDate,ProductionYear,SortName",
                "SortOrder" to "Ascending",
                "Fields" to "Overview,UserData,Genres,OriginalTitle,ProductionYear,PremiereDate,CommunityRating,RecursiveItemCount"
            )
        )
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("collection", parentId, res)
        return res.items
    }

    suspend fun getEpisodes(seriesId: String, seasonId: String = ""): List<EmbyItem> {
        val ttl = 7L * 24 * 3600 * 1000
        val key = "$seriesId|$seasonId"
        readCache<ItemsResponse>("episodes", key, ttl)?.let { return it.items }
        val query = mutableMapOf("UserId" to userId, "Fields" to "Overview,UserData,MediaSources")
        if (seasonId.isNotBlank()) query["SeasonId"] = seasonId
        val raw = requestRaw("GET", "/Shows/$seriesId/Episodes", query)
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("episodes", key, res)
        return res.items
    }

    suspend fun getNextEpisode(current: EmbyItem): EmbyItem? {
        if (current.type != "Episode" || current.seriesId.isBlank()) return null
        fun findAfter(list: List<EmbyItem>): EmbyItem? {
            val idx = list.indexOfFirst { it.id == current.id }
            return if (idx >= 0 && idx + 1 < list.size) list[idx + 1] else null
        }
        runCatching {
            val raw = requestRaw(
                "GET",
                "/Shows/${current.seriesId}/Episodes",
                mapOf("UserId" to userId, "AdjacentTo" to current.id, "Fields" to "Overview,UserData,MediaSources")
            )
            val adj = json.decodeFromString<ItemsResponse>(raw)
            findAfter(adj.items)?.let { return it }
        }
        val all = getEpisodes(current.seriesId, "")
        return findAfter(all)
    }

    suspend fun getSimilar(itemId: String, limit: Int = 18): List<EmbyItem> {
        val ttl = 7L * 24 * 3600 * 1000
        readCache<ItemsResponse>("similar", "$itemId|$limit", ttl)?.let { return it.items }
        val raw = requestRaw(
            "GET",
            "/Items/$itemId/Similar",
            mapOf("UserId" to userId, "Limit" to limit.toString(), "Fields" to "Overview,UserData,ProductionYear,CommunityRating")
        )
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("similar", "$itemId|$limit", res)
        return res.items
    }

    suspend fun getPersonWorks(personId: String, limit: Int = 200): List<EmbyItem> {
        val ttl = 3L * 24 * 3600 * 1000
        readCache<ItemsResponse>("person_works", "$personId|$limit", ttl)?.let { return it.items }
        val raw = requestRaw(
            "GET",
            "/Users/$userId/Items",
            mapOf(
                "PersonIds" to personId,
                "Recursive" to "true",
                "IncludeItemTypes" to "Movie,Series",
                "SortBy" to "PremiereDate,ProductionYear,SortName",
                "SortOrder" to "Descending",
                "Limit" to limit.toString(),
                "Fields" to "Overview,UserData,Genres,OriginalTitle,ProductionYear,PremiereDate,CommunityRating,RecursiveItemCount"
            )
        )
        val res = json.decodeFromString<ItemsResponse>(raw)
        writeCache("person_works", "$personId|$limit", res)
        return res.items
    }

    fun personThumbUrl(personId: String, maxWidth: Int = 160): String {
        return "$baseUrl$imagePrefix/Items/$personId/Images/Primary?maxWidth=$maxWidth&quality=75&api_key=$token"
    }

    suspend fun getPlaybackInfo(itemId: String, useCache: Boolean = false): PlaybackInfoResponse {
        val ttl = 7L * 24 * 3600 * 1000
        if (useCache) {
            readCache<PlaybackInfoResponse>("playinfo", itemId, ttl)?.let {
                if (it.mediaSources.isNotEmpty()) return it
            }
        }
        val body = """{"UserId":${json.encodeToString(userId)},"DeviceProfile":{"MaxStreamingBitrate":140000000,"DirectPlayProfiles":[{"Type":"Video"},{"Type":"Audio"}]}}"""
        val raw = requestRaw(
            "POST",
            "/Items/$itemId/PlaybackInfo",
            mapOf("UserId" to userId, "AutoOpenLiveStream" to "true"),
            bodyJson = body
        )
        val res = json.decodeFromString<PlaybackInfoResponse>(raw)
        if (res.mediaSources.isNotEmpty()) {
            writeCache("playinfo", itemId, res)
        }
        return res
    }

    fun posterUrl(item: EmbyItem, maxWidth: Int = 260): String {
        val targetId = if (item.type == "Episode" && item.seriesId.isNotBlank()) item.seriesId else item.id
        return "$baseUrl$imagePrefix/Items/$targetId/Images/Primary?maxWidth=$maxWidth&quality=75&api_key=$token"
    }

    fun episodeThumbUrl(ep: EmbyItem, maxWidth: Int = 320): String {
        return "$baseUrl$imagePrefix/Items/${ep.id}/Images/Primary?maxWidth=$maxWidth&quality=75&api_key=$token"
    }

    fun libraryThumbUrl(lib: EmbyItem, maxWidth: Int = 360): String {
        return "$baseUrl$imagePrefix/Items/${lib.id}/Images/Primary?maxWidth=$maxWidth&quality=75&api_key=$token"
    }

    fun buildStreamUrl(itemId: String, source: MediaSource, playSessionId: String): String {
        if (source.directStreamUrl.isNotBlank()) {
            val full = if (source.directStreamUrl.startsWith("http")) {
                source.directStreamUrl
            } else {
                baseUrl + source.directStreamUrl
            }
            return if ("api_key=" in full) full else {
                val sep = if ("?" in full) "&" else "?"
                "$full${sep}api_key=$token"
            }
        }
        return "$baseUrl/emby/Videos/$itemId/stream?Static=true&MediaSourceId=${source.id}&PlaySessionId=$playSessionId&api_key=$token"
    }

    fun buildExternalSubtitleUrl(stream: MediaStream): String? {
        if (!stream.isExternal || stream.deliveryUrl.isBlank()) return null
        val full = if (stream.deliveryUrl.startsWith("http")) stream.deliveryUrl else baseUrl + stream.deliveryUrl
        return if ("api_key=" in full) full else {
            val sep = if ("?" in full) "&" else "?"
            "$full${sep}api_key=$token"
        }
    }

    suspend fun reportPlaying(state: PlaybackStatePayload) {
        runCatching { requestRaw("POST", "/Sessions/Playing", bodyJson = json.encodeToString(state)) }
    }

    suspend fun reportProgress(state: PlaybackStatePayload) {
        runCatching { requestRaw("POST", "/Sessions/Playing/Progress", bodyJson = json.encodeToString(state)) }
    }

    suspend fun reportStopped(state: PlaybackStatePayload) {
        runCatching { requestRaw("POST", "/Sessions/Playing/Stopped", bodyJson = json.encodeToString(state)) }
    }
}

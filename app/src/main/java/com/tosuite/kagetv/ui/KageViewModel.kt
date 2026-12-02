package com.tosuite.kagetv.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import com.tosuite.kagetv.data.AppConfig
import com.tosuite.kagetv.data.ConfigStore
import com.tosuite.kagetv.data.EmbyClient
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.LIBRARY_SORT_OPTIONS
import com.tosuite.kagetv.data.LibraryFilter
import com.tosuite.kagetv.data.MediaSource
import com.tosuite.kagetv.data.PersonRef
import com.tosuite.kagetv.data.PlaybackInfoResponse
import com.tosuite.kagetv.data.ServerConfig
import com.tosuite.kagetv.data.YEAR_PRESETS
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface Screen {
    data class Login(val editIndex: Int = -1) : Screen
    data object Home : Screen
    data class Library(val library: EmbyItem) : Screen
    data class Detail(val item: EmbyItem) : Screen
    data class PersonWorks(val person: PersonRef) : Screen
    data object Search : Screen
    data object Favorites : Screen
    data object Settings : Screen
    data class Player(
        val item: EmbyItem,
        val allSources: List<MediaSource>,
        val sourceIdx: Int,
        val audioIdx: Int,
        val subIdx: Int,
        val source: MediaSource,
        val playSessionId: String,
        val streamUrl: String,
        val embeddedAudioOrdinal: Int, // >= 0 selects Nth embedded audio track
        val embeddedSubOrdinal: Int,   // >= 0 selects Nth embedded subtitle, -2 = off, -1 = default/external
        val externalSubUrl: String?
    ) : Screen
}

data class PersonWorksUiState(
    val sortIdx: Int = 0,
    val sortDesc: Boolean = true,
    val yearIdx: Int = 0,
    val selectedGenre: String = "",
    val listView: Boolean = false,
    val focusedItemId: String? = null,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0
)

class KageViewModel(application: Application) : AndroidViewModel(application) {
    private val store = ConfigStore(application)

    var cfg by mutableStateOf(store.load())
        private set

    var client by mutableStateOf<EmbyClient?>(null)
        private set

    val backStack = mutableStateListOf<Screen>()
    val currentScreen: Screen
        get() = backStack.lastOrNull() ?: Screen.Login()

    var loading by mutableStateOf(false)
    var errorMsg by mutableStateOf("")
    var statusMsg by mutableStateOf("")

    // Home state
    var resumeItems by mutableStateOf<List<EmbyItem>>(emptyList())
    var libraries by mutableStateOf<List<EmbyItem>>(emptyList())
    var homeLastFocusKey by mutableStateOf("")
    var homeResumeScrollIndex by mutableStateOf(0)
    var homeResumeScrollOffset by mutableStateOf(0)
    var homeLibScrollIndex by mutableStateOf(0)
    var homeLibScrollOffset by mutableStateOf(0)

    // Library state
    var libraryItems by mutableStateOf<List<EmbyItem>>(emptyList())
    var libraryTotal by mutableStateOf(0)
    var libraryFilter by mutableStateOf(LibraryFilter())
    var libraryGenres by mutableStateOf<List<String>>(emptyList())
    var focusedItem by mutableStateOf<EmbyItem?>(null)
    var libraryScrollIndex by mutableStateOf(0)
    var libraryScrollOffset by mutableStateOf(0)
    var loadingMore by mutableStateOf(false)

    // Search & Favorites
    var searchQuery by mutableStateOf("")
    var searchResults by mutableStateOf<List<EmbyItem>>(emptyList())
    var searchFocusedId by mutableStateOf<String?>(null)
    var searchScrollIndex by mutableStateOf(0)
    var searchScrollOffset by mutableStateOf(0)
    var favoriteItems by mutableStateOf<List<EmbyItem>>(emptyList())
    var favoritesFocusedId by mutableStateOf<String?>(null)
    var favoritesScrollIndex by mutableStateOf(0)
    var favoritesScrollOffset by mutableStateOf(0)

    // Detail state
    var detailItem by mutableStateOf<EmbyItem?>(null)
    var detailActiveEpisode by mutableStateOf<EmbyItem?>(null)
    var detailPlayback by mutableStateOf<PlaybackInfoResponse?>(null)
    var detailSourceIdx by mutableStateOf(0)
    var detailAudioIdx by mutableStateOf(0) // 0..audioStreams.size-1
    var detailSubIdx by mutableStateOf(0)   // 0..subtitleStreams.size-1, or subtitleStreams.size = off
    var detailSeasons by mutableStateOf<List<EmbyItem>>(emptyList())
    var detailSelectedSeasonIdx by mutableStateOf(0)
    var detailEpisodes by mutableStateOf<List<EmbyItem>>(emptyList())
    var personWorks by mutableStateOf<List<EmbyItem>>(emptyList())
    var personWorksPersonId by mutableStateOf("")
    private val personWorksStates = mutableMapOf<String, PersonWorksUiState>()
    private var episodePlaybackJob: Job? = null

    fun getPersonWorksState(personId: String): PersonWorksUiState =
        personWorksStates[personId] ?: PersonWorksUiState()

    fun updatePersonWorksState(personId: String, state: PersonWorksUiState) {
        personWorksStates[personId] = state
    }

    // Language tick so Compose recomposes when user toggles language
    var langVersion by mutableStateOf(0)

    init {
        I18n.init(cfg.language)
        val srv = cfg.currentServer()
        if (srv != null && srv.token.isNotBlank()) {
            client = EmbyClient(application, cfg, srv)
            backStack.add(Screen.Home)
            loadHome(force = false)
        } else {
            backStack.add(Screen.Login())
        }
    }

    fun navigateTo(screen: Screen) {
        errorMsg = ""
        statusMsg = ""
        backStack.add(screen)
        when (screen) {
            is Screen.Home -> loadHome(force = false)
            is Screen.Library -> openLibrary(screen.library)
            is Screen.Detail -> loadDetail(screen.item)
            is Screen.PersonWorks -> loadPersonWorks(screen.person)
            is Screen.Favorites -> loadFavorites(force = false)
            else -> Unit
        }
    }

    fun goBack(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        errorMsg = ""
        when (val cur = currentScreen) {
            is Screen.Home -> loadHome(force = false)
            is Screen.Detail -> {
                val matchCurrent = detailItem?.id == cur.item.id ||
                    detailActiveEpisode?.id == cur.item.id ||
                    (cur.item.type == "Episode" && cur.item.seriesId.isNotBlank() && detailItem?.id == cur.item.seriesId)
                if (!matchCurrent) {
                    loadDetail(cur.item)
                }
            }
            is Screen.PersonWorks -> {
                if (personWorksPersonId != cur.person.id) {
                    loadPersonWorks(cur.person)
                }
            }
            else -> Unit
        }
        return true
    }

    fun loginServer(
        url: String,
        username: String,
        password: String,
        alias: String,
        customUa: String,
        editIndex: Int
    ) {
        val cleanUrl = url.trim().trimEnd('/')
        if (cleanUrl.isBlank() || username.isBlank()) {
            errorMsg = "Server URL and username are required"
            return
        }
        viewModelScope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                val existing = cfg.servers.getOrNull(editIndex)
                val finalServer = if (existing != null && password.isBlank()) {
                    existing.copy(
                        name = alias.trim().ifBlank { cleanUrl },
                        url = cleanUrl,
                        username = username.trim(),
                        userAgent = customUa.trim()
                    )
                } else {
                    val tmpSrv = ServerConfig(
                        name = alias.trim().ifBlank { cleanUrl },
                        url = cleanUrl,
                        username = username.trim(),
                        userAgent = customUa.trim()
                    )
                    val tmpClient = EmbyClient(getApplication(), cfg, tmpSrv)
                    val auth = tmpClient.authenticate(username.trim(), password)
                    tmpSrv.copy(
                        userId = auth.user.id,
                        token = auth.accessToken,
                        serverId = auth.serverId,
                        libraryFilters = existing?.libraryFilters ?: emptyMap()
                    )
                }
                val nextCfg = cfg.upsertServer(finalServer, editIndex)
                cfg = nextCfg
                store.save(nextCfg)
                client = EmbyClient(getApplication(), nextCfg, finalServer)
                backStack.clear()
                backStack.add(Screen.Home)
                loadHome(force = true)
            }.onFailure { e ->
                errorMsg = e.message ?: "Login failed"
            }
            loading = false
        }
    }

    fun switchServer(srv: ServerConfig) {
        val nextCfg = cfg.copy(activeServer = srv.displayName())
        cfg = nextCfg
        store.save(nextCfg)
        client = EmbyClient(getApplication(), nextCfg, srv)
        resumeItems = emptyList()
        libraries = emptyList()
        libraryItems = emptyList()
        homeLastFocusKey = ""
        homeResumeScrollIndex = 0
        homeResumeScrollOffset = 0
        homeLibScrollIndex = 0
        homeLibScrollOffset = 0
        searchFocusedId = null
        searchScrollIndex = 0
        searchScrollOffset = 0
        favoritesFocusedId = null
        favoritesScrollIndex = 0
        favoritesScrollOffset = 0
        personWorksStates.clear()
        personWorksPersonId = ""
        backStack.clear()
        backStack.add(Screen.Home)
        loadHome(force = true)
    }

    fun deleteServer(srv: ServerConfig) {
        val nextCfg = cfg.removeServer(srv.displayName())
        cfg = nextCfg
        store.save(nextCfg)
        val cur = nextCfg.currentServer()
        if (cur == null) {
            client = null
            backStack.clear()
            backStack.add(Screen.Login())
        } else {
            client = EmbyClient(getApplication(), nextCfg, cur)
            loadHome(force = true)
        }
    }

    fun cycleLanguage() {
        val nextLang = when (cfg.language) {
            "auto", "" -> "zh"
            "zh" -> "en"
            else -> "auto"
        }
        I18n.init(nextLang)
        cfg = cfg.copy(language = nextLang)
        store.save(cfg)
        langVersion++
    }

    fun toggleAutoPlayNext() {
        cfg = cfg.copy(autoPlayNext = !cfg.autoPlayNext)
        store.save(cfg)
    }

    fun clearAllCache() {
        client?.clearCache("")
        getApplication<Application>().imageLoader.memoryCache?.clear()
        getApplication<Application>().imageLoader.diskCache?.clear()
        statusMsg = I18n.t("cache_cleared")
    }

    fun loadHome(force: Boolean) {
        val c = client ?: return
        viewModelScope.launch {
            if (force) {
                c.clearCache("resume")
                c.clearCache("views")
            }
            loading = resumeItems.isEmpty() && libraries.isEmpty()
            errorMsg = ""
            runCatching {
                resumeItems = c.getResume(20)
                libraries = c.getLibraries()
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to load home"
            }
            loading = false
        }
    }

    private fun openLibrary(lib: EmbyItem) {
        val srvKey = cfg.currentServer()?.displayName().orEmpty()
        libraryFilter = cfg.getLibraryFilter(srvKey, lib.id)
        libraryItems = emptyList()
        libraryTotal = 0
        focusedItem = null
        libraryScrollIndex = 0
        libraryScrollOffset = 0
        loadLibraryPage(lib, reset = true, force = false)
        viewModelScope.launch {
            runCatching {
                libraryGenres = client?.getGenres(lib.id).orEmpty()
            }
        }
    }

    fun updateLibraryFilter(lib: EmbyItem, transform: (LibraryFilter) -> LibraryFilter) {
        val next = transform(libraryFilter)
        libraryFilter = next
        libraryScrollIndex = 0
        libraryScrollOffset = 0
        val srvKey = cfg.currentServer()?.displayName().orEmpty()
        cfg = cfg.withLibraryFilter(srvKey, lib.id, next)
        store.save(cfg)
        loadLibraryPage(lib, reset = true, force = false)
    }

    fun cycleSort(lib: EmbyItem) = updateLibraryFilter(lib) {
        it.copy(sortIdx = (it.sortIdx + 1) % LIBRARY_SORT_OPTIONS.size)
    }

    fun toggleSortOrder(lib: EmbyItem) = updateLibraryFilter(lib) {
        it.copy(sortDesc = !it.sortDesc)
    }

    fun cycleYear(lib: EmbyItem) = updateLibraryFilter(lib) { f ->
        val curIdx = YEAR_PRESETS.indexOfFirst { it.minYear == f.minYear && it.maxYear == f.maxYear }.coerceAtLeast(0)
        val next = YEAR_PRESETS[(curIdx + 1) % YEAR_PRESETS.size]
        f.copy(minYear = next.minYear, maxYear = next.maxYear)
    }

    fun cycleGenre(lib: EmbyItem) = updateLibraryFilter(lib) { f ->
        if (libraryGenres.isEmpty()) return@updateLibraryFilter f
        val opts = listOf("") + libraryGenres
        val curIdx = opts.indexOf(f.genre).coerceAtLeast(0)
        f.copy(genre = opts[(curIdx + 1) % opts.size])
    }

    fun toggleListView(lib: EmbyItem) {
        val next = libraryFilter.copy(listView = !libraryFilter.listView)
        libraryFilter = next
        val srvKey = cfg.currentServer()?.displayName().orEmpty()
        cfg = cfg.withLibraryFilter(srvKey, lib.id, next)
        store.save(cfg)
    }

    fun loadLibraryPage(lib: EmbyItem, reset: Boolean, force: Boolean) {
        val c = client ?: return
        if (!reset && (loadingMore || libraryItems.size >= libraryTotal)) return
        viewModelScope.launch {
            if (force) c.clearCache("libpage")
            if (reset) loading = true else loadingMore = true
            errorMsg = ""
            runCatching {
                val start = if (reset) 0 else libraryItems.size
                val res = c.getLibraryItems(lib.id, libraryFilter, start, 50)
                libraryTotal = res.totalRecordCount
                libraryItems = if (reset) res.items else libraryItems + res.items
                if (reset) focusedItem = libraryItems.firstOrNull()
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to load library"
            }
            loading = false
            loadingMore = false
        }
    }

    fun runSearch(query: String) {
        val c = client ?: return
        searchQuery = query
        if (query.isBlank()) return
        viewModelScope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                searchResults = c.search(query, 40)
            }.onFailure { e ->
                errorMsg = e.message ?: "Search failed"
            }
            loading = false
        }
    }

    fun loadFavorites(force: Boolean) {
        val c = client ?: return
        viewModelScope.launch {
            if (force) c.clearCache("favorites")
            loading = true
            errorMsg = ""
            runCatching {
                favoriteItems = c.getFavorites(80)
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to load favorites"
            }
            loading = false
        }
    }

    private fun loadDetail(item: EmbyItem) {
        val c = client ?: return
        episodePlaybackJob?.cancel()
        detailItem = item
        detailActiveEpisode = null
        detailPlayback = null
        detailSourceIdx = 0
        detailAudioIdx = 0
        detailSubIdx = 0
        detailSeasons = emptyList()
        detailSelectedSeasonIdx = 0
        detailEpisodes = emptyList()

        viewModelScope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                when {
                    item.type == "Episode" && item.seriesId.isNotBlank() -> {
                        // Unify Episode entry (e.g. from Continue Watching / Favorites) into the Series view
                        val series = runCatching { c.getItem(item.seriesId) }.getOrElse {
                            EmbyItem(
                                id = item.seriesId,
                                name = item.seriesName.ifBlank { item.name },
                                type = "Series",
                                overview = item.overview
                            )
                        }
                        detailItem = series
                        val seasons = c.getSeasons(series.id)
                        detailSeasons = seasons
                        val matchedSeasonIdx = seasons.indexOfFirst { s ->
                            (item.seasonId.isNotBlank() && s.id == item.seasonId) ||
                                (item.parentIndexNumber > 0 && s.indexNumber == item.parentIndexNumber)
                        }.coerceAtLeast(0)
                        detailSelectedSeasonIdx = matchedSeasonIdx
                        val season = seasons.getOrNull(matchedSeasonIdx)
                        val eps = if (season != null) c.getEpisodes(series.id, season.id) else emptyList()
                        detailEpisodes = eps
                        val matchedEp = eps.firstOrNull { it.id == item.id }?.let { ep ->
                            ep.copy(
                                userData = item.userData,
                                mediaSources = ep.mediaSources.ifEmpty { item.mediaSources }
                            )
                        } ?: item
                        selectActiveEpisode(matchedEp)
                    }
                    item.type == "Series" -> {
                        // Fetch full series item (cached 7d) to get People / full metadata
                        runCatching { c.getItem(item.id) }.onSuccess { full ->
                            detailItem = full.copy(userData = item.userData)
                        }
                        val seasons = c.getSeasons(item.id)
                        detailSeasons = seasons
                        val firstSeason = seasons.firstOrNull()
                        if (firstSeason != null) {
                            val eps = c.getEpisodes(item.id, firstSeason.id)
                            detailEpisodes = eps
                            val targetEp = pickDefaultEpisode(eps)
                            if (targetEp != null) {
                                selectActiveEpisode(targetEp)
                            }
                        }
                    }
                    !item.isContainer() -> {
                        if (item.mediaSources.isNotEmpty()) {
                            detailPlayback = PlaybackInfoResponse(mediaSources = item.mediaSources)
                            syncDefaultTracks(item.mediaSources.first())
                        }
                        runCatching { c.getItem(item.id) }.onSuccess { full ->
                            detailItem = full.copy(
                                userData = if (item.userData.playbackPositionTicks > 0) item.userData else full.userData,
                                mediaSources = full.mediaSources.ifEmpty { item.mediaSources }
                            )
                        }
                        runCatching { c.getPlaybackInfo(item.id, useCache = true) }.onSuccess { info ->
                            if (info.mediaSources.isNotEmpty()) {
                                detailPlayback = info
                                syncDefaultTracks(info.mediaSources.first())
                            }
                        }
                    }
                    else -> Unit
                }
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to load details"
            }
            loading = false
        }
    }

    private fun loadPersonWorks(person: PersonRef) {
        val c = client ?: return
        personWorksPersonId = person.id
        personWorks = emptyList()
        viewModelScope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                personWorks = c.getPersonWorks(person.id, 200)
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to load works"
            }
            loading = false
        }
    }

    private fun pickDefaultEpisode(eps: List<EmbyItem>): EmbyItem? {
        if (eps.isEmpty()) return null
        return eps.firstOrNull { it.progressFraction() > 0.01f && !it.userData.played }
            ?: eps.firstOrNull { !it.userData.played }
            ?: eps.first()
    }

    fun selectActiveEpisode(ep: EmbyItem) {
        if (detailActiveEpisode?.id == ep.id && detailPlayback != null) return
        val c = client ?: return
        detailActiveEpisode = ep
        detailSourceIdx = 0
        detailAudioIdx = 0
        detailSubIdx = 0
        if (ep.mediaSources.isNotEmpty()) {
            detailPlayback = PlaybackInfoResponse(mediaSources = ep.mediaSources)
            syncDefaultTracks(ep.mediaSources.first())
        }
        episodePlaybackJob?.cancel()
        episodePlaybackJob = viewModelScope.launch {
            runCatching {
                val info = c.getPlaybackInfo(ep.id, useCache = true)
                if (detailActiveEpisode?.id == ep.id && info.mediaSources.isNotEmpty()) {
                    detailPlayback = info
                    syncDefaultTracks(info.mediaSources.first())
                }
            }
        }
    }

    fun selectSeason(seriesId: String, seasonIdx: Int) {
        val season = detailSeasons.getOrNull(seasonIdx) ?: return
        detailSelectedSeasonIdx = seasonIdx
        viewModelScope.launch {
            loading = true
            runCatching {
                val eps = client?.getEpisodes(seriesId, season.id).orEmpty()
                detailEpisodes = eps
                pickDefaultEpisode(eps)?.let { selectActiveEpisode(it) }
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to load episodes"
            }
            loading = false
        }
    }

    fun toggleFavorite(item: EmbyItem) {
        val c = client ?: return
        val nextFav = !item.userData.isFavorite
        viewModelScope.launch {
            runCatching {
                c.setFavorite(item.id, nextFav)
                val updated = item.copy(userData = item.userData.copy(isFavorite = nextFav))
                if (detailItem?.id == item.id) detailItem = updated
                resumeItems = resumeItems.map { if (it.id == item.id) updated else it }
                libraryItems = libraryItems.map { if (it.id == item.id) updated else it }
                favoriteItems = if (nextFav) favoriteItems else favoriteItems.filterNot { it.id == item.id }
            }.onFailure { e ->
                errorMsg = e.message ?: "Favorite update failed"
            }
        }
    }

    fun syncDefaultTracks(src: MediaSource) {
        val audios = src.audioStreams()
        val subs = src.subtitleStreams()
        detailAudioIdx = audios.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
        detailSubIdx = if (subs.isEmpty()) {
            0
        } else {
            subs.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
        }
    }

    fun startPlayback(item: EmbyItem, useSelectedTracks: Boolean = false) {
        val c = client ?: return
        viewModelScope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                val info = runCatching { c.getPlaybackInfo(item.id, useCache = false) }.getOrNull()
                val sources = when {
                    info != null && info.mediaSources.isNotEmpty() -> info.mediaSources
                    detailPlayback != null && detailPlayback!!.mediaSources.isNotEmpty() -> detailPlayback!!.mediaSources
                    item.mediaSources.isNotEmpty() -> item.mediaSources
                    else -> emptyList()
                }
                if (sources.isEmpty()) {
                    throw IllegalStateException("No playable media sources returned by server")
                }
                val playSessionId = info?.playSessionId.orEmpty().ifBlank { detailPlayback?.playSessionId.orEmpty() }
                val chosenSrcIdx = if (useSelectedTracks) detailSourceIdx.coerceIn(0, sources.lastIndex) else 0
                val src = sources[chosenSrcIdx]
                val audios = src.audioStreams()
                val subs = src.subtitleStreams()

                val chosenAudioIdx = if (useSelectedTracks && audios.isNotEmpty()) {
                    detailAudioIdx.coerceIn(0, audios.lastIndex)
                } else {
                    audios.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
                }
                val chosenSubIdx = if (useSelectedTracks) {
                    detailSubIdx.coerceIn(0, subs.size)
                } else {
                    if (subs.isEmpty()) 0 else subs.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
                }

                val chosenAudio = audios.getOrNull(chosenAudioIdx)
                val embeddedAudioOrdinal = if (chosenAudio != null && !chosenAudio.isExternal) {
                    audios.filter { !it.isExternal }.indexOfFirst { it.index == chosenAudio.index }
                } else -1

                val chosenSub = if (chosenSubIdx in subs.indices) subs[chosenSubIdx] else null
                val subExplicitlyOff = subs.isNotEmpty() && chosenSubIdx >= subs.size
                val extSubUrl = chosenSub?.let { c.buildExternalSubtitleUrl(it) }
                val embeddedSubOrdinal = when {
                    subExplicitlyOff -> -2
                    chosenSub != null && !chosenSub.isExternal ->
                        subs.filter { !it.isExternal }.indexOfFirst { it.index == chosenSub.index }
                    else -> -1
                }
                val streamUrl = c.buildStreamUrl(item.id, src, playSessionId)

                backStack.add(
                    Screen.Player(
                        item = item,
                        allSources = sources,
                        sourceIdx = chosenSrcIdx,
                        audioIdx = chosenAudioIdx,
                        subIdx = chosenSubIdx,
                        source = src,
                        playSessionId = playSessionId,
                        streamUrl = streamUrl,
                        embeddedAudioOrdinal = embeddedAudioOrdinal,
                        embeddedSubOrdinal = embeddedSubOrdinal,
                        externalSubUrl = extSubUrl
                    )
                )
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to start playback"
            }
            loading = false
        }
    }

    fun playNextEpisode(next: EmbyItem) {
        if (backStack.lastOrNull() is Screen.Player) {
            backStack.removeAt(backStack.lastIndex)
        }
        startPlayback(next, useSelectedTracks = false)
    }

    fun onPlaybackExited() {
        client?.clearCache("resume")
        if (backStack.lastOrNull() is Screen.Player) {
            backStack.removeAt(backStack.lastIndex)
        }
        if (currentScreen is Screen.Home) {
            loadHome(force = true)
        }
    }
}

package com.tosuite.kagetv.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil.imageLoader
import com.tosuite.kagetv.data.AiFollowUpTurn
import com.tosuite.kagetv.data.AiReviewResult
import com.tosuite.kagetv.data.AiReviewService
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
import com.tosuite.kagetv.data.PlaybackPrefsStore
import com.tosuite.kagetv.data.PlaybackTrackPref
import com.tosuite.kagetv.data.SearchHistoryStore
import com.tosuite.kagetv.data.SearchResultEntry
import com.tosuite.kagetv.data.ServerConfig
import com.tosuite.kagetv.data.YEAR_PRESETS
import com.tosuite.kagetv.data.applyTrackPref
import com.tosuite.kagetv.data.buildTrackPref
import com.tosuite.kagetv.data.defaultAudioIndex
import com.tosuite.kagetv.data.defaultSubtitleIndex
import com.tosuite.kagetv.data.resolveTrackSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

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
        val externalSubUrl: String?,
        val startFromBeginning: Boolean = false
    ) : Screen
}

data class ScrollFocusState(
    val focusedId: String? = null,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0
)

data class HomeUiState(
    val lastFocusKey: String = "",
    val resumeScrollIndex: Int = 0,
    val resumeScrollOffset: Int = 0,
    val libScrollIndex: Int = 0,
    val libScrollOffset: Int = 0
)

data class LocalCollectionUiState(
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
    private val playbackPrefs = PlaybackPrefsStore(application)
    private val searchHistory = SearchHistoryStore(application)
    private val aiReviewService = AiReviewService(application)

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

    private data class HomeServerSnapshot(
        val resumeItems: List<EmbyItem>,
        val libraries: List<EmbyItem>,
        val totalCount: Int?
    )

    @Serializable
    private data class UserDataBackup(
        val version: Int = 1,
        val configJson: String = "",
        val playbackPrefsJson: String = "",
        val searchHistoryJson: String = ""
    )

    // Home & global active server state
    var resumeItems by mutableStateOf<List<EmbyItem>>(emptyList())
    var libraries by mutableStateOf<List<EmbyItem>>(emptyList())
    var activeServerTotalCount by mutableStateOf<Int?>(null)
    var pendingServerIdx by mutableStateOf<Int?>(null)
    private var switchServerJob: Job? = null
    private var loadHomeJob: Job? = null
    private val homeSnapshots = mutableMapOf<String, HomeServerSnapshot>()
    var homeUiState by mutableStateOf(HomeUiState())

    // Library state
    private var libraryFilterJob: Job? = null
    private var libraryLoadJob: Job? = null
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
    var searchEntries by mutableStateOf<List<SearchResultEntry>>(emptyList())
    var searchUiState by mutableStateOf(ScrollFocusState())
    var favoriteItems by mutableStateOf<List<EmbyItem>>(emptyList())
    var favoritesUiState by mutableStateOf(LocalCollectionUiState())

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
    var detailCollectionItems by mutableStateOf<List<EmbyItem>>(emptyList())
    var personWorks by mutableStateOf<List<EmbyItem>>(emptyList())
    var personWorksPersonId by mutableStateOf("")
    private val personWorksStates = mutableMapOf<String, LocalCollectionUiState>()
    private var episodePlaybackJob: Job? = null
    private var aiReviewJob: Job? = null
    var detailAiReviewOpen by mutableStateOf(false)
    var detailAiReviewLoading by mutableStateOf(false)
    var detailAiReview by mutableStateOf<AiReviewResult?>(null)
    var detailAiFollowUps by mutableStateOf<List<AiFollowUpTurn>>(emptyList())
    var detailAiFollowUpLoading by mutableStateOf(false)
    var detailAiReviewError by mutableStateOf("")
    private var personAiBioJob: Job? = null
    var personAiBioOpen by mutableStateOf(false)
    var personAiBioLoading by mutableStateOf(false)
    var personAiBio by mutableStateOf<AiReviewResult?>(null)
    var personAiBioError by mutableStateOf("")
    private var detailStickyPref: PlaybackTrackPref? = null
    private var detailUserOverrodeTracks: Boolean = false

    private fun activeServerKey(): String = cfg.currentServer()?.displayName().orEmpty()

    fun getPersonWorksState(personId: String): LocalCollectionUiState =
        personWorksStates[personId] ?: LocalCollectionUiState()

    fun updatePersonWorksState(personId: String, state: LocalCollectionUiState) {
        personWorksStates[personId] = state
    }

    // Language tick so Compose recomposes when user toggles language
    var langVersion by mutableStateOf(0)
    var pendingLanguage by mutableStateOf<String?>(null)
    var settingsLastFocusKey by mutableStateOf("")
    var metadataCacheBytes by mutableStateOf(0L)
    var imageCacheBytes by mutableStateOf(0L)
    private var langSwitchJob: Job? = null

    init {
        I18n.init(cfg.language)
        val srv = cfg.currentServer()
        if (srv != null && srv.token.isNotBlank()) {
            client = EmbyClient(application, cfg, srv)
            searchEntries = searchHistory.getEntries(srv.displayName())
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
            is Screen.Search -> {
                searchEntries = searchHistory.getEntries(activeServerKey())
            }
            is Screen.Favorites -> loadFavorites(force = false)
            is Screen.Settings -> {
                settingsLastFocusKey = ""
                refreshCacheSizes()
            }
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

    fun activeServerIndex(): Int {
        val cur = cfg.currentServer()?.displayName().orEmpty()
        return cfg.servers.indexOfFirst { it.displayName() == cur }.coerceAtLeast(0)
    }

    fun cycleHomeServer() {
        val servers = cfg.servers
        if (servers.size <= 1) {
            loadHome(force = true)
            return
        }
        val currentActiveIdx = activeServerIndex()
        val baseIdx = pendingServerIdx ?: currentActiveIdx
        val nextIdx = (baseIdx + 1) % servers.size
        switchServerJob?.cancel()
        if (nextIdx == currentActiveIdx) {
            pendingServerIdx = null
            return
        }
        pendingServerIdx = nextIdx
        switchServerJob = viewModelScope.launch {
            delay(500L)
            val target = cfg.servers.getOrNull(nextIdx)
            pendingServerIdx = null
            if (target != null && target.displayName() != cfg.currentServer()?.displayName()) {
                switchServer(target)
            }
        }
    }

    fun switchServer(srv: ServerConfig) {
        switchServerJob?.cancel()
        loadHomeJob?.cancel()
        libraryFilterJob?.cancel()
        libraryLoadJob?.cancel()
        pendingServerIdx = null
        val srvKey = srv.displayName()
        val nextCfg = cfg.copy(activeServer = srvKey)
        cfg = nextCfg
        store.save(nextCfg)
        client = EmbyClient(getApplication(), nextCfg, srv)
        val snap = homeSnapshots[srvKey]
        resumeItems = snap?.resumeItems.orEmpty()
        libraries = snap?.libraries.orEmpty()
        activeServerTotalCount = snap?.totalCount
        libraryItems = emptyList()
        homeUiState = HomeUiState()
        searchQuery = ""
        searchEntries = searchHistory.getEntries(srvKey)
        searchUiState = ScrollFocusState()
        favoritesUiState = LocalCollectionUiState()
        personWorksStates.clear()
        personWorksPersonId = ""
        backStack.clear()
        backStack.add(Screen.Home)
        loadHome(force = false)
    }

    fun deleteServer(srv: ServerConfig) {
        homeSnapshots.remove(srv.displayName())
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
        val opts = I18n.SUPPORTED_PREFS
        val base = (pendingLanguage ?: cfg.language).ifBlank { "auto" }
        val curIdx = opts.indexOf(base).coerceAtLeast(0)
        val nextLang = opts[(curIdx + 1) % opts.size]
        settingsLastFocusKey = "lang"
        pendingLanguage = nextLang
        langSwitchJob?.cancel()
        if (nextLang == cfg.language.ifBlank { "auto" }) {
            pendingLanguage = null
            return
        }
        langSwitchJob = viewModelScope.launch {
            delay(200L)
            val target = pendingLanguage ?: return@launch
            pendingLanguage = null
            I18n.init(target)
            cfg = cfg.copy(language = target)
            store.save(cfg)
            langVersion++
        }
    }

    fun toggleAutoPlayNext() {
        setAutoPlayNext(!cfg.autoPlayNext)
    }

    fun setAutoPlayNext(enabled: Boolean) {
        if (cfg.autoPlayNext == enabled) return
        cfg = cfg.copy(autoPlayNext = enabled)
        store.save(cfg)
    }

    fun setGeminiApiKey(rawKey: String) {
        val clean = rawKey.trim()
        if (cfg.geminiApiKey == clean) return
        cfg = cfg.copy(geminiApiKey = clean)
        store.save(cfg)
    }

    fun closeAiReview() {
        aiReviewJob?.cancel()
        detailAiReviewOpen = false
        detailAiReviewLoading = false
        detailAiFollowUpLoading = false
        detailAiReviewError = ""
    }

    fun openAiReview(item: EmbyItem, forceRefresh: Boolean = false) {
        val key = cfg.geminiApiKey.trim()
        if (key.isBlank()) return
        val lang = I18n.currentLang()
        aiReviewJob?.cancel()
        detailAiReviewOpen = true
        detailAiReviewError = ""
        detailAiFollowUpLoading = false
        if (forceRefresh) {
            detailAiFollowUps = emptyList()
        }
        if (!forceRefresh) {
            val cached = aiReviewService.getCached(item.id, lang)
            if (cached != null) {
                detailAiReview = cached
                detailAiReviewLoading = false
                return
            }
        }
        detailAiReviewLoading = true
        if (forceRefresh) detailAiReview = null
        aiReviewJob = viewModelScope.launch {
            runCatching {
                aiReviewService.fetchReview(key, item, lang, forceRefresh)
            }.onSuccess { res ->
                detailAiReview = res
                detailAiReviewError = ""
            }.onFailure { e ->
                detailAiReviewError = e.message ?: "Failed to fetch AI review"
            }
            detailAiReviewLoading = false
        }
    }

    fun askAiFollowUp(item: EmbyItem, question: String) {
        val key = cfg.geminiApiKey.trim()
        val cleanQ = question.trim()
        if (key.isBlank() || cleanQ.isBlank() || detailAiReviewLoading || detailAiFollowUpLoading) return
        val lang = I18n.currentLang()
        val initialText = detailAiReview?.text.orEmpty()
        val history = detailAiFollowUps
        aiReviewJob?.cancel()
        detailAiFollowUpLoading = true
        detailAiReviewError = ""
        aiReviewJob = viewModelScope.launch {
            runCatching {
                aiReviewService.askFollowUp(key, item, lang, initialText, history, cleanQ)
            }.onSuccess { turn ->
                detailAiFollowUps = detailAiFollowUps + turn
                detailAiReviewError = ""
            }.onFailure { e ->
                detailAiReviewError = e.message ?: "Failed to answer follow-up"
            }
            detailAiFollowUpLoading = false
        }
    }

    fun closePersonAiBio() {
        personAiBioJob?.cancel()
        personAiBioOpen = false
        personAiBioLoading = false
        personAiBioError = ""
    }

    fun openPersonAiBio(person: PersonRef) {
        val key = cfg.geminiApiKey.trim()
        if (key.isBlank()) return
        val lang = I18n.currentLang()
        personAiBioJob?.cancel()
        personAiBioOpen = true
        personAiBioError = ""
        val cached = aiReviewService.getCachedPersonBio(person.id, lang)
        if (cached != null) {
            personAiBio = cached
            personAiBioLoading = false
            return
        }
        personAiBio = null
        personAiBioLoading = true
        val sampleWorks = personWorks
        personAiBioJob = viewModelScope.launch {
            runCatching {
                aiReviewService.fetchPersonBio(key, person, sampleWorks, lang)
            }.onSuccess { res ->
                personAiBio = res
                personAiBioError = ""
            }.onFailure { e ->
                personAiBioError = e.message ?: "Failed to fetch AI bio"
            }
            personAiBioLoading = false
        }
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun refreshCacheSizes() {
        val cacheDir = getApplication<Application>().cacheDir
        viewModelScope.launch {
            val (metaBytes, imgBytes) = withContext(Dispatchers.IO) {
                dirSizeBytes(File(cacheDir, "api_cache")) to dirSizeBytes(File(cacheDir, "posters"))
            }
            metadataCacheBytes = metaBytes
            imageCacheBytes = imgBytes
        }
    }

    fun clearMetadataCache() {
        val cacheDir = getApplication<Application>().cacheDir
        homeSnapshots.clear()
        client?.clearCache("")
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val apiDir = File(cacheDir, "api_cache")
                    apiDir.deleteRecursively()
                    apiDir.mkdirs()
                }
            }
            metadataCacheBytes = 0L
            statusMsg = I18n.t("meta_cache_cleared")
            refreshCacheSizes()
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearImageCache() {
        val app = getApplication<Application>()
        app.imageLoader.memoryCache?.clear()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { app.imageLoader.diskCache?.clear() }
                runCatching {
                    val postersDir = File(app.cacheDir, "posters")
                    postersDir.deleteRecursively()
                    postersDir.mkdirs()
                }
            }
            imageCacheBytes = 0L
            statusMsg = I18n.t("image_cache_cleared")
            refreshCacheSizes()
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearAllCache() {
        clearMetadataCache()
        clearImageCache()
        statusMsg = I18n.t("cache_cleared")
    }

    private fun backupFile(): File? {
        val dir = getApplication<Application>().getExternalFilesDir(null) ?: return null
        return File(dir, "kage_backup.json")
    }

    fun exportUserData(): Boolean {
        val app = getApplication<Application>()
        val out = backupFile()
        if (out == null) {
            errorMsg = "External storage unavailable"
            return false
        }
        return runCatching {
            val readOrEmpty = { name: String ->
                val f = File(app.filesDir, name)
                if (f.exists()) f.readText() else ""
            }
            val bundle = UserDataBackup(
                version = 1,
                configJson = readOrEmpty("config.json"),
                playbackPrefsJson = readOrEmpty("playback_prefs.json"),
                searchHistoryJson = readOrEmpty("search_history.json")
            )
            val serializer = Json { prettyPrint = true; encodeDefaults = true }
            out.writeText(serializer.encodeToString(bundle))
            errorMsg = ""
            statusMsg = "Exported → ${out.absolutePath}"
            true
        }.getOrElse { e ->
            errorMsg = e.message ?: "Export failed"
            false
        }
    }

    fun importUserData(): Boolean {
        val app = getApplication<Application>()
        val src = backupFile()
        if (src == null || !src.exists()) {
            errorMsg = "Backup not found: ${src?.absolutePath ?: "kage_backup.json"}"
            return false
        }
        return runCatching {
            val parser = Json { ignoreUnknownKeys = true }
            val bundle = parser.decodeFromString<UserDataBackup>(src.readText())
            if (bundle.configJson.isBlank()) {
                errorMsg = "Invalid backup: empty config"
                return false
            }
            val writeFile = { name: String, content: String ->
                if (content.isNotBlank()) {
                    File(app.filesDir, name).writeText(content)
                }
            }
            writeFile("config.json", bundle.configJson)
            writeFile("playback_prefs.json", bundle.playbackPrefsJson)
            writeFile("search_history.json", bundle.searchHistoryJson)

            val loadedCfg = store.load()
            cfg = loadedCfg
            playbackPrefs.reload()
            searchHistory.reload()
            I18n.init(loadedCfg.language)
            langVersion++
            homeSnapshots.clear()
            personWorksStates.clear()
            personWorksPersonId = ""

            val srv = loadedCfg.currentServer()
            if (srv != null && srv.token.isNotBlank()) {
                client = EmbyClient(app, loadedCfg, srv)
                searchEntries = searchHistory.getEntries(srv.displayName())
                resumeItems = emptyList()
                libraries = emptyList()
                activeServerTotalCount = null
                homeUiState = HomeUiState()
                backStack.clear()
                backStack.add(Screen.Home)
                loadHome(force = false)
            }
            errorMsg = ""
            statusMsg = "Imported ${loadedCfg.servers.size} server(s)"
            true
        }.getOrElse { e ->
            errorMsg = e.message ?: "Import failed"
            false
        }
    }

    fun loadHome(force: Boolean) {
        val c = client ?: return
        val srvKey = activeServerKey()
        loadHomeJob?.cancel()
        loadHomeJob = viewModelScope.launch {
            if (force) {
                c.clearCache("resume")
                c.clearCache("views")
                c.clearCache("counts")
            }
            loading = resumeItems.isEmpty() && libraries.isEmpty()
            errorMsg = ""
            runCatching {
                val (resItems, libItems, totalCnt) = coroutineScope {
                    val resumeDef = async { c.getResume(20) }
                    val libsDef = async { c.getLibraries() }
                    val countsDef = async { runCatching { c.getItemCounts().totalVideoTitles() }.getOrNull() }
                    Triple(resumeDef.await(), libsDef.await(), countsDef.await())
                }
                if (client !== c) return@launch
                resumeItems = resItems
                libraries = libItems
                if (totalCnt != null) {
                    activeServerTotalCount = totalCnt
                }
                if (srvKey.isNotBlank()) {
                    homeSnapshots[srvKey] = HomeServerSnapshot(
                        resumeItems = resItems,
                        libraries = libItems,
                        totalCount = totalCnt ?: activeServerTotalCount
                    )
                }
            }.onFailure { e ->
                if (client === c) {
                    errorMsg = e.message ?: "Failed to load home"
                }
            }
            if (client === c) {
                loading = false
            }
        }
    }

    private fun openLibrary(lib: EmbyItem) {
        libraryFilterJob?.cancel()
        libraryLoadJob?.cancel()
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

    fun applyLibraryFilter(lib: EmbyItem, next: LibraryFilter) {
        libraryFilterJob?.cancel()
        if (next == libraryFilter) return
        libraryFilter = next
        libraryScrollIndex = 0
        libraryScrollOffset = 0
        val srvKey = cfg.currentServer()?.displayName().orEmpty()
        cfg = cfg.withLibraryFilter(srvKey, lib.id, next)
        store.save(cfg)
        loadLibraryPage(lib, reset = true, force = false)
    }

    fun updateLibraryFilter(lib: EmbyItem, transform: (LibraryFilter) -> LibraryFilter) {
        val next = transform(libraryFilter)
        if (next == libraryFilter) return
        libraryFilter = next
        libraryScrollIndex = 0
        libraryScrollOffset = 0
        libraryFilterJob?.cancel()
        libraryFilterJob = viewModelScope.launch {
            delay(400L)
            val srvKey = cfg.currentServer()?.displayName().orEmpty()
            cfg = cfg.withLibraryFilter(srvKey, lib.id, next)
            store.save(cfg)
            loadLibraryPage(lib, reset = true, force = false)
        }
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
        if (reset) {
            libraryLoadJob?.cancel()
            loadingMore = false
        }
        val reqFilter = libraryFilter
        libraryLoadJob = viewModelScope.launch {
            if (force) c.clearCache("libpage")
            if (reset) loading = true else loadingMore = true
            errorMsg = ""
            runCatching {
                val start = if (reset) 0 else libraryItems.size
                val res = c.getLibraryItems(lib.id, reqFilter, start, 50)
                if (client !== c || libraryFilter != reqFilter) return@launch
                libraryTotal = res.totalRecordCount
                libraryItems = if (reset) res.items else libraryItems + res.items
                if (reset) focusedItem = libraryItems.firstOrNull()
            }.onFailure { e ->
                if (client === c && libraryFilter == reqFilter) {
                    errorMsg = e.message ?: "Failed to load library"
                }
            }
            if (client === c && libraryFilter == reqFilter) {
                loading = false
                loadingMore = false
            }
        }
    }

    fun runSearch(query: String) {
        val c = client ?: return
        val clean = query.trim()
        searchQuery = ""
        if (clean.isBlank()) return
        viewModelScope.launch {
            loading = true
            errorMsg = ""
            runCatching {
                val results = c.search(clean, 60)
                searchEntries = searchHistory.saveEntry(activeServerKey(), clean, results)
                searchUiState = ScrollFocusState(
                    focusedId = results.firstOrNull()?.let { "$clean:${it.id}" },
                    scrollIndex = 0,
                    scrollOffset = 0
                )
            }.onFailure { e ->
                errorMsg = e.message ?: "Search failed"
            }
            loading = false
        }
    }

    fun deleteSearchEntry(query: String) {
        searchEntries = searchHistory.deleteEntry(activeServerKey(), query)
    }

    fun loadFavorites(force: Boolean) {
        val c = client ?: return
        viewModelScope.launch {
            if (force) c.clearCache("favorites")
            loading = true
            errorMsg = ""
            runCatching {
                favoriteItems = c.getFavorites(200)
            }.onFailure { e ->
                errorMsg = e.message ?: "Failed to load favorites"
            }
            loading = false
        }
    }

    private fun loadDetail(item: EmbyItem) {
        val c = client ?: return
        episodePlaybackJob?.cancel()
        aiReviewJob?.cancel()
        detailAiReviewOpen = false
        detailAiReviewLoading = false
        detailAiReview = null
        detailAiFollowUps = emptyList()
        detailAiFollowUpLoading = false
        detailAiReviewError = ""
        detailItem = item
        detailActiveEpisode = if (item.type == "Episode") item else null
        detailPlayback = null
        detailSourceIdx = 0
        detailAudioIdx = 0
        detailSubIdx = 0
        detailStickyPref = null
        detailUserOverrodeTracks = false
        detailSeasons = emptyList()
        detailSelectedSeasonIdx = 0
        detailEpisodes = emptyList()
        detailCollectionItems = emptyList()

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
                            applyDetailTracksForItem(item, item.mediaSources)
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
                                applyDetailTracksForItem(item, info.mediaSources)
                            }
                        }
                    }
                    item.isContainer() -> {
                        // BoxSet / Collection / Folder: load full metadata + child items
                        runCatching { c.getItem(item.id) }.onSuccess { full ->
                            detailItem = full.copy(userData = item.userData)
                        }
                        detailCollectionItems = c.getCollectionItems(item.id)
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
        personAiBioJob?.cancel()
        personAiBioOpen = false
        personAiBioLoading = false
        personAiBio = null
        personAiBioError = ""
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

    private fun applyDetailTracksForItem(item: EmbyItem, sources: List<MediaSource>) {
        if (sources.isEmpty()) return
        val srvKey = activeServerKey()
        val effectivePref = if (detailUserOverrodeTracks) {
            detailStickyPref
        } else {
            playbackPrefs.getItemPref(srvKey, item.id)
                ?: detailStickyPref
                ?: if (item.seriesId.isNotBlank()) playbackPrefs.getSeriesPref(srvKey, item.seriesId) else null
        }
        val matched = applyTrackPref(sources, effectivePref)
        detailSourceIdx = matched.sourceIdx
        detailAudioIdx = matched.audioIdx
        detailSubIdx = matched.subIdx
        if (!detailUserOverrodeTracks && effectivePref != null && detailStickyPref == null) {
            detailStickyPref = effectivePref
        }
    }

    fun applyDetailTrackSelection(sourceIdx: Int, audioIdx: Int, subIdx: Int) {
        val sources = detailPlayback?.mediaSources.orEmpty()
        if (sources.isEmpty()) return
        val safeSrc = sourceIdx.coerceIn(0, sources.lastIndex)
        val src = sources[safeSrc]
        val safeAudio = if (src.audioStreams().isEmpty()) 0 else audioIdx.coerceIn(0, src.audioStreams().lastIndex)
        val safeSub = subIdx.coerceIn(0, src.subtitleStreams().size)
        detailSourceIdx = safeSrc
        detailAudioIdx = safeAudio
        detailSubIdx = safeSub
        detailUserOverrodeTracks = true
        detailStickyPref = buildTrackPref(sources, safeSrc, safeAudio, safeSub)
    }

    fun selectDetailSource(nextSourceIdx: Int) {
        val sources = detailPlayback?.mediaSources.orEmpty()
        if (sources.isEmpty()) return
        val safeIdx = nextSourceIdx.coerceIn(0, sources.lastIndex)
        detailSourceIdx = safeIdx
        syncDefaultTracks(sources[safeIdx])
        detailUserOverrodeTracks = true
        detailStickyPref = buildTrackPref(sources, detailSourceIdx, detailAudioIdx, detailSubIdx)
    }

    fun selectDetailAudio(nextAudioIdx: Int) {
        val sources = detailPlayback?.mediaSources.orEmpty()
        if (sources.isEmpty()) return
        detailAudioIdx = nextAudioIdx
        detailUserOverrodeTracks = true
        detailStickyPref = buildTrackPref(sources, detailSourceIdx, detailAudioIdx, detailSubIdx)
    }

    fun selectDetailSubtitle(nextSubIdx: Int) {
        val sources = detailPlayback?.mediaSources.orEmpty()
        if (sources.isEmpty()) return
        detailSubIdx = nextSubIdx
        detailUserOverrodeTracks = true
        detailStickyPref = buildTrackPref(sources, detailSourceIdx, detailAudioIdx, detailSubIdx)
    }

    fun recordPlaybackTrackSelection(
        item: EmbyItem,
        sources: List<MediaSource>,
        sourceIdx: Int,
        audioIdx: Int,
        subIdx: Int
    ) {
        if (sources.isEmpty()) return
        val pref = buildTrackPref(sources, sourceIdx, audioIdx, subIdx)
        playbackPrefs.savePref(activeServerKey(), item.id, item.seriesId, pref)
        detailSourceIdx = sourceIdx
        detailAudioIdx = audioIdx
        detailSubIdx = subIdx
        detailStickyPref = pref
    }

    fun selectActiveEpisode(ep: EmbyItem) {
        if (detailActiveEpisode?.id == ep.id && detailPlayback != null) return
        val c = client ?: return
        detailActiveEpisode = ep
        if (ep.mediaSources.isNotEmpty()) {
            detailPlayback = PlaybackInfoResponse(mediaSources = ep.mediaSources)
            applyDetailTracksForItem(ep, ep.mediaSources)
        }
        episodePlaybackJob?.cancel()
        episodePlaybackJob = viewModelScope.launch {
            runCatching {
                val info = c.getPlaybackInfo(ep.id, useCache = true)
                if (detailActiveEpisode?.id == ep.id && info.mediaSources.isNotEmpty()) {
                    detailPlayback = info
                    applyDetailTracksForItem(ep, info.mediaSources)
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
        detailAudioIdx = defaultAudioIndex(src)
        detailSubIdx = defaultSubtitleIndex(src)
    }

    fun startPlayback(
        item: EmbyItem,
        useSelectedTracks: Boolean = false,
        startFromBeginning: Boolean = false
    ) {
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
                val srvKey = activeServerKey()
                val (chosenSrcIdx, chosenAudioIdx, chosenSubIdx) = if (useSelectedTracks) {
                    Triple(detailSourceIdx.coerceIn(0, sources.lastIndex), detailAudioIdx, detailSubIdx)
                } else {
                    val savedPref = playbackPrefs.getItemPref(srvKey, item.id)
                        ?: if (item.seriesId.isNotBlank()) playbackPrefs.getSeriesPref(srvKey, item.seriesId) else null
                    val matched = applyTrackPref(sources, savedPref)
                    Triple(matched.sourceIdx, matched.audioIdx, matched.subIdx)
                }
                val src = sources[chosenSrcIdx]
                val resolved = resolveTrackSelection(src, chosenAudioIdx, chosenSubIdx, useSelectedTracks = true)
                val extSubUrl = resolved.chosenSub?.let { c.buildExternalSubtitleUrl(it) }
                val streamUrl = c.buildStreamUrl(item.id, src, playSessionId)

                recordPlaybackTrackSelection(item, sources, chosenSrcIdx, resolved.audioIdx, resolved.subIdx)

                backStack.add(
                    Screen.Player(
                        item = item,
                        allSources = sources,
                        sourceIdx = chosenSrcIdx,
                        audioIdx = resolved.audioIdx,
                        subIdx = resolved.subIdx,
                        source = src,
                        playSessionId = playSessionId,
                        streamUrl = streamUrl,
                        embeddedAudioOrdinal = resolved.embeddedAudioOrdinal,
                        embeddedSubOrdinal = resolved.embeddedSubOrdinal,
                        externalSubUrl = extSubUrl,
                        startFromBeginning = startFromBeginning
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

    fun onPlaybackExited(
        playedItem: EmbyItem? = null,
        positionMs: Long = 0L,
        durationMs: Long = 0L,
        completed: Boolean = false,
        nextEpisode: EmbyItem? = null
    ) {
        client?.clearCache("resume")
        if (playedItem != null) {
            client?.clearCache("episodes")
            val isCompleted = completed || (durationMs > 10_000L && positionMs >= (durationMs * 0.90).toLong())
            val newTicks = if (isCompleted) 0L else positionMs.coerceAtLeast(0L) * 10_000L
            val newPct = if (durationMs > 0L) {
                (positionMs.toDouble() / durationMs.toDouble() * 100.0).coerceIn(0.0, 100.0)
            } else 0.0
            val updatedUserData = playedItem.userData.copy(
                playbackPositionTicks = newTicks,
                playedPercentage = if (isCompleted) 100.0 else newPct,
                played = playedItem.userData.played || isCompleted
            )
            val updatedItem = playedItem.copy(userData = updatedUserData)

            if (playedItem.type == "Episode") {
                detailEpisodes = detailEpisodes.map { if (it.id == playedItem.id) updatedItem else it }
                if (isCompleted) {
                    val idx = detailEpisodes.indexOfFirst { it.id == playedItem.id }
                    val resolvedNext = nextEpisode ?: if (idx >= 0) detailEpisodes.getOrNull(idx + 1) else null
                    if (resolvedNext != null) {
                        selectActiveEpisode(resolvedNext)
                    } else {
                        detailActiveEpisode = updatedItem
                    }
                } else {
                    detailActiveEpisode = updatedItem
                }
            } else if (detailItem?.id == playedItem.id) {
                detailItem = detailItem?.copy(userData = updatedUserData)
            }
        }
        if (backStack.lastOrNull() is Screen.Player) {
            backStack.removeAt(backStack.lastIndex)
        }
        if (currentScreen is Screen.Home) {
            loadHome(force = true)
        }
    }
}

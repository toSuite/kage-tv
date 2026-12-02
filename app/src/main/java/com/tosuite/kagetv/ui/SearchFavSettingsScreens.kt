package com.tosuite.kagetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.BuildConfig
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef
import com.tosuite.kagetv.data.YEAR_PRESETS

@Composable
fun SearchScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    var query by remember { mutableStateOf(vm.searchQuery) }
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = vm.searchScrollIndex,
        initialFirstVisibleItemScrollOffset = vm.searchScrollOffset
    )
    val restoreFocusRequester = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }
    val targetFocusId = vm.searchResults.firstOrNull { it.id == vm.searchFocusedId }?.id

    LaunchedEffect(targetFocusId, vm.searchResults.size) {
        if (!focusRestored) {
            if (restoreFocusRequester.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(horizontal = 36.dp, vertical = 22.dp)
    ) {
        Text("🔍 ${I18n.t("tab_search")}", color = KageColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(I18n.t("search_hint"), color = KageColors.TextDim) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.runSearch(query) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = KageColors.Focus,
                    unfocusedBorderColor = KageColors.Border,
                    focusedTextColor = KageColors.Text,
                    unfocusedTextColor = KageColors.Text,
                    cursorColor = KageColors.Focus
                ),
                modifier = (if (targetFocusId == null) Modifier.focusRequester(restoreFocusRequester) else Modifier).weight(1f)
            )
            TvChip(
                label = I18n.t("search_btn"),
                active = true,
                onClick = { vm.runSearch(query) }
            )
        }

        Spacer(Modifier.height(16.dp))

        if (vm.searchResults.isEmpty()) {
            Text(
                text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                color = KageColors.TextDim,
                fontSize = 14.sp
            )
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(6),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                items(vm.searchResults, key = { it.id }) { item ->
                    PosterCard(
                        item = item,
                        posterUrl = client.posterUrl(item, 260),
                        onFocused = { vm.searchFocusedId = item.id },
                        onClick = {
                            vm.searchFocusedId = item.id
                            vm.searchScrollIndex = gridState.firstVisibleItemIndex
                            vm.searchScrollOffset = gridState.firstVisibleItemScrollOffset
                            vm.navigateTo(Screen.Detail(item))
                        },
                        modifier = if (item.id == targetFocusId) Modifier.focusRequester(restoreFocusRequester) else Modifier
                    )
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = vm.favoritesScrollIndex,
        initialFirstVisibleItemScrollOffset = vm.favoritesScrollOffset
    )
    val restoreFocusRequester = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }
    val targetFocusId = vm.favoriteItems.firstOrNull { it.id == vm.favoritesFocusedId }?.id
        ?: vm.favoriteItems.firstOrNull()?.id

    LaunchedEffect(targetFocusId, vm.favoriteItems.size, vm.loading) {
        if (!focusRestored && (targetFocusId != null || !vm.loading)) {
            if (restoreFocusRequester.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(horizontal = 36.dp, vertical = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("♥ ${I18n.t("tab_favorites")}", color = KageColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TvChip(
                label = I18n.t("btn_refresh"),
                onClick = { vm.loadFavorites(force = true) },
                modifier = if (targetFocusId == null) Modifier.focusRequester(restoreFocusRequester) else Modifier
            )
        }
        Spacer(Modifier.height(16.dp))

        if (vm.favoriteItems.isEmpty()) {
            Text(
                text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                color = KageColors.TextDim,
                fontSize = 14.sp
            )
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(6),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                items(vm.favoriteItems, key = { it.id }) { item ->
                    PosterCard(
                        item = item,
                        posterUrl = client.posterUrl(item, 260),
                        onFocused = { vm.favoritesFocusedId = item.id },
                        onClick = {
                            vm.favoritesFocusedId = item.id
                            vm.favoritesScrollIndex = gridState.firstVisibleItemIndex
                            vm.favoritesScrollOffset = gridState.firstVisibleItemScrollOffset
                            vm.navigateTo(Screen.Detail(item))
                        },
                        modifier = if (item.id == targetFocusId) Modifier.focusRequester(restoreFocusRequester) else Modifier
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: KageViewModel) {
    val active = vm.cfg.currentServer()?.displayName().orEmpty()
    val firstFocusRequester = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }

    LaunchedEffect(vm.cfg.servers.size) {
        if (!focusRestored) {
            if (firstFocusRequester.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(horizontal = 36.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Text("⚙ ${I18n.t("settings_title")}", color = KageColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }

        // Section 1: Servers
        item {
            Text(I18n.t("sec_servers"), color = KageColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        items(vm.cfg.servers.size) { idx ->
            val srv = vm.cfg.servers[idx]
            val isCur = srv.displayName() == active
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvChip(
                    label = srv.displayName() + (if (isCur) I18n.t("active_tag") else "") + "  (${srv.username})",
                    active = isCur,
                    onClick = { vm.switchServer(srv) },
                    modifier = if (idx == 0) Modifier.focusRequester(firstFocusRequester) else Modifier
                )
                TvChip(
                    label = "✎",
                    onClick = { vm.navigateTo(Screen.Login(editIndex = idx)) }
                )
                TvChip(
                    label = I18n.t("delete_btn"),
                    onClick = { vm.deleteServer(srv) }
                )
            }
        }
        item {
            TvChip(
                label = I18n.t("add_server"),
                onClick = { vm.navigateTo(Screen.Login(editIndex = -1)) },
                modifier = if (vm.cfg.servers.isEmpty()) Modifier.focusRequester(firstFocusRequester) else Modifier
            )
        }

        // Section 2: General
        item {
            Spacer(Modifier.height(6.dp))
            Text(I18n.t("sec_general"), color = KageColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        item {
            TvChip(
                label = "${I18n.t("setting_lang")}: ${I18n.langDisplayName(vm.cfg.language)}",
                onClick = { vm.cycleLanguage() }
            )
        }
        item {
            val apLabel = if (vm.cfg.autoPlayNext) I18n.t("on") else I18n.t("off")
            TvChip(
                label = "${I18n.t("setting_autoplay")}: $apLabel",
                onClick = { vm.toggleAutoPlayNext() }
            )
        }
        item {
            TvChip(
                label = I18n.t("setting_clear_cache"),
                onClick = { vm.clearAllCache() }
            )
        }
        if (vm.statusMsg.isNotBlank()) {
            item {
                Text("• ${vm.statusMsg}", color = KageColors.Focus, fontSize = 13.sp)
            }
        }

        // Section 3: About (dynamic version + GitHub repo URL)
        item {
            Spacer(Modifier.height(8.dp))
            Text(I18n.t("sec_about"), color = KageColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("${I18n.t("version_label")}: ${BuildConfig.VERSION_NAME}", color = KageColors.Text, fontSize = 14.sp)
            Text("${I18n.t("github_label")}: ${BuildConfig.REPO_URL}", color = KageColors.TextDim, fontSize = 14.sp)
        }
    }
}

@Composable
fun PersonWorksScreen(vm: KageViewModel, person: PersonRef) {
    val client = vm.client ?: return
    val saved = remember(person.id) { vm.getPersonWorksState(person.id) }

    // Persisted filter, sort, scroll & focus state (0ms response, preserved across back-navigation)
    val sortKeys = remember { listOf("sort_year", "sort_rating", "sort_name") }
    var sortIdx by remember(person.id) { mutableIntStateOf(saved.sortIdx) }
    var sortDesc by remember(person.id) { mutableStateOf(saved.sortDesc) }
    var yearIdx by remember(person.id) { mutableIntStateOf(saved.yearIdx) }
    var selectedGenre by remember(person.id) { mutableStateOf(saved.selectedGenre) }
    var listView by remember(person.id) { mutableStateOf(saved.listView) }
    var focusedWorkId by remember(person.id) { mutableStateOf(saved.focusedItemId) }

    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = saved.scrollIndex,
        initialFirstVisibleItemScrollOffset = saved.scrollOffset
    )
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = saved.scrollIndex,
        initialFirstVisibleItemScrollOffset = saved.scrollOffset
    )
    val restoreFocusRequester = remember { FocusRequester() }
    var focusRestored by remember(person.id, listView) { mutableStateOf(false) }

    fun persistState(
        scrollIdx: Int = if (listView) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex,
        scrollOff: Int = if (listView) listState.firstVisibleItemScrollOffset else gridState.firstVisibleItemScrollOffset,
        focusId: String? = focusedWorkId
    ) {
        vm.updatePersonWorksState(
            person.id,
            PersonWorksUiState(
                sortIdx = sortIdx,
                sortDesc = sortDesc,
                yearIdx = yearIdx,
                selectedGenre = selectedGenre,
                listView = listView,
                focusedItemId = focusId,
                scrollIndex = scrollIdx,
                scrollOffset = scrollOff
            )
        )
    }

    val availableGenres = remember(vm.personWorks) {
        vm.personWorks.flatMap { it.genres }.distinct().sorted()
    }
    val yearPreset = YEAR_PRESETS.getOrElse(yearIdx) { YEAR_PRESETS.first() }

    val filteredWorks = remember(vm.personWorks, sortIdx, sortDesc, yearIdx, selectedGenre) {
        val base = vm.personWorks.filter { item ->
            val y = item.year()
            val matchYear = (yearPreset.minYear == 0 || y >= yearPreset.minYear) &&
                (yearPreset.maxYear == 0 || (y in 1..yearPreset.maxYear))
            val matchGenre = selectedGenre.isBlank() || item.genres.any { it.equals(selectedGenre, ignoreCase = true) }
            matchYear && matchGenre
        }
        when (sortIdx) {
            0 -> if (sortDesc) base.sortedWith(compareByDescending<EmbyItem> { it.year() }.thenBy { it.name })
            else base.sortedWith(compareBy<EmbyItem> { it.year() }.thenBy { it.name })
            1 -> if (sortDesc) base.sortedWith(compareByDescending<EmbyItem> { it.communityRating }.thenBy { it.name })
            else base.sortedWith(compareBy<EmbyItem> { it.communityRating }.thenBy { it.name })
            else -> if (sortDesc) base.sortedByDescending { it.name.lowercase() }
            else base.sortedBy { it.name.lowercase() }
        }
    }

    val targetFocusId = filteredWorks.firstOrNull { it.id == focusedWorkId }?.id
        ?: filteredWorks.firstOrNull()?.id
    val preview = filteredWorks.firstOrNull { it.id == focusedWorkId } ?: filteredWorks.firstOrNull()
    val orderArrow = if (sortDesc) "↓" else "↑"

    LaunchedEffect(targetFocusId, filteredWorks.size, vm.loading, listView) {
        if (!focusRestored && (targetFocusId != null || !vm.loading)) {
            if (restoreFocusRequester.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(horizontal = 32.dp, vertical = 18.dp)
    ) {
        // Permanent Top Filter Bar matching LibraryScreen
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "▸ ${person.name}",
                    color = KageColors.Accent,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "(${filteredWorks.size}/${vm.personWorks.size})",
                    color = KageColors.TextDim,
                    fontSize = 13.sp
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvChip(
                    label = "${I18n.t(sortKeys[sortIdx])} $orderArrow",
                    active = true,
                    onClick = {
                        sortIdx = (sortIdx + 1) % sortKeys.size
                        persistState(0, 0)
                    },
                    modifier = if (targetFocusId == null) Modifier.focusRequester(restoreFocusRequester) else Modifier
                )
                TvChip(
                    label = orderArrow,
                    onClick = {
                        sortDesc = !sortDesc
                        persistState(0, 0)
                    }
                )
                TvChip(
                    label = I18n.t(yearPreset.labelKey),
                    active = yearIdx != 0,
                    onClick = {
                        yearIdx = (yearIdx + 1) % YEAR_PRESETS.size
                        persistState(0, 0)
                    }
                )
                TvChip(
                    label = selectedGenre.ifBlank { I18n.t("genre_all") },
                    active = selectedGenre.isNotBlank(),
                    onClick = {
                        if (availableGenres.isNotEmpty()) {
                            val opts = listOf("") + availableGenres
                            val cur = opts.indexOf(selectedGenre).coerceAtLeast(0)
                            selectedGenre = opts[(cur + 1) % opts.size]
                            persistState(0, 0)
                        }
                    }
                )
                TvChip(
                    label = if (listView) "☰ ${I18n.t("view_list")}" else "⊞ ${I18n.t("view_grid")}",
                    onClick = {
                        listView = !listView
                        persistState()
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Quiet 2-line focused preview bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(KageColors.SurfaceAlt)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        ) {
            if (preview != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = preview.displayTitle(),
                        color = KageColors.Text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    val rating = preview.ratingText()
                    if (rating.isNotBlank()) Text(rating, color = KageColors.Rating, fontSize = 13.sp)
                    if (preview.type == "Series" && preview.recursiveItemCount > 0) {
                        Text(I18n.tf("ep_count", preview.recursiveItemCount), color = KageColors.Accent, fontSize = 13.sp)
                    }
                    val mins = preview.durationMinutes()
                    if (mins > 0) Text("${mins}m", color = KageColors.TextDim, fontSize = 13.sp)
                    if (preview.genres.isNotEmpty()) {
                        Text(preview.genres.take(3).joinToString(" · "), color = KageColors.TextDim, fontSize = 12.sp)
                    }
                }
                Text(
                    text = preview.overview.replace('\n', ' ').ifBlank { " " },
                    color = KageColors.TextDim,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                    color = KageColors.TextDim,
                    fontSize = 13.sp
                )
                Text(" ", fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        if (filteredWorks.isEmpty()) {
            Text(
                text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                color = KageColors.TextDim,
                fontSize = 14.sp
            )
        } else if (listView) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredWorks, key = { it.id }) { item ->
                    CompactItemRow(
                        item = item,
                        onFocused = { focusedWorkId = item.id },
                        onClick = {
                            focusedWorkId = item.id
                            persistState(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, item.id)
                            vm.navigateTo(Screen.Detail(item))
                        },
                        modifier = if (item.id == targetFocusId) Modifier.focusRequester(restoreFocusRequester) else Modifier
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(6),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                items(filteredWorks, key = { it.id }) { item ->
                    PosterCard(
                        item = item,
                        posterUrl = client.posterUrl(item, 260),
                        onFocused = { focusedWorkId = item.id },
                        onClick = {
                            focusedWorkId = item.id
                            persistState(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset, item.id)
                            vm.navigateTo(Screen.Detail(item))
                        },
                        modifier = if (item.id == targetFocusId) Modifier.focusRequester(restoreFocusRequester) else Modifier
                    )
                }
            }
        }
    }
}

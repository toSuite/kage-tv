package com.tosuite.kagetv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.LIBRARY_SORT_OPTIONS
import com.tosuite.kagetv.data.YEAR_PRESETS
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(vm: KageViewModel, library: EmbyItem) {
    val client = vm.client ?: return
    val filter = vm.libraryFilter
    val gridState = rememberPrefetchingGridState(
        initialFirstVisibleItemIndex = vm.libraryScrollIndex,
        initialFirstVisibleItemScrollOffset = vm.libraryScrollOffset
    )
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = vm.libraryScrollIndex,
        initialFirstVisibleItemScrollOffset = vm.libraryScrollOffset
    )
    val scope = rememberCoroutineScope()
    val filterFocusRequester = remember { FocusRequester() }
    val orderChipRequester = remember { FocusRequester() }
    val yearChipRequester = remember { FocusRequester() }
    val genreChipRequester = remember { FocusRequester() }
    val restoreFocusRequester = remember { FocusRequester() }
    val itemRequesters = remember(library.id, filter.listView) { HashMap<Int, FocusRequester>() }
    var focusRestored by remember(library.id, filter.listView) { mutableStateOf(false) }
    var bodyHasFocus by remember { mutableStateOf(false) }
    var pickerOpenCol by remember(library.id) { mutableStateOf<Int?>(null) }
    var draftFilter by remember(library.id) { mutableStateOf(filter) }

    val initialRestoreId = remember(library.id, filter.listView) {
        Snapshot.withoutReadObservation { vm.focusedItem?.id }
    }
    val targetFocusId = vm.libraryItems.firstOrNull { it.id == initialRestoreId }?.id
        ?: vm.libraryItems.firstOrNull()?.id

    BackHandler(enabled = bodyHasFocus) {
        scope.launch { filterFocusRequester.requestFocusSafely() }
    }

    LaunchedEffect(targetFocusId, vm.libraryItems.size, vm.loading, filter.listView) {
        if (!focusRestored && (targetFocusId != null || !vm.loading)) {
            val req = if (targetFocusId != null) restoreFocusRequester else filterFocusRequester
            if (req.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    var filterEffectInitialized by remember(library.id) { mutableStateOf(false) }
    LaunchedEffect(filter.sortIdx, filter.sortDesc, filter.minYear, filter.maxYear, filter.genre) {
        if (filterEffectInitialized) {
            gridState.scrollToItem(0, 0)
            listState.scrollToItem(0, 0)
        } else {
            filterEffectInitialized = true
        }
    }

    var viewToggleInitialized by remember(library.id) { mutableStateOf(false) }
    LaunchedEffect(filter.listView) {
        if (viewToggleInitialized) {
            if (filter.listView) {
                listState.scrollToItem(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
            } else {
                gridState.scrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            }
        } else {
            viewToggleInitialized = true
        }
    }

    val sortLabel = I18n.t(LIBRARY_SORT_OPTIONS.getOrElse(filter.sortIdx) { LIBRARY_SORT_OPTIONS.first() }.labelKey)
    val orderArrow = if (filter.sortDesc) "↓" else "↑"
    val yearPreset = YEAR_PRESETS.firstOrNull { it.minYear == filter.minYear && it.maxYear == filter.maxYear }
    val yearLabel = if (yearPreset != null) I18n.t(yearPreset.labelKey) else "${filter.minYear}-${filter.maxYear}"
    val genreLabel = filter.genre.ifBlank { I18n.t("genre_all") }

    fun openFilterPicker(colIdx: Int) {
        draftFilter = filter
        pickerOpenCol = colIdx
    }

    fun closeFilterPicker(returnCol: Int) {
        pickerOpenCol = null
        scope.launch {
            val req = when (returnCol) {
                1 -> orderChipRequester
                2 -> yearChipRequester
                3 -> genreChipRequester
                else -> filterFocusRequester
            }
            req.requestFocusSafely()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    LibraryAmbientBackground(vm = vm)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 18.dp)
    ) {
        // Permanent Top Filter Bar (D-Pad ↑ reaches instant filtering)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BreadcrumbTitle(
                prefixSegments = vm.breadcrumbParentSegments(),
                title = library.name,
                suffix = "(${vm.libraryItems.size}/${vm.libraryTotal})",
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(16.dp))

            Row(
                modifier = Modifier.focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvChip(
                    label = "$sortLabel ▾",
                    active = true,
                    onClick = { openFilterPicker(0) },
                    modifier = Modifier.focusRequester(filterFocusRequester)
                )
                TvChip(
                    label = "$orderArrow ▾",
                    onClick = { openFilterPicker(1) },
                    modifier = Modifier.focusRequester(orderChipRequester)
                )
                TvChip(
                    label = "$yearLabel ▾",
                    active = filter.minYear > 0 || filter.maxYear > 0,
                    onClick = { openFilterPicker(2) },
                    modifier = Modifier.focusRequester(yearChipRequester)
                )
                TvChip(
                    label = "$genreLabel ▾",
                    active = filter.genre.isNotBlank(),
                    onClick = { openFilterPicker(3) },
                    modifier = Modifier.focusRequester(genreChipRequester)
                )
                TvChip(
                    label = if (filter.listView) "☰ ${I18n.t("view_list")}" else "⊞ ${I18n.t("view_grid")}",
                    onClick = { vm.toggleListView(library) }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Quiet 2-line focused preview bar (isolated recomposition scope)
        LibraryPreviewHeader(vm = vm)

        Spacer(Modifier.height(12.dp))

        if (vm.errorMsg.isNotBlank()) {
            Text(vm.errorMsg, color = KageColors.Error, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }

        // Body: Ultra-light 6-column Poster Grid OR Compact List
        if (filter.listView) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { bodyHasFocus = it.hasFocus },
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(vm.libraryItems, key = { _, it -> it.id }) { idx, item ->
                    if (idx >= vm.libraryItems.size - 8) {
                        vm.loadLibraryPage(library, reset = false, force = false)
                    }
                    val itemMod = if (item.id == targetFocusId) Modifier.focusRequester(restoreFocusRequester) else Modifier
                    CompactItemRow(
                        item = item,
                        onFocused = { vm.focusedItem = item },
                        onClick = {
                            vm.focusedItem = item
                            vm.libraryScrollIndex = listState.firstVisibleItemIndex
                            vm.libraryScrollOffset = listState.firstVisibleItemScrollOffset
                            vm.navigateTo(Screen.Detail(item))
                        },
                        modifier = itemMod
                    )
                }
            }
        } else {
            GridPosterPrefetcher(
                gridState = gridState,
                items = vm.libraryItems,
                posterUrl = { client.posterUrl(it, 260) }
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(6),
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { bodyHasFocus = it.hasFocus },
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                itemsIndexed(vm.libraryItems, key = { _, it -> it.id }) { idx, item ->
                    if (idx >= vm.libraryItems.size - 12) {
                        vm.loadLibraryPage(library, reset = false, force = false)
                    }
                    val cellRequester = remember(idx, itemRequesters) {
                        itemRequesters.getOrPut(idx) { FocusRequester() }
                    }
                    val focusMod = if (item.id == targetFocusId) {
                        Modifier.focusRequester(restoreFocusRequester).focusRequester(cellRequester)
                    } else {
                        Modifier.focusRequester(cellRequester)
                    }
                    val itemMod = focusMod.gridDpadNavigation(
                        index = idx,
                        totalCount = vm.libraryItems.size,
                        columns = 6,
                        onNavigateToIndex = { nextIdx ->
                            val isVisible = gridState.layoutInfo.visibleItemsInfo.any { it.index == nextIdx }
                            val targetReq = itemRequesters[nextIdx]
                            if (!(isVisible && targetReq != null && runCatching { targetReq.requestFocus() }.isSuccess)) {
                                scope.launch {
                                    if (gridState.layoutInfo.visibleItemsInfo.none { it.index == nextIdx }) {
                                        val scrollTarget = if (nextIdx > idx) {
                                            ((nextIdx / 6) - 1).coerceAtLeast(0) * 6
                                        } else {
                                            (nextIdx / 6) * 6
                                        }
                                        gridState.scrollToItem(scrollTarget)
                                    }
                                    itemRequesters.getOrPut(nextIdx) { FocusRequester() }.requestFocusSafely()
                                }
                            }
                        },
                        onNavigateUpToFilter = { scope.launch { filterFocusRequester.requestFocusSafely() } }
                    )
                    PosterCard(
                        item = item,
                        posterUrl = client.posterUrl(item, 260),
                        onFocused = { vm.focusedItem = item },
                        onClick = {
                            vm.focusedItem = item
                            vm.libraryScrollIndex = gridState.firstVisibleItemIndex
                            vm.libraryScrollOffset = gridState.firstVisibleItemScrollOffset
                            vm.navigateTo(Screen.Detail(item))
                        },
                        modifier = itemMod
                    )
                }
            }
        }
    }

    val openCol = pickerOpenCol
    if (openCol != null) {
        val sortOpts = remember(vm.langVersion) { LIBRARY_SORT_OPTIONS.map { I18n.t(it.labelKey) } }
        val orderOpts = remember(vm.langVersion) { listOf(I18n.t("order_desc"), I18n.t("order_asc")) }
        val yearOpts = remember(vm.langVersion) { YEAR_PRESETS.map { I18n.t(it.labelKey) } }
        val genreOpts = remember(vm.libraryGenres, vm.langVersion) { listOf(I18n.t("genre_all")) + vm.libraryGenres }
        val draftYearIdx = YEAR_PRESETS.indexOfFirst {
            it.minYear == draftFilter.minYear && it.maxYear == draftFilter.maxYear
        }.coerceAtLeast(0)
        val draftGenreIdx = if (draftFilter.genre.isBlank()) 0 else {
            (vm.libraryGenres.indexOf(draftFilter.genre) + 1).coerceAtLeast(0)
        }

        val cols = listOf(
            PickerColumn(I18n.t("col_sort"), sortOpts, draftFilter.sortIdx, width = 148.dp),
            PickerColumn(I18n.t("col_order"), orderOpts, if (draftFilter.sortDesc) 0 else 1, width = 112.dp),
            PickerColumn(I18n.t("col_year"), yearOpts, draftYearIdx, width = 136.dp),
            PickerColumn(I18n.t("col_genre"), genreOpts, draftGenreIdx, width = 176.dp)
        )
        MultiColumnPickerOverlay(
            columns = cols,
            initialColumn = openCol,
            alignment = Alignment.TopEnd,
            outerPadding = PaddingValues(top = 60.dp, end = 32.dp, start = 32.dp, bottom = 24.dp),
            onDraftChange = { colIdx, optIdx ->
                draftFilter = when (colIdx) {
                    0 -> draftFilter.copy(sortIdx = optIdx)
                    1 -> draftFilter.copy(sortDesc = optIdx == 0)
                    2 -> {
                        val yp = YEAR_PRESETS.getOrElse(optIdx) { YEAR_PRESETS.first() }
                        draftFilter.copy(minYear = yp.minYear, maxYear = yp.maxYear)
                    }
                    3 -> {
                        val g = if (optIdx <= 0) "" else vm.libraryGenres.getOrElse(optIdx - 1) { "" }
                        draftFilter.copy(genre = g)
                    }
                    else -> draftFilter
                }
            },
            onCommit = {
                vm.applyLibraryFilter(library, draftFilter)
                closeFilterPicker(openCol)
            },
            onDismiss = { closeFilterPicker(openCol) }
        )
    }
    }
}

@Composable
private fun LibraryAmbientBackground(vm: KageViewModel) {
    val client = vm.client
    val url = vm.focusedItem?.let { item -> client?.posterUrl(item, 260) }
    AmbientColorBackground(
        posterUrl = url,
        debounceMs = 240L,
        intensity = 0.9f
    )
}

@Composable
private fun LibraryPreviewHeader(vm: KageViewModel) {
    val client = vm.client
    val getCachedPeople: ((EmbyItem) -> List<com.tosuite.kagetv.data.PersonRef>?)? = remember(client) {
        client?.let { c ->
            { target ->
                val id = if (target.type == "Episode" && target.seriesId.isNotBlank()) target.seriesId else target.id
                c.getCachedItem(id)?.people
            }
        }
    }
    val loadPeople: (suspend (EmbyItem) -> List<com.tosuite.kagetv.data.PersonRef>)? = remember(client) {
        client?.let { c ->
            { target ->
                val id = if (target.type == "Episode" && target.seriesId.isNotBlank()) target.seriesId else target.id
                c.getItem(id).people
            }
        }
    }
    val personAvatarUrl: ((String) -> String)? = remember(client) {
        client?.let { c -> { pid -> c.personThumbUrl(pid, 160) } }
    }
    FocusedItemPreviewBar(
        item = vm.focusedItem,
        loading = vm.loading,
        getCachedPeople = getCachedPeople,
        loadPeople = loadPeople,
        personAvatarUrl = personAvatarUrl
    )
}

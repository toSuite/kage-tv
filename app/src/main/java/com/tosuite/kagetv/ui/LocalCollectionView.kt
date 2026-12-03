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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef
import com.tosuite.kagetv.data.YEAR_PRESETS
import com.tosuite.kagetv.data.filterAndSortWorks
import kotlinx.coroutines.launch

/**
 * Reusable TV media collection screen with instant in-memory filtering/sorting,
 * 2-line focused preview bar, Grid/List toggle, and exact scroll + focus restoration.
 * Shared by FavoritesScreen and PersonWorksScreen.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LocalMediaCollectionView(
    title: String,
    breadcrumbPrefix: List<String> = emptyList(),
    stateKey: String,
    items: List<EmbyItem>,
    loading: Boolean,
    initialState: LocalCollectionUiState,
    onPersistState: (LocalCollectionUiState) -> Unit,
    posterUrl: (EmbyItem) -> String,
    getCachedPeople: ((EmbyItem) -> List<PersonRef>?)? = null,
    loadPeople: (suspend (EmbyItem) -> List<PersonRef>)? = null,
    personAvatarUrl: ((String) -> String)? = null,
    headerAction: (@Composable () -> Unit)? = null,
    onItemClick: (EmbyItem) -> Unit
) {
    val sortKeys = remember { listOf("sort_year", "sort_rating", "sort_name") }
    var sortIdx by remember(stateKey) { mutableIntStateOf(initialState.sortIdx) }
    var sortDesc by remember(stateKey) { mutableStateOf(initialState.sortDesc) }
    var yearIdx by remember(stateKey) { mutableIntStateOf(initialState.yearIdx) }
    var selectedGenre by remember(stateKey) { mutableStateOf(initialState.selectedGenre) }
    var listView by remember(stateKey) { mutableStateOf(initialState.listView) }
    val focusedWorkIdState = remember(stateKey) { mutableStateOf(initialState.focusedItemId) }

    val gridState = rememberPrefetchingGridState(
        initialFirstVisibleItemIndex = initialState.scrollIndex,
        initialFirstVisibleItemScrollOffset = initialState.scrollOffset
    )
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialState.scrollIndex,
        initialFirstVisibleItemScrollOffset = initialState.scrollOffset
    )
    val scope = rememberCoroutineScope()
    val filterFocusRequester = remember { FocusRequester() }
    val orderChipRequester = remember { FocusRequester() }
    val yearChipRequester = remember { FocusRequester() }
    val genreChipRequester = remember { FocusRequester() }
    val restoreFocusRequester = remember { FocusRequester() }
    val itemRequesters = remember(stateKey, listView) { HashMap<Int, FocusRequester>() }
    var focusRestored by remember(stateKey, listView) { mutableStateOf(false) }
    var bodyHasFocus by remember { mutableStateOf(false) }
    var pickerOpenCol by remember(stateKey) { mutableStateOf<Int?>(null) }
    var draftSortIdx by remember(stateKey) { mutableIntStateOf(sortIdx) }
    var draftSortDesc by remember(stateKey) { mutableStateOf(sortDesc) }
    var draftYearIdx by remember(stateKey) { mutableIntStateOf(yearIdx) }
    var draftGenre by remember(stateKey) { mutableStateOf(selectedGenre) }

    BackHandler(enabled = bodyHasFocus) {
        scope.launch { filterFocusRequester.requestFocusSafely() }
    }

    fun persist(
        scrollIdx: Int = if (listView) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex,
        scrollOff: Int = if (listView) listState.firstVisibleItemScrollOffset else gridState.firstVisibleItemScrollOffset,
        focusId: String? = Snapshot.withoutReadObservation { focusedWorkIdState.value }
    ) {
        onPersistState(
            LocalCollectionUiState(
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

    val availableGenres = remember(items) {
        items.flatMap { it.genres }.distinct().sorted()
    }
    val yearPreset = YEAR_PRESETS.getOrElse(yearIdx) { YEAR_PRESETS.first() }

    val filteredItems = remember(items, sortIdx, sortDesc, yearIdx, selectedGenre) {
        filterAndSortWorks(items, sortIdx, sortDesc, yearPreset, selectedGenre)
    }

    val initialRestoreId = remember(stateKey, listView) {
        Snapshot.withoutReadObservation { focusedWorkIdState.value }
    }
    val targetFocusId = filteredItems.firstOrNull { it.id == initialRestoreId }?.id
        ?: filteredItems.firstOrNull()?.id
    val orderArrow = if (sortDesc) "↓" else "↑"

    LaunchedEffect(targetFocusId, filteredItems.size, loading, listView) {
        if (!focusRestored && (targetFocusId != null || !loading)) {
            val req = if (targetFocusId != null) restoreFocusRequester else filterFocusRequester
            if (req.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    var filterEffectInitialized by remember(stateKey) { mutableStateOf(false) }
    LaunchedEffect(sortIdx, sortDesc, yearIdx, selectedGenre) {
        if (filterEffectInitialized) {
            gridState.scrollToItem(0, 0)
            listState.scrollToItem(0, 0)
            focusedWorkIdState.value = filteredItems.firstOrNull()?.id
        } else {
            filterEffectInitialized = true
        }
    }

    var viewToggleInitialized by remember(stateKey) { mutableStateOf(false) }
    LaunchedEffect(listView) {
        if (viewToggleInitialized) {
            if (listView) {
                listState.scrollToItem(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
            } else {
                gridState.scrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            }
        } else {
            viewToggleInitialized = true
        }
    }

    fun openFilterPicker(colIdx: Int) {
        draftSortIdx = sortIdx
        draftSortDesc = sortDesc
        draftYearIdx = yearIdx
        draftGenre = selectedGenre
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
    CollectionAmbientBackground(
        filteredItems = filteredItems,
        focusedWorkIdState = focusedWorkIdState,
        posterUrl = posterUrl
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 18.dp)
    ) {
        // Permanent Top Filter Bar matching LibraryScreen
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BreadcrumbTitle(
                    prefixSegments = breadcrumbPrefix,
                    title = title,
                    suffix = "(${filteredItems.size}/${items.size})",
                    modifier = Modifier.weight(1f, fill = false)
                )
                headerAction?.invoke()
            }
            Spacer(Modifier.width(12.dp))

            Row(
                modifier = Modifier.focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvChip(
                    label = "${I18n.t(sortKeys[sortIdx])} ▾",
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
                    label = "${I18n.t(yearPreset.labelKey)} ▾",
                    active = yearIdx != 0,
                    onClick = { openFilterPicker(2) },
                    modifier = Modifier.focusRequester(yearChipRequester)
                )
                TvChip(
                    label = "${selectedGenre.ifBlank { I18n.t("genre_all") }} ▾",
                    active = selectedGenre.isNotBlank(),
                    onClick = { openFilterPicker(3) },
                    modifier = Modifier.focusRequester(genreChipRequester)
                )
                TvChip(
                    label = if (listView) "☰ ${I18n.t("view_list")}" else "⊞ ${I18n.t("view_grid")}",
                    onClick = {
                        listView = !listView
                        persist()
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Quiet 2-line focused preview bar (isolated recomposition scope)
        CollectionPreviewHeader(
            filteredItems = filteredItems,
            focusedWorkIdState = focusedWorkIdState,
            loading = loading,
            getCachedPeople = getCachedPeople,
            loadPeople = loadPeople,
            personAvatarUrl = personAvatarUrl
        )

        Spacer(Modifier.height(12.dp))

        if (filteredItems.isEmpty()) {
            Text(
                text = if (loading) I18n.t("loading") else I18n.t("empty"),
                color = KageColors.TextDim,
                fontSize = 14.sp
            )
        } else if (listView) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged { bodyHasFocus = it.hasFocus },
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filteredItems, key = { it.id }) { item ->
                    CompactItemRow(
                        item = item,
                        onFocused = { focusedWorkIdState.value = item.id },
                        onClick = {
                            focusedWorkIdState.value = item.id
                            persist(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, item.id)
                            onItemClick(item)
                        },
                        modifier = if (item.id == targetFocusId) Modifier.focusRequester(restoreFocusRequester) else Modifier
                    )
                }
            }
        } else {
            GridPosterPrefetcher(
                gridState = gridState,
                items = filteredItems,
                posterUrl = posterUrl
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
                itemsIndexed(filteredItems, key = { _, it -> it.id }) { idx, item ->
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
                        totalCount = filteredItems.size,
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
                        posterUrl = posterUrl(item),
                        onFocused = { focusedWorkIdState.value = item.id },
                        onClick = {
                            focusedWorkIdState.value = item.id
                            persist(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset, item.id)
                            onItemClick(item)
                        },
                        modifier = itemMod
                    )
                }
            }
        }
    }

    val openCol = pickerOpenCol
    if (openCol != null) {
        val sortOpts = sortKeys.map { I18n.t(it) }
        val orderOpts = listOf(I18n.t("order_desc"), I18n.t("order_asc"))
        val yearOpts = YEAR_PRESETS.map { I18n.t(it.labelKey) }
        val genreOpts = listOf(I18n.t("genre_all")) + availableGenres
        val draftGenreIdx = if (draftGenre.isBlank()) 0 else {
            (availableGenres.indexOf(draftGenre) + 1).coerceAtLeast(0)
        }
        val cols = listOf(
            PickerColumn(I18n.t("col_sort"), sortOpts, draftSortIdx, width = 148.dp),
            PickerColumn(I18n.t("col_order"), orderOpts, if (draftSortDesc) 0 else 1, width = 112.dp),
            PickerColumn(I18n.t("col_year"), yearOpts, draftYearIdx, width = 136.dp),
            PickerColumn(I18n.t("col_genre"), genreOpts, draftGenreIdx, width = 176.dp)
        )
        MultiColumnPickerOverlay(
            columns = cols,
            initialColumn = openCol,
            alignment = Alignment.TopEnd,
            outerPadding = PaddingValues(top = 60.dp, end = 32.dp, start = 32.dp, bottom = 24.dp),
            onDraftChange = { colIdx, optIdx ->
                when (colIdx) {
                    0 -> draftSortIdx = optIdx
                    1 -> draftSortDesc = optIdx == 0
                    2 -> draftYearIdx = optIdx
                    3 -> draftGenre = if (optIdx <= 0) "" else availableGenres.getOrElse(optIdx - 1) { "" }
                }
            },
            onCommit = {
                sortIdx = draftSortIdx
                sortDesc = draftSortDesc
                yearIdx = draftYearIdx
                selectedGenre = draftGenre
                persist(0, 0)
                closeFilterPicker(openCol)
            },
            onDismiss = { closeFilterPicker(openCol) }
        )
    }
    }
}

@Composable
private fun CollectionAmbientBackground(
    filteredItems: List<EmbyItem>,
    focusedWorkIdState: State<String?>,
    posterUrl: (EmbyItem) -> String
) {
    val focusedId = focusedWorkIdState.value
    val url = remember(filteredItems, focusedId) {
        val target = filteredItems.firstOrNull { it.id == focusedId } ?: filteredItems.firstOrNull()
        target?.let { posterUrl(it) }
    }
    AmbientColorBackground(
        posterUrl = url,
        debounceMs = 240L,
        intensity = 0.9f
    )
}

@Composable
private fun CollectionPreviewHeader(
    filteredItems: List<EmbyItem>,
    focusedWorkIdState: State<String?>,
    loading: Boolean,
    getCachedPeople: ((EmbyItem) -> List<PersonRef>?)? = null,
    loadPeople: (suspend (EmbyItem) -> List<PersonRef>)? = null,
    personAvatarUrl: ((String) -> String)? = null
) {
    val focusedId = focusedWorkIdState.value
    val preview = remember(filteredItems, focusedId) {
        filteredItems.firstOrNull { it.id == focusedId } ?: filteredItems.firstOrNull()
    }
    FocusedItemPreviewBar(
        item = preview,
        loading = loading,
        getCachedPeople = getCachedPeople,
        loadPeople = loadPeople,
        personAvatarUrl = personAvatarUrl
    )
}

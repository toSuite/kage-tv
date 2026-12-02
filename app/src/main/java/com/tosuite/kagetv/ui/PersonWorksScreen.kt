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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef
import com.tosuite.kagetv.data.YEAR_PRESETS
import com.tosuite.kagetv.data.filterAndSortWorks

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
        filterAndSortWorks(vm.personWorks, sortIdx, sortDesc, yearPreset, selectedGenre)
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
        FocusedItemPreviewBar(item = preview, loading = vm.loading)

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

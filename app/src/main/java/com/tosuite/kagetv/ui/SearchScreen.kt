package com.tosuite.kagetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.SearchResultEntry
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf(vm.searchQuery) }
    val ui = vm.searchUiState
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = ui.scrollIndex,
        initialFirstVisibleItemScrollOffset = ui.scrollOffset
    )
    val searchFieldRequester = remember { FocusRequester() }
    val restoreFocusRequester = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }

    // Per-query expanded state (shows first 10 items by default, expands in-place)
    val expandedQueries = remember { mutableStateMapOf<String, Boolean>() }

    val targetFocusKey = ui.focusedId?.takeIf { key ->
        vm.searchEntries.any { entry ->
            entry.items.any { "${entry.query}:${it.id}" == key }
        }
    }

    LaunchedEffect(targetFocusKey, vm.searchEntries.size) {
        if (!focusRestored) {
            val requester = if (targetFocusKey != null) restoreFocusRequester else searchFieldRequester
            if (requester.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(horizontal = 36.dp, vertical = 18.dp)
    ) {
        // Single-row top bar: Title on the left, compact search input + button right-aligned
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BreadcrumbTitle(
                prefixSegments = vm.breadcrumbParentSegments(),
                title = "🔍 ${I18n.t("tab_search")}",
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(I18n.t("search_hint"), color = KageColors.TextDim, fontSize = 13.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (query.isNotBlank()) {
                            val submitted = query
                            query = ""
                            vm.runSearch(submitted)
                        }
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = KageColors.Focus,
                        unfocusedBorderColor = KageColors.Border,
                        focusedTextColor = KageColors.Text,
                        unfocusedTextColor = KageColors.Text,
                        cursorColor = KageColors.Focus
                    ),
                    modifier = Modifier
                        .width(320.dp)
                        .focusRequester(searchFieldRequester)
                )
                TvChip(
                    label = I18n.t("search_btn"),
                    active = true,
                    onClick = {
                        if (query.isNotBlank()) {
                            val submitted = query
                            query = ""
                            vm.runSearch(submitted)
                        }
                    }
                )
            }
        }

        if (vm.errorMsg.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(vm.errorMsg, color = KageColors.Error, fontSize = 13.sp)
        }

        Spacer(Modifier.height(14.dp))

        if (vm.searchEntries.isEmpty()) {
            Text(
                text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                color = KageColors.TextDim,
                fontSize = 14.sp
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = PaddingValues(bottom = 28.dp)
            ) {
                items(vm.searchEntries, key = { it.query.lowercase() }) { entry ->
                    SearchEntryRow(
                        entry = entry,
                        expanded = expandedQueries[entry.query] == true,
                        targetFocusKey = targetFocusKey,
                        restoreFocusRequester = restoreFocusRequester,
                        posterUrl = { client.posterUrl(it, 260) },
                        onExpand = { expandedQueries[entry.query] = true },
                        onDelete = {
                            expandedQueries.remove(entry.query)
                            vm.deleteSearchEntry(entry.query)
                            scope.launch { searchFieldRequester.requestFocusSafely() }
                        },
                        onItemFocused = { itemKey ->
                            vm.searchUiState = vm.searchUiState.copy(focusedId = itemKey)
                        },
                        onItemClick = { item, itemKey ->
                            vm.searchUiState = ScrollFocusState(
                                focusedId = itemKey,
                                scrollIndex = listState.firstVisibleItemIndex,
                                scrollOffset = listState.firstVisibleItemScrollOffset
                            )
                            vm.navigateTo(Screen.Detail(item))
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SearchEntryRow(
    entry: SearchResultEntry,
    expanded: Boolean,
    targetFocusKey: String?,
    restoreFocusRequester: FocusRequester,
    posterUrl: (com.tosuite.kagetv.data.EmbyItem) -> String,
    onExpand: () -> Unit,
    onDelete: () -> Unit,
    onItemFocused: (String) -> Unit,
    onItemClick: (com.tosuite.kagetv.data.EmbyItem, String) -> Unit
) {
    val expandedFirstRequester = remember(entry.query) { FocusRequester() }
    var pendingFocusExpanded by remember(entry.query) { mutableStateOf(false) }
    val visibleItems = if (expanded || entry.items.size <= 10) entry.items else entry.items.take(10)

    LaunchedEffect(expanded, pendingFocusExpanded, entry.items.size) {
        if (expanded && pendingFocusExpanded && entry.items.size > 10) {
            if (expandedFirstRequester.requestFocusSafely()) {
                pendingFocusExpanded = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "“${entry.query}” (${entry.items.size})",
            color = KageColors.Text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold
        )

        LazyRow(
            modifier = Modifier.focusRestorer(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        ) {
            itemsIndexed(visibleItems, key = { _, it -> "${entry.query}:${it.id}" }) { idx, item ->
                val itemKey = "${entry.query}:${item.id}"
                val cardMod = when {
                    idx == 10 -> Modifier.focusRequester(expandedFirstRequester)
                    itemKey == targetFocusKey -> Modifier.focusRequester(restoreFocusRequester)
                    else -> Modifier
                }
                PosterCard(
                    item = item,
                    posterUrl = posterUrl(item),
                    width = 138.dp,
                    onFocused = { onItemFocused(itemKey) },
                    onClick = { onItemClick(item, itemKey) },
                    modifier = cardMod
                )
            }

            if (!expanded && entry.items.size > 10) {
                item(key = "${entry.query}:more") {
                    SearchActionCard(
                        badge = "+${entry.items.size - 10}",
                        label = I18n.tf("search_more", entry.items.size),
                        accentColor = KageColors.Accent,
                        onClick = {
                            pendingFocusExpanded = true
                            onExpand()
                        }
                    )
                }
            }

            item(key = "${entry.query}:delete") {
                SearchActionCard(
                    badge = "✕",
                    label = I18n.t("search_delete"),
                    accentColor = KageColors.Error,
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun SearchActionCard(
    badge: String,
    label: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .width(120.dp)
            .scale(if (focused) 1.04f else 1f)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(if (focused) KageColors.Focus else KageColors.Surface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else KageColors.Border,
                    shape = shape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badge,
                color = if (focused) KageColors.OnFocus else accentColor,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            color = if (focused) KageColors.Focus else KageColors.TextDim,
            fontSize = 13.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

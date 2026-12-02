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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.I18n

@Composable
fun SearchScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    var query by remember { mutableStateOf(vm.searchQuery) }
    val ui = vm.searchUiState
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = ui.scrollIndex,
        initialFirstVisibleItemScrollOffset = ui.scrollOffset
    )
    val restoreFocusRequester = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }
    val targetFocusId = vm.searchResults.firstOrNull { it.id == ui.focusedId }?.id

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
                        onFocused = { vm.searchUiState = vm.searchUiState.copy(focusedId = item.id) },
                        onClick = {
                            vm.searchUiState = ScrollFocusState(
                                focusedId = item.id,
                                scrollIndex = gridState.firstVisibleItemIndex,
                                scrollOffset = gridState.firstVisibleItemScrollOffset
                            )
                            vm.navigateTo(Screen.Detail(item))
                        },
                        modifier = if (item.id == targetFocusId) Modifier.focusRequester(restoreFocusRequester) else Modifier
                    )
                }
            }
        }
    }
}

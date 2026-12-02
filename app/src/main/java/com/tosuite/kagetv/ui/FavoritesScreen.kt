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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.I18n

@Composable
fun FavoritesScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    val ui = vm.favoritesUiState
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = ui.scrollIndex,
        initialFirstVisibleItemScrollOffset = ui.scrollOffset
    )
    val restoreFocusRequester = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }
    val targetFocusId = vm.favoriteItems.firstOrNull { it.id == ui.focusedId }?.id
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
                        onFocused = { vm.favoritesUiState = vm.favoritesUiState.copy(focusedId = item.id) },
                        onClick = {
                            vm.favoritesUiState = ScrollFocusState(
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

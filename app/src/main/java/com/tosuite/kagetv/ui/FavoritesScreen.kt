package com.tosuite.kagetv.ui

import androidx.compose.runtime.Composable
import com.tosuite.kagetv.data.I18n

@Composable
fun FavoritesScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    LocalMediaCollectionView(
        title = "♥ ${I18n.t("tab_favorites")}",
        breadcrumbPrefix = vm.breadcrumbParentSegments(),
        stateKey = "favorites",
        items = vm.favoriteItems,
        loading = vm.loading,
        initialState = vm.favoritesUiState,
        onPersistState = { vm.favoritesUiState = it },
        posterUrl = { client.posterUrl(it, 260) },
        onItemClick = { vm.navigateTo(Screen.Detail(it)) }
    )
}

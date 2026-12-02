package com.tosuite.kagetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef

@Composable
fun FavoritesScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    val getCachedPeople: (EmbyItem) -> List<PersonRef>? = remember(client) {
        { target ->
            val id = if (target.type == "Episode" && target.seriesId.isNotBlank()) target.seriesId else target.id
            client.getCachedItem(id)?.people
        }
    }
    val loadPeople: suspend (EmbyItem) -> List<PersonRef> = remember(client) {
        { target ->
            val id = if (target.type == "Episode" && target.seriesId.isNotBlank()) target.seriesId else target.id
            client.getItem(id).people
        }
    }
    val personAvatarUrl: (String) -> String = remember(client) {
        { pid -> client.personThumbUrl(pid, 160) }
    }
    LocalMediaCollectionView(
        title = "♥ ${I18n.t("tab_favorites")}",
        breadcrumbPrefix = vm.breadcrumbParentSegments(),
        stateKey = "favorites",
        items = vm.favoriteItems,
        loading = vm.loading,
        initialState = vm.favoritesUiState,
        onPersistState = { vm.favoritesUiState = it },
        posterUrl = { client.posterUrl(it, 260) },
        getCachedPeople = getCachedPeople,
        loadPeople = loadPeople,
        personAvatarUrl = personAvatarUrl,
        onItemClick = { vm.navigateTo(Screen.Detail(it)) }
    )
}

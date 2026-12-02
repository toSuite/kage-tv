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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.BuildConfig
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef

@Composable
fun SearchScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    var query by remember { mutableStateOf(vm.searchQuery) }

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
                modifier = Modifier.weight(1f)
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
                        onClick = { vm.navigateTo(Screen.Detail(item)) }
                    )
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(vm: KageViewModel) {
    val client = vm.client ?: return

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
            TvChip(label = I18n.t("btn_refresh"), onClick = { vm.loadFavorites(force = true) })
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
                        onClick = { vm.navigateTo(Screen.Detail(item)) }
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: KageViewModel) {
    val active = vm.cfg.currentServer()?.displayName().orEmpty()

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
                    onClick = { vm.switchServer(srv) }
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
                onClick = { vm.navigateTo(Screen.Login(editIndex = -1)) }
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(horizontal = 36.dp, vertical = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "▸ ${person.name}",
                color = KageColors.Accent,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "(${vm.personWorks.size})",
                color = KageColors.TextDim,
                fontSize = 14.sp
            )
        }
        Spacer(Modifier.height(14.dp))

        if (vm.personWorks.isEmpty()) {
            Text(
                text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                color = KageColors.TextDim,
                fontSize = 14.sp
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                items(vm.personWorks, key = { it.id }) { item ->
                    PosterCard(
                        item = item,
                        posterUrl = client.posterUrl(item, 260),
                        onClick = { vm.navigateTo(Screen.Detail(item)) }
                    )
                }
            }
        }
    }
}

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.BuildConfig
import com.tosuite.kagetv.data.I18n

@Composable
fun HomeScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    val activeServer = vm.cfg.currentServer()?.displayName().orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(KageColors.Bg)
            .padding(horizontal = 36.dp, vertical = 22.dp)
    ) {
        // Top Bar: Brand + Version + Multi-server pills + Search/Favorites/Settings
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("▶ kage", color = KageColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(BuildConfig.VERSION_NAME, color = KageColors.TextDim, fontSize = 13.sp)
                Spacer(Modifier.width(8.dp))
                vm.cfg.servers.forEach { srv ->
                    TvChip(
                        label = srv.displayName(),
                        active = srv.displayName() == activeServer,
                        onClick = {
                            if (srv.displayName() != activeServer) vm.switchServer(srv)
                        }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvChip(label = "🔍 ${I18n.t("tab_search")}", onClick = { vm.navigateTo(Screen.Search) })
                TvChip(label = "♥ ${I18n.t("tab_favorites")}", onClick = { vm.navigateTo(Screen.Favorites) })
                TvChip(label = "⚙ ${I18n.t("tab_settings")}", onClick = { vm.navigateTo(Screen.Settings) })
                TvChip(label = I18n.t("btn_refresh"), onClick = { vm.loadHome(force = true) })
            }
        }

        if (vm.errorMsg.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(vm.errorMsg, color = KageColors.Error, fontSize = 13.sp)
        }

        Spacer(Modifier.height(18.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Row 1: Continue Watching
            item {
                Column {
                    Text(
                        text = I18n.t("sec_resume"),
                        color = KageColors.Text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(10.dp))
                    if (vm.resumeItems.isEmpty()) {
                        Text(
                            text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                            color = KageColors.TextDim,
                            fontSize = 14.sp
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(vm.resumeItems, key = { it.id }) { item ->
                                PosterCard(
                                    item = item,
                                    posterUrl = client.posterUrl(item, 260),
                                    width = 138.dp,
                                    onClick = { vm.navigateTo(Screen.Detail(item)) }
                                )
                            }
                        }
                    }
                }
            }

            // Row 2: Libraries
            item {
                Column {
                    Text(
                        text = I18n.t("sec_libraries"),
                        color = KageColors.Text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(10.dp))
                    if (vm.libraries.isEmpty()) {
                        Text(
                            text = if (vm.loading) I18n.t("loading") else I18n.t("empty"),
                            color = KageColors.TextDim,
                            fontSize = 14.sp
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(vm.libraries, key = { it.id }) { lib ->
                                var focused by remember { mutableStateOf(false) }
                                val shape = RoundedCornerShape(12.dp)
                                Box(
                                    modifier = Modifier
                                        .width(190.dp)
                                        .height(92.dp)
                                        .clip(shape)
                                        .background(if (focused) KageColors.Focus else KageColors.Surface)
                                        .border(if (focused) 2.5.dp else 1.dp, if (focused) KageColors.Focus else KageColors.Border, shape)
                                        .onFocusChanged { focused = it.isFocused }
                                        .clickable { vm.navigateTo(Screen.Library(lib)) }
                                        .padding(16.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Text(
                                        text = lib.name,
                                        color = if (focused) KageColors.OnFocus else KageColors.Text,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

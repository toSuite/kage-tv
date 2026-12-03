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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tosuite.kagetv.BuildConfig
import com.tosuite.kagetv.data.I18n

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(vm: KageViewModel) {
    val client = vm.client ?: return
    val activeServer = vm.cfg.currentServer()?.displayName().orEmpty()
    val ui = vm.homeUiState
    val resumeRowState = rememberLazyListState(
        initialFirstVisibleItemIndex = ui.resumeScrollIndex,
        initialFirstVisibleItemScrollOffset = ui.resumeScrollOffset
    )
    val libRowState = rememberLazyListState(
        initialFirstVisibleItemIndex = ui.libScrollIndex,
        initialFirstVisibleItemScrollOffset = ui.libScrollOffset
    )
    val restoreFocusRequester = remember { FocusRequester() }
    var focusRestored by remember { mutableStateOf(false) }
    val ambientUrlState = remember { mutableStateOf<String?>(null) }

    val savedKeyValid = when {
        ui.lastFocusKey in listOf("server_switcher", "tab:search", "tab:favorites", "tab:settings") -> true
        ui.lastFocusKey.startsWith("resume:") ->
            vm.resumeItems.any { "resume:${it.id}" == ui.lastFocusKey }
        ui.lastFocusKey.startsWith("lib:") ->
            vm.libraries.any { "lib:${it.id}" == ui.lastFocusKey }
        else -> false
    }
    val targetFocusKey = when {
        savedKeyValid -> ui.lastFocusKey
        vm.resumeItems.isNotEmpty() -> "resume:${vm.resumeItems.first().id}"
        vm.libraries.isNotEmpty() -> "lib:${vm.libraries.first().id}"
        vm.cfg.servers.isNotEmpty() -> "server_switcher"
        else -> "tab:search"
    }

    LaunchedEffect(targetFocusKey, vm.resumeItems.size, vm.libraries.size) {
        if (!focusRestored) {
            if (restoreFocusRequester.requestFocusSafely()) {
                focusRestored = true
            }
        }
    }

    fun saveHomeState(focusKey: String) {
        vm.homeUiState = HomeUiState(
            lastFocusKey = focusKey,
            resumeScrollIndex = resumeRowState.firstVisibleItemIndex,
            resumeScrollOffset = resumeRowState.firstVisibleItemScrollOffset,
            libScrollIndex = libRowState.firstVisibleItemIndex,
            libScrollOffset = libRowState.firstVisibleItemScrollOffset
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    HomeAmbientBackground(ambientUrlState = ambientUrlState)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 36.dp, vertical = 22.dp)
    ) {
        // Top Bar: Brand + short version + Multi-server pills + Search/Favorites/Settings
        val shortVer = BuildConfig.VERSION_NAME.let { v ->
            if (v.startsWith("dev-") && v.length > 11) v.take(11) else v
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRestorer()
                .onFocusChanged { if (it.hasFocus) ambientUrlState.value = null },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("▶ kage", color = KageColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(shortVer, color = KageColors.TextDim, fontSize = 12.sp)
            }

            Spacer(Modifier.width(18.dp))

            val servers = vm.cfg.servers
            val shownIdx = (vm.pendingServerIdx ?: vm.activeServerIndex()).coerceIn(0, (servers.size - 1).coerceAtLeast(0))
            val shownSrv = servers.getOrNull(shownIdx)
            val isPendingSwitch = vm.pendingServerIdx != null
            val serverChipLabel = if (shownSrv != null) {
                val countSuffix = if (!isPendingSwitch && vm.activeServerTotalCount != null) {
                    " (${String.format("%,d", vm.activeServerTotalCount)})"
                } else ""
                val pendingSuffix = if (isPendingSwitch) " …" else ""
                "[${shownIdx + 1}/${servers.size}] ${shownSrv.displayName()}$countSuffix$pendingSuffix"
            } else {
                activeServer
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (serverChipLabel.isNotBlank()) {
                    TvChip(
                        label = serverChipLabel,
                        active = true,
                        marquee = true,
                        onClick = {
                            saveHomeState("server_switcher")
                            vm.cycleHomeServer()
                        },
                        modifier = if (targetFocusKey == "server_switcher") Modifier.focusRequester(restoreFocusRequester) else Modifier
                    )
                }
            }

            Spacer(Modifier.width(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvChip(
                    label = "🔍 ${I18n.t("tab_search")}",
                    onClick = {
                        saveHomeState("tab:search")
                        vm.navigateTo(Screen.Search)
                    },
                    modifier = if (targetFocusKey == "tab:search") Modifier.focusRequester(restoreFocusRequester) else Modifier
                )
                TvChip(
                    label = "♥ ${I18n.t("tab_favorites")}",
                    onClick = {
                        saveHomeState("tab:favorites")
                        vm.navigateTo(Screen.Favorites)
                    },
                    modifier = if (targetFocusKey == "tab:favorites") Modifier.focusRequester(restoreFocusRequester) else Modifier
                )
                TvChip(
                    label = "⚙ ${I18n.t("tab_settings")}",
                    onClick = {
                        saveHomeState("tab:settings")
                        vm.navigateTo(Screen.Settings)
                    },
                    modifier = if (targetFocusKey == "tab:settings") Modifier.focusRequester(restoreFocusRequester) else Modifier
                )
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
                        LazyRow(
                            state = resumeRowState,
                            modifier = Modifier.focusRestorer(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            items(vm.resumeItems, key = { it.id }) { item ->
                                val itemKey = "resume:${item.id}"
                                val pUrl = client.posterUrl(item, 260)
                                PosterCard(
                                    item = item,
                                    posterUrl = pUrl,
                                    width = 138.dp,
                                    onFocused = { ambientUrlState.value = pUrl },
                                    onClick = {
                                        saveHomeState(itemKey)
                                        vm.navigateTo(Screen.Detail(item))
                                    },
                                    modifier = if (targetFocusKey == itemKey) Modifier.focusRequester(restoreFocusRequester) else Modifier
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
                        LazyRow(
                            state = libRowState,
                            modifier = Modifier.focusRestorer(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            items(vm.libraries, key = { it.id }) { lib ->
                                val libKey = "lib:${lib.id}"
                                var focused by remember { mutableStateOf(false) }
                                val shape = RoundedCornerShape(12.dp)
                                Box(
                                    modifier = (if (targetFocusKey == libKey) Modifier.focusRequester(restoreFocusRequester) else Modifier)
                                        .width(204.dp)
                                        .height(114.dp)
                                        .graphicsLayer {
                                            val s = if (focused) 1.04f else 1f
                                            scaleX = s
                                            scaleY = s
                                        }
                                        .clip(shape)
                                        .background(KageColors.Surface)
                                        .border(
                                            width = if (focused) 2.5.dp else 1.dp,
                                            color = if (focused) KageColors.Focus else KageColors.Border,
                                            shape = shape
                                        )
                                        .onFocusChanged {
                                            focused = it.isFocused
                                            if (it.isFocused) {
                                                ambientUrlState.value = client.libraryThumbUrl(lib, 360)
                                            }
                                        }
                                        .clickable {
                                            saveHomeState(libKey)
                                            vm.navigateTo(Screen.Library(lib))
                                        }
                                ) {
                                    AsyncImage(
                                        model = client.libraryThumbUrl(lib, 360),
                                        contentDescription = lib.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color(0x221A1B26),
                                                        Color(0xDD1A1B26)
                                                    )
                                                )
                                            )
                                    )
                                    Text(
                                        text = lib.name,
                                        color = if (focused) KageColors.Focus else Color.White,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(horizontal = 14.dp, vertical = 10.dp)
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
}

@Composable
private fun HomeAmbientBackground(ambientUrlState: State<String?>) {
    AmbientColorBackground(
        posterUrl = ambientUrlState.value,
        debounceMs = 220L,
        intensity = 0.95f
    )
}

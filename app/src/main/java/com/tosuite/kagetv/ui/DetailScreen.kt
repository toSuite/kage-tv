package com.tosuite.kagetv.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(vm: KageViewModel, fallbackItem: EmbyItem) {
    val client = vm.client ?: return
    val item = vm.detailItem ?: fallbackItem
    val playFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var primaryActionFocused by remember(item.id) { mutableStateOf(false) }

    LaunchedEffect(item.id) {
        listState.scrollToItem(0, 0)
        runCatching { playFocusRequester.requestFocus() }
    }

    LaunchedEffect(primaryActionFocused) {
        if (primaryActionFocused && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
            listState.animateScrollToItem(0, 0)
        }
    }

    val bringIntoViewSpec = remember(primaryActionFocused) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                // Keep header pinned when moving focus horizontally between Play and Favorite
                if (primaryActionFocused) return 0f
                val margin = 48f
                val trailingEdge = offset + size
                return when {
                    offset < margin -> offset - margin
                    trailingEdge > containerSize - margin -> trailingEdge - (containerSize - margin)
                    else -> 0f
                }
            }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(KageColors.Bg),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 22.dp, bottom = 32.dp)
        ) {
        // Top Detail Header: Left Poster + Right Controls & Overview
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { primaryActionFocused = it.hasFocus },
                horizontalArrangement = Arrangement.spacedBy(26.dp),
                verticalAlignment = Alignment.Top
            ) {
                AsyncImage(
                    model = client.posterUrl(item, 420),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(190.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(KageColors.Surface)
                        .border(1.dp, KageColors.Border, RoundedCornerShape(12.dp))
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = item.displayTitle(),
                        color = KageColors.Text,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val y = item.year()
                        if (y > 0) Text(y.toString(), color = KageColors.TextDim, fontSize = 14.sp)
                        val r = item.ratingText()
                        if (r.isNotBlank()) Text(r, color = KageColors.Rating, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        val mins = item.durationMinutes()
                        if (mins > 0) Text("${mins}m", color = KageColors.TextDim, fontSize = 14.sp)
                        if (item.genres.isNotEmpty()) {
                            Text(item.genres.take(4).joinToString(" · "), color = KageColors.TextDim, fontSize = 14.sp)
                        }
                    }

                    if (item.overview.isNotBlank()) {
                        Text(
                            text = item.overview,
                            color = KageColors.Text,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            maxLines = if (primaryActionFocused) 10 else 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.animateContentSize()
                        )
                    }

                    Spacer(Modifier.height(4.dp))

                    // Row 1: Play + Favorite + Source (marquee when long)
                    val playback = vm.detailPlayback
                    val activeSrc = if (!item.isContainer() && playback != null && playback.mediaSources.isNotEmpty()) {
                        playback.mediaSources.getOrElse(vm.detailSourceIdx) { playback.mediaSources.first() }
                    } else null

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!item.isContainer()) {
                            val playLabel = if (item.progressFraction() > 0.02f) I18n.t("btn_resume") else I18n.t("btn_play")
                            TvChip(
                                label = playLabel,
                                active = true,
                                onClick = { vm.startPlayback(item, useSelectedTracks = true) },
                                modifier = Modifier.focusRequester(playFocusRequester)
                            )
                        } else if (vm.detailEpisodes.isNotEmpty()) {
                            val firstEp = vm.detailEpisodes.firstOrNull { !it.userData.played } ?: vm.detailEpisodes.first()
                            TvChip(
                                label = "${I18n.t("btn_play")} (${firstEp.shortTitle()})",
                                active = true,
                                onClick = { vm.startPlayback(firstEp, useSelectedTracks = false) },
                                modifier = Modifier.focusRequester(playFocusRequester)
                            )
                        }

                        TvChip(
                            label = if (item.userData.isFavorite) I18n.t("btn_fav_on") else I18n.t("btn_fav_off"),
                            onClick = { vm.toggleFavorite(item) }
                        )

                        if (activeSrc != null && playback != null) {
                            TvChip(
                                label = "${I18n.t("lbl_source")}: ${activeSrc.displayLabel()}",
                                marquee = true,
                                onClick = {
                                    vm.detailSourceIdx = (vm.detailSourceIdx + 1) % playback.mediaSources.size
                                    vm.detailAudioIdx = 0
                                    vm.detailSubIdx = 0
                                },
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }

                    // Row 2: Audio + Subtitle (auto-fit width, marquee if combined width exceeds row)
                    if (activeSrc != null) {
                        val audios = activeSrc.audioStreams()
                        val subs = activeSrc.subtitleStreams()

                        val audioLabel = if (vm.detailAudioIdx == 0 || vm.detailAudioIdx > audios.size) {
                            I18n.t("default_track")
                        } else {
                            audios[vm.detailAudioIdx - 1].label(I18n.t("tag_external"))
                        }
                        val subLabel = when {
                            vm.detailSubIdx == 0 -> I18n.t("default_track")
                            vm.detailSubIdx == 1 -> I18n.t("sub_off")
                            vm.detailSubIdx - 2 in subs.indices -> subs[vm.detailSubIdx - 2].label(I18n.t("tag_external"))
                            else -> I18n.t("default_track")
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvChip(
                                label = "${I18n.t("lbl_audio")}: $audioLabel",
                                marquee = true,
                                onClick = {
                                    vm.detailAudioIdx = (vm.detailAudioIdx + 1) % (audios.size + 1)
                                },
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            TvChip(
                                label = "${I18n.t("lbl_subtitle")}: $subLabel",
                                marquee = true,
                                onClick = {
                                    vm.detailSubIdx = (vm.detailSubIdx + 1) % (subs.size + 2)
                                },
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }

                    if (vm.errorMsg.isNotBlank()) {
                        Text(vm.errorMsg, color = KageColors.Error, fontSize = 13.sp)
                    }
                }
            }
        }

        // Seasons & Episodes (for Series)
        if (item.type == "Series" && vm.detailSeasons.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (vm.detailSeasons.size > 1) {
                        Text(I18n.t("sec_seasons"), color = KageColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(vm.detailSeasons, key = { _, s -> s.id }) { idx, season ->
                                TvChip(
                                    label = season.name,
                                    active = idx == vm.detailSelectedSeasonIdx,
                                    onClick = { vm.selectSeason(item.id, idx) }
                                )
                            }
                        }
                    }
                    Text(I18n.t("sec_episodes"), color = KageColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            items(vm.detailEpisodes, key = { it.id }) { ep ->
                CompactItemRow(
                    item = ep,
                    onClick = { vm.startPlayback(ep, useSelectedTracks = false) }
                )
            }
        }

        // More Like This
        if (vm.detailSimilar.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(I18n.t("sec_similar"), color = KageColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(vm.detailSimilar, key = { it.id }) { sim ->
                            PosterCard(
                                item = sim,
                                posterUrl = client.posterUrl(sim, 260),
                                width = 126.dp,
                                onClick = { vm.navigateTo(Screen.Detail(sim)) }
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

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
import com.tosuite.kagetv.data.TICKS_PER_SECOND

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailScreen(vm: KageViewModel, fallbackItem: EmbyItem) {
    val client = vm.client ?: return
    val item = vm.detailItem ?: fallbackItem
    val isSeries = item.type == "Series"
    val playableTarget = when {
        isSeries -> vm.detailActiveEpisode
        !item.isContainer() -> item
        else -> null
    }
    val playFocusRequester = remember { FocusRequester() }
    val expandedFirstPersonRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var initialPlayFocused by remember(fallbackItem.id) { mutableStateOf(false) }
    var headerFocused by remember(item.id) { mutableStateOf(false) }
    var episodesSectionFocused by remember(item.id) { mutableStateOf(false) }
    var castSectionFocused by remember(item.id) { mutableStateOf(false) }
    var showAllCast by remember(item.id) { mutableStateOf(false) }
    var pendingFocusExpandedCast by remember(item.id) { mutableStateOf(false) }
    val keepTopPinned = (headerFocused || episodesSectionFocused) && !pendingFocusExpandedCast

    LaunchedEffect(item.id, playableTarget?.id) {
        if (!initialPlayFocused && playableTarget != null) {
            listState.scrollToItem(0, 0)
            if (playFocusRequester.requestFocusSafely()) {
                initialPlayFocused = true
            }
        }
    }

    LaunchedEffect(keepTopPinned) {
        if (keepTopPinned && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
            listState.animateScrollToItem(0, 0)
        }
    }

    LaunchedEffect(castSectionFocused) {
        if (castSectionFocused) {
            val lastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
            listState.animateScrollToItem(index = lastIdx, scrollOffset = 10_000)
        }
    }

    val horizontalBringIntoViewSpec = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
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

    val bringIntoViewSpec = remember(keepTopPinned, castSectionFocused) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                // Vertical viewport is pinned to top for Header/Episodes and to bottom for Cast & Crew
                if (keepTopPinned || castSectionFocused) return 0f
                return horizontalBringIntoViewSpec.calculateScrollDistance(offset, size, containerSize)
            }
        }
    }

    val allPeople = remember(item.id, item.people) {
        val directors = item.people.filter { it.type.equals("Director", ignoreCase = true) && it.id.isNotBlank() }
        val others = item.people.filter { !it.type.equals("Director", ignoreCase = true) && it.id.isNotBlank() }
        (directors + others).distinctBy { it.id }
    }

    LaunchedEffect(showAllCast, pendingFocusExpandedCast, allPeople.size) {
        if (showAllCast && pendingFocusExpandedCast && allPeople.size > 6) {
            if (expandedFirstPersonRequester.requestFocusSafely()) {
                pendingFocusExpandedCast = false
            }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(KageColors.Bg),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 20.dp, bottom = 32.dp)
        ) {
            // Top Detail Header: Left Poster + Right Controls & Overview
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { headerFocused = it.hasFocus },
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    AsyncImage(
                        model = client.posterUrl(item, 420),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(if (isSeries) 156.dp else 190.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(KageColors.Surface)
                            .border(1.dp, KageColors.Border, RoundedCornerShape(12.dp))
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Title on the left, compact metadata right-aligned on the same row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                text = item.displayTitle(),
                                color = KageColors.Text,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val r = item.ratingText()
                                if (r.isNotBlank()) {
                                    Text(r, color = KageColors.Rating, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                val metaParts = buildList {
                                    val y = item.year()
                                    if (y > 0 && item.type != "Movie") add(y.toString())
                                    val mins = (playableTarget ?: item).durationMinutes()
                                    if (mins > 0) add("${mins}m")
                                    if (item.genres.isNotEmpty()) add(item.genres.take(3).joinToString(" · "))
                                }
                                if (metaParts.isNotEmpty()) {
                                    Text(
                                        text = metaParts.joinToString("  "),
                                        color = KageColors.TextDim,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        val displayOverview = if (isSeries && playableTarget != null && playableTarget.overview.isNotBlank() && episodesSectionFocused) {
                            playableTarget.overview
                        } else {
                            item.overview
                        }
                        if (displayOverview.isNotBlank()) {
                            Text(
                                text = displayOverview,
                                color = KageColors.Text,
                                fontSize = 14.sp,
                                lineHeight = 19.sp,
                                maxLines = if (isSeries) (if (headerFocused) 5 else 3) else (if (headerFocused) 10 else 4),
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.animateContentSize()
                            )
                        }

                        Spacer(Modifier.height(2.dp))

                        // Row 1: Play + Favorite (icon-only) + Source (marquee when long)
                        val playback = vm.detailPlayback
                        val activeSrc = if (playableTarget != null && playback != null && playback.mediaSources.isNotEmpty()) {
                            playback.mediaSources.getOrElse(vm.detailSourceIdx) { playback.mediaSources.first() }
                        } else null

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (playableTarget != null) {
                                val posSec = playableTarget.userData.playbackPositionTicks / TICKS_PER_SECOND
                                val playLabel = if (isSeries) {
                                    val epCode = if (playableTarget.parentIndexNumber > 0 || playableTarget.indexNumber > 0) {
                                        String.format("S%02dE%02d", playableTarget.parentIndexNumber, playableTarget.indexNumber)
                                    } else playableTarget.shortTitle()
                                    if (posSec >= 5L) {
                                        String.format("▶ %s %d:%02d", epCode, posSec / 3600L, (posSec % 3600L) / 60L)
                                    } else {
                                        "▶ $epCode"
                                    }
                                } else {
                                    if (posSec >= 5L) {
                                        String.format("▶ %d:%02d", posSec / 3600L, (posSec % 3600L) / 60L)
                                    } else {
                                        I18n.t("btn_play")
                                    }
                                }
                                TvChip(
                                    label = playLabel,
                                    active = true,
                                    onClick = { vm.startPlayback(playableTarget, useSelectedTracks = true) },
                                    modifier = Modifier.focusRequester(playFocusRequester)
                                )
                            }

                            TvChip(
                                label = if (item.userData.isFavorite) "♥" else "♡",
                                onClick = { vm.toggleFavorite(item) }
                            )

                            if (activeSrc != null && playback != null) {
                                val srcCount = playback.mediaSources.size
                                val srcPos = (vm.detailSourceIdx.coerceIn(0, (srcCount - 1).coerceAtLeast(0))) + 1
                                TvChip(
                                    label = "${I18n.t("lbl_source")} $srcPos/$srcCount: ${activeSrc.displayLabel()}",
                                    marquee = true,
                                    onClick = {
                                        val nextIdx = (vm.detailSourceIdx + 1) % srcCount
                                        vm.detailSourceIdx = nextIdx
                                        vm.syncDefaultTracks(playback.mediaSources[nextIdx])
                                    },
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                        }

                        // Row 2: Audio + Subtitle (concrete selection + index/total count, marquee on overflow)
                        if (activeSrc != null) {
                            val audios = activeSrc.audioStreams()
                            val subs = activeSrc.subtitleStreams()

                            val audioChipText = if (audios.isEmpty()) {
                                "${I18n.t("lbl_audio")} 0/0: ${I18n.t("none_track")}"
                            } else {
                                val idx = vm.detailAudioIdx.coerceIn(0, audios.lastIndex)
                                "${I18n.t("lbl_audio")} ${idx + 1}/${audios.size}: ${audios[idx].label(I18n.t("tag_external"))}"
                            }

                            val subChipText = when {
                                subs.isEmpty() -> "${I18n.t("lbl_subtitle")} 0/0: ${I18n.t("sub_off")}"
                                vm.detailSubIdx in subs.indices ->
                                    "${I18n.t("lbl_subtitle")} ${vm.detailSubIdx + 1}/${subs.size}: ${subs[vm.detailSubIdx].label(I18n.t("tag_external"))}"
                                else -> "${I18n.t("lbl_subtitle")} 0/${subs.size}: ${I18n.t("sub_off")}"
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TvChip(
                                    label = audioChipText,
                                    marquee = true,
                                    onClick = {
                                        if (audios.isNotEmpty()) {
                                            vm.detailAudioIdx = (vm.detailAudioIdx + 1) % audios.size
                                        }
                                    },
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                TvChip(
                                    label = subChipText,
                                    marquee = true,
                                    onClick = {
                                        if (subs.isNotEmpty()) {
                                            vm.detailSubIdx = (vm.detailSubIdx + 1) % (subs.size + 1)
                                        }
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

            // Horizontal Seasons + 16:9 Episodes Strip (for Series — 1-2 ↑ clicks back to tracks/play!)
            if (isSeries && (vm.detailSeasons.isNotEmpty() || vm.detailEpisodes.isNotEmpty())) {
                item {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { episodesSectionFocused = it.hasFocus },
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (vm.detailSeasons.size > 1) {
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

                            if (vm.detailEpisodes.isNotEmpty()) {
                                val epRowState = rememberLazyListState()
                                LaunchedEffect(vm.detailEpisodes, vm.detailSelectedSeasonIdx) {
                                    val activeId = vm.detailActiveEpisode?.id
                                    val idx = vm.detailEpisodes.indexOfFirst { it.id == activeId }
                                    if (idx > 0) {
                                        epRowState.scrollToItem(idx)
                                    }
                                }
                                LazyRow(
                                    state = epRowState,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    items(vm.detailEpisodes, key = { it.id }) { ep ->
                                        EpisodeCard(
                                            episode = ep,
                                            thumbUrl = client.episodeThumbUrl(ep, 320),
                                            active = vm.detailActiveEpisode?.id == ep.id,
                                            onFocused = { vm.selectActiveEpisode(ep) },
                                            onClick = {
                                                vm.selectActiveEpisode(ep)
                                                vm.startPlayback(ep, useSelectedTracks = true)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Cast & Crew (default 6 avatars + "All (N)" expand card)
            if (allPeople.isNotEmpty()) {
                item {
                    val visiblePeople = if (showAllCast || allPeople.size <= 6) allPeople else allPeople.take(6)
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { castSectionFocused = it.hasFocus },
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(I18n.t("sec_cast"), color = KageColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                itemsIndexed(visiblePeople, key = { _, p -> p.id }) { idx, person ->
                                    val cardMod = if (idx == 6) {
                                        Modifier.focusRequester(expandedFirstPersonRequester)
                                    } else {
                                        Modifier
                                    }
                                    PersonCard(
                                        person = person,
                                        avatarUrl = client.personThumbUrl(person.id, 160),
                                        onClick = { vm.navigateTo(Screen.PersonWorks(person)) },
                                        modifier = cardMod
                                    )
                                }
                                if (!showAllCast && allPeople.size > 6) {
                                    item(key = "more_cast") {
                                        MorePeopleCard(
                                            totalCount = allPeople.size,
                                            onClick = {
                                                pendingFocusExpandedCast = true
                                                showAllCast = true
                                            }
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

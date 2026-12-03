package com.tosuite.kagetv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tosuite.kagetv.data.AiFollowUpTurn
import com.tosuite.kagetv.data.AiReviewResult
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.TICKS_PER_SECOND
import com.tosuite.kagetv.data.defaultAudioIndex
import com.tosuite.kagetv.data.defaultSubtitleIndex
import com.tosuite.kagetv.data.formatAudioChipLabel
import com.tosuite.kagetv.data.formatResumeTime
import com.tosuite.kagetv.data.formatSourceChipLabel
import com.tosuite.kagetv.data.formatSubtitleChipLabel
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun DetailScreen(vm: KageViewModel, fallbackItem: EmbyItem) {
    val client = vm.client ?: return
    val item = vm.detailItem ?: fallbackItem
    val isSeries = item.type == "Series"
    val isCollection = item.isContainer() && !isSeries
    val playableTarget = when {
        isSeries -> vm.detailActiveEpisode
        !item.isContainer() -> item
        else -> null
    }
    val scope = rememberCoroutineScope()
    val playFocusRequester = remember { FocusRequester() }
    val aiReviewFocusRequester = remember { FocusRequester() }
    val sourceChipRequester = remember { FocusRequester() }
    val audioChipRequester = remember { FocusRequester() }
    val subChipRequester = remember { FocusRequester() }
    val collectionFocusRequester = remember { FocusRequester() }
    val expandedFirstPersonRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    var initialPlayFocused by remember(fallbackItem.id) { mutableStateOf(false) }
    var trackPickerOpenCol by remember(item.id) { mutableStateOf<Int?>(null) }
    var draftSrcIdx by remember(item.id) { mutableIntStateOf(0) }
    var draftAudioIdx by remember(item.id) { mutableIntStateOf(0) }
    var draftSubIdx by remember(item.id) { mutableIntStateOf(0) }
    var headerFocused by remember(item.id) { mutableStateOf(false) }
    var episodesSectionFocused by remember(item.id) { mutableStateOf(false) }
    var castSectionFocused by remember(item.id) { mutableStateOf(false) }
    var showAllCast by remember(item.id) { mutableStateOf(false) }
    var pendingFocusExpandedCast by remember(item.id) { mutableStateOf(false) }
    val keepTopPinned = (headerFocused || episodesSectionFocused) && !pendingFocusExpandedCast

    LaunchedEffect(item.id, playableTarget?.id, vm.detailCollectionItems.size) {
        if (!initialPlayFocused) {
            when {
                playableTarget != null -> {
                    listState.scrollToItem(0, 0)
                    if (playFocusRequester.requestFocusSafely()) {
                        initialPlayFocused = true
                    }
                }
                vm.detailCollectionItems.isNotEmpty() -> {
                    listState.scrollToItem(0, 0)
                    if (collectionFocusRequester.requestFocusSafely()) {
                        initialPlayFocused = true
                    }
                }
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

    Box(modifier = Modifier.fillMaxSize()) {
    AmbientColorBackground(
        posterUrl = client.posterUrl(item, 260),
        debounceMs = 0L,
        intensity = 1.15f
    )
    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoViewSpec) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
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
                            .width(if (isCollection) 112.dp else 190.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(KageColors.Surface)
                            .border(1.dp, KageColors.Border, RoundedCornerShape(12.dp))
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Compact parent breadcrumb trail directly above title (zero extra full-screen bar)
                        BreadcrumbPrefixRow(segments = vm.breadcrumbParentSegments())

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
                                maxLines = when {
                                    isCollection -> 4
                                    isSeries -> 6
                                    else -> 10
                                },
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.height(2.dp))

                        // Row 1 (Actions): Play/Resume + Favorite + AI Review
                        val playback = vm.detailPlayback
                        val activeSrc = if (playableTarget != null && playback != null && playback.mediaSources.isNotEmpty()) {
                            playback.mediaSources.getOrElse(vm.detailSourceIdx) { playback.mediaSources.first() }
                        } else null

                        fun openTrackPicker(colIdx: Int) {
                            draftSrcIdx = vm.detailSourceIdx
                            draftAudioIdx = vm.detailAudioIdx
                            draftSubIdx = vm.detailSubIdx
                            trackPickerOpenCol = colIdx
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRestorer(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (playableTarget != null) {
                                val posSec = playableTarget.userData.playbackPositionTicks / TICKS_PER_SECOND
                                val epCode = if (isSeries) {
                                    if (playableTarget.parentIndexNumber > 0 || playableTarget.indexNumber > 0) {
                                        String.format("S%02dE%02d", playableTarget.parentIndexNumber, playableTarget.indexNumber)
                                    } else playableTarget.shortTitle()
                                } else ""

                                if (posSec >= 5L) {
                                    val timeText = formatResumeTime(posSec)
                                    val resumeLabel = if (epCode.isNotBlank()) "$epCode $timeText" else timeText
                                    SplitResumePillButton(
                                        resumeLabel = resumeLabel,
                                        resumeFocusRequester = playFocusRequester,
                                        onResume = {
                                            vm.startPlayback(playableTarget, useSelectedTracks = true, startFromBeginning = false)
                                        },
                                        onPlayFromStart = {
                                            vm.startPlayback(playableTarget, useSelectedTracks = true, startFromBeginning = true)
                                        }
                                    )
                                } else {
                                    val playLabel = if (epCode.isNotBlank()) "▶ $epCode" else I18n.t("btn_play")
                                    TvChip(
                                        label = playLabel,
                                        active = true,
                                        onClick = { vm.startPlayback(playableTarget, useSelectedTracks = true) },
                                        modifier = Modifier.focusRequester(playFocusRequester)
                                    )
                                }
                            }

                            TvChip(
                                label = if (item.userData.isFavorite) "♥" else "♡",
                                onClick = { vm.toggleFavorite(item) }
                            )

                            if (vm.cfg.geminiApiKey.isNotBlank()) {
                                TvChip(
                                    label = I18n.t("ai_review_btn"),
                                    onClick = { vm.openAiReview(item, forceRefresh = false) },
                                    modifier = Modifier.focusRequester(aiReviewFocusRequester)
                                )
                            }
                        }

                        // Row 2 (Unified 3-Column Option Group): Source + Audio + Subtitle
                        if (activeSrc != null && playback != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRestorer(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TvChip(
                                    label = "${formatSourceChipLabel(playback.mediaSources, vm.detailSourceIdx)} ▾",
                                    marquee = true,
                                    onClick = { openTrackPicker(0) },
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .focusRequester(sourceChipRequester)
                                )
                                TvChip(
                                    label = "${formatAudioChipLabel(activeSrc, vm.detailAudioIdx)} ▾",
                                    marquee = true,
                                    onClick = { openTrackPicker(1) },
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .focusRequester(audioChipRequester)
                                )
                                TvChip(
                                    label = "${formatSubtitleChipLabel(activeSrc, vm.detailSubIdx)} ▾",
                                    marquee = true,
                                    onClick = { openTrackPicker(2) },
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .focusRequester(subChipRequester)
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
                                LazyRow(
                                    modifier = Modifier.focusRestorer(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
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
                                    modifier = Modifier.focusRestorer(),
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

            // BoxSet / Collection child items horizontal strip
            if (vm.detailCollectionItems.isNotEmpty()) {
                item {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { episodesSectionFocused = it.hasFocus },
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${I18n.t("sec_collection")} (${vm.detailCollectionItems.size})",
                                color = KageColors.Text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            LazyRow(
                                modifier = Modifier.focusRestorer(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                itemsIndexed(vm.detailCollectionItems, key = { _, it -> it.id }) { idx, child ->
                                    PosterCard(
                                        item = child,
                                        posterUrl = client.posterUrl(child, 260),
                                        width = 138.dp,
                                        onClick = { vm.navigateTo(Screen.Detail(child)) },
                                        modifier = if (idx == 0) Modifier.focusRequester(collectionFocusRequester) else Modifier
                                    )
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
                                modifier = Modifier.focusRestorer(),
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

    if (vm.detailAiReviewOpen) {
        BackHandler(enabled = true) {
            vm.closeAiReview()
            scope.launch { aiReviewFocusRequester.requestFocusSafely() }
        }
        AiReviewOverlay(
            itemTitle = item.displayTitle(),
            loading = vm.detailAiReviewLoading,
            review = vm.detailAiReview,
            followUps = vm.detailAiFollowUps,
            followUpLoading = vm.detailAiFollowUpLoading,
            errorMsg = vm.detailAiReviewError,
            onAskFollowUp = { q -> vm.askAiFollowUp(item, q) },
            onRefresh = { vm.openAiReview(item, forceRefresh = true) },
            onClose = {
                vm.closeAiReview()
                scope.launch { aiReviewFocusRequester.requestFocusSafely() }
            }
        )
    }

    val openTrackCol = trackPickerOpenCol
    val sources = vm.detailPlayback?.mediaSources.orEmpty()
    if (openTrackCol != null && sources.isNotEmpty()) {
        fun closeTrackPicker(returnCol: Int) {
            trackPickerOpenCol = null
            scope.launch {
                val req = when (returnCol) {
                    1 -> audioChipRequester
                    2 -> subChipRequester
                    else -> sourceChipRequester
                }
                req.requestFocusSafely()
            }
        }
        MultiColumnPickerOverlay(
            columns = buildTrackPickerColumns(sources, draftSrcIdx, draftAudioIdx, draftSubIdx),
            initialColumn = openTrackCol,
            alignment = Alignment.Center,
            outerPadding = PaddingValues(32.dp),
            onDraftChange = { colIdx, optIdx ->
                when (colIdx) {
                    0 -> {
                        val safeSrc = optIdx.coerceIn(0, sources.lastIndex)
                        draftSrcIdx = safeSrc
                        draftAudioIdx = defaultAudioIndex(sources[safeSrc])
                        draftSubIdx = defaultSubtitleIndex(sources[safeSrc])
                    }
                    1 -> draftAudioIdx = optIdx
                    2 -> draftSubIdx = optIdx
                }
            },
            onCommit = {
                vm.applyDetailTrackSelection(draftSrcIdx, draftAudioIdx, draftSubIdx)
                closeTrackPicker(openTrackCol)
            },
            onDismiss = { closeTrackPicker(openTrackCol) }
        )
    }
    }
}

@Composable
private fun AiReviewOverlay(
    itemTitle: String,
    loading: Boolean,
    review: AiReviewResult?,
    followUps: List<AiFollowUpTurn>,
    followUpLoading: Boolean,
    errorMsg: String,
    onAskFollowUp: (String) -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit
) {
    val closeFocusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val overlayScope = rememberCoroutineScope()
    var question by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        closeFocusRequester.requestFocusSafely()
    }

    LaunchedEffect(followUps.size, followUpLoading) {
        if (followUps.isNotEmpty() || followUpLoading) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    fun submitQuestion() {
        val clean = question.trim()
        if (clean.isNotBlank() && !loading && !followUpLoading) {
            question = ""
            onAskFollowUp(clean)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xB8000000))
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        overlayScope.launch {
                            scrollState.animateScrollTo((scrollState.value - 140).coerceAtLeast(0))
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        overlayScope.launch {
                            scrollState.animateScrollTo((scrollState.value + 140).coerceAtMost(scrollState.maxValue))
                        }
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 600.dp, max = 780.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(KageColors.Surface)
                .border(1.5.dp, KageColors.Border, RoundedCornerShape(16.dp))
                .padding(horizontal = 26.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${I18n.t("ai_review_title")} · $itemTitle",
                    color = KageColors.Accent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (review != null && !loading) {
                    val badge = if (review.fromCache) I18n.t("ai_review_cached") else I18n.t("ai_review_live")
                    val scrollHint = if (scrollState.maxValue > 0) "↑↓ · " else ""
                    Text(
                        text = "$scrollHint$badge",
                        color = KageColors.TextDim,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 360.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    loading -> {
                        Text(
                            text = I18n.t("ai_review_loading"),
                            color = KageColors.TextDim,
                            fontSize = 15.sp
                        )
                    }
                    review != null -> {
                        val lines = review.text.lines().map { it.trim() }.filter { it.isNotBlank() }
                        lines.forEach { line ->
                            val isRatingLine = line.contains('★')
                            if (isRatingLine) {
                                Spacer(Modifier.height(2.dp))
                            }
                            Text(
                                text = line,
                                color = if (isRatingLine) KageColors.Rating else KageColors.Text,
                                fontSize = if (isRatingLine) 15.sp else 14.sp,
                                fontWeight = if (isRatingLine) FontWeight.SemiBold else FontWeight.Normal,
                                lineHeight = 22.sp
                            )
                        }
                        if (review.sources.isNotEmpty()) {
                            Text(
                                text = "${I18n.t("ai_review_live")}: ${review.sources.joinToString(" · ")}",
                                color = KageColors.TextDim,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                followUps.forEach { turn ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(KageColors.Border)
                    )
                    Text(
                        text = "Q: ${turn.question}",
                        color = KageColors.Accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 20.sp
                    )
                    Text(
                        text = turn.answer,
                        color = KageColors.Text,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                }

                if (followUpLoading) {
                    Text(
                        text = I18n.t("ai_followup_thinking"),
                        color = KageColors.TextDim,
                        fontSize = 14.sp
                    )
                }

                if (errorMsg.isNotBlank()) {
                    Text(
                        text = errorMsg,
                        color = KageColors.Error,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }
            }

            // Bottom bar: follow-up Q&A input + Ask + Refresh + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    placeholder = {
                        Text(
                            text = I18n.t("ai_followup_hint"),
                            color = KageColors.TextDim,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    enabled = !loading && !followUpLoading && review != null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitQuestion() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = KageColors.Focus,
                        unfocusedBorderColor = KageColors.Border,
                        focusedTextColor = KageColors.Text,
                        unfocusedTextColor = KageColors.Text,
                        cursorColor = KageColors.Focus
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (!loading && review != null) {
                    TvChip(
                        label = I18n.t("ai_followup_send"),
                        active = question.isNotBlank(),
                        onClick = { submitQuestion() }
                    )
                }
                if (!loading && !followUpLoading) {
                    TvChip(
                        label = I18n.t("ai_review_refresh"),
                        onClick = onRefresh
                    )
                }
                TvChip(
                    label = I18n.t("close_btn"),
                    active = true,
                    onClick = onClose,
                    modifier = Modifier.focusRequester(closeFocusRequester)
                )
            }
        }
    }
}

@Composable
private fun SplitResumePillButton(
    resumeLabel: String,
    resumeFocusRequester: FocusRequester,
    onResume: () -> Unit,
    onPlayFromStart: () -> Unit
) {
    var leftFocused by remember { mutableStateOf(false) }
    var rightFocused by remember { mutableStateOf(false) }
    val anyFocused = leftFocused || rightFocused
    val pillShape = RoundedCornerShape(50)

    Row(
        modifier = Modifier
            .height(38.dp)
            .clip(pillShape)
            .border(
                width = if (anyFocused) 2.dp else 1.dp,
                color = if (anyFocused) Color.White else KageColors.Border,
                shape = pillShape
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left half: Pause + Play icon + [epCode] [hh:]mm:ss (Resume)
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .focusRequester(resumeFocusRequester)
                .background(if (leftFocused) KageColors.Focus else KageColors.Primary)
                .onFocusChanged { leftFocused = it.isFocused }
                .clickable(onClick = onResume)
                .padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = null,
                    tint = KageColors.OnFocus,
                    modifier = Modifier.size(15.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = KageColors.OnFocus,
                    modifier = Modifier.size(17.dp)
                )
            }
            Text(
                text = resumeLabel,
                color = KageColors.OnFocus,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }

        // Seamless 1dp vertical hairline divider inside the unified pill
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(if (anyFocused) Color.White.copy(alpha = 0.65f) else KageColors.Border)
        )

        // Right half: Play icon only (Play from beginning)
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .background(if (rightFocused) KageColors.Focus else KageColors.Surface)
                .onFocusChanged { rightFocused = it.isFocused }
                .clickable(onClick = onPlayFromStart)
                .padding(start = 11.dp, end = 13.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = I18n.t("btn_play"),
                tint = if (rightFocused) KageColors.OnFocus else KageColors.Text,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

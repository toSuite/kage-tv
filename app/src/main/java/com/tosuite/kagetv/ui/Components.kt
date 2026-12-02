package com.tosuite.kagetv.ui

import android.content.Context
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchScope
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchStrategy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Waits for Lazy layouts to finish subcomposition/layout before requesting focus,
 * preventing silent focus loss on screen entry and back-navigation.
 */
suspend fun FocusRequester.requestFocusSafely(maxAttempts: Int = 8): Boolean {
    repeat(maxAttempts) {
        withFrameNanos { }
        if (runCatching { requestFocus() }.isSuccess) {
            return true
        }
    }
    return false
}

/**
 * Shared Coil ImageRequest for 2:3 posters so preloaded bitmaps and on-screen
 * AsyncImage share the exact same memory cache key & target size (0ms RAM hit).
 */
fun buildPosterImageRequest(context: Context, posterUrl: String): ImageRequest =
    ImageRequest.Builder(context)
        .data(posterUrl)
        .size(260, 390)
        .memoryCacheKey(posterUrl)
        .build()

/**
 * Shared Coil ImageRequest for person avatars so the grid preview bar and
 * DetailScreen's PersonCard share the exact same 160x160 RAM & disk cache entry.
 */
fun buildPersonAvatarRequest(context: Context, avatarUrl: String): ImageRequest =
    ImageRequest.Builder(context)
        .data(avatarUrl)
        .size(160, 160)
        .memoryCacheKey("person160|$avatarUrl")
        .build()

/**
 * LazyGridState with proactive offscreen row pre-composition and pre-measurement:
 * pre-renders upcoming rows during idle time BEFORE the user presses D-Pad Down/Up.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberPrefetchingGridState(
    initialFirstVisibleItemIndex: Int = 0,
    initialFirstVisibleItemScrollOffset: Int = 0,
    prefetchLinesAhead: Int = 2,
    prefetchLinesBehind: Int = 1
): LazyGridState {
    val strategy = remember(prefetchLinesAhead, prefetchLinesBehind) {
        object : LazyGridPrefetchStrategy {
            private val activeHandles = mutableMapOf<Int, List<LazyLayoutPrefetchState.PrefetchHandle>>()

            override fun LazyGridPrefetchScope.onScroll(delta: Float, layoutInfo: LazyGridLayoutInfo) {
                prefetchAroundVisible(layoutInfo)
            }

            override fun LazyGridPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyGridLayoutInfo) {
                prefetchAroundVisible(layoutInfo)
            }

            override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) {
                repeat(prefetchLinesAhead) { offset ->
                    schedulePrefetch(firstVisibleItemIndex + offset)
                }
            }

            private fun LazyGridPrefetchScope.prefetchAroundVisible(layoutInfo: LazyGridLayoutInfo) {
                val visible = layoutInfo.visibleItemsInfo
                if (visible.isEmpty()) return
                val firstRow = visible.minOf { it.row }.coerceAtLeast(0)
                val lastRow = visible.maxOf { it.row }.coerceAtLeast(0)
                val desiredRows = buildSet {
                    for (r in (firstRow - prefetchLinesBehind).coerceAtLeast(0) until firstRow) add(r)
                    for (r in (lastRow + 1)..(lastRow + prefetchLinesAhead)) add(r)
                }
                val toCancel = activeHandles.keys.filter { it !in desiredRows }
                for (r in toCancel) {
                    activeHandles.remove(r)?.forEach { it.cancel() }
                }
                for (r in desiredRows) {
                    if (r !in activeHandles) {
                        val handles = scheduleLinePrefetch(r)
                        if (handles.isNotEmpty()) {
                            activeHandles[r] = handles
                        }
                    }
                }
            }
        }
    }
    return rememberLazyGridState(
        initialFirstVisibleItemIndex = initialFirstVisibleItemIndex,
        initialFirstVisibleItemScrollOffset = initialFirstVisibleItemScrollOffset,
        prefetchStrategy = strategy
    )
}

/**
 * Proactively downloads and decodes offscreen poster rows into Coil's RAM cache
 * without triggering any recomposition of the grid.
 */
@Composable
fun GridPosterPrefetcher(
    gridState: LazyGridState,
    items: List<EmbyItem>,
    posterUrl: (EmbyItem) -> String,
    columns: Int = 6,
    rowsAhead: Int = 2,
    rowsBehind: Int = 1
) {
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    LaunchedEffect(gridState, items) {
        snapshotFlow {
            val visible = gridState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) -1 to -1
            else visible.first().index to visible.last().index
        }
            .distinctUntilChanged()
            .collect { (firstVis, lastVis) ->
                if (firstVis < 0 || items.isEmpty()) return@collect
                val start = (firstVis - columns * rowsBehind).coerceAtLeast(0)
                val end = (lastVis + columns * rowsAhead).coerceAtMost(items.lastIndex)
                for (i in start..end) {
                    if (i in firstVis..lastVis) continue
                    val url = posterUrl(items[i])
                    if (url.isNotBlank()) {
                        imageLoader.enqueue(buildPosterImageRequest(context, url))
                    }
                }
            }
    }
}

enum class GridDirection { UP, DOWN, LEFT, RIGHT }

/**
 * Deterministic grid D-Pad target index calculator:
 * - UP/DOWN stay strictly in the same column (falling back to last item on partial last row).
 * - LEFT on the first column wraps to the last item of the previous row.
 * - RIGHT on the last column wraps to the first item of the next row.
 */
fun computeGridNextIndex(
    currentIdx: Int,
    totalCount: Int,
    columns: Int,
    direction: GridDirection
): Int? {
    if (totalCount <= 0 || columns <= 0 || currentIdx !in 0 until totalCount) return null
    return when (direction) {
        GridDirection.UP -> if (currentIdx >= columns) currentIdx - columns else null
        GridDirection.DOWN -> {
            val next = currentIdx + columns
            if (next < totalCount) {
                next
            } else {
                val curRow = currentIdx / columns
                val lastRow = (totalCount - 1) / columns
                if (curRow < lastRow) totalCount - 1 else null
            }
        }
        GridDirection.LEFT -> if (currentIdx % columns == 0 && currentIdx > 0) currentIdx - 1 else null
        GridDirection.RIGHT -> if (currentIdx % columns == columns - 1 && currentIdx + 1 < totalCount) currentIdx + 1 else null
    }
}

fun Modifier.gridDpadNavigation(
    index: Int,
    totalCount: Int,
    columns: Int = 6,
    onNavigateToIndex: (Int) -> Unit,
    onNavigateUpToFilter: () -> Unit
): Modifier = onPreviewKeyEvent { ev ->
    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    when (ev.nativeKeyEvent.keyCode) {
        AndroidKeyEvent.KEYCODE_DPAD_UP -> {
            val target = computeGridNextIndex(index, totalCount, columns, GridDirection.UP)
            if (target != null) {
                onNavigateToIndex(target)
            } else {
                onNavigateUpToFilter()
            }
            true
        }
        AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
            val target = computeGridNextIndex(index, totalCount, columns, GridDirection.DOWN)
            if (target != null) {
                onNavigateToIndex(target)
                true
            } else false
        }
        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
            val target = computeGridNextIndex(index, totalCount, columns, GridDirection.LEFT)
            if (target != null) {
                onNavigateToIndex(target)
                true
            } else false
        }
        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
            val target = computeGridNextIndex(index, totalCount, columns, GridDirection.RIGHT)
            if (target != null) {
                onNavigateToIndex(target)
                true
            } else false
        }
        else -> false
    }
}

@Composable
fun TvChip(
    label: String,
    active: Boolean = false,
    marquee: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> KageColors.Focus
        active -> KageColors.Primary
        else -> KageColors.Surface
    }
    val fg = if (focused || active) KageColors.OnFocus else KageColors.Text
    val borderColor = if (focused) Color.White else KageColors.Border

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(8.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        val textMod = if (marquee) {
            Modifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                initialDelayMillis = 800
            )
        } else {
            Modifier
        }
        Text(
            text = label,
            color = fg,
            fontSize = 14.sp,
            fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = if (marquee) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = textMod
        )
    }
}

@Composable
fun PosterCard(
    item: EmbyItem,
    posterUrl: String,
    width: Dp? = null,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = remember { RoundedCornerShape(10.dp) }
    val context = LocalContext.current
    val imageRequest = remember(posterUrl, context) { buildPosterImageRequest(context, posterUrl) }
    val baseMod = if (width != null) modifier.width(width) else modifier.fillMaxWidth()

    val rating = remember(item.id, item.communityRating) { item.ratingText() }
    val topLeftBadge = remember(item.id, item.userData.isFavorite, item.recursiveItemCount) {
        buildList {
            if (item.userData.isFavorite) add("♥")
            if (item.type == "Series" && item.recursiveItemCount > 0) {
                add(I18n.tf("ep_count", item.recursiveItemCount))
            }
        }.joinToString(" ")
    }
    val progress = remember(item.id, item.userData.playbackPositionTicks, item.userData.playedPercentage, item.runTimeTicks) {
        item.progressFraction()
    }
    val titleText = remember(item.id, item.name, item.seriesName, item.parentIndexNumber, item.indexNumber) {
        item.shortTitle()
    }
    val yearText = remember(item.id, item.productionYear, item.premiereDate) {
        val y = item.year()
        if (y > 0) y.toString() else ""
    }

    Column(
        modifier = baseMod
            .graphicsLayer {
                val s = if (focused) 1.04f else 1f
                scaleX = s
                scaleY = s
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(KageColors.Surface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) KageColors.Focus else KageColors.Border,
                    shape = shape
                )
        ) {
            AsyncImage(
                model = imageRequest,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Rating badge (top-right)
            if (rating.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC1A1B26))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = rating,
                        color = KageColors.Rating,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Top-left badge: Favorite heart and/or Series episode count
            if (topLeftBadge.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC1A1B26))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = topLeftBadge,
                        color = if (item.userData.isFavorite && item.recursiveItemCount <= 0) KageColors.Error else KageColors.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Progress bar (bottom)
            if (progress > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x99000000))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(4.dp)
                            .background(KageColors.Focus)
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val useMarquee = focused && titleText.length > 9
            val titleMod = if (useMarquee) {
                Modifier
                    .weight(1f)
                    .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 400)
            } else {
                Modifier.weight(1f)
            }
            Text(
                text = titleText,
                color = if (focused) KageColors.Focus else KageColors.Text,
                fontSize = 13.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = if (useMarquee) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = titleMod
            )
            if (yearText.isNotEmpty()) {
                Text(
                    text = yearText,
                    color = KageColors.TextDim,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun EpisodeCard(
    episode: EmbyItem,
    thumbUrl: String,
    active: Boolean = false,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val epTag = if (episode.indexNumber > 0) String.format("E%02d", episode.indexNumber) else episode.shortTitle()
    val borderColor = when {
        focused -> KageColors.Focus
        active -> KageColors.Primary
        else -> KageColors.Border
    }

    Column(
        modifier = modifier
            .width(196.dp)
            .scale(if (focused) 1.04f else 1f)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(shape)
                .background(KageColors.Surface)
                .border(if (focused || active) 2.5.dp else 1.dp, borderColor, shape)
        ) {
            AsyncImage(
                model = thumbUrl,
                contentDescription = episode.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // Top-left episode number badge (e.g. E01)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color(0xCC1A1B26))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = epTag,
                    color = if (focused || active) KageColors.Focus else KageColors.Text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Top-right watched badge
            if (episode.userData.played) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC1A1B26))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(text = "✓", color = KageColors.Focus, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            // Bottom progress bar
            val progress = episode.progressFraction()
            if (progress > 0.01f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x99000000))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .height(4.dp)
                            .background(KageColors.Focus)
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))
        Text(
            text = episode.name.ifBlank { epTag },
            color = if (focused) KageColors.Focus else KageColors.Text,
            fontSize = 12.sp,
            fontWeight = if (focused || active) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun CompactItemRow(
    item: EmbyItem,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) KageColors.Surface else KageColors.SurfaceAlt)
            .border(if (focused) 2.dp else 1.dp, if (focused) KageColors.Focus else KageColors.Border, shape)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val favPrefix = if (item.userData.isFavorite) "♥ " else ""
        Text(
            text = favPrefix + item.displayTitle(),
            color = if (focused) KageColors.Focus else KageColors.Text,
            fontSize = 15.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (item.type == "Series" && item.recursiveItemCount > 0) {
                Text(text = I18n.tf("ep_count", item.recursiveItemCount), color = KageColors.Accent, fontSize = 13.sp)
            }
            val y = item.year()
            if (y > 0) Text(text = y.toString(), color = KageColors.TextDim, fontSize = 13.sp)
            val r = item.ratingText()
            if (r.isNotBlank()) Text(text = r, color = KageColors.Rating, fontSize = 13.sp)
            val mins = item.durationMinutes()
            if (mins > 0) Text(text = "${mins}m", color = KageColors.TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
fun PersonCard(
    person: PersonRef,
    avatarUrl: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val avatarRequest = remember(avatarUrl, context) { buildPersonAvatarRequest(context, avatarUrl) }
    val subtitle = when {
        person.type.equals("Director", ignoreCase = true) -> I18n.t("role_director")
        person.role.isNotBlank() -> person.role
        else -> person.type
    }

    Column(
        modifier = modifier
            .width(96.dp)
            .scale(if (focused) 1.06f else 1f)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(74.dp)
                .height(74.dp)
                .clip(CircleShape)
                .background(KageColors.Surface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) KageColors.Focus else KageColors.Border,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = person.name.trim().take(1).uppercase(),
                color = KageColors.TextDim,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            AsyncImage(
                model = avatarRequest,
                contentDescription = person.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = person.name,
            color = if (focused) KageColors.Focus else KageColors.Text,
            fontSize = 12.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                color = KageColors.TextDim,
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun MorePeopleCard(
    totalCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .width(96.dp)
            .scale(if (focused) 1.06f else 1f)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .width(74.dp)
                .height(74.dp)
                .clip(CircleShape)
                .background(if (focused) KageColors.Focus else KageColors.Surface)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else KageColors.Border,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "+$totalCount",
                color = if (focused) KageColors.OnFocus else KageColors.Accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = I18n.tf("cast_more", totalCount),
            color = if (focused) KageColors.Focus else KageColors.TextDim,
            fontSize = 12.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
fun FocusedItemPreviewBar(
    item: EmbyItem?,
    loading: Boolean,
    getCachedPeople: ((EmbyItem) -> List<PersonRef>?)? = null,
    loadPeople: (suspend (EmbyItem) -> List<PersonRef>)? = null,
    personAvatarUrl: ((String) -> String)? = null,
    modifier: Modifier = Modifier
) {
    var castItemId by remember { mutableStateOf("") }
    var previewCast by remember { mutableStateOf<List<PersonRef>>(emptyList()) }

    LaunchedEffect(item?.id, getCachedPeople, loadPeople) {
        val target = item
        if (target == null) {
            castItemId = ""
            previewCast = emptyList()
            return@LaunchedEffect
        }
        fun top6People(list: List<PersonRef>): List<PersonRef> {
            val directors = list.filter { it.type.equals("Director", ignoreCase = true) && it.id.isNotBlank() }
            val others = list.filter { !it.type.equals("Director", ignoreCase = true) && it.id.isNotBlank() }
            return (directors + others).distinctBy { it.id }.take(6)
        }
        val cached = getCachedPeople?.invoke(target)
        if (cached != null) {
            val top6 = top6People(cached)
            previewCast = top6
            castItemId = if (top6.isNotEmpty()) target.id else ""
            return@LaunchedEffect
        }
        castItemId = ""
        previewCast = emptyList()
        if (loadPeople == null) return@LaunchedEffect
        delay(500L)
        val loaded = runCatching { loadPeople(target) }.getOrDefault(emptyList())
        val top6 = top6People(loaded)
        if (top6.isNotEmpty()) {
            previewCast = top6
            castItemId = target.id
        }
    }

    val castVisible = item != null && castItemId == item.id && previewCast.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(KageColors.SurfaceAlt)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (item != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.displayTitle(),
                        color = KageColors.Text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    val rating = item.ratingText()
                    if (rating.isNotBlank()) Text(rating, color = KageColors.Rating, fontSize = 13.sp, maxLines = 1)
                    if (item.type == "Series" && item.recursiveItemCount > 0) {
                        Text(I18n.tf("ep_count", item.recursiveItemCount), color = KageColors.Accent, fontSize = 13.sp, maxLines = 1)
                    }
                    val mins = item.durationMinutes()
                    if (mins > 0) Text("${mins}m", color = KageColors.TextDim, fontSize = 13.sp, maxLines = 1)
                    if (item.genres.isNotEmpty()) {
                        Text(
                            text = item.genres.take(3).joinToString(" · "),
                            color = KageColors.TextDim,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                AnimatedVisibility(
                    visible = castVisible,
                    enter = fadeIn(animationSpec = tween(durationMillis = 260)) +
                        slideInHorizontally(
                            animationSpec = tween(durationMillis = 260),
                            initialOffsetX = { it / 4 }
                        ),
                    exit = fadeOut(animationSpec = tween(durationMillis = 100))
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        previewCast.forEach { person ->
                            MiniCastAvatar(
                                person = person,
                                avatarUrl = personAvatarUrl?.invoke(person.id).orEmpty()
                            )
                        }
                    }
                }
            }
            key(item.id) {
                Text(
                    text = item.overview.replace('\n', ' ').ifBlank { " " },
                    color = KageColors.TextDim,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .fillMaxWidth()
                        .basicMarquee(
                            iterations = Int.MAX_VALUE,
                            initialDelayMillis = 250,
                            repeatDelayMillis = 1500,
                            velocity = 24.dp
                        )
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = if (loading) I18n.t("loading") else I18n.t("empty"),
                    color = KageColors.TextDim,
                    fontSize = 13.sp
                )
            }
            Text(" ", fontSize = 12.sp)
        }
    }
}

@Composable
private fun MiniCastAvatar(
    person: PersonRef,
    avatarUrl: String
) {
    val context = LocalContext.current
    val request = remember(avatarUrl, context) { buildPersonAvatarRequest(context, avatarUrl) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(KageColors.Surface)
                .border(1.dp, KageColors.Border, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = person.name.firstOrNull()?.uppercase() ?: "?",
                color = KageColors.TextDim,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (avatarUrl.isNotBlank()) {
                AsyncImage(
                    model = request,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Text(
            text = person.name,
            color = KageColors.TextDim,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 58.dp)
        )
    }
}

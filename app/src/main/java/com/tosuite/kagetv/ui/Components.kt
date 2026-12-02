package com.tosuite.kagetv.ui

import android.view.KeyEvent as AndroidKeyEvent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PersonRef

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
                model = posterUrl,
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
                model = avatarUrl,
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
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(KageColors.SurfaceAlt)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        if (item != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                if (rating.isNotBlank()) Text(rating, color = KageColors.Rating, fontSize = 13.sp)
                if (item.type == "Series" && item.recursiveItemCount > 0) {
                    Text(I18n.tf("ep_count", item.recursiveItemCount), color = KageColors.Accent, fontSize = 13.sp)
                }
                val mins = item.durationMinutes()
                if (mins > 0) Text("${mins}m", color = KageColors.TextDim, fontSize = 13.sp)
                if (item.genres.isNotEmpty()) {
                    Text(item.genres.take(3).joinToString(" · "), color = KageColors.TextDim, fontSize = 12.sp)
                }
            }
            Text(
                text = item.overview.replace('\n', ' ').ifBlank { " " },
                color = KageColors.TextDim,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Text(
                text = if (loading) I18n.t("loading") else I18n.t("empty"),
                color = KageColors.TextDim,
                fontSize = 13.sp
            )
            Text(" ", fontSize = 12.sp)
        }
    }
}

package com.tosuite.kagetv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.MediaSource

data class PickerColumn(
    val title: String,
    val options: List<String>,
    val selectedIndex: Int,
    val width: Dp = 180.dp
)

fun buildTrackPickerColumns(
    sources: List<MediaSource>,
    draftSrcIdx: Int,
    draftAudioIdx: Int,
    draftSubIdx: Int
): List<PickerColumn> {
    if (sources.isEmpty()) return emptyList()
    val safeSrc = draftSrcIdx.coerceIn(0, sources.lastIndex)
    val activeSrc = sources[safeSrc]
    val extTag = I18n.t("tag_external")
    val audios = activeSrc.audioStreams()
    val subs = activeSrc.subtitleStreams()

    val srcOptions = sources.map { it.displayLabel() }
    val audioOptions = if (audios.isEmpty()) listOf(I18n.t("default_track")) else audios.map { it.label(extTag) }
    val subOptions = subs.map { it.label(extTag) } + listOf(I18n.t("sub_off"))

    val safeAudio = draftAudioIdx.coerceIn(0, audioOptions.lastIndex)
    val safeSub = draftSubIdx.coerceIn(0, subOptions.lastIndex)

    return listOf(
        PickerColumn(I18n.t("lbl_source"), srcOptions, safeSrc, width = 260.dp),
        PickerColumn(I18n.t("lbl_audio"), audioOptions, safeAudio, width = 220.dp),
        PickerColumn(I18n.t("lbl_subtitle"), subOptions, safeSub, width = 220.dp)
    )
}

/**
 * Unified TV multi-column batch picker overlay:
 * - ←/→ switches active column
 * - ↑/↓ selects option within the active column (with instant smooth scroll)
 * - OK/Enter commits ALL columns in a single batch
 * - Back cancels all pending changes
 */
@Composable
fun MultiColumnPickerOverlay(
    columns: List<PickerColumn>,
    initialColumn: Int,
    alignment: Alignment = Alignment.TopEnd,
    outerPadding: PaddingValues = PaddingValues(top = 62.dp, end = 32.dp, start = 32.dp, bottom = 32.dp),
    onDraftChange: (colIdx: Int, optIdx: Int) -> Unit,
    onCommit: () -> Unit,
    onDismiss: () -> Unit
) {
    if (columns.isEmpty()) return
    var activeCol by remember(columns.size) {
        mutableIntStateOf(initialColumn.coerceIn(0, columns.lastIndex))
    }
    var confirmKeyDownInside by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    BackHandler(enabled = true) {
        onDismiss()
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocusSafely()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val code = ev.nativeKeyEvent.keyCode
                if (code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER) {
                    return@onPreviewKeyEvent when (ev.type) {
                        KeyEventType.KeyDown -> {
                            confirmKeyDownInside = true
                            true
                        }
                        KeyEventType.KeyUp -> {
                            if (confirmKeyDownInside) {
                                confirmKeyDownInside = false
                                onCommit()
                            }
                            true
                        }
                        else -> false
                    }
                }
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (code) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (activeCol > 0) activeCol--
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (activeCol < columns.lastIndex) activeCol++
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        val col = columns[activeCol]
                        if (col.options.isNotEmpty() && col.selectedIndex > 0) {
                            onDraftChange(activeCol, col.selectedIndex - 1)
                        }
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        val col = columns[activeCol]
                        if (col.options.isNotEmpty() && col.selectedIndex < col.options.lastIndex) {
                            onDraftChange(activeCol, col.selectedIndex + 1)
                        }
                        true
                    }
                    else -> false
                }
            }
            .padding(outerPadding),
        contentAlignment = alignment
    ) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(KageColors.Surface)
                .border(1.5.dp, KageColors.Border, RoundedCornerShape(14.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                columns.forEachIndexed { colIdx, col ->
                    val isColActive = colIdx == activeCol
                    PickerColumnPane(
                        column = col,
                        active = isColActive
                    )
                }
            }

            Text(
                text = I18n.t("picker_hint"),
                color = KageColors.TextDim,
                fontSize = 12.sp
            )
        }
    }
}

@Composable
private fun PickerColumnPane(
    column: PickerColumn,
    active: Boolean
) {
    val safeSelected = column.selectedIndex.coerceIn(0, (column.options.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (safeSelected - 2).coerceAtLeast(0)
    )

    LaunchedEffect(safeSelected, column.options.size) {
        if (column.options.isEmpty()) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        val isVis = visible.any { it.index == safeSelected }
        if (!isVis) {
            listState.scrollToItem((safeSelected - 2).coerceAtLeast(0))
        }
    }

    val colShape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .width(column.width)
            .clip(colShape)
            .background(KageColors.SurfaceAlt)
            .border(
                width = if (active) 2.dp else 1.dp,
                color = if (active) KageColors.Focus else KageColors.Border,
                shape = colShape
            )
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = column.title,
                color = if (active) KageColors.Focus else KageColors.TextDim,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (column.options.isNotEmpty()) {
                Text(
                    text = "${safeSelected + 1}/${column.options.size}",
                    color = KageColors.TextDim,
                    fontSize = 11.sp
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 264.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(column.options) { optIdx, label ->
                val isSelected = optIdx == safeSelected
                val rowBg = when {
                    isSelected && active -> KageColors.Focus
                    isSelected -> KageColors.Primary
                    else -> Color.Transparent
                }
                val rowFg = when {
                    isSelected -> KageColors.OnFocus
                    else -> KageColors.Text
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(rowBg)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (isSelected) "✓" else " ",
                        color = rowFg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = label,
                        color = rowFg,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

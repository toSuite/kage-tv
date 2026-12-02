package com.tosuite.kagetv.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.MediaSource
import com.tosuite.kagetv.data.formatAudioChipLabel
import com.tosuite.kagetv.data.formatSourceChipLabel
import com.tosuite.kagetv.data.formatSubtitleChipLabel

@Composable
internal fun BoxScope.PlayerHudOverlay(
    title: String,
    isPaused: Boolean,
    isBuffering: Boolean,
    posMs: Long,
    bufferedPosMs: Long,
    durMs: Long,
    speedBytesPerSec: Long,
    pendingSeekMs: Long?,
    seekBaseMs: Long,
    allSources: List<MediaSource>,
    pendingSourceIdx: Int,
    pendingAudioIdx: Int,
    pendingSubIdx: Int,
    isSwitchPending: Boolean,
    playerError: String,
    hudFocusRequester: FocusRequester,
    onHudFocusChanged: (Boolean) -> Unit,
    onTogglePause: () -> Unit,
    onCycleSource: (Int) -> Unit,
    onCycleAudio: (Int) -> Unit,
    onCycleSubtitle: (Int) -> Unit
) {
    val aheadSec = ((bufferedPosMs - posMs) / 1000L).coerceAtLeast(0L)
    val speedText = formatSpeed(speedBytesPerSec)
    val statusBadge = if (isBuffering) {
        if (speedText.isNotEmpty()) "⏳ ${I18n.t("hud_buffering")} · $speedText" else "⏳ ${I18n.t("hud_buffering")}"
    } else {
        val bufText = I18n.tf("hud_buffered", aheadSec.toInt())
        if (speedText.isNotEmpty()) "✓ $bufText · $speedText" else "✓ $bufText"
    }

    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = 24.dp, end = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xCC1A1B26))
            .border(
                width = 1.dp,
                color = if (isBuffering) KageColors.Rating else KageColors.Border,
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = statusBadge,
            color = if (isBuffering) KageColors.Rating else KageColors.Accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }

    Column(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .background(Color(0xCC1A1B26))
            .padding(horizontal = 36.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val displayedPosMs = pendingSeekMs ?: posMs
        val seekDeltaText = pendingSeekMs?.let { target ->
            val diffSec = (target - seekBaseMs) / 1000L
            when {
                diffSec > 0 -> " (+${formatTimeMs(diffSec * 1000L)})"
                diffSec < 0 -> " (-${formatTimeMs(-diffSec * 1000L)})"
                else -> ""
            }
        }.orEmpty()

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = (if (isPaused) "⏸ " else "▶ ") + title,
                color = KageColors.Text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${formatTimeMs(displayedPosMs)} / ${formatTimeMs(durMs)}",
                    color = if (pendingSeekMs != null) KageColors.Rating else KageColors.Accent,
                    fontSize = 15.sp,
                    fontWeight = if (pendingSeekMs != null) FontWeight.Bold else FontWeight.Normal
                )
                if (seekDeltaText.isNotEmpty()) {
                    Text(
                        text = seekDeltaText,
                        color = KageColors.Rating,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        val totalDur = durMs.coerceAtLeast(1L).toFloat()
        val frac = (displayedPosMs.toFloat() / totalDur).coerceIn(0f, 1f)
        val bufFrac = (bufferedPosMs.toFloat() / totalDur).coerceIn(frac, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(KageColors.Border)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(bufFrac)
                    .height(5.dp)
                    .background(KageColors.Primary.copy(alpha = 0.55f))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(frac)
                    .height(5.dp)
                    .background(if (pendingSeekMs != null) KageColors.Rating else KageColors.Focus)
            )
        }

        // In-player debounced control bar: Pause/Play + Source + Audio + Subtitle
        val shownSrc = allSources.getOrElse(pendingSourceIdx) { allSources.first() }
        val pendingSuffix = if (isSwitchPending) " …" else ""

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { onHudFocusChanged(it.hasFocus) },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            fun Modifier.upDownCycle(onDelta: (Int) -> Unit): Modifier = onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        onDelta(-1)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        onDelta(1)
                        true
                    }
                    else -> false
                }
            }

            TvChip(
                label = if (isPaused) I18n.t("btn_play_short") else I18n.t("btn_pause"),
                onClick = onTogglePause,
                modifier = Modifier
                    .focusRequester(hudFocusRequester)
                    .onPreviewKeyEvent { ev ->
                        // Consume ↑/↓ on Pause button so they never dismiss or escape the HUD
                        ev.type == KeyEventType.KeyDown &&
                            (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP ||
                                ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN)
                    }
            )

            if (allSources.size > 1) {
                TvChip(
                    label = formatSourceChipLabel(allSources, pendingSourceIdx, pendingSuffix),
                    marquee = true,
                    onClick = { onCycleSource(1) },
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .upDownCycle(onCycleSource)
                )
            }

            TvChip(
                label = formatAudioChipLabel(shownSrc, pendingAudioIdx, pendingSuffix),
                marquee = true,
                onClick = { onCycleAudio(1) },
                modifier = Modifier
                    .weight(1f, fill = false)
                    .upDownCycle(onCycleAudio)
            )

            TvChip(
                label = formatSubtitleChipLabel(shownSrc, pendingSubIdx, pendingSuffix),
                marquee = true,
                onClick = { onCycleSubtitle(1) },
                modifier = Modifier
                    .weight(1f, fill = false)
                    .upDownCycle(onCycleSubtitle)
            )
        }

        if (playerError.isNotBlank()) {
            Text("✗ $playerError", color = KageColors.Error, fontSize = 13.sp)
        } else {
            Text(I18n.t("player_hint"), color = KageColors.TextDim, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun BoxScope.NextEpisodeCard(
    nextItem: EmbyItem,
    remainingSec: Int,
    playbackEnded: Boolean,
    autoPlayEnabled: Boolean,
    countdownSec: Int,
    focusRequester: FocusRequester,
    onPlayNext: () -> Unit,
    onEnableBingeAndPlay: () -> Unit,
    onExit: () -> Unit
) {
    val statusText = when {
        playbackEnded && autoPlayEnabled -> I18n.tf("next_up_countdown", countdownSec)
        playbackEnded -> I18n.t("next_up_ended")
        else -> I18n.tf("next_up_remaining", remainingSec.coerceAtLeast(1))
    }

    Column(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 36.dp, bottom = 28.dp)
            .widthIn(min = 320.dp, max = 440.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xE61A1B26))
            .border(1.5.dp, KageColors.Focus, RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "▶ ${I18n.t("next_up_title")}",
                color = KageColors.Focus,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = statusText,
                color = KageColors.Rating,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Text(
            text = nextItem.displayTitle(),
            color = KageColors.Text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(2.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TvChip(
                label = I18n.t("next_up_play_now"),
                active = true,
                onClick = onPlayNext,
                modifier = Modifier.focusRequester(focusRequester)
            )
            TvChip(
                label = I18n.t("next_up_binge"),
                active = autoPlayEnabled,
                onClick = onEnableBingeAndPlay
            )
            TvChip(
                label = I18n.t("next_up_cancel"),
                onClick = onExit
            )
        }
    }
}

@Composable
internal fun BoxScope.BackExitToast() {
    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 36.dp)
            .clip(RoundedCornerShape(50))
            .background(Color(0xE61A1B26))
            .border(1.dp, KageColors.Focus, RoundedCornerShape(50))
            .padding(horizontal = 22.dp, vertical = 10.dp)
    ) {
        Text(
            text = I18n.t("back_press_again_exit"),
            color = KageColors.Text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

internal fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

internal fun formatSpeed(bytesPerSec: Long): String = when {
    bytesPerSec >= 1024L * 1024L -> String.format("%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
    bytesPerSec >= 10L * 1024L -> String.format("%.0f KB/s", bytesPerSec / 1024.0)
    else -> ""
}

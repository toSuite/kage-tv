package com.tosuite.kagetv.ui

import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.PlaybackStatePayload
import com.tosuite.kagetv.data.TICKS_PER_SECOND
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: KageViewModel, args: Screen.Player) {
    val context = LocalContext.current
    val client = vm.client ?: return
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var showHud by remember { mutableStateOf(true) }
    var isPaused by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf("") }
    var posMs by remember { mutableLongStateOf(0L) }
    var bufferedPosMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf((args.item.runTimeTicks / 10_000L).coerceAtLeast(1L)) }
    var speedBytesPerSec by remember { mutableLongStateOf(0L) }

    // 5-second Up Next state
    var nextUpItem by remember { mutableStateOf<EmbyItem?>(null) }
    var nextUpCountdown by remember { mutableStateOf(5) }
    var completedHandled by remember { mutableStateOf(false) }

    val exoPlayer = remember(args.streamUrl) {
        val dataSourceFactory = OkHttpDataSource.Factory(client.httpClient)
            .setUserAgent(client.userAgent)
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                val mediaBuilder = MediaItem.Builder().setUri(Uri.parse(args.streamUrl))
                if (!args.externalSubUrl.isNullOrBlank()) {
                    val mime = when {
                        args.externalSubUrl.contains(".ass", ignoreCase = true) -> MimeTypes.TEXT_SSA
                        args.externalSubUrl.contains(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
                        else -> MimeTypes.APPLICATION_SUBRIP
                    }
                    mediaBuilder.setSubtitleConfigurations(
                        listOf(
                            MediaItem.SubtitleConfiguration.Builder(Uri.parse(args.externalSubUrl))
                                .setMimeType(mime)
                                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                                .build()
                        )
                    )
                }
                setMediaItem(mediaBuilder.build())
                if (args.embeddedSubOrdinal == -2) {
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                }
                val startMs = args.item.userData.playbackPositionTicks / 10_000L
                if (startMs > 5_000L) {
                    seekTo(startMs)
                }
                prepare()
                playWhenReady = true
            }
    }

    fun buildPayload(): PlaybackStatePayload = PlaybackStatePayload(
        itemId = args.item.id,
        mediaSourceId = args.source.id,
        playSessionId = args.playSessionId,
        positionTicks = (exoPlayer.currentPosition.coerceAtLeast(0L)) * 10_000L,
        isPaused = !exoPlayer.isPlaying
    )

    // Listen for natural playback end, buffering state, and initial track overrides
    DisposableEffect(exoPlayer) {
        var appliedTrackOverrides = false
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (appliedTrackOverrides) return
                val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                if (audioGroups.isEmpty() && textGroups.isEmpty()) return

                val builder = exoPlayer.trackSelectionParameters.buildUpon()
                var changed = false
                if (args.embeddedAudioOrdinal in audioGroups.indices) {
                    builder.setOverrideForType(
                        TrackSelectionOverride(audioGroups[args.embeddedAudioOrdinal].mediaTrackGroup, 0)
                    )
                    changed = true
                }
                if (args.embeddedSubOrdinal in textGroups.indices && args.externalSubUrl.isNullOrBlank()) {
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    builder.setOverrideForType(
                        TrackSelectionOverride(textGroups[args.embeddedSubOrdinal].mediaTrackGroup, 0)
                    )
                    changed = true
                }
                appliedTrackOverrides = true
                if (changed) {
                    exoPlayer.trackSelectionParameters = builder.build()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (isBuffering) {
                    showHud = true
                }
                if (playbackState == Player.STATE_ENDED && !completedHandled) {
                    completedHandled = true
                    scope.launch {
                        client.reportStopped(buildPayload())
                        if (args.item.type == "Episode" && args.item.seriesId.isNotBlank() && vm.cfg.autoPlayNext) {
                            val next = runCatching { client.getNextEpisode(args.item) }.getOrNull()
                            if (next != null) {
                                nextUpCountdown = 5
                                nextUpItem = next
                                return@launch
                            }
                        }
                        vm.onPlaybackExited()
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPaused = !playing
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                showHud = true
                playerError = "${error.errorCodeName}: ${error.cause?.message ?: error.message ?: "Playback error"}"
            }
        }
        exoPlayer.addListener(listener)

        scope.launch { client.reportPlaying(buildPayload()) }

        onDispose {
            val finalPayload = buildPayload()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            scope.launch { client.reportStopped(finalPayload) }
        }
    }

    // 1s UI progress/buffer/speed poll + 10s Emby heartbeat
    LaunchedEffect(exoPlayer) {
        var sec = 0
        var hudIdleSec = 0
        val uid = Process.myUid()
        var lastRxBytes = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
        val hbSec = vm.cfg.heartbeatSec.coerceAtLeast(5)
        while (true) {
            delay(1000L)
            if (nextUpItem != null) continue
            posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            bufferedPosMs = exoPlayer.bufferedPosition.coerceAtLeast(posMs)
            if (exoPlayer.duration > 0L) durMs = exoPlayer.duration
            val curRx = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
            speedBytesPerSec = (curRx - lastRxBytes).coerceAtLeast(0L)
            lastRxBytes = curRx
            sec++
            if (sec % hbSec == 0) {
                client.reportProgress(buildPayload())
            }
            if (showHud && !isPaused && !isBuffering) {
                hudIdleSec++
                if (hudIdleSec >= 4) {
                    showHud = false
                    hudIdleSec = 0
                }
            } else {
                hudIdleSec = 0
            }
        }
    }

    // 5-second Up Next countdown
    LaunchedEffect(nextUpItem) {
        val next = nextUpItem ?: return@LaunchedEffect
        for (s in 5 downTo 1) {
            nextUpCountdown = s
            delay(1000L)
            if (nextUpItem == null) return@LaunchedEffect
        }
        vm.playNextEpisode(next)
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (nextUpItem != null) return@onKeyEvent false
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        showHud = true
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        exoPlayer.seekTo((exoPlayer.currentPosition + 15_000L).coerceAtMost(durMs))
                        showHud = true
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        exoPlayer.seekTo((exoPlayer.currentPosition - 15_000L).coerceAtLeast(0L))
                        showHud = true
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_UP,
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                        showHud = !showHud
                        true
                    }
                    else -> false
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Unified HUD overlay layer (top-right buffer badge + bottom control bar toggle together)
        if (showHud && nextUpItem == null) {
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
                    .background(Color(0xBB1A1B26))
                    .padding(horizontal = 36.dp, vertical = 18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = (if (isPaused) "⏸ " else "▶ ") + args.item.displayTitle(),
                        color = KageColors.Text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${formatTimeMs(posMs)} / ${formatTimeMs(durMs)}",
                        color = KageColors.Accent,
                        fontSize = 15.sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                val totalDur = durMs.coerceAtLeast(1L).toFloat()
                val frac = (posMs.toFloat() / totalDur).coerceIn(0f, 1f)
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
                            .background(KageColors.Focus)
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (playerError.isNotBlank()) {
                    Text("✗ $playerError", color = KageColors.Error, fontSize = 13.sp)
                } else {
                    Text(I18n.t("player_hint"), color = KageColors.TextDim, fontSize = 12.sp)
                }
            }
        }

        // 5-second Up Next Overlay
        val next = nextUpItem
        if (next != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC1A1B26)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(KageColors.Surface)
                        .border(2.dp, KageColors.Focus, RoundedCornerShape(14.dp))
                        .padding(28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("▶ ${I18n.t("next_up_title")}", color = KageColors.Focus, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(next.displayTitle(), color = KageColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = I18n.tf("next_up_countdown", nextUpCountdown),
                        color = KageColors.Rating,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TvChip(
                            label = I18n.t("next_up_play_now"),
                            active = true,
                            onClick = { vm.playNextEpisode(next) }
                        )
                        TvChip(
                            label = I18n.t("next_up_cancel"),
                            onClick = {
                                nextUpItem = null
                                vm.onPlaybackExited()
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

private fun formatSpeed(bytesPerSec: Long): String = when {
    bytesPerSec >= 1024L * 1024L -> String.format("%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
    bytesPerSec >= 10L * 1024L -> String.format("%.0f KB/s", bytesPerSec / 1024.0)
    else -> ""
}

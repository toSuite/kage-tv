package com.tosuite.kagetv.ui

import android.net.TrafficStats
import android.net.Uri
import android.os.Process
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.focus.onFocusChanged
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
import com.tosuite.kagetv.data.MediaSource
import com.tosuite.kagetv.data.PlaybackStatePayload
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: KageViewModel, args: Screen.Player) {
    val context = LocalContext.current
    val client = vm.client ?: return
    val scope = rememberCoroutineScope()
    val playerFocusRequester = remember { FocusRequester() }
    val hudFocusRequester = remember { FocusRequester() }

    val allSources = args.allSources.ifEmpty { listOf(args.source) }

    // Currently committed (playing) indices
    var activeSourceIdx by remember(args.item.id) { mutableIntStateOf(args.sourceIdx.coerceIn(0, allSources.lastIndex)) }
    var activeAudioIdx by remember(args.item.id) { mutableIntStateOf(args.audioIdx) }
    var activeSubIdx by remember(args.item.id) { mutableIntStateOf(args.subIdx) }

    // Pending (debounced) indices shown in HUD while user cycles rapidly
    var pendingSourceIdx by remember(args.item.id) { mutableIntStateOf(activeSourceIdx) }
    var pendingAudioIdx by remember(args.item.id) { mutableIntStateOf(activeAudioIdx) }
    var pendingSubIdx by remember(args.item.id) { mutableIntStateOf(activeSubIdx) }
    var switchJob by remember { mutableStateOf<Job?>(null) }
    var isSwitchPending by remember { mutableStateOf(false) }

    // Debounced (in-flight) scrubbing state for ← / →
    var pendingSeekMs by remember { mutableStateOf<Long?>(null) }
    var seekBaseMs by remember { mutableLongStateOf(0L) }
    var seekStepCount by remember { mutableIntStateOf(0) }
    var seekJob by remember { mutableStateOf<Job?>(null) }

    // Target ordinals to apply once ExoPlayer tracks become ready after a stream load
    var desiredEmbeddedAudioOrdinal by remember(args.item.id) { mutableIntStateOf(args.embeddedAudioOrdinal) }
    var desiredEmbeddedSubOrdinal by remember(args.item.id) { mutableIntStateOf(args.embeddedSubOrdinal) }
    var desiredExternalSubUrl by remember(args.item.id) { mutableStateOf(args.externalSubUrl) }
    var appliedTrackOverrides by remember(args.item.id) { mutableStateOf(false) }

    var showHud by remember { mutableStateOf(true) }
    var hudRowHasFocus by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf("") }
    var posMs by remember { mutableLongStateOf(0L) }
    var bufferedPosMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf((args.item.runTimeTicks / 10_000L).coerceAtLeast(1L)) }
    var speedBytesPerSec by remember { mutableLongStateOf(0L) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // 5-second Up Next state
    var nextUpItem by remember { mutableStateOf<EmbyItem?>(null) }
    var nextUpCountdown by remember { mutableIntStateOf(5) }
    var completedHandled by remember { mutableStateOf(false) }

    fun buildMediaItem(streamUrl: String, extSubUrl: String?): MediaItem {
        val mediaBuilder = MediaItem.Builder().setUri(Uri.parse(streamUrl))
        if (!extSubUrl.isNullOrBlank()) {
            val mime = when {
                extSubUrl.contains(".ass", ignoreCase = true) -> MimeTypes.TEXT_SSA
                extSubUrl.contains(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            mediaBuilder.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(extSubUrl))
                        .setMimeType(mime)
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build()
                )
            )
        }
        return mediaBuilder.build()
    }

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
                setMediaItem(buildMediaItem(args.streamUrl, args.externalSubUrl))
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

    fun applyInPlaceTrackOverrides(tracks: Tracks, audioOrdinal: Int, subOrdinal: Int, hasExtSub: Boolean) {
        val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (audioOrdinal in audioGroups.indices) {
            builder.setOverrideForType(TrackSelectionOverride(audioGroups[audioOrdinal].mediaTrackGroup, 0))
        }
        when {
            subOrdinal == -2 -> {
                builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            }
            !hasExtSub && subOrdinal in textGroups.indices -> {
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                builder.setOverrideForType(TrackSelectionOverride(textGroups[subOrdinal].mediaTrackGroup, 0))
            }
            hasExtSub -> {
                builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            }
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    fun scheduleCommitSwitch(targetSrcIdx: Int, targetAudioIdx: Int, targetSubIdx: Int) {
        lastInteractionMs = System.currentTimeMillis()
        showHud = true
        switchJob?.cancel()

        // If user cycled back to the currently playing selection, cancel pending switch cleanly
        if (targetSrcIdx == activeSourceIdx && targetAudioIdx == activeAudioIdx && targetSubIdx == activeSubIdx) {
            isSwitchPending = false
            return
        }

        isSwitchPending = true
        switchJob = scope.launch {
            delay(700L) // Debounce rapid clicks until user lands on desired track/source
            isSwitchPending = false

            val newSrc: MediaSource = allSources.getOrElse(targetSrcIdx) { allSources.first() }
            val audios = newSrc.audioStreams()
            val subs = newSrc.subtitleStreams()

            val chosenAudio = audios.getOrNull(targetAudioIdx)
            val newAudioOrd = if (chosenAudio != null && !chosenAudio.isExternal) {
                audios.filter { !it.isExternal }.indexOfFirst { it.index == chosenAudio.index }
            } else -1

            val chosenSub = if (targetSubIdx in subs.indices) subs[targetSubIdx] else null
            val subOff = subs.isNotEmpty() && targetSubIdx >= subs.size
            val newExtSubUrl = chosenSub?.let { client.buildExternalSubtitleUrl(it) }
            val newSubOrd = when {
                subOff -> -2
                chosenSub != null && !chosenSub.isExternal ->
                    subs.filter { !it.isExternal }.indexOfFirst { it.index == chosenSub.index }
                else -> -1
            }

            val needStreamReload = (targetSrcIdx != activeSourceIdx) || (newExtSubUrl != desiredExternalSubUrl)

            activeSourceIdx = targetSrcIdx
            activeAudioIdx = targetAudioIdx
            activeSubIdx = targetSubIdx
            desiredEmbeddedAudioOrdinal = newAudioOrd
            desiredEmbeddedSubOrdinal = newSubOrd
            desiredExternalSubUrl = newExtSubUrl

            // Keep DetailScreen state in sync
            vm.detailSourceIdx = targetSrcIdx
            vm.detailAudioIdx = targetAudioIdx
            vm.detailSubIdx = targetSubIdx

            if (needStreamReload) {
                val resumeMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val wasPlaying = exoPlayer.playWhenReady
                val newUrl = client.buildStreamUrl(args.item.id, newSrc, args.playSessionId)
                appliedTrackOverrides = false
                playerError = ""
                isBuffering = true
                exoPlayer.setMediaItem(buildMediaItem(newUrl, newExtSubUrl))
                if (newSubOrd == -2) {
                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                }
                if (resumeMs > 0L) exoPlayer.seekTo(resumeMs)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = wasPlaying
            } else {
                // Zero-reload in-place track switch for embedded audio/subtitles
                applyInPlaceTrackOverrides(exoPlayer.currentTracks, newAudioOrd, newSubOrd, !newExtSubUrl.isNullOrBlank())
            }
        }
    }

    fun buildPayload(): PlaybackStatePayload {
        val curSrc = allSources.getOrElse(activeSourceIdx) { args.source }
        return PlaybackStatePayload(
            itemId = args.item.id,
            mediaSourceId = curSrc.id,
            playSessionId = args.playSessionId,
            positionTicks = (exoPlayer.currentPosition.coerceAtLeast(0L)) * 10_000L,
            isPaused = !exoPlayer.isPlaying
        )
    }

    // Two-stage Back: hide HUD first if visible; exit playback when HUD is hidden
    BackHandler {
        when {
            nextUpItem != null -> {
                nextUpItem = null
                vm.onPlaybackExited()
            }
            showHud && !isBuffering && playerError.isBlank() -> {
                showHud = false
                hudRowHasFocus = false
                runCatching { playerFocusRequester.requestFocus() }
            }
            else -> vm.onPlaybackExited()
        }
    }

    // Listen for playback events and initial track overrides
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (appliedTrackOverrides) return
                val hasAny = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO || it.type == C.TRACK_TYPE_TEXT }
                if (!hasAny) return
                appliedTrackOverrides = true
                applyInPlaceTrackOverrides(
                    tracks,
                    desiredEmbeddedAudioOrdinal,
                    desiredEmbeddedSubOrdinal,
                    !desiredExternalSubUrl.isNullOrBlank()
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (isBuffering) {
                    showHud = true
                    lastInteractionMs = System.currentTimeMillis()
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
            switchJob?.cancel()
            seekJob?.cancel()
            val finalPayload = buildPayload()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            scope.launch { client.reportStopped(finalPayload) }
        }
    }

    // 1s UI progress/buffer/speed poll + 10s Emby heartbeat + HUD auto-hide
    LaunchedEffect(exoPlayer) {
        var sec = 0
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
            val idleMs = System.currentTimeMillis() - lastInteractionMs
            if (showHud && !isPaused && !isBuffering && !isSwitchPending && pendingSeekMs == null && playerError.isBlank() && idleMs >= 5000L) {
                showHud = false
                hudRowHasFocus = false
                runCatching { playerFocusRequester.requestFocus() }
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

    fun scheduleSeekStep(direction: Int) {
        val cur = pendingSeekMs ?: exoPlayer.currentPosition.coerceAtLeast(0L).also {
            seekBaseMs = it
            seekStepCount = 0
        }
        seekStepCount++
        val stepMs = when {
            seekStepCount <= 4 -> 15_000L
            seekStepCount <= 10 -> 30_000L
            else -> 60_000L
        }
        val target = (cur + direction * stepMs).coerceIn(0L, durMs.coerceAtLeast(1L))
        pendingSeekMs = target
        showHud = true
        lastInteractionMs = System.currentTimeMillis()

        seekJob?.cancel()
        seekJob = scope.launch {
            delay(500L) // Commit seek once user stops pressing / holding ← or →
            val finalTarget = pendingSeekMs ?: return@launch
            pendingSeekMs = null
            seekStepCount = 0
            posMs = finalTarget
            exoPlayer.seekTo(finalTarget)
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { playerFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(playerFocusRequester)
            .focusable()
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (nextUpItem != null) return@onKeyEvent false
                if (hudRowHasFocus) {
                    if (ev.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP) {
                        showHud = false
                        hudRowHasFocus = false
                        runCatching { playerFocusRequester.requestFocus() }
                        return@onKeyEvent true
                    }
                    lastInteractionMs = System.currentTimeMillis()
                    return@onKeyEvent false
                }
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        showHud = true
                        lastInteractionMs = System.currentTimeMillis()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        scheduleSeekStep(1)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        scheduleSeekStep(-1)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        showHud = true
                        lastInteractionMs = System.currentTimeMillis()
                        scope.launch {
                            delay(40L)
                            runCatching { hudFocusRequester.requestFocus() }
                        }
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

        // Unified HUD overlay layer (top-right buffer badge + bottom control bar & track switchers)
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
                        text = (if (isPaused) "⏸ " else "▶ ") + args.item.displayTitle(),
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
                val shownAudios = shownSrc.audioStreams()
                val shownSubs = shownSrc.subtitleStreams()
                val pendingSuffix = if (isSwitchPending) " …" else ""

                val audioChipText = if (shownAudios.isEmpty()) {
                    "${I18n.t("lbl_audio")} 0/0: ${I18n.t("none_track")}"
                } else {
                    val idx = pendingAudioIdx.coerceIn(0, shownAudios.lastIndex)
                    "${I18n.t("lbl_audio")} ${idx + 1}/${shownAudios.size}: ${shownAudios[idx].label(I18n.t("tag_external"))}$pendingSuffix"
                }

                val subChipText = when {
                    shownSubs.isEmpty() -> "${I18n.t("lbl_subtitle")} 0/0: ${I18n.t("sub_off")}"
                    pendingSubIdx in shownSubs.indices ->
                        "${I18n.t("lbl_subtitle")} ${pendingSubIdx + 1}/${shownSubs.size}: ${shownSubs[pendingSubIdx].label(I18n.t("tag_external"))}$pendingSuffix"
                    else -> "${I18n.t("lbl_subtitle")} 0/${shownSubs.size}: ${I18n.t("sub_off")}$pendingSuffix"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged {
                            hudRowHasFocus = it.hasFocus
                            if (it.hasFocus) lastInteractionMs = System.currentTimeMillis()
                        },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvChip(
                        label = if (isPaused) I18n.t("btn_play_short") else I18n.t("btn_pause"),
                        onClick = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            lastInteractionMs = System.currentTimeMillis()
                        },
                        modifier = Modifier.focusRequester(hudFocusRequester)
                    )

                    if (allSources.size > 1) {
                        TvChip(
                            label = "${I18n.t("lbl_source")} ${pendingSourceIdx + 1}/${allSources.size}: ${shownSrc.displayLabel()}$pendingSuffix",
                            marquee = true,
                            onClick = {
                                val nextSrcIdx = (pendingSourceIdx + 1) % allSources.size
                                val nextSrc = allSources[nextSrcIdx]
                                val nextAudios = nextSrc.audioStreams()
                                val nextSubs = nextSrc.subtitleStreams()
                                val nextAudioIdx = nextAudios.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
                                val nextSubIdx = if (nextSubs.isEmpty()) 0 else nextSubs.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
                                pendingSourceIdx = nextSrcIdx
                                pendingAudioIdx = nextAudioIdx
                                pendingSubIdx = nextSubIdx
                                scheduleCommitSwitch(nextSrcIdx, nextAudioIdx, nextSubIdx)
                            },
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }

                    TvChip(
                        label = audioChipText,
                        marquee = true,
                        onClick = {
                            if (shownAudios.isNotEmpty()) {
                                val nextAudioIdx = (pendingAudioIdx + 1) % shownAudios.size
                                pendingAudioIdx = nextAudioIdx
                                scheduleCommitSwitch(pendingSourceIdx, nextAudioIdx, pendingSubIdx)
                            }
                        },
                        modifier = Modifier.weight(1f, fill = false)
                    )

                    TvChip(
                        label = subChipText,
                        marquee = true,
                        onClick = {
                            if (shownSubs.isNotEmpty()) {
                                val nextSubIdx = (pendingSubIdx + 1) % (shownSubs.size + 1)
                                pendingSubIdx = nextSubIdx
                                scheduleCommitSwitch(pendingSourceIdx, pendingAudioIdx, nextSubIdx)
                            }
                        },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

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

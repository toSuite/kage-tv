package com.tosuite.kagetv.ui

import android.graphics.Color as AndroidColor
import android.graphics.Typeface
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.MediaSource
import com.tosuite.kagetv.data.PlaybackStatePayload
import com.tosuite.kagetv.data.defaultAudioIndex
import com.tosuite.kagetv.data.defaultSubtitleIndex
import com.tosuite.kagetv.data.resolveTrackSelection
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
    var trackPickerOpenCol by remember { mutableStateOf<Int?>(null) }
    var isPaused by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf("") }
    var posMs by remember { mutableLongStateOf(0L) }
    var bufferedPosMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf((args.item.runTimeTicks / 10_000L).coerceAtLeast(1L)) }
    var speedBytesPerSec by remember { mutableLongStateOf(0L) }
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var hudHideDelayMs by remember { mutableLongStateOf(1000L) }

    // Next-episode pre-end overlay (triggers <= 30s left) & double-Back exit state
    val nextUpFocusRequester = remember { FocusRequester() }
    var nextUpItem by remember(args.item.id) { mutableStateOf<EmbyItem?>(null) }
    var nextUpFetched by remember(args.item.id) { mutableStateOf(false) }
    var nextUpDismissed by remember(args.item.id) { mutableStateOf(false) }
    var playbackEnded by remember(args.item.id) { mutableStateOf(false) }
    var nextUpCountdown by remember(args.item.id) { mutableIntStateOf(5) }
    var completedHandled by remember(args.item.id) { mutableStateOf(false) }
    var showBackExitHint by remember { mutableStateOf(false) }
    var backHintJob by remember { mutableStateOf<Job?>(null) }

    val remainingMs = (durMs - posMs).coerceAtLeast(0L)
    val inPreEndWindow = durMs > 45_000L && remainingMs in 0L..30_000L
    val showNextCard = nextUpItem != null && !showHud && (playbackEnded || (inPreEndWindow && !nextUpDismissed))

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
        // Downmix multi-channel (3..8ch) decoded PCM to 2.0 stereo using explicit ITU-R matrices
        // so Amlogic TV boxes route through the reliable PRIMARY mixer instead of stalling on PCM_DIRECT 5.1.
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val downmixer = ChannelMixingAudioProcessor().apply {
                    // 1ch & 2ch identity passthrough
                    putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(1f)))
                    putChannelMixingMatrix(ChannelMixingMatrix(2, 2, floatArrayOf(1f, 0f, 0f, 1f)))
                    // 3ch (L, R, C) -> 2ch
                    putChannelMixingMatrix(
                        ChannelMixingMatrix(3, 2, floatArrayOf(0.58f, 0f, 0f, 0.58f, 0.41f, 0.41f))
                    )
                    // 4ch (L, R, Ls, Rs) -> 2ch
                    putChannelMixingMatrix(
                        ChannelMixingMatrix(4, 2, floatArrayOf(0.58f, 0f, 0f, 0.58f, 0.41f, 0f, 0f, 0.41f))
                    )
                    // 5ch (L, R, C, Ls, Rs) -> 2ch
                    putChannelMixingMatrix(
                        ChannelMixingMatrix(
                            5, 2,
                            floatArrayOf(0.50f, 0f, 0f, 0.50f, 0.354f, 0.354f, 0.354f, 0f, 0f, 0.354f)
                        )
                    )
                    // 6ch (5.1: L, R, C, LFE, Ls, Rs) -> 2ch
                    putChannelMixingMatrix(
                        ChannelMixingMatrix(
                            6, 2,
                            floatArrayOf(
                                0.50f, 0f,
                                0f, 0.50f,
                                0.354f, 0.354f,
                                0f, 0f,
                                0.354f, 0f,
                                0f, 0.354f
                            )
                        )
                    )
                    // 7ch (6.1: L, R, C, LFE, Ls, Rs, Cs) -> 2ch
                    putChannelMixingMatrix(
                        ChannelMixingMatrix(
                            7, 2,
                            floatArrayOf(
                                0.44f, 0f,
                                0f, 0.44f,
                                0.31f, 0.31f,
                                0f, 0f,
                                0.31f, 0f,
                                0f, 0.31f,
                                0.25f, 0.25f
                            )
                        )
                    )
                    // 8ch (7.1: L, R, C, LFE, Ls, Rs, Lrs, Rrs) -> 2ch
                    putChannelMixingMatrix(
                        ChannelMixingMatrix(
                            8, 2,
                            floatArrayOf(
                                0.42f, 0f,
                                0f, 0.42f,
                                0.30f, 0.30f,
                                0f, 0f,
                                0.30f, 0f,
                                0f, 0.30f,
                                0.30f, 0f,
                                0f, 0.30f
                            )
                        )
                    )
                }
                return DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(downmixer))
                    .build()
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)

        // Fault-tolerant subtitle parser wrapper: skips malformed ASS/SRT/PGS cues
        // instead of crashing MKV extraction and killing video playback.
        val defaultSubFactory = DefaultSubtitleParserFactory()
        val safeSubFactory = object : SubtitleParser.Factory {
            override fun supportsFormat(format: Format): Boolean = defaultSubFactory.supportsFormat(format)
            override fun getCueReplacementBehavior(format: Format): Int = defaultSubFactory.getCueReplacementBehavior(format)
            override fun create(format: Format): SubtitleParser {
                val delegate = defaultSubFactory.create(format)
                return object : SubtitleParser {
                    override fun getCueReplacementBehavior(): Int = delegate.cueReplacementBehavior
                    override fun parse(
                        data: ByteArray,
                        offset: Int,
                        length: Int,
                        outputOptions: SubtitleParser.OutputOptions,
                        output: Consumer<CuesWithTiming>
                    ) {
                        runCatching { delegate.parse(data, offset, length, outputOptions, output) }
                    }
                    override fun reset() {
                        runCatching { delegate.reset() }
                    }
                }
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setSubtitleParserFactory(safeSubFactory)

        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setMediaItem(buildMediaItem(args.streamUrl, args.externalSubUrl))
                if (args.embeddedSubOrdinal == -2) {
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                }
                val startMs = if (args.startFromBeginning) 0L else args.item.userData.playbackPositionTicks / 10_000L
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

    fun commitTrackSwitchNow(targetSrcIdx: Int, targetAudioIdx: Int, targetSubIdx: Int) {
        lastInteractionMs = System.currentTimeMillis()
        hudHideDelayMs = 2000L
        switchJob?.cancel()
        isSwitchPending = false

        if (targetSrcIdx == activeSourceIdx && targetAudioIdx == activeAudioIdx && targetSubIdx == activeSubIdx) {
            return
        }

        val newSrc: MediaSource = allSources.getOrElse(targetSrcIdx) { allSources.first() }
        val resolved = resolveTrackSelection(newSrc, targetAudioIdx, targetSubIdx, useSelectedTracks = true)
        val newAudioOrd = resolved.embeddedAudioOrdinal
        val newSubOrd = resolved.embeddedSubOrdinal
        val newExtSubUrl = resolved.chosenSub?.let { client.buildExternalSubtitleUrl(it) }

        val needStreamReload = (targetSrcIdx != activeSourceIdx) || (newExtSubUrl != desiredExternalSubUrl)

        activeSourceIdx = targetSrcIdx
        activeAudioIdx = targetAudioIdx
        activeSubIdx = targetSubIdx
        desiredEmbeddedAudioOrdinal = newAudioOrd
        desiredEmbeddedSubOrdinal = newSubOrd
        desiredExternalSubUrl = newExtSubUrl

        vm.recordPlaybackTrackSelection(args.item, allSources, targetSrcIdx, targetAudioIdx, targetSubIdx)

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
            applyInPlaceTrackOverrides(exoPlayer.currentTracks, newAudioOrd, newSubOrd, !newExtSubUrl.isNullOrBlank())
        }
    }

    fun buildPayload(): PlaybackStatePayload {
        val curSrc = allSources.getOrElse(activeSourceIdx) { args.source }
        val resolved = resolveTrackSelection(curSrc, activeAudioIdx, activeSubIdx, useSelectedTracks = true)
        return PlaybackStatePayload(
            itemId = args.item.id,
            mediaSourceId = curSrc.id,
            playSessionId = args.playSessionId,
            positionTicks = (exoPlayer.currentPosition.coerceAtLeast(0L)) * 10_000L,
            audioStreamIndex = resolved.chosenAudio?.index,
            subtitleStreamIndex = if (resolved.embeddedSubOrdinal == -2) -1 else resolved.chosenSub?.index,
            isPaused = !exoPlayer.isPlaying
        )
    }

    fun exitPlayer(completed: Boolean = playbackEnded) {
        val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val totalDur = exoPlayer.duration.takeIf { it > 0L } ?: durMs
        vm.onPlaybackExited(
            playedItem = args.item,
            positionMs = curPos,
            durationMs = totalDur,
            completed = completed,
            nextEpisode = nextUpItem
        )
    }

    // Unified Back handling: HUD -> Next card (while playing) -> Double-Back exit toast
    BackHandler {
        when {
            playbackEnded -> exitPlayer(completed = true)
            showHud && !isBuffering && playerError.isBlank() -> {
                showHud = false
                hudRowHasFocus = false
                scope.launch { playerFocusRequester.requestFocusSafely() }
            }
            showNextCard -> {
                nextUpDismissed = true
                scope.launch { playerFocusRequester.requestFocusSafely() }
            }
            isBuffering || playerError.isNotBlank() -> exitPlayer(completed = false)
            showBackExitHint -> {
                backHintJob?.cancel()
                showBackExitHint = false
                exitPlayer(completed = false)
            }
            else -> {
                showBackExitHint = true
                backHintJob?.cancel()
                backHintJob = scope.launch {
                    delay(2500L)
                    showBackExitHint = false
                }
            }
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
                } else if (playbackState == Player.STATE_READY && exoPlayer.playWhenReady &&
                    !hudRowHasFocus && !isSwitchPending && pendingSeekMs == null
                ) {
                    hudHideDelayMs = 1000L
                    lastInteractionMs = System.currentTimeMillis()
                }
                if (playbackState == Player.STATE_ENDED && !completedHandled) {
                    completedHandled = true
                    playbackEnded = true
                    nextUpDismissed = false
                    showHud = false
                    scope.launch {
                        client.reportStopped(buildPayload())
                        if (args.item.type == "Episode" && args.item.seriesId.isNotBlank()) {
                            val next = nextUpItem ?: runCatching { client.getNextEpisode(args.item) }.getOrNull()
                            if (next != null) {
                                nextUpItem = next
                                nextUpCountdown = 5
                                return@launch
                            }
                        }
                        exitPlayer(completed = true)
                    }
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                isPaused = !playWhenReady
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
            backHintJob?.cancel()
            val finalPayload = buildPayload()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            scope.launch { client.reportStopped(finalPayload) }
        }
    }

    // 1s UI progress/buffer/speed poll + 10s Emby heartbeat + 30s pre-end Next Episode fetch + HUD auto-hide
    LaunchedEffect(exoPlayer) {
        var sec = 0
        val uid = Process.myUid()
        var lastRxBytes = TrafficStats.getUidRxBytes(uid).coerceAtLeast(0L)
        val hbSec = vm.cfg.heartbeatSec.coerceAtLeast(5)
        while (true) {
            delay(1000L)
            if (playbackEnded) continue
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
            // Pre-fetch next episode when <= 30s remain
            val leftMs = (durMs - posMs).coerceAtLeast(0L)
            if (args.item.type == "Episode" && args.item.seriesId.isNotBlank() &&
                durMs > 45_000L && leftMs in 1L..30_000L && !nextUpFetched
            ) {
                nextUpFetched = true
                scope.launch {
                    nextUpItem = runCatching { client.getNextEpisode(args.item) }.getOrNull()
                }
            }
            val idleMs = System.currentTimeMillis() - lastInteractionMs
            if (showHud && trackPickerOpenCol == null && !isPaused && !isBuffering && !isSwitchPending && pendingSeekMs == null && playerError.isBlank() && idleMs >= hudHideDelayMs) {
                showHud = false
                hudRowHasFocus = false
                runCatching { playerFocusRequester.requestFocus() }
            }
        }
    }

    // Move focus to NextEpisodeCard when it appears; return to player when dismissed
    LaunchedEffect(showNextCard) {
        if (showNextCard) {
            nextUpFocusRequester.requestFocusSafely()
        } else if (!showHud) {
            playerFocusRequester.requestFocusSafely()
        }
    }

    // Auto-play countdown ONLY when episode has ended AND autoPlayNext is enabled;
    // otherwise stay parked on NextEpisodeCard waiting for user selection.
    LaunchedEffect(playbackEnded, nextUpItem, vm.cfg.autoPlayNext) {
        val next = nextUpItem ?: return@LaunchedEffect
        if (!playbackEnded || !vm.cfg.autoPlayNext) return@LaunchedEffect
        for (s in 5 downTo 1) {
            nextUpCountdown = s
            delay(1000L)
            if (nextUpItem == null || !vm.cfg.autoPlayNext) return@LaunchedEffect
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
            hudHideDelayMs = if (!isPaused && !hudRowHasFocus) 1500L else 5000L
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    fun hideHudImmediately() {
        showHud = false
        hudRowHasFocus = false
        runCatching { playerFocusRequester.requestFocus() }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
            showHud = true
            hudHideDelayMs = 5000L
            lastInteractionMs = System.currentTimeMillis()
        } else {
            exoPlayer.play()
            hideHudImmediately()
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
                if (showNextCard) return@onKeyEvent false
                // Dedicated remote media keys work regardless of whether HUD controls have focus
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        togglePlayPause()
                        return@onKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PLAY -> {
                        exoPlayer.play()
                        hideHudImmediately()
                        return@onKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        exoPlayer.pause()
                        showHud = true
                        hudHideDelayMs = 5000L
                        lastInteractionMs = System.currentTimeMillis()
                        return@onKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        scheduleSeekStep(1)
                        return@onKeyEvent true
                    }
                    AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                        scheduleSeekStep(-1)
                        return@onKeyEvent true
                    }
                }
                if (hudRowHasFocus) {
                    hudHideDelayMs = 5000L
                    lastInteractionMs = System.currentTimeMillis()
                    return@onKeyEvent false
                }
                when (ev.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER -> {
                        togglePlayPause()
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                        scheduleSeekStep(1)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                        scheduleSeekStep(-1)
                        true
                    }
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> {
                        showHud = true
                        hudHideDelayMs = 5000L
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
                    subtitleView?.setStyle(
                        CaptionStyleCompat(
                            AndroidColor.WHITE,
                            AndroidColor.TRANSPARENT,
                            AndroidColor.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            AndroidColor.BLACK,
                            Typeface.DEFAULT_BOLD
                        )
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Unified HUD overlay layer (top-right buffer badge + bottom control bar & track switchers)
        if (showHud && !playbackEnded) {
            val shownSrc = allSources.getOrElse(pendingSourceIdx) { allSources.first() }
            PlayerHudOverlay(
                title = args.item.displayTitle(),
                isPaused = isPaused,
                isBuffering = isBuffering,
                posMs = posMs,
                bufferedPosMs = bufferedPosMs,
                durMs = durMs,
                speedBytesPerSec = speedBytesPerSec,
                pendingSeekMs = pendingSeekMs,
                seekBaseMs = seekBaseMs,
                allSources = allSources,
                pendingSourceIdx = pendingSourceIdx,
                pendingAudioIdx = pendingAudioIdx,
                pendingSubIdx = pendingSubIdx,
                isSwitchPending = isSwitchPending,
                playerError = playerError,
                hudFocusRequester = hudFocusRequester,
                onHudFocusChanged = { hasFocus ->
                    hudRowHasFocus = hasFocus
                    if (hasFocus) {
                        hudHideDelayMs = 5000L
                        lastInteractionMs = System.currentTimeMillis()
                    }
                },
                onTogglePause = { togglePlayPause() },
                onOpenTrackPicker = { colIdx ->
                    pendingSourceIdx = activeSourceIdx
                    pendingAudioIdx = activeAudioIdx
                    pendingSubIdx = activeSubIdx
                    showHud = true
                    lastInteractionMs = System.currentTimeMillis()
                    trackPickerOpenCol = colIdx
                }
            )
        }

        // Upward-anchored 3-column batch track picker (Source / Audio / Subtitle)
        val openTrackCol = trackPickerOpenCol
        if (openTrackCol != null && allSources.isNotEmpty() && !playbackEnded) {
            MultiColumnPickerOverlay(
                columns = buildTrackPickerColumns(allSources, pendingSourceIdx, pendingAudioIdx, pendingSubIdx),
                initialColumn = openTrackCol,
                alignment = androidx.compose.ui.Alignment.BottomCenter,
                outerPadding = PaddingValues(bottom = 122.dp, start = 36.dp, end = 36.dp, top = 24.dp),
                onDraftChange = { colIdx, optIdx ->
                    lastInteractionMs = System.currentTimeMillis()
                    when (colIdx) {
                        0 -> {
                            val safeSrc = optIdx.coerceIn(0, allSources.lastIndex)
                            pendingSourceIdx = safeSrc
                            pendingAudioIdx = defaultAudioIndex(allSources[safeSrc])
                            pendingSubIdx = defaultSubtitleIndex(allSources[safeSrc])
                        }
                        1 -> pendingAudioIdx = optIdx
                        2 -> pendingSubIdx = optIdx
                    }
                },
                onCommit = {
                    val s = pendingSourceIdx
                    val a = pendingAudioIdx
                    val sub = pendingSubIdx
                    trackPickerOpenCol = null
                    commitTrackSwitchNow(s, a, sub)
                    scope.launch { hudFocusRequester.requestFocusSafely() }
                },
                onDismiss = {
                    pendingSourceIdx = activeSourceIdx
                    pendingAudioIdx = activeAudioIdx
                    pendingSubIdx = activeSubIdx
                    trackPickerOpenCol = null
                    lastInteractionMs = System.currentTimeMillis()
                    scope.launch { hudFocusRequester.requestFocusSafely() }
                }
            )
        }

        // Bottom-right Next Episode card (triggers <= 30s left; stays parked on end if auto-play is off)
        val next = nextUpItem
        if (showNextCard && next != null) {
            NextEpisodeCard(
                nextItem = next,
                remainingSec = (remainingMs / 1000L).toInt(),
                playbackEnded = playbackEnded,
                autoPlayEnabled = vm.cfg.autoPlayNext,
                countdownSec = nextUpCountdown,
                focusRequester = nextUpFocusRequester,
                onPlayNext = { vm.playNextEpisode(next) },
                onEnableBingeAndPlay = {
                    vm.setAutoPlayNext(true)
                    vm.playNextEpisode(next)
                },
                onExit = {
                    val savedNext = nextUpItem
                    val curPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val totalDur = exoPlayer.duration.takeIf { it > 0L } ?: durMs
                    nextUpItem = null
                    vm.onPlaybackExited(
                        playedItem = args.item,
                        positionMs = curPos,
                        durationMs = totalDur,
                        completed = playbackEnded,
                        nextEpisode = savedNext
                    )
                }
            )
        }

        // Double-Back exit confirmation pill toast (bottom-center)
        if (showBackExitHint && !showHud && !showNextCard) {
            BackExitToast()
        }
    }
}

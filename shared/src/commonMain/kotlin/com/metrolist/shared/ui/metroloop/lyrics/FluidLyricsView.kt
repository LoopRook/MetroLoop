/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25). A start-aligned list: the lit line sits near the top, the rest fade, blur and shrink with their
 * distance from it, instrumental gaps show three dots, duets use lanes. Word-synced lines are drawn by Metrolist's own word
 * animation, so the user's wipe choice keeps working. Style design after Obsidian Music v3.5.1 by Varun
 * (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 *
 * Not drawn here, by design for v1: text selection and sharing, the offset editor, and the translation shimmer. Metrolist's own view
 * still has them (switch the style back, or use landscape).
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.api.lyrics.LyricsUtils
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.local
import com.metrolist.shared.generated.resources.lyrics_not_found
import com.metrolist.shared.generated.resources.lyrics_provided_by
import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.lyricsProviderUrl
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.repository.isLocalLyricsProvider
import com.metrolist.shared.settings.MetroLoopToggle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.rememberSmoothLyricsPositionState
import com.metrolist.shared.ui.components.lyrics.resolveLyricsTextColor
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.buildStyledRows
import com.metrolist.shared.ui.player.LocalPlayerPlatform
import com.metrolist.shared.ui.player.LocalPlayerPositionActive
import com.metrolist.shared.ui.player.LyricsViewWithPosition
import com.metrolist.shared.ui.player.collectWhilePlayerActive
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.ui.utils.supportsNativeBlur
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.stringResource
import kotlin.time.TimeSource

/** True now that the Fluid renderer is built. Flipped in the same change that implemented [FluidLyricsView]. */
internal val FluidLyricsReady: Boolean get() = true

private const val TEXT_MEASURER_CACHE = 384

@Composable
internal fun FluidLyricsView(params: LyricsHostParams) {
    val viewModel = params.viewModel
    val uiState by viewModel.uiState.collectWhilePlayerActive(LocalPlayerPositionActive.current)
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val playback =
        LyricsPlayback(
            songKey = uiState.currentSong?.id,
            isPlaying = uiState.isPlaying,
            playbackSpeed = playbackSpeed,
            positionFlow = viewModel.currentPosition,
            positionReader = viewModel::currentPositionMs,
            active = LocalPlayerPositionActive.current,
            isCasting = params.isCasting,
            isBuffering = params.isBuffering,
            providerUrl = lyricsProviderUrl(params.provider, uiState.lyricsMeta?.sourceId, uiState.lyricsMeta?.lyricSource),
            shareLyrics = LocalPlayerPlatform.current.lyricsShareAction(viewModel),
        )
    FluidLyrics(
        params.lyrics,
        params.agents,
        params.provider,
        params.timingOffsetMs,
        params.onSeek,
        params.textColor,
        playback,
        params.modifier,
    ) {
        // Nothing the style can draw (the host gates this already, so this is a safety net): Metrolist's own view.
        LyricsViewWithPosition(
            viewModel = viewModel,
            lyrics = params.lyrics,
            songwriters = params.songwriters,
            agents = params.agents,
            provider = params.provider,
            timingOffsetMs = params.timingOffsetMs,
            onSeek = params.onSeek,
            isLoading = params.isLoading,
            textColor = params.textColor,
            isCasting = params.isCasting,
            isBuffering = params.isBuffering,
            hostIsPhonePortrait = false,
            modifier = params.modifier,
        )
    }
}

/**
 * The Fluid list itself, fed by [playback] instead of the player's view model, so the Lyrics settings preview can draw it with its
 * own clock (T32). [fallback] draws when there is no line the style can show.
 */
@Composable
internal fun FluidLyrics(
    lyrics: List<LyricsEntry>,
    agents: Map<String, AgentInfo>,
    provider: String?,
    timingOffsetMs: Int,
    onSeek: (Long, PlaybackSeekSource) -> Unit,
    textColorIn: Color,
    playback: LyricsPlayback,
    modifier: Modifier,
    fallback: @Composable () -> Unit,
) {
    val noLyricsText = stringResource(Res.string.lyrics_not_found)
    val globalOffsetMs = Settings.shared.globalLyricsOffsetMs
    val respectAgents = Settings.shared.respectAgentPositioning
    val rows =
        remember(lyrics, agents, timingOffsetMs, globalOffsetMs, respectAgents, noLyricsText) {
            buildStyledRows(
                entries = lyrics,
                agents = agents,
                songOffsetMs = timingOffsetMs,
                globalOffsetMs = globalOffsetMs,
                trackDurationMs = null,
                respectAgents = respectAgents,
                placeholderTexts = listOf(noLyricsText),
            )
        }
    if (rows.isEmpty()) {
        fallback()
        return
    }

    val songKey = playback.songKey
    val isVisible = playback.active
    val positionState =
        rememberSmoothLyricsPositionState(
            positionFlow = playback.positionFlow,
            isPlaying = playback.isPlaying,
            songId = songKey,
            playbackSpeed = playback.playbackSpeed,
            isCasting = playback.isCasting,
            isBuffering = playback.isBuffering,
            enabled = isVisible,
            positionReader = playback.positionReader,
        )
    val positionMs: () -> Long = remember(positionState) { { positionState.longValue } }

    val lyricOffsetMs =
        remember(timingOffsetMs, globalOffsetMs) { LyricsUtils.combinedLyricsOffsetMs(timingOffsetMs, globalOffsetMs) }
    val activeMask by remember(rows) { derivedStateOf { fluidActiveMask(rows, positionState.longValue) } }
    val primaryIndex by remember(rows) { derivedStateOf { fluidPrimaryIndex(rows, positionState.longValue) } }
    val focusIndex by remember(rows) { derivedStateOf { fluidFocusIndex(rows, positionState.longValue) } }
    val songHasEndLane = remember(rows) { fluidSongHasEndLane(rows) }

    val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val reducedMotion = rememberReducedMotion() || motionScale == 0f
    val latestReducedMotion by rememberUpdatedState(reducedMotion)

    val initialFocus = remember(rows, songKey) { fluidFocusIndex(rows, playback.positionReader()) }
    val listState = key(songKey, rows) { rememberLazyListState(initialFirstVisibleItemIndex = initialFocus) }
    val cascade = remember(songKey, rows) { FluidCascade() }

    // Browse: a drag pauses the follow and the blur. It ends 600 ms after the touch with the lit row on screen (5 s otherwise).
    val dragged by listState.interactionSource.collectIsDraggedAsState()
    var browsing by remember(songKey, rows) { mutableStateOf(false) }
    LaunchedEffect(dragged, songKey, rows) {
        if (dragged) {
            browsing = true
            return@LaunchedEffect
        }
        if (!browsing) return@LaunchedEffect
        var mark = TimeSource.Monotonic.markNow()
        while (browsing) {
            delay(100)
            if (listState.isScrollInProgress) mark = TimeSource.Monotonic.markNow()
            if (fluidBrowseShouldEnd(mark.elapsedNow().inWholeMilliseconds, listState.isRowVisible(primaryIndex))) browsing = false
        }
    }

    val follow = Settings.shared.lyricsAutoScroll && !browsing && isVisible
    LaunchedEffect(rows, songKey, follow) {
        if (!follow) return@LaunchedEffect
        snapshotFlow { focusIndex }.collectLatest { index ->
            val lead = fluidScrollLeadMs(rows, fluidLatestStarted(rows, positionState.longValue))
            runFluidScroll(listState, index, lead, latestReducedMotion, cascade)
        }
    }

    val textColor = resolveLyricsTextColor(textColorIn)
    val textMeasurer = rememberTextMeasurer(cacheSize = TEXT_MEASURER_CACHE)
    val sizeScale = (Settings.shared.lyricsTextSize / FluidSpec.TEXT_SIZE_REFERENCE_SP).coerceIn(0.5f, 2f)
    val blurEnabled = Settings.shared.metroLoopLyricsBlur != MetroLoopToggle.OFF
    val platformBlur = supportsNativeBlur()
    val seekEnabled = Settings.shared.lyricsClickToSeek
    // Long press shares or copies the line through the same platform action Metrolist's own view uses (null where there is none).
    val shareLyrics = playback.shareLyrics
    val uriHandler = LocalUriHandler.current
    val providerUrl = playback.providerUrl
    val displayedProvider = if (isLocalLyricsProvider(provider)) stringResource(Res.string.local) else provider

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val focusTop = minOf(FluidSpec.FOCUS_TOP_DP.dp, maxHeight * FluidSpec.FOCUS_TOP_MAX_FRACTION)
        val bottomPadding = maxHeight * FluidSpec.BOTTOM_PADDING_FRACTION

        // The edge fade needs a full-list offscreen layer. Skip it where that is the costly part: phones without native blur (older,
        // weaker GPUs) and when motion is reduced. The brush is built once, not per frame.
        val edgeFade = platformBlur && !reducedMotion
        val fadeBrush =
            remember {
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    FluidSpec.FADE_TOP_END to Color.Black,
                    FluidSpec.FADE_BOTTOM_START to Color.Black,
                    1f to Color.Transparent,
                )
            }

        LazyColumn(
            state = listState,
            contentPadding =
                PaddingValues(
                    start = FluidSpec.LIST_START_PADDING_DP.dp,
                    // The row's own room is above its text, so the text (not the row) lands on the focus position.
                    top = (focusTop - FluidSpec.GLOW_ROOM_DP.dp).coerceAtLeast(0.dp),
                    end = FluidSpec.LIST_END_PADDING_DP.dp,
                    bottom = bottomPadding,
                ),
            modifier =
                Modifier
                    .fillMaxSize()
                    .then(
                        if (edgeFade) {
                            Modifier
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                                }
                        } else {
                            Modifier
                        },
                    ),
        ) {
            items(count = rows.size, key = { it }) { index ->
                val active = fluidIsActive(activeMask, index)
                val distance = fluidVisualDistance(index, primaryIndex, active)
                val cascadeShift = Modifier.graphicsLayer { translationY = cascade.offsetFor(index) }
                when (val row = rows[index]) {
                    is StyledRow.Line -> {
                        FluidLineItem(
                            line = row.line,
                            entry = lyrics.getOrNull(row.line.index),
                            isActive = active,
                            distance = distance,
                            browsing = browsing,
                            blurEnabled = blurEnabled,
                            platformBlur = platformBlur,
                            songHasEndLane = songHasEndLane,
                            lyricOffsetMs = lyricOffsetMs,
                            positionMs = positionMs,
                            isPlaying = playback.isPlaying,
                            textColor = textColor,
                            textMeasurer = textMeasurer,
                            sizeScale = sizeScale,
                            seekEnabled = seekEnabled,
                            onClick = { seekTo(onSeek, row.line.startMs, index, "line") { browsing = false } },
                            onLongClick = shareLyrics,
                            modifier = cascadeShift,
                        )
                    }

                    is StyledRow.Gap -> {
                        FluidGapRow(
                            startMs = row.startMs,
                            endMs = row.endMs,
                            active = active,
                            positionMs = positionMs,
                            color = textColor,
                            seekEnabled = seekEnabled,
                            onClick = { seekTo(onSeek, row.startMs, index, "gap") { browsing = false } },
                            modifier = cascadeShift,
                        )
                    }
                }
            }
            val provider = displayedProvider?.takeIf { it.isNotBlank() }
            if (provider != null) {
                item(key = "provider") {
                    Text(
                        text = stringResource(Res.string.lyrics_provided_by, provider),
                        color = textColor.copy(alpha = textColor.alpha * 0.5f),
                        fontSize = 12.sp,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .then(if (providerUrl != null) Modifier.clickable { uriHandler.openUri(providerUrl) } else Modifier)
                                .padding(start = FluidSpec.GLOW_ROOM_DP.dp, top = 24.dp),
                    )
                }
            }
        }
    }
}

private inline fun seekTo(
    onSeek: (Long, PlaybackSeekSource) -> Unit,
    positionMs: Long,
    rowIndex: Int,
    kind: String,
    afterSeek: () -> Unit,
) {
    afterSeek()
    onSeek(
        positionMs,
        PlaybackSeekSource("lyrics_tap", mapOf("style" to "fluid", "rowIndex" to rowIndex.toString(), "rowKind" to kind)),
    )
}

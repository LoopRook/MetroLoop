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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.api.lyrics.LyricsUtils
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.local
import com.metrolist.shared.generated.resources.lyrics_not_found
import com.metrolist.shared.generated.resources.lyrics_provided_by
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
    val noLyricsText = stringResource(Res.string.lyrics_not_found)
    val globalOffsetMs = Settings.shared.globalLyricsOffsetMs
    val respectAgents = Settings.shared.respectAgentPositioning
    val rows =
        remember(params.lyrics, params.agents, params.timingOffsetMs, globalOffsetMs, respectAgents, noLyricsText) {
            buildStyledRows(
                entries = params.lyrics,
                agents = params.agents,
                songOffsetMs = params.timingOffsetMs,
                globalOffsetMs = globalOffsetMs,
                trackDurationMs = null,
                respectAgents = respectAgents,
                placeholderTexts = listOf(noLyricsText),
            )
        }
    if (rows.isEmpty()) {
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
        return
    }

    val songKey = uiState.currentSong?.id
    val isVisible = LocalPlayerPositionActive.current
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val positionState =
        rememberSmoothLyricsPositionState(
            positionFlow = viewModel.currentPosition,
            isPlaying = uiState.isPlaying,
            songId = songKey,
            playbackSpeed = playbackSpeed,
            isCasting = params.isCasting,
            isBuffering = params.isBuffering,
            enabled = isVisible,
            positionReader = viewModel::currentPositionMs,
        )
    val positionMs: () -> Long = remember(positionState) { { positionState.longValue } }

    val lyricOffsetMs =
        remember(params.timingOffsetMs, globalOffsetMs) { LyricsUtils.combinedLyricsOffsetMs(params.timingOffsetMs, globalOffsetMs) }
    val activeMask by remember(rows) { derivedStateOf { fluidActiveMask(rows, positionState.longValue) } }
    val primaryIndex by remember(rows) { derivedStateOf { fluidPrimaryIndex(rows, positionState.longValue) } }
    val focusIndex by remember(rows) { derivedStateOf { fluidFocusIndex(rows, positionState.longValue) } }
    val songHasEndLane = remember(rows) { fluidSongHasEndLane(rows) }

    val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val reducedMotion = rememberReducedMotion() || motionScale == 0f
    val latestReducedMotion by rememberUpdatedState(reducedMotion)

    val initialFocus = remember(rows, songKey) { fluidFocusIndex(rows, viewModel.currentPositionMs()) }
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

    val textColor = resolveLyricsTextColor(params.textColor)
    val textMeasurer = rememberTextMeasurer(cacheSize = TEXT_MEASURER_CACHE)
    val sizeScale = (Settings.shared.lyricsTextSize / FluidSpec.TEXT_SIZE_REFERENCE_SP).coerceIn(0.5f, 2f)
    val blurEnabled = Settings.shared.metroLoopLyricsBlur != MetroLoopToggle.OFF
    val platformBlur = supportsNativeBlur()
    val seekEnabled = Settings.shared.lyricsClickToSeek
    // Long press shares or copies the line through the same platform action Metrolist's own view uses (null where there is none).
    val shareLyrics = LocalPlayerPlatform.current.lyricsShareAction(viewModel)
    val uriHandler = LocalUriHandler.current
    val providerUrl = lyricsProviderUrl(params.provider, uiState.lyricsMeta?.sourceId, uiState.lyricsMeta?.lyricSource)
    val displayedProvider = if (isLocalLyricsProvider(params.provider)) stringResource(Res.string.local) else params.provider
    val density = LocalDensity.current

    BoxWithConstraints(modifier = params.modifier.fillMaxSize()) {
        val heightPx = with(density) { maxHeight.toPx() }
        val focusTop = minOf(FluidSpec.FOCUS_TOP_DP.dp, maxHeight * FluidSpec.FOCUS_TOP_MAX_FRACTION)
        val bottomPadding = maxHeight * FluidSpec.BOTTOM_PADDING_FRACTION
        val fadePx = with(density) { FluidSpec.FADE_DP.dp.toPx() }
        val fadeFraction = (fadePx / heightPx.coerceAtLeast(1f)).coerceIn(0.02f, 0.2f)

        // The edge fade needs a full-list offscreen layer. Skip it where that is the costly part: phones without native blur (older,
        // weaker GPUs) and when motion is reduced. The brush is built once per size, not per frame.
        val edgeFade = platformBlur && !reducedMotion
        val fadeBrush =
            remember(fadeFraction) {
                Brush.verticalGradient(
                    colorStops =
                        arrayOf(
                            0f to Color.Transparent,
                            fadeFraction * 0.5f to Color.Black.copy(alpha = 0.12f),
                            fadeFraction to Color.Black.copy(alpha = 0.86f),
                            fadeFraction * 1.4f to Color.Black,
                            1f - fadeFraction * 1.4f to Color.Black,
                            1f - fadeFraction to Color.Black.copy(alpha = 0.86f),
                            1f - fadeFraction * 0.5f to Color.Black.copy(alpha = 0.12f),
                            1f to Color.Transparent,
                        ),
                )
            }

        LazyColumn(
            state = listState,
            contentPadding =
                PaddingValues(
                    start = FluidSpec.LIST_START_PADDING_DP.dp,
                    top = focusTop,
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
                            entry = params.lyrics.getOrNull(row.line.index),
                            isActive = active,
                            distance = distance,
                            browsing = browsing,
                            blurEnabled = blurEnabled,
                            platformBlur = platformBlur,
                            songHasEndLane = songHasEndLane,
                            lyricOffsetMs = lyricOffsetMs,
                            positionMs = positionMs,
                            isPlaying = uiState.isPlaying,
                            textColor = textColor,
                            textMeasurer = textMeasurer,
                            sizeScale = sizeScale,
                            seekEnabled = seekEnabled,
                            onClick = { seekTo(params, row.line.startMs, index, "line") { browsing = false } },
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
                            onClick = { seekTo(params, row.startMs, index, "gap") { browsing = false } },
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
    params: LyricsHostParams,
    positionMs: Long,
    rowIndex: Int,
    kind: String,
    afterSeek: () -> Unit,
) {
    afterSeek()
    params.onSeek(
        positionMs,
        PlaybackSeekSource("lyrics_tap", mapOf("style" to "fluid", "rowIndex" to rowIndex.toString(), "rowKind" to kind)),
    )
}

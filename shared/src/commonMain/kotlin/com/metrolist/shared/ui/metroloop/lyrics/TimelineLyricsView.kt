/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Timeline lyrics style (T29). The lyrics as a ribbon: each phrase is a coloured track with its words on it, phrases climb in
 * a staircase joined by S-shaped connectors, and a ring rides the track under the words being sung while the camera follows
 * it. The style draws its own backdrop behind the player (see timeline/TimelineBackdrop.kt). Style design after Obsidian Music
 * v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 *
 * Not drawn here, by design for v1: translation and romanization lines (plan Q6), the provider footer, the offset editor and
 * text selection. Metrolist's own view still has them (switch the style back, or use landscape).
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.lyrics_not_found
import com.metrolist.shared.generated.resources.metroloop_lyrics_instrumental_break
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.rememberSmoothLyricsPositionState
import com.metrolist.shared.ui.components.lyrics.resolveLyricsTextColor
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsTypeRules
import com.metrolist.shared.ui.metroloop.lyrics.core.rememberInterFontFamily
import com.metrolist.shared.ui.metroloop.lyrics.timeline.LyricsBackdropSignal
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TIMELINE_NO_HIT
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineDrawCache
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelinePlan
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineStage
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineTextCache
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineViewSpec
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineWorldLayout
import com.metrolist.shared.ui.metroloop.lyrics.timeline.buildTimelinePlan
import com.metrolist.shared.ui.metroloop.lyrics.timeline.drawTimelineRibbon
import com.metrolist.shared.ui.metroloop.lyrics.timeline.drawTimelineWords
import com.metrolist.shared.ui.metroloop.lyrics.timeline.rememberTimelinePalette
import com.metrolist.shared.ui.metroloop.lyrics.timeline.resolveTimelineMetrics
import com.metrolist.shared.ui.metroloop.lyrics.timeline.timelineHitPhrase
import com.metrolist.shared.ui.metroloop.lyrics.timeline.timelineHitWord
import com.metrolist.shared.ui.metroloop.lyrics.timeline.timelineSeekTargetMs
import com.metrolist.shared.ui.metroloop.lyrics.timeline.timelineShareText
import com.metrolist.shared.ui.metroloop.motionEnabled
import com.metrolist.shared.ui.player.LocalPlayerPlatform
import com.metrolist.shared.ui.player.LocalPlayerPositionActive
import com.metrolist.shared.ui.player.LyricsViewWithPosition
import com.metrolist.shared.ui.player.collectWhilePlayerActive
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.ui.utils.supportsNativeBlur
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.time.TimeSource

/** True now that the Timeline renderer is built. Flipped in the same change that implemented [TimelineLyricsView]. */
internal val TimelineLyricsReady: Boolean get() = true

/** A lyric offset change rebuilds the plan only once the offset has held still this long (the offset editor steps quickly). */
private const val OFFSET_DEBOUNCE_MS = 250L

/** Letter spacing of the Timeline words (sp). */
private const val WORD_LETTER_SPACING_SP = 0.25f

/** Metrolist's text size setting is read as a factor of this size, as in the Fluid style. */
private const val LYRICS_TEXT_SIZE_REFERENCE_SP = 36f

@Composable
internal fun TimelineLyricsView(params: LyricsHostParams) {
    val viewModel = params.viewModel
    val uiState by viewModel.uiState.collectWhilePlayerActive(LocalPlayerPositionActive.current)
    val noLyricsText = stringResource(Res.string.lyrics_not_found)
    val globalOffsetMs = Settings.shared.globalLyricsOffsetMs

    // Offsets: taken at once for new lyrics, debounced while the same lyrics are re-timed.
    val offsets = params.timingOffsetMs to globalOffsetMs
    var stableOffsets by remember(params.lyrics) { mutableStateOf(offsets) }
    LaunchedEffect(offsets) {
        if (offsets == stableOffsets) return@LaunchedEffect
        delay(OFFSET_DEBOUNCE_MS)
        stableOffsets = offsets
    }
    val durationMs = uiState.duration.takeIf { it > 0L }
    val plan =
        remember(params.lyrics, params.agents, stableOffsets, durationMs, noLyricsText) {
            buildTimelinePlan(
                entries = params.lyrics,
                agents = params.agents,
                songOffsetMs = stableOffsets.first,
                globalOffsetMs = stableOffsets.second,
                trackDurationMs = durationMs,
                placeholderTexts = listOf(noLyricsText),
            )
        }
    if (plan.isEmpty) {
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

    // The player's backdrop gives way to the style's own while the lyrics are open and this style really draws here.
    val hostIsPhonePortrait = rememberLyricsPhonePortraitHost()
    val ownsBackdrop = uiState.isLyricsVisible && lyricsOwnsBackdropNow(hostIsPhonePortrait, params.lyrics, params.isLoading)
    DisposableEffect(ownsBackdrop) {
        if (ownsBackdrop) LyricsBackdropSignal.request(MetroLoopLyricsStyle.TIMELINE)
        onDispose { if (ownsBackdrop) LyricsBackdropSignal.release() }
    }

    val songKey = uiState.currentSong?.id
    val isVisible = LocalPlayerPositionActive.current
    val playing = uiState.isPlaying
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val positionState =
        rememberSmoothLyricsPositionState(
            positionFlow = viewModel.currentPosition,
            isPlaying = playing,
            songId = songKey,
            playbackSpeed = playbackSpeed,
            isCasting = params.isCasting,
            isBuffering = params.isBuffering,
            enabled = isVisible,
            positionReader = viewModel::currentPositionMs,
        )

    val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motion = motionEnabled(motionScale, rememberReducedMotion())
    val palette = rememberTimelinePalette(uiState.currentSong?.displayThumbnail)
    val textColor = resolveLyricsTextColor(params.textColor)
    val seekEnabled = Settings.shared.lyricsClickToSeek
    // Long press shares the line through the same platform action Metrolist's own view uses (null where there is none).
    val shareLyrics = LocalPlayerPlatform.current.lyricsShareAction(viewModel)
    val haptics = LocalHapticFeedback.current
    val localDensity = LocalDensity.current
    val px = localDensity.density
    val fontScale = localDensity.fontScale
    val textScale =
        (Settings.shared.lyricsTextSize / LYRICS_TEXT_SIZE_REFERENCE_SP)
            .coerceIn(TimelineViewSpec.TEXT_SCALE_MIN, TimelineViewSpec.TEXT_SCALE_MAX)
    val inter = rememberInterFontFamily()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val instrumentalLabel = stringResource(Res.string.metroloop_lyrics_instrumental_break)

    BoxWithConstraints(modifier = params.modifier.fillMaxSize()) {
        val widthDp = maxWidth.value
        val heightDp = maxHeight.value
        val metrics =
            remember(widthDp, heightDp, textScale, fontScale) {
                val base = resolveTimelineMetrics(widthDp, heightDp)
                // Larger text needs more room between the steps, or a phrase's words would touch the track above.
                val grow = max(1f, textScale * fontScale)
                base.copy(
                    primaryTextSp = base.primaryTextSp * textScale,
                    primaryLineHeightSp = base.primaryLineHeightSp * textScale,
                    wordSpacingDp = base.wordSpacingDp * textScale,
                    stepDropDp = base.stepDropDp * grow,
                    railOffsetDp = base.railOffsetDp * grow,
                )
            }
        val textCache =
            remember(measurer, inter, metrics.primaryTextSp, metrics.primaryLineHeightSp, localDensity) {
                TimelineTextCache(
                    measurer,
                    wordStyle(inter, metrics.primaryTextSp, metrics.primaryLineHeightSp),
                    wordStyle(FontFamily.SansSerif, metrics.primaryTextSp, metrics.primaryLineHeightSp),
                )
            }
        val faces = remember(plan) { Array(plan.size) { LyricsTypeRules.faceFor(plan.phrases[it].text) } }
        val world =
            remember(plan, metrics, textCache, faces, widthDp) {
                // Measured once per word text (the cache keeps the layouts the canvas then draws).
                val widths =
                    plan.phrases.mapIndexed { i, phrase ->
                        if (phrase.isInstrumental) emptyList() else phrase.words.map { textCache.widthDp(faces[i], it.text, px) }
                    }
                TimelineWorldLayout.build(plan, widths, metrics, stageWidthDp = widthDp.toDouble())
            }
        val anchorYDp = heightDp * TimelineViewSpec.ANCHOR_Y_FRACTION
        val textHeightDp = (metrics.primaryLineHeightSp * fontScale).toDouble()

        // One stage (and so one camera follower) per song; it takes every rebuilt plan of that song and glides over it.
        val stage = remember(songKey) { TimelineStage() }
        SideEffect {
            stage.setMotion(motion)
            stage.bind(plan, world, widthDp.toDouble(), heightDp.toDouble(), anchorYDp.toDouble(), viewModel.currentPositionMs())
        }

        // Frame loop: one step per display frame while playing; while paused, only until everything has settled.
        var awake by remember(stage) { mutableStateOf(true) }
        val currentSpeed by rememberUpdatedState(playbackSpeed)
        LaunchedEffect(stage, isVisible, playing, awake) {
            if (!isVisible || (!playing && !awake)) return@LaunchedEffect
            var idleSince = -1.0
            // Made once, not per frame.
            val onFrame: (Long) -> Boolean = { now -> stage.step(now, positionState.longValue, playing, currentSpeed) }
            while (true) {
                val moving = withFrameNanos(onFrame)
                if (playing || moving) {
                    idleSince = -1.0
                } else if (idleSince < 0.0) {
                    idleSince = stage.frameMs
                } else if (stage.frameMs - idleSince > TimelineViewSpec.IDLE_SLEEP_MS) {
                    awake = false
                    break
                }
            }
        }
        LaunchedEffect(stage, playing) {
            if (playing) return@LaunchedEffect
            snapshotFlow { positionState.longValue }.collect { awake = true }
        }

        // Browse: a drag moves the camera along the ribbon. It returns to the ring as Fluid's list does: 600 ms after the touch
        // with the ring on the stage, otherwise after 5 s.
        var browsing by remember(stage) { mutableStateOf(false) }
        var touching by remember(stage) { mutableStateOf(false) }
        var flingJob by remember(stage) { mutableStateOf<Job?>(null) }
        val scope = rememberCoroutineScope()
        val velocity = remember { VelocityTracker() }
        LaunchedEffect(stage, browsing, touching) {
            if (!browsing || touching) return@LaunchedEffect
            var mark = TimeSource.Monotonic.markNow()
            while (browsing) {
                delay(100)
                if (flingJob?.isActive == true) mark = TimeSource.Monotonic.markNow()
                if (fluidBrowseShouldEnd(mark.elapsedNow().inWholeMilliseconds, stage.ringOnStage())) {
                    stage.endBrowse()
                    browsing = false
                    awake = true
                }
            }
        }

        fun seekTo(
            positionMs: Long,
            phraseIndex: Int,
            kind: String,
        ) {
            flingJob?.cancel()
            stage.endBrowse()
            browsing = false
            awake = true
            params.onSeek(
                positionMs,
                PlaybackSeekSource("lyrics_tap", mapOf("style" to "timeline", "rowIndex" to phraseIndex.toString(), "rowKind" to kind)),
            )
        }

        fun hitAt(
            xPx: Float,
            yPx: Float,
        ): Long = stage.hitTest(xPx / px.toDouble(), yPx / px.toDouble(), textHeightDp)

        // The edge fade needs an offscreen layer; skip it where that is the costly part (phones without native blur).
        val edgeFade = supportsNativeBlur()
        val drawCache = remember { TimelineDrawCache() }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(stage, seekEnabled, shareLyrics, textHeightDp, params) {
                    detectTapGestures(
                        onTap = { offset ->
                            if (!seekEnabled) return@detectTapGestures
                            val hit = hitAt(offset.x, offset.y)
                            if (hit == TIMELINE_NO_HIT) return@detectTapGestures
                            val phrase = stage.plan.phrases.getOrNull(timelineHitPhrase(hit)) ?: return@detectTapGestures
                            seekTo(
                                timelineSeekTargetMs(phrase, timelineHitWord(hit)),
                                phrase.index,
                                if (phrase.isInstrumental) "gap" else "word",
                            )
                        },
                        onLongPress =
                            shareLyrics?.let { share ->
                                { offset ->
                                    val hit = hitAt(offset.x, offset.y)
                                    val phrase = if (hit == TIMELINE_NO_HIT) null else stage.plan.phrases.getOrNull(timelineHitPhrase(hit))
                                    val source = phrase?.sourceIndex?.let { params.lyrics.getOrNull(it)?.text }
                                    val text = phrase?.let { timelineShareText(it, source) }
                                    if (text != null) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        share(text)
                                    }
                                }
                            },
                    )
                }.pointerInput(stage, motion) {
                    detectDragGestures(
                        onDragStart = {
                            flingJob?.cancel()
                            velocity.resetTracking()
                            stage.beginBrowse()
                            browsing = true
                            touching = true
                            awake = true
                        },
                        onDragEnd = {
                            touching = false
                            awake = true
                            if (motion) {
                                val v = velocity.calculateVelocity()
                                val forward = stage.browseVelocity(v.x / px.toDouble(), v.y / px.toDouble())
                                flingJob =
                                    scope.launch {
                                        var last = 0f
                                        AnimationState(
                                            initialValue = 0f,
                                            initialVelocity = forward.toFloat(),
                                        ).animateDecay(exponentialDecay()) {
                                            stage.browseForward((value - last).toDouble())
                                            last = value
                                            awake = true
                                        }
                                    }
                            }
                        },
                        onDragCancel = { touching = false },
                        onDrag = { change, drag ->
                            velocity.addPosition(change.uptimeMillis, change.position)
                            stage.browseBy(drag.x / px.toDouble(), drag.y / px.toDouble())
                            awake = true
                        },
                    )
                }.graphicsLayer { if (edgeFade) compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val fadeX = (TimelineViewSpec.EDGE_FADE_DP * px / size.width.coerceAtLeast(1f)).coerceIn(0.01f, 0.2f)
                    val fadeY = (TimelineViewSpec.EDGE_FADE_DP * px / size.height.coerceAtLeast(1f)).coerceIn(0.01f, 0.2f)
                    val horizontal =
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            fadeX to Color.Black,
                            1f - fadeX to Color.Black,
                            1f to Color.Transparent,
                        )
                    val vertical =
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            fadeY to Color.Black,
                            1f - fadeY to Color.Black,
                            1f to Color.Transparent,
                        )
                    onDrawBehind {
                        stage.tick.longValue // Redraw once per frame step; nothing recomposes.
                        drawTimelineRibbon(stage, drawCache, palette, dotColor = textColor, motion = motion)
                        drawTimelineWords(stage, textCache, faces, textColor, snap = !motion)
                        if (edgeFade) {
                            drawRect(horizontal, blendMode = BlendMode.DstIn)
                            drawRect(vertical, blendMode = BlendMode.DstIn)
                        }
                    }
                },
        )
        TimelineSemantics(stage, plan, instrumentalLabel)
    }
}

private fun wordStyle(
    family: FontFamily,
    sizeSp: Float,
    lineHeightSp: Float,
) = TextStyle(
    fontFamily = family,
    fontWeight = FontWeight.Normal,
    fontSize = sizeSp.sp,
    lineHeight = lineHeightSp.sp,
    letterSpacing = WORD_LETTER_SPACING_SP.sp,
    color = Color.White,
)

/** What a screen reader hears: the phrase being sung. Recomposes once per phrase, never per frame. */
@Composable
private fun TimelineSemantics(
    stage: TimelineStage,
    plan: TimelinePlan,
    instrumentalLabel: String,
) {
    val index = stage.activePhraseState.intValue
    val phrase = plan.phrases.getOrNull(index)
    val label =
        when {
            phrase == null -> ""
            phrase.isInstrumental -> instrumentalLabel
            else -> phrase.text
        }
    Box(Modifier.fillMaxSize().semantics { contentDescription = label })
}

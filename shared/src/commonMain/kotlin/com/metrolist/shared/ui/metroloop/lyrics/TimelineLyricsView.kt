/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Timeline lyrics style (T29). The lyrics as a ribbon: each phrase is a coloured track with its words on it, phrases climb in
 * a staircase joined by S-shaped connectors, and a ring rides the track under the words being sung while the camera follows
 * it. The style draws its own backdrop behind the player (see timeline/TimelineBackdrop.kt). Style design after Obsidian Music
 * v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 *
 * Not drawn here, by design for v1: translation lines and a second romanization line (plan Q6; "Romanize as main" is
 * honoured), the provider footer (the original has none on this view) and text selection. The lyric offset editor stays in
 * the player's Lyrics menu.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.lyrics_not_found
import com.metrolist.shared.generated.resources.metroloop_lyrics_instrumental_break
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.rememberSmoothLyricsPositionState
import com.metrolist.shared.ui.components.lyrics.words.isSameLyricsText
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsTypeRules
import com.metrolist.shared.ui.metroloop.lyrics.core.rememberInterFontFamily
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticBrowseIdle
import com.metrolist.shared.ui.metroloop.lyrics.timeline.LyricsBackdropSignal
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TIMELINE_NO_HIT
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineBackdrop
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineBuildKey
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineBuilt
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineDrawCache
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelinePlan
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineStage
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineTextCache
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineViewSpec
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineWordPlacer
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineWorldLayout
import com.metrolist.shared.ui.metroloop.lyrics.timeline.buildTimelinePlan
import com.metrolist.shared.ui.metroloop.lyrics.timeline.drawTimelineRibbon
import com.metrolist.shared.ui.metroloop.lyrics.timeline.drawTimelineWords
import com.metrolist.shared.ui.metroloop.lyrics.timeline.measureTimelineBoldWidths
import com.metrolist.shared.ui.metroloop.lyrics.timeline.rememberTimelinePalette
import com.metrolist.shared.ui.metroloop.lyrics.timeline.resolveTimelineMetrics
import com.metrolist.shared.ui.metroloop.lyrics.timeline.timelineAnchorYDp
import com.metrolist.shared.ui.metroloop.lyrics.timeline.timelineBuildFor
import com.metrolist.shared.ui.metroloop.lyrics.timeline.timelineEdgeFadeStops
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
    val romanizeAsMain = Settings.shared.isLyricsRomanizationActive && Settings.shared.lyricsRomanizeAsMain
    val entries = remember(params.lyrics, romanizeAsMain) { timelineMainEntries(params.lyrics, romanizeAsMain) }
    val plan =
        remember(entries, params.agents, stableOffsets, durationMs, noLyricsText) {
            buildTimelinePlan(
                entries = entries,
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
        onDispose { if (ownsBackdrop) LyricsBackdropSignal.release(MetroLoopLyricsStyle.TIMELINE) }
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
        // Where the player has no backdrop layer to show the style's backdrop (desktop), the stage draws it itself.
        TimelineInlineBackdrop(uiState.currentSong?.displayThumbnail, motion, ownsBackdrop)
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
        // One text cache per song and typography, so a long session does not keep every song's words.
        val textCache =
            remember(measurer, inter, metrics.primaryTextSp, metrics.primaryLineHeightSp, localDensity, songKey) {
                TimelineTextCache(
                    measurer,
                    timelineWordStyle(inter, metrics.primaryTextSp, metrics.primaryLineHeightSp),
                    timelineWordStyle(FontFamily.SansSerif, metrics.primaryTextSp, metrics.primaryLineHeightSp),
                )
            }
        // The ribbon needs every word's width. When every word is already measured (an offset change, a new size) the ribbon
        // is built at once. Otherwise new words are measured a few dozen per frame, so opening a long song never stalls a
        // frame, and the plan, its faces and its layout are published together once all are measured. Only the Normal weight
        // is measured here; the ExtraBold layouts follow later, a few phrases at a time (see measureTimelineBoldWidths). Only a build made from
        // the current key is drawn: while a new song or provider is measured nothing is, never the previous song's ribbon.
        val buildKey = remember(plan, metrics, textCache, widthDp) { TimelineBuildKey(plan, metrics, textCache, widthDp) }
        val instant =
            remember(buildKey) {
                val faces = timelineFaces(plan)
                if (timelineAllMeasured(
                        plan,
                        faces,
                        textCache,
                    )
                ) {
                    timelineBuild(buildKey, faces, timelineWidths(plan, faces, textCache, px) {})
                } else {
                    null
                }
            }
        val measured by produceState<TimelineBuilt?>(null, buildKey) {
            if (instant != null) return@produceState
            val faces = timelineFaces(plan)
            var fresh = 0
            val widths =
                timelineWidths(plan, faces, textCache, px) {
                    if (++fresh >= TimelineViewSpec.MEASURE_LAYOUTS_PER_FRAME) {
                        fresh = 0
                        withFrameNanos { }
                    }
                }
            // The first ExtraBold layouts are made as the ribbon is bound; keep them off the frame of the last Normal ones.
            if (fresh > 0) withFrameNanos { }
            value = timelineBuild(buildKey, faces, widths)
        }
        val ready = instant ?: timelineBuildFor(measured, buildKey) ?: return@BoxWithConstraints
        // The original's anchor (`h / 2 + 0.35 (top - bottom clearance)`); the player keeps its chrome outside this slot, so
        // both clearances are 0 here and the anchor is the middle of the slot.
        val anchorYDp = timelineAnchorYDp(heightDp, 0f, 0f)
        val textHeightDp = (metrics.primaryLineHeightSp * fontScale).toDouble()

        // One stage (and so one camera follower) per song; it takes every rebuilt plan of that song and glides over it.
        val stage = remember(songKey) { TimelineStage() }
        var awake by remember(stage) { mutableStateOf(true) }
        SideEffect {
            stage.setMotion(motion)
            // A rebuild (an offset change, a new size) while paused must wake the frame loop, or the old picture would stay.
            if (stage.bind(
                    ready.plan,
                    ready.world,
                    widthDp.toDouble(),
                    heightDp.toDouble(),
                    anchorYDp.toDouble(),
                    viewModel.currentPositionMs(),
                )
            ) {
                awake = true
            }
            // The ExtraBold widths of the phrases the first draw can show (a phrase is drawn only once they are in).
            if (!textCache.measureTimelineBoldWidths(stage, ready.faces, px)) awake = true
        }

        // Frame loop: one step per display frame while playing; while paused, only until everything has settled.
        val currentSpeed by rememberUpdatedState(playbackSpeed)
        val boldText by rememberUpdatedState(textCache)
        val boldFaces by rememberUpdatedState(ready.faces)
        val boldPx by rememberUpdatedState(px)
        LaunchedEffect(stage, isVisible, playing, awake) {
            if (!isVisible || (!playing && !awake)) return@LaunchedEffect
            var idleSince = -1.0
            // Made once, not per frame.
            val onFrame: (Long) -> Boolean = { now ->
                val moving = stage.step(now, positionState.longValue, playing, currentSpeed)
                // After the step and before the draw, the phrases now within reach get their ExtraBold widths.
                val measured = boldText.measureTimelineBoldWidths(stage, boldFaces, boldPx)
                moving || !measured
            }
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

        // Browse: a drag moves the camera along the ribbon. The original has no timed return on this view (only a word tap
        // and its Resume Sync button), so it returns exactly as the Kinetic style does, with Kinetic's own clock: 4.5 s after
        // the drag ends, only while the song plays (the clock restarts when playback resumes); a fling does not restart it.
        var browsing by remember(stage) { mutableStateOf(false) }
        var touching by remember(stage) { mutableStateOf(false) }
        var flingJob by remember(stage) { mutableStateOf<Job?>(null) }
        val scope = rememberCoroutineScope()
        val velocity = remember { VelocityTracker() }
        val playingNow by rememberUpdatedState(playing)
        LaunchedEffect(stage, browsing, touching) {
            if (!browsing || touching) return@LaunchedEffect
            val mark = TimeSource.Monotonic.markNow()
            val idle = KineticBrowseIdle(playingNow)
            while (browsing) {
                delay(100)
                if (idle.shouldEnd(mark.elapsedNow().inWholeMilliseconds, playingNow)) {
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
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            stage.endBrowse(afterTap = true)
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

        val drawCache = remember { TimelineDrawCache() }
        val placer = remember { TimelineWordPlacer() }
        val faces = ready.faces
        val edgePaddingDp = metrics.edgePaddingDp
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
                }
                // The edge fade masks the stage in an offscreen layer, as the original does on every device.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    // The original's stops; this slot has no status or navigation inset and no clearances of its own.
                    val stops = timelineEdgeFadeStops(size.width, size.height, px, edgePaddingDp, 0f, 0f, 0f, 0f)
                    val fadeX = stops[0]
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
                            stops[1] to Color.Transparent,
                            stops[2] to Color.Black,
                            stops[3] to Color.Black,
                            stops[4] to Color.Transparent,
                            1f to Color.Transparent,
                        )
                    onDrawBehind {
                        stage.tick.longValue // Redraw once per frame step; nothing recomposes.
                        drawTimelineRibbon(stage, drawCache, palette)
                        drawTimelineWords(stage, textCache, faces, palette, placer)
                        drawRect(horizontal, blendMode = BlendMode.DstIn)
                        drawRect(vertical, blendMode = BlendMode.DstIn)
                    }
                },
        )
        TimelineSemantics(stage, ready.plan, instrumentalLabel)
    }
}

private fun timelineFaces(plan: TimelinePlan): Array<LyricsFace> = Array(plan.size) { LyricsTypeRules.faceFor(plan.phrases[it].text) }

/** True when the cache already holds every word of [plan] (Normal), so the ribbon can be built without measuring. */
private fun timelineAllMeasured(
    plan: TimelinePlan,
    faces: Array<LyricsFace>,
    textCache: TimelineTextCache,
): Boolean =
    plan.phrases.indices.all { i ->
        val phrase = plan.phrases[i]
        phrase.isInstrumental || phrase.words.all { textCache.has(faces[i], it.text) }
    }

/** Every lyric word's Normal width (dp), phrase by phrase; [onNewLayout] runs after each layout the cache had to make. */
private inline fun timelineWidths(
    plan: TimelinePlan,
    faces: Array<LyricsFace>,
    textCache: TimelineTextCache,
    px: Float,
    onNewLayout: () -> Unit,
): List<List<Float>> {
    val widths = ArrayList<List<Float>>(plan.size)
    for (i in plan.phrases.indices) {
        val phrase = plan.phrases[i]
        if (phrase.isInstrumental) {
            widths.add(emptyList())
            continue
        }
        val row = ArrayList<Float>(phrase.words.size)
        for (word in phrase.words) {
            val fresh = !textCache.has(faces[i], word.text)
            row.add(textCache.widthDp(faces[i], word.text, px))
            if (fresh) onNewLayout()
        }
        widths.add(row)
    }
    return widths
}

private fun timelineBuild(
    key: TimelineBuildKey,
    faces: Array<LyricsFace>,
    widths: List<List<Float>>,
): TimelineBuilt =
    TimelineBuilt(key, faces, TimelineWorldLayout.build(key.plan, widths, key.metrics, stageWidthDp = key.widthDp.toDouble()))

/** The word style: as the original, the line box centred on the text with nothing trimmed (no font padding is the default). */
internal fun timelineWordStyle(
    family: FontFamily,
    sizeSp: Float,
    lineHeightSp: Float,
) = TextStyle(
    fontFamily = family,
    fontWeight = FontWeight.Normal,
    fontSize = sizeSp.sp,
    lineHeight = lineHeightSp.sp,
    letterSpacing = WORD_LETTER_SPACING_SP.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    color = Color.White,
)

/**
 * The lines the ribbon shows. With "Romanize as main" on, a line that has a romanization different from its text is shown
 * romanized (with its romanized word timing when there is one, else as a line-only lyric); otherwise the lines as they are.
 */
internal fun timelineMainEntries(
    entries: List<LyricsEntry>,
    romanizeAsMain: Boolean,
): List<LyricsEntry> {
    if (!romanizeAsMain) return entries
    return entries.map { entry ->
        val romanWords = entry.romanizedWords?.filter { !it.isBackground && !it.isLineTimed }.orEmpty()
        val roman =
            (if (romanWords.isNotEmpty()) romanWords.joinedSyllables() else entry.romanizedText?.replace('\u00A0', ' ')?.trim())
                ?.takeIf { it.isNotBlank() && !isSameLyricsText(it, entry.text) }
        if (roman == null) entry else entry.copy(text = roman, words = romanWords.takeIf { it.isNotEmpty() })
    }
}

/**
 * The style's backdrop drawn inside the stage, for when the player's backdrop layer is not on screen to show it (desktop, see
 * `MetroLoopLyricsBackdropLayer`). It fades in, so the frame before the layer registers never flashes it.
 */
@Composable
private fun TimelineInlineBackdrop(
    artworkUrl: String?,
    motion: Boolean,
    ownsBackdrop: Boolean,
) {
    // Needed while this style draws with the lyrics open and no player layer shows its backdrop (desktop, or any other host).
    val needed = ownsBackdrop && !LyricsBackdrop.layerShows(MetroLoopLyricsStyle.TIMELINE)
    val shown = remember { Animatable(0f) }
    LaunchedEffect(needed, motion) {
        val target = if (needed) 1f else 0f
        if (motion) shown.animateTo(target, tween(INLINE_BACKDROP_FADE_MS)) else shown.snapTo(target)
    }
    if (shown.value > 0f) {
        TimelineBackdrop(artworkUrl, Modifier.fillMaxSize().graphicsLayer { alpha = shown.value })
    }
}

/** The inline backdrop's fade (chosen, as the player slot's swap). */
private const val INLINE_BACKDROP_FADE_MS = 400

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

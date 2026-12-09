/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change artwork transition. Re-implemented
 * from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.transition

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import com.metrolist.shared.ui.metroloop.SongTransitionKind
import com.metrolist.shared.ui.metroloop.rememberResolvedStyle
import com.metrolist.shared.ui.player.PlayerArtworkCrossfade
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * Song-change transition for the player artwork.
 *
 * METROLIST and NONE (motion off) render [metrolist] untouched. CLASSIC and SKETCH_WAVE render two
 * artwork panes through [cover] and play on every track change: next, previous, automatic advance and an
 * artwork swipe. The swipe box turns its pane slide off in these modes ([swipeArtworkMode]), and a swipe
 * plays the manual-skip profile like a button skip. The direction comes from the queue-index delta.
 *
 * @param enabled false while the player content is hidden or lyrics are showing: art changes in place.
 * @param artworkUrl the artwork URL the player shows now.
 * @param artworkReady true once that artwork belongs to the playing track and has loaded.
 * @param cover draws one artwork pane for a URL.
 * @param metrolist Metrolist's own artwork.
 * @param onVisibleArtworkUrl the URL of the pane that is on screen now: it changes when the incoming art is
 * revealed, not when the session starts. The full-bleed layer uses it to keep the title colours on the visible art.
 * @param active false draws [metrolist] whatever the style is (a caller whose artwork is covered by another transition
 * instance, so only one of them runs per change). Switching it recreates the session state, which is empty at rest.
 * @param effectOnCover false: the Sketch Wave zoom and effect wrap both panes. true: the panes are not wrapped and each
 * [cover] reads [LocalSketchCoverLayer] to put the zoom and effect on the one layer it wants moved (the full-bleed layer
 * keeps its blurred continuation and top band still, spec 5.2).
 */
@Composable
internal fun MetroLoopArtworkTransition(
    tracker: ArtworkChangeTracker,
    enabled: Boolean,
    uiState: PlayerViewModel.PlayerUiState,
    artworkUrl: String?,
    artworkReady: Boolean,
    crossfade: PlayerArtworkCrossfade,
    positionFlow: StateFlow<Long>,
    cover: @Composable (url: String?, modifier: Modifier) -> Unit,
    metrolist: @Composable () -> Unit,
    modifier: Modifier = Modifier.fillMaxSize(),
    onVisibleArtworkUrl: (String?) -> Unit = {},
    effectOnCover: Boolean = false,
    active: Boolean = true,
) {
    val style = rememberResolvedStyle().transition
    when (if (active) style else SongTransitionKind.METROLIST) {
        SongTransitionKind.METROLIST, SongTransitionKind.NONE -> {
            metrolist()
        }

        SongTransitionKind.CLASSIC -> {
            ClassicArtwork(tracker, enabled, uiState, artworkUrl, artworkReady, positionFlow, modifier, cover, onVisibleArtworkUrl)
        }

        SongTransitionKind.SKETCH_WAVE -> {
            SketchWaveArtwork(
                tracker = tracker,
                enabled = enabled,
                uiState = uiState,
                artworkUrl = artworkUrl,
                artworkReady = artworkReady,
                crossfade = crossfade,
                positionFlow = positionFlow,
                modifier = modifier,
                cover = cover,
                onVisibleArtworkUrl = onVisibleArtworkUrl,
                effectOnCover = effectOnCover,
            )
        }
    }
}

/**
 * The modifier a [MetroLoopArtworkTransition] cover applies to the layer the Sketch Wave moves, when the transition was
 * asked for `effectOnCover`. Plain [Modifier] otherwise, and while no session runs, so an idle cover has no extra layer.
 */
internal val LocalSketchCoverLayer = staticCompositionLocalOf<Modifier> { Modifier }

private class LastTrack(
    var key: String?,
    var index: Int,
)

/** Reports each track change with its direction and cause, and each change of the displayed artwork URL. */
@Composable
private fun ArtworkChangeEffects(
    tracker: ArtworkChangeTracker,
    enabled: Boolean,
    uiState: PlayerViewModel.PlayerUiState,
    artworkUrl: String?,
    positionFlow: StateFlow<Long>,
    onChange: (direction: Int, source: ArtworkChangeSource) -> Unit,
    onArtworkUrl: (String?) -> Unit,
) {
    val queueIndex = uiState.currentQueueIndex
    // Queue entry identity, as in ArtworkSwipeBox, so duplicate songs still count as a change.
    val queueId = uiState.queueItems.getOrNull(queueIndex)?.id
    val trackKey = queueId?.let { id -> "$id#${uiState.queueEntryKeys.getOrNull(queueIndex)}" }
    val queueSize by rememberUpdatedState(uiState.queueItems.size)
    val durationMs by rememberUpdatedState(uiState.duration)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnArtworkUrl by rememberUpdatedState(onArtworkUrl)
    val last = remember { LastTrack(trackKey, queueIndex) }

    LaunchedEffect(positionFlow, enabled) {
        if (enabled) positionFlow.collect { tracker.onPosition(it, durationMs) }
    }
    // The track change comes first, then the artwork, so a session knows its direction before the art arrives.
    LaunchedEffect(trackKey, queueIndex) {
        val changed = trackKey != last.key
        val indexDirection = artworkChangeDirection(last.index, queueIndex, queueSize)
        last.key = trackKey
        last.index = queueIndex
        if (!changed) return@LaunchedEffect
        val change = tracker.consumeChangeFor(trackKey) // MetroLoop: T14b two instances watch one change
        // A swipe keeps the direction of the gesture: the index delta is wrong in RTL and on a 2-entry wrap.
        val direction = resolveArtworkDirection(change.swipeDirection, indexDirection)
        if (trackKey != null && currentEnabled) currentOnChange(direction, change.source)
    }
    LaunchedEffect(artworkUrl) { currentOnArtworkUrl(artworkUrl) }
}

private suspend fun awaitArtwork(
    ready: () -> Boolean,
    maxMs: Int = MANUAL_SKIP_ART_WAIT_MAX_MS,
) {
    withTimeoutOrNull(maxMs.toLong()) { snapshotFlow(ready).first { it } }
}

// region Classic

@Immutable
private data class ClassicFrame(
    val generation: Int,
    val url: String?,
)

private class PendingFlip {
    var job: Job? = null
}

@Composable
private fun ClassicArtwork(
    tracker: ArtworkChangeTracker,
    enabled: Boolean,
    uiState: PlayerViewModel.PlayerUiState,
    artworkUrl: String?,
    artworkReady: Boolean,
    positionFlow: StateFlow<Long>,
    modifier: Modifier,
    cover: @Composable (url: String?, modifier: Modifier) -> Unit,
    onVisibleArtworkUrl: (String?) -> Unit,
) {
    var frame by remember { mutableStateOf(ClassicFrame(0, artworkUrl)) }
    var direction by remember { mutableIntStateOf(1) }
    val pending = remember { PendingFlip() }
    val scope = rememberCoroutineScope()
    val currentReady = rememberUpdatedState(artworkReady)
    val currentUrl = rememberUpdatedState(artworkUrl)

    ArtworkChangeEffects(
        tracker = tracker,
        enabled = enabled,
        uiState = uiState,
        artworkUrl = artworkUrl,
        positionFlow = positionFlow,
        onChange = { changeDirection, source ->
            pending.job?.cancel()
            pending.job = null
            if (selectArtworkDriver(source, mixActive = false) == ArtworkDriver.NONE) {
                frame = frame.copy(url = currentUrl.value)
            } else {
                direction = changeDirection
                // Rapid skips replace the waiting flip, so only the newest art ever slides in.
                val flip =
                    scope.launch(start = CoroutineStart.LAZY) {
                        awaitArtwork({ currentReady.value })
                        frame = ClassicFrame(frame.generation + 1, currentUrl.value)
                        if (pending.job === coroutineContext[Job]) pending.job = null
                    }
                pending.job = flip
                flip.start()
            }
        },
        onArtworkUrl = { url -> if (pending.job == null) frame = frame.copy(url = url) },
    )
    val currentOnVisible by rememberUpdatedState(onVisibleArtworkUrl)
    LaunchedEffect(frame.url) { currentOnVisible(frame.url) }
    AnimatedContent(
        targetState = frame,
        modifier = modifier,
        contentKey = { it.generation },
        transitionSpec = { classicArtworkTransform(direction) },
        label = "metroLoopClassicArtwork",
    ) { target ->
        cover(target.url, Modifier.fillMaxSize())
    }
}

// endregion

// region Sketch Wave

@Immutable
private data class SketchSession(
    val outSlot: Int,
    val inSlot: Int,
    val direction: Int,
    val driver: ArtworkDriver,
)

/** What the crossfade engine reports at one instant. */
private data class MixSample(
    val progress: Float,
    val currentIsIncoming: Boolean,
    val nextUrl: String?,
    val displayedUrl: String?,
)

private const val MIX_COMPLETED_PROGRESS = 0.5f

/**
 * Two artwork panes ping-pong between outgoing and incoming, so the outgoing pane keeps its
 * composition (no reload flash) and the incoming pane loads while hidden. `wall` is the position in
 * the 2900 ms timeline; it is only read in layer and draw blocks.
 *
 * One coroutine owns `wall` at a time: [driveJob] for the wall-clock drivers or [mixJob] for a
 * crossfade. Both are always stopped by [finishNow] before a new owner starts, and a session's end
 * is decided in [settle], not by effect ordering.
 */
@Stable
private class SketchWaveController(
    private val scope: CoroutineScope,
    initialUrl: String?,
    private val artworkReady: () -> Boolean,
    private val displayedUrl: () -> String?,
    private val crossfade: () -> PlayerArtworkCrossfade,
) {
    val urls = mutableStateListOf(initialUrl, initialUrl)
    var shown by mutableIntStateOf(0)
        private set
    var session by mutableStateOf<SketchSession?>(null)
        private set
    private val wall = mutableFloatStateOf(SKETCH_WAVE_DURATION_MS.toFloat())
    val wallMs: Float get() = wall.floatValue
    private var driveJob: Job? = null
    private var mixJob: Job? = null
    private var mixProgressLast = 0f
    private var mixCurrentIsIncoming = false
    private val mixGate = MixChangeGate()
    private val clock = TimeSource.Monotonic.markNow()

    private val nowMs: Long get() = clock.elapsedNow().inWholeMilliseconds

    private fun setUrl(
        slot: Int,
        url: String?,
    ) {
        if (urls[slot] != url) urls[slot] = url
    }

    fun onArtworkUrl(url: String?) {
        val current = session
        if (current == null) {
            setUrl(shown, url)
        } else if (current.driver != ArtworkDriver.MIX) {
            // During a crossfade the panes follow the engine's own samples instead.
            setUrl(current.inSlot, url)
        }
    }

    fun onChange(
        direction: Int,
        source: ArtworkChangeSource,
        latestUrl: String?,
    ) {
        val mixInProgress = session?.driver == ArtworkDriver.MIX || crossfade().nextArtworkUrl != null
        val mixActive = mixGate.routesToMix(mixInProgress, nowMs)
        when (selectArtworkDriver(source, mixActive)) {
            ArtworkDriver.NONE -> {
                finishNow()
            }

            ArtworkDriver.MIX -> {
                Unit
            }

            ArtworkDriver.MANUAL_SKIP -> {
                beginOrRetarget(direction, ArtworkDriver.MANUAL_SKIP, latestUrl)
            }

            ArtworkDriver.NATURAL -> {
                beginOrRetarget(direction, ArtworkDriver.NATURAL, latestUrl)
            }
        }
    }

    /** The new art is ready and sits in the incoming pane. */
    private fun incomingReady(): Boolean {
        val current = session ?: return true
        return artworkReady() && urls[current.inSlot] == displayedUrl()
    }

    private fun beginOrRetarget(
        direction: Int,
        driver: ArtworkDriver,
        latestUrl: String?,
    ) {
        val current = session
        val elapsedMs = wall.floatValue.roundToInt()
        if (current != null && current.driver != ArtworkDriver.MIX && elapsedMs < SKETCH_RETRACT_END_MS) {
            // Skip during the sweep or retract: fast-forward to the stage end, then play the new driver's rest.
            // The wait for the new art stays in the plan: the incoming pane has not been shown yet.
            session = current.copy(driver = driver)
            run(planRetargetSteps(driver, elapsedMs))
            return
        }
        // The art on screen becomes the outgoing pane of a fresh session.
        finishNow(keepSession = true)
        val outSlot = restartOutgoingSlot(current?.inSlot, current?.outSlot, shown, incomingPaneWasShown(elapsedMs, incomingReady()))
        val inSlot = 1 - outSlot
        setUrl(inSlot, latestUrl)
        session = SketchSession(outSlot, inSlot, direction, driver)
        wall.floatValue = 0f
        run(planDriverSteps(driver, 0))
    }

    private fun run(steps: List<DriverStep>) {
        driveJob?.cancel()
        driveJob =
            scope.launch {
                for (step in steps) {
                    when (step) {
                        is DriverStep.Tween -> {
                            animate(
                                initialValue = wall.floatValue,
                                targetValue = step.toWallMs.toFloat(),
                                animationSpec = tween(step.durationMs, easing = LinearEasing),
                            ) { value, _ -> wall.floatValue = value }
                        }

                        is DriverStep.WaitForArt -> {
                            awaitArtwork(::incomingReady, step.maxMs)
                        }
                    }
                }
                settle()
            }
    }

    /** Starts a crossfade session. The mix job is the only writer of `wall` until it is stopped. */
    fun startMix() {
        finishNow()
        val outSlot = shown
        session = SketchSession(outSlot, 1 - outSlot, direction = 1, driver = ArtworkDriver.MIX)
        wall.floatValue = 0f
        mixProgressLast = 0f
        mixCurrentIsIncoming = false
        mixGate.onMixStart()
        mixJob =
            scope.launch {
                snapshotFlow {
                    val mix = crossfade()
                    MixSample(mix.mixProgressProvider(), mix.currentIsIncoming(), mix.nextArtworkUrl, displayedUrl())
                }.collect { apply(it) }
            }
    }

    private fun apply(sample: MixSample) {
        val current = session?.takeIf { it.driver == ArtworkDriver.MIX } ?: return
        // After the player flips to the incoming song the outgoing art is the crossfade's "next" URL.
        val outgoingUrl = if (sample.currentIsIncoming) sample.nextUrl else sample.displayedUrl
        val incomingUrl = if (sample.currentIsIncoming) sample.displayedUrl else sample.nextUrl
        if (outgoingUrl != null) setUrl(current.outSlot, outgoingUrl)
        if (incomingUrl != null) setUrl(current.inSlot, incomingUrl)
        val wallMs = nextMixWallMs(wall.floatValue.roundToInt(), mixProgressLast, sample.progress)
        mixProgressLast = sample.progress
        mixCurrentIsIncoming = sample.currentIsIncoming
        wall.floatValue = wallMs.toFloat()
    }

    /** The crossfade finished or was cancelled. */
    fun stopMix() {
        if (session?.driver != ArtworkDriver.MIX) return
        finishNow()
    }

    /** Stops every driver, then ends the session. */
    fun finishNow(keepSession: Boolean = false) {
        driveJob?.cancel()
        driveJob = null
        mixJob?.cancel()
        mixJob = null
        if (!keepSession) settle()
    }

    private fun settle() {
        val current = session
        if (current != null) {
            shown =
                if (current.driver == ArtworkDriver.MIX) {
                    mixGate.onMixEnd(nowMs)
                    // Decided from the engine's last sample: the new song is current, or the mix was past halfway.
                    if (mixCurrentIsIncoming || mixProgressLast > MIX_COMPLETED_PROGRESS) current.inSlot else current.outSlot
                } else {
                    current.inSlot
                }
        }
        session = null
        wall.floatValue = SKETCH_WAVE_DURATION_MS.toFloat()
    }

    /** The URL of the pane on screen: the incoming one from the retract end on, as in [slotAlpha]. */
    fun visibleUrl(): String? {
        val current = session ?: return urls[shown]
        return if (wall.floatValue >= SKETCH_RETRACT_END_MS) urls[current.inSlot] else urls[current.outSlot]
    }

    fun slotAlpha(
        slot: Int,
        renderer: SketchRenderer,
    ): Float {
        val current = session ?: return if (slot == shown) 1f else 0f
        val frame = frameAt(wall.floatValue.roundToInt(), current.direction)
        return if (renderer == SketchRenderer.COMPAT) {
            if (slot == current.inSlot) sketchWaveCompatState(frame.mode, frame.progress).incomingAlpha else 1f
        } else if ((slot == current.inSlot) == frame.showIncoming) {
            1f
        } else {
            0f
        }
    }

    fun compatReveal(slot: Int): Float {
        val current = session ?: return 1f
        val frame = frameAt(wall.floatValue.roundToInt(), current.direction)
        val state = sketchWaveCompatState(frame.mode, frame.progress)
        return if (slot == current.inSlot) state.incomingReveal else state.outgoingReveal
    }
}

@Composable
private fun SketchWaveArtwork(
    tracker: ArtworkChangeTracker,
    enabled: Boolean,
    uiState: PlayerViewModel.PlayerUiState,
    artworkUrl: String?,
    artworkReady: Boolean,
    crossfade: PlayerArtworkCrossfade,
    positionFlow: StateFlow<Long>,
    modifier: Modifier,
    cover: @Composable (url: String?, modifier: Modifier) -> Unit,
    onVisibleArtworkUrl: (String?) -> Unit,
    effectOnCover: Boolean,
) {
    val scope = rememberCoroutineScope()
    val currentReady = rememberUpdatedState(artworkReady)
    val currentUrl = rememberUpdatedState(artworkUrl)
    val currentCrossfade = rememberUpdatedState(crossfade)
    val controller =
        remember {
            SketchWaveController(
                scope = scope,
                initialUrl = artworkUrl,
                artworkReady = { currentReady.value },
                displayedUrl = { currentUrl.value },
                crossfade = { currentCrossfade.value },
            )
        }
    val effect = rememberSketchWaveEffect()
    // Android only returns an effect on API 33+ with a shader that compiled; elsewhere the wipe is used.
    val renderer =
        remember(effect) {
            selectSketchRenderer(
                sdkInt = if (effect != null) SKETCH_SHADER_MIN_SDK else 0,
                shaderCompiled = effect != null,
                motionEnabled = true,
                softwareRendering = false,
            )
        }

    ArtworkChangeEffects(
        tracker = tracker,
        enabled = enabled,
        uiState = uiState,
        artworkUrl = artworkUrl,
        positionFlow = positionFlow,
        onChange = { direction, source -> controller.onChange(direction, source, currentUrl.value) },
        onArtworkUrl = controller::onArtworkUrl,
    )
    val currentOnVisible by rememberUpdatedState(onVisibleArtworkUrl)
    LaunchedEffect(controller) {
        snapshotFlow { controller.visibleUrl() }.distinctUntilChanged().collect { currentOnVisible(it) }
    }
    val mixActive = enabled && crossfade.nextArtworkUrl != null
    LaunchedEffect(mixActive) { if (mixActive) controller.startMix() else controller.stopMix() }
    LaunchedEffect(enabled) { if (!enabled) controller.finishNow() }

    // One layer for both panes, only while a session runs; an idle cover has none. With effectOnCover the cover owns it.
    val sessionRunning = controller.session != null
    val coverLayers =
        remember(controller, effect, renderer) {
            Array(2) { slot -> Modifier.graphicsLayer { applySketchFrame(controller, effect, renderer, slot) } }
        }
    val paneLayer =
        remember(controller, effect, renderer) {
            Modifier.graphicsLayer { applySketchFrame(controller, effect, renderer, slot = null) }
        }
    Box(
        modifier = if (sessionRunning && !effectOnCover) modifier.then(paneLayer) else modifier,
    ) {
        for (slot in 0..1) {
            key(slot) {
                val current = controller.session
                if (slot == controller.shown || (current != null && (slot == current.inSlot || slot == current.outSlot))) {
                    val isOutgoing = current?.outSlot == slot
                    var slotModifier = Modifier.fillMaxSize().zIndex(if (isOutgoing) 1f else 0f)
                    if (current != null) slotModifier = slotModifier.graphicsLayer { alpha = controller.slotAlpha(slot, renderer) }
                    if (current != null && renderer == SketchRenderer.COMPAT) {
                        // The outgoing pane wipes away in the opposite direction of the session.
                        slotModifier =
                            slotModifier.sketchWaveCompatReveal(
                                progress = { controller.compatReveal(slot) },
                                direction = if (isOutgoing) -current.direction else current.direction,
                            )
                    }
                    CompositionLocalProvider(
                        LocalSketchCoverLayer provides if (effectOnCover && current != null) coverLayers[slot] else Modifier,
                    ) {
                        cover(controller.urls[slot], slotModifier)
                    }
                }
            }
        }
    }
}

/**
 * The zoom, shift and effect of the current Sketch Wave frame. [slot] is the pane the layer belongs to, or null for the
 * layer that wraps both panes. A pane that is hidden at this frame draws nothing, so it gets no effect.
 */
private fun GraphicsLayerScope.applySketchFrame(
    controller: SketchWaveController,
    effect: SketchWaveEffect?,
    renderer: SketchRenderer,
    slot: Int?,
) {
    val current = controller.session ?: return
    val ms = controller.wallMs.roundToInt()
    if (ms >= SKETCH_WAVE_DURATION_MS) return
    if (slot != null && controller.slotAlpha(slot, renderer) == 0f) return
    val frame = frameAt(ms, current.direction)
    scaleX = frame.artZoom
    scaleY = frame.artZoom
    translationX = frame.xShiftFrac * size.width
    // A layer that is only the cover must not draw outside its picture once the effect has displaced it.
    clip = slot != null
    if (renderer == SketchRenderer.SHADER && effect != null) {
        val params =
            SketchWaveParams(
                mode = frame.mode,
                progress = frame.progress,
                band = frame.band,
                glow = frame.glow,
                zoom = frame.artZoom,
                direction = if (frame.dir < 0f) -1 else 1,
            )
        renderEffect = effect.renderEffect(params, size.width, size.height)
    }
}

/**
 * The outgoing pane of a session that restarts on a skip. Normally the incoming pane of the session that was running,
 * since that is what is on screen. Until the pane was actually shown ([incomingShown] false) the pane that was really on
 * screen stays the outgoing one, so the sweep is not played over a blank or never seen cover.
 */
internal fun restartOutgoingSlot(
    runningIncoming: Int?,
    runningOutgoing: Int?,
    shown: Int,
    incomingShown: Boolean,
): Int =
    when {
        runningIncoming == null || runningOutgoing == null -> shown
        incomingShown -> runningIncoming
        else -> runningOutgoing
    }

/**
 * The incoming pane is on screen from the reveal at [SKETCH_RETRACT_END_MS] on and only if its art has arrived. A display
 * that flips early (a cached cover) does not make the pane seen: the timeline decides, not the artwork.
 */
internal fun incomingPaneWasShown(
    wallMs: Int,
    incomingReady: Boolean,
): Boolean = wallMs >= SKETCH_RETRACT_END_MS && incomingReady

// endregion

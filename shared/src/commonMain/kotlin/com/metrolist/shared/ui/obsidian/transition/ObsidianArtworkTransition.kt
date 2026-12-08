/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change artwork transition. Re-implemented
 * from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.transition

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import com.metrolist.shared.ui.obsidian.SongTransitionKind
import com.metrolist.shared.ui.obsidian.rememberObsidianStyle
import com.metrolist.shared.ui.player.PlayerArtworkCrossfade
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Song-change transition for the player artwork.
 *
 * METROLIST and NONE (motion off) render [metrolist] untouched. CLASSIC and SKETCH_WAVE render two
 * artwork panes through [cover] and play on next, previous and automatic advance. A swipe on the
 * artwork changes the art in place, because Metrolist's pane slide already covers it. The direction
 * comes from the queue-index delta.
 *
 * @param enabled false while the player content is hidden or lyrics are showing: art changes in place.
 * @param artworkUrl the artwork URL the player shows now.
 * @param artworkReady true once that artwork belongs to the playing track and has loaded.
 * @param cover draws one artwork pane for a URL.
 * @param metrolist Metrolist's own artwork.
 */
@Composable
internal fun ObsidianArtworkTransition(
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
) {
    when (rememberObsidianStyle().transition) {
        SongTransitionKind.METROLIST, SongTransitionKind.NONE -> {
            metrolist()
        }

        SongTransitionKind.CLASSIC -> {
            ClassicArtwork(tracker, enabled, uiState, artworkUrl, artworkReady, positionFlow, modifier, cover)
        }

        SongTransitionKind.SKETCH_WAVE -> {
            SketchWaveArtwork(tracker, enabled, uiState, artworkUrl, artworkReady, crossfade, positionFlow, modifier, cover)
        }
    }
}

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
        val direction = artworkChangeDirection(last.index, queueIndex, queueSize)
        last.key = trackKey
        last.index = queueIndex
        if (!changed) return@LaunchedEffect
        val source = tracker.consume()
        if (trackKey != null && currentEnabled) currentOnChange(direction, source)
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
                pending.job =
                    scope.launch {
                        awaitArtwork({ currentReady.value })
                        frame = ClassicFrame(frame.generation + 1, currentUrl.value)
                        pending.job = null
                    }
            }
        },
        onArtworkUrl = { url -> if (pending.job == null) frame = frame.copy(url = url) },
    )
    AnimatedContent(
        targetState = frame,
        modifier = modifier,
        contentKey = { it.generation },
        transitionSpec = { classicArtworkTransform(direction) },
        label = "obsidianClassicArtwork",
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

private const val MIX_RECENT_MS = 1_500

/**
 * Two artwork panes ping-pong between outgoing and incoming, so the outgoing pane keeps its
 * composition (no reload flash) and the incoming pane loads while hidden. `wall` is the position in
 * the 2900 ms timeline; it is only read in layer and draw blocks.
 */
@Stable
private class SketchWaveController(
    private val scope: CoroutineScope,
    initialUrl: String?,
    private val artworkReady: () -> Boolean,
) {
    val urls = mutableStateListOf(initialUrl, initialUrl)
    var shown by mutableIntStateOf(0)
        private set
    var session by mutableStateOf<SketchSession?>(null)
        private set
    private val wall = mutableFloatStateOf(SKETCH_WAVE_DURATION_MS.toFloat())
    val wallMs: Float get() = wall.floatValue
    private var driveJob: Job? = null
    private var mixFlipped by mutableStateOf(false)
    private var mixTrackChanged = false
    private var lastMixEnd: TimeMark? = null

    private val mixRecent: Boolean
        get() = lastMixEnd?.let { it.elapsedNow() < MIX_RECENT_MS.milliseconds } == true

    fun onArtworkUrl(url: String?) {
        val current = session
        if (current == null) {
            urls[shown] = url
            return
        }
        if (current.driver == ArtworkDriver.MIX && url != urls[current.outSlot]) mixFlipped = true
        urls[current.inSlot] = url
    }

    fun onChange(
        direction: Int,
        source: ArtworkChangeSource,
        latestUrl: String?,
    ) {
        val mixActive = session?.driver == ArtworkDriver.MIX || mixRecent
        when (selectArtworkDriver(source, mixActive)) {
            ArtworkDriver.NONE -> {
                finishNow()
            }

            ArtworkDriver.MIX -> {
                mixTrackChanged = true
            }

            ArtworkDriver.MANUAL_SKIP -> {
                beginOrRetarget(direction, ArtworkDriver.MANUAL_SKIP, latestUrl)
            }

            ArtworkDriver.NATURAL -> {
                beginOrRetarget(direction, ArtworkDriver.NATURAL, latestUrl)
            }
        }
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
            session = current.copy(driver = driver)
            run(planRetargetSteps(driver, elapsedMs))
            return
        }
        // The art on screen becomes the outgoing pane of a fresh session.
        val outSlot = current?.inSlot ?: shown
        val inSlot = 1 - outSlot
        urls[inSlot] = latestUrl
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
                            awaitArtwork(artworkReady, step.maxMs)
                        }
                    }
                }
                settle()
            }
    }

    suspend fun runMix(
        nextUrl: String?,
        mixProgress: () -> Float,
    ) {
        finishNow()
        val outSlot = shown
        val inSlot = 1 - outSlot
        urls[inSlot] = nextUrl
        mixFlipped = false
        mixTrackChanged = false
        session = SketchSession(outSlot, inSlot, direction = 1, driver = ArtworkDriver.MIX)
        try {
            // After the player flips to the incoming song, the platform reports 1 - progress.
            snapshotFlow { mixToWallMs(if (mixFlipped) 1f - mixProgress() else mixProgress()) }
                .collect { wall.floatValue = it.toFloat() }
        } finally {
            if (session?.driver == ArtworkDriver.MIX) {
                val current = session
                shown = if (mixFlipped || mixTrackChanged) current?.inSlot ?: shown else current?.outSlot ?: shown
                session = null
                wall.floatValue = SKETCH_WAVE_DURATION_MS.toFloat()
                lastMixEnd = TimeSource.Monotonic.markNow()
            }
        }
    }

    fun finishNow() {
        driveJob?.cancel()
        driveJob = null
        settle()
    }

    private fun settle() {
        session?.let { shown = it.inSlot }
        session = null
        wall.floatValue = SKETCH_WAVE_DURATION_MS.toFloat()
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
) {
    val scope = rememberCoroutineScope()
    val currentReady = rememberUpdatedState(artworkReady)
    val currentUrl = rememberUpdatedState(artworkUrl)
    val currentCrossfade = rememberUpdatedState(crossfade)
    val controller = remember { SketchWaveController(scope, artworkUrl) { currentReady.value } }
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
    val mixActive = enabled && crossfade.nextArtworkUrl != null
    LaunchedEffect(mixActive) {
        if (mixActive) {
            controller.runMix(currentCrossfade.value.nextArtworkUrl) { currentCrossfade.value.progressProvider() }
        }
    }
    LaunchedEffect(enabled) { if (!enabled) controller.finishNow() }

    Box(
        modifier =
            modifier.graphicsLayer {
                val current = controller.session
                val ms = controller.wallMs.roundToInt()
                if (current != null && ms < SKETCH_WAVE_DURATION_MS) {
                    val frame = frameAt(ms, current.direction)
                    scaleX = frame.artZoom
                    scaleY = frame.artZoom
                    translationX = frame.xShiftFrac * size.width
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
            },
    ) {
        for (slot in 0..1) {
            key(slot) {
                val current = controller.session
                if (slot == controller.shown || (current != null && (slot == current.inSlot || slot == current.outSlot))) {
                    val isOutgoing = current?.outSlot == slot
                    var slotModifier =
                        Modifier
                            .fillMaxSize()
                            .zIndex(if (isOutgoing) 1f else 0f)
                            .graphicsLayer { alpha = controller.slotAlpha(slot, renderer) }
                    if (current != null && renderer == SketchRenderer.COMPAT) {
                        // The outgoing pane wipes away in the opposite direction of the session.
                        slotModifier =
                            slotModifier.sketchWaveCompatReveal(
                                progress = { controller.compatReveal(slot) },
                                direction = if (isOutgoing) -current.direction else current.direction,
                            )
                    }
                    cover(controller.urls[slot], slotModifier)
                }
            }
        }
    }
}

// endregion

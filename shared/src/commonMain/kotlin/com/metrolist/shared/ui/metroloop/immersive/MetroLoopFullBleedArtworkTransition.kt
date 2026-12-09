/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the song-change transition runs on the expanded artwork exactly as on the
 * card (same session, same driver). Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.immersive

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.metrolist.shared.ui.metroloop.transition.ArtworkChangeTracker
import com.metrolist.shared.ui.metroloop.transition.LocalSketchCoverLayer
import com.metrolist.shared.ui.metroloop.transition.MetroLoopArtworkTransition
import com.metrolist.shared.ui.player.FullscreenArtworkBleed
import com.metrolist.shared.ui.player.FullscreenArtworkContrast
import com.metrolist.shared.ui.player.PlayerArtworkCrossfade
import com.metrolist.shared.ui.player.rememberFullscreenArtworkBitmap
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlin.time.TimeSource

/** What the player hands the full-bleed layer so the song-change transition can run on it. */
internal class FullBleedTransitionSource(
    val tracker: ArtworkChangeTracker,
    val enabled: Boolean,
    val uiState: PlayerViewModel.PlayerUiState,
    val artworkReady: Boolean,
    val positionFlow: StateFlow<Long>,
)

/**
 * The cover for [url] at [size], kept once loaded. The player's prepared artwork switches to the next track at the start
 * of a change, which would make the outgoing pane reload its cover and blink; a pane holds what it has until its URL or
 * the size it is drawn at changes. The held bitmap is state, written from an effect. [rememberFullscreenArtworkBitmap]
 * itself keeps the previous bitmap for the same URL until a request at the new size lands, so a size change can still
 * show the old resolution for a moment.
 */
@Composable
internal fun rememberHeldArtworkBitmap(
    url: String,
    size: IntSize,
): ImageBitmap? {
    var held by remember(url, size) { mutableStateOf<ImageBitmap?>(null) }
    val loaded = rememberFullscreenArtworkBitmap(url, size)
    LaunchedEffect(loaded) { if (loaded != null) held = loaded }
    return loaded ?: held
}

/**
 * Runs Classic or Sketch Wave on the portrait full-bleed cover. Each pane draws one cover through the same
 * [FullscreenArtworkBleed] the static layer uses (cover, blurred bleed below it, toned top band). The Sketch Wave zoom and
 * effect go on the sharp cover only ([LocalSketchCoverLayer]); the blurred continuation and the top band stay still, and
 * so do the status-bar scrim and the controls. METROLIST and NONE draw [metrolist], Metrolist's own cross-fade, untouched.
 *
 * The pane on screen and the one for the current song measure the contrast under the title; the outgoing pane that has
 * been replaced does not. A [FullBleedContrastGate] lets only the pane on screen set the title colours, so they follow
 * the reveal instead of flipping when the change starts.
 */
@Composable
internal fun FullBleedArtworkTransitionHost(
    source: FullBleedTransitionSource,
    thumbnailUrl: String,
    crossfade: PlayerArtworkCrossfade,
    artworkSize: IntSize,
    viewport: IntSize,
    topInset: Int,
    textBounds: Rect?,
    favoriteBounds: Rect?,
    onContrastChanged: (String, FullscreenArtworkContrast?) -> Unit,
    metrolist: @Composable () -> Unit,
) {
    val gate = remember { FullBleedContrastGate<FullscreenArtworkContrast>() }
    val currentOnContrast by rememberUpdatedState(onContrastChanged)
    val currentSongUrl by rememberUpdatedState(thumbnailUrl)
    var visibleUrl by remember { mutableStateOf<String?>(thumbnailUrl) }
    // The player keys its title colours by the current song, so a new song keeps what is on screen until its own art shows.
    LaunchedEffect(thumbnailUrl) { gate.held?.let { currentOnContrast(thumbnailUrl, it) } }
    MetroLoopArtworkTransition(
        tracker = source.tracker,
        enabled = source.enabled,
        uiState = source.uiState,
        artworkUrl = thumbnailUrl,
        artworkReady = source.artworkReady,
        crossfade = crossfade,
        positionFlow = source.positionFlow,
        cover = { url, coverModifier ->
            val sharpLayer = LocalSketchCoverLayer.current
            Box(coverModifier) {
                if (url != null) {
                    FullscreenArtworkBleed(
                        url = url,
                        artwork = rememberHeldArtworkBitmap(url, artworkSize),
                        viewport = viewport,
                        topInset = topInset,
                        textBounds = textBounds,
                        favoriteBounds = favoriteBounds,
                        onContrastChanged = { reported, contrast ->
                            gate.report(reported, contrast)?.let { currentOnContrast(currentSongUrl, it.contrast) }
                        },
                        sharpLayer = sharpLayer,
                        measureContrast = fullBleedPaneMeasuresContrast(url, thumbnailUrl, visibleUrl),
                    )
                }
            }
        },
        metrolist = metrolist,
        onVisibleArtworkUrl = { url ->
            visibleUrl = url
            gate.show(url)?.let { currentOnContrast(currentSongUrl, it.contrast) }
        },
        effectOnCover = true,
    )
}

private class VideoCoverChangeHolder {
    var value = VideoCoverChange()
}

/**
 * Whether the song change in progress involves a video cover on either side, from the playing song ([songKey],
 * [hasVideo]) and the one before it, and not from the song on screen. See [VideoCoverChange]. [displayedIsPlaying] is
 * true once the player shows the playing song, which starts the hold that lets Metrolist's own cover cross-fade finish.
 */
@Composable
internal fun rememberVideoCoverChange(
    songKey: String?,
    hasVideo: Boolean,
    displayedIsPlaying: Boolean,
): Boolean {
    val previous = remember { VideoCoverChangeHolder() }
    var elapsedGeneration by remember { mutableIntStateOf(-1) }
    val displayed by rememberUpdatedState(displayedIsPlaying)
    // Pure in the previous result, which only advances after a composition has been applied.
    val state = nextVideoCoverChange(previous.value, songKey, hasVideo, holdElapsed = elapsedGeneration == previous.value.generation)
    SideEffect { previous.value = state }
    LaunchedEffect(state.generation, state.involvesVideo, hasVideo) {
        if (state.involvesVideo && !hasVideo) {
            val changedAt = TimeSource.Monotonic.markNow()
            // Restarts when the player starts or stops showing the playing song; a cover that never loads still releases.
            snapshotFlow { displayed }.collectLatest { shown ->
                delay(videoCoverHoldDelayMs(shown, changedAt.elapsedNow().inWholeMilliseconds))
                elapsedGeneration = state.generation
            }
        }
    }
    return state.involvesVideo
}

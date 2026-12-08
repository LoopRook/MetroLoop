/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the song-change transition runs on the expanded artwork exactly as on the
 * card (same session, same driver). Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.immersive

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import com.metrolist.shared.ui.obsidian.transition.ArtworkChangeTracker
import com.metrolist.shared.ui.obsidian.transition.ObsidianArtworkTransition
import com.metrolist.shared.ui.player.FullscreenArtworkBleed
import com.metrolist.shared.ui.player.FullscreenArtworkContrast
import com.metrolist.shared.ui.player.PlayerArtworkCrossfade
import com.metrolist.shared.ui.player.rememberFullscreenArtworkBitmap
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.flow.StateFlow

/** What the player hands the full-bleed layer so the song-change transition can run on it. */
internal class FullBleedTransitionSource(
    val tracker: ArtworkChangeTracker,
    val enabled: Boolean,
    val uiState: PlayerViewModel.PlayerUiState,
    val artworkReady: Boolean,
    val positionFlow: StateFlow<Long>,
)

/**
 * The cover for [url], kept once loaded. The player's prepared artwork switches to the next track at the start of a change,
 * which would make the outgoing pane reload its cover and blink; a pane holds what it has until its URL changes.
 */
@Composable
internal fun rememberHeldArtworkBitmap(
    url: String,
    size: IntSize,
): ImageBitmap? {
    val held = remember(url) { arrayOfNulls<ImageBitmap>(1) }
    val loaded = rememberFullscreenArtworkBitmap(url, size)
    if (loaded != null) held[0] = loaded
    return loaded ?: held[0]
}

/**
 * Runs Classic or Sketch Wave on the portrait full-bleed cover. Each pane draws one cover through the same
 * [FullscreenArtworkBleed] the static layer uses (cover, blurred bleed below it, toned top band), so the effect
 * moves the whole layer; the status-bar scrim and the controls stay outside it. METROLIST and NONE draw
 * [metrolist], Metrolist's own cross-fade, untouched.
 *
 * Both panes measure the contrast under the title, and a [FullBleedContrastGate] lets only the pane on screen set
 * the title colours, so they follow the reveal instead of flipping when the change starts.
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
    // The player keys its title colours by the current song, so a new song keeps what is on screen until its own art shows.
    LaunchedEffect(thumbnailUrl) { gate.held?.let { currentOnContrast(thumbnailUrl, it) } }
    ObsidianArtworkTransition(
        tracker = source.tracker,
        enabled = source.enabled,
        uiState = source.uiState,
        artworkUrl = thumbnailUrl,
        artworkReady = source.artworkReady,
        crossfade = crossfade,
        positionFlow = source.positionFlow,
        cover = { url, coverModifier ->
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
                    )
                }
            }
        },
        metrolist = metrolist,
        onVisibleArtworkUrl = { url -> gate.show(url)?.let { currentOnContrast(currentSongUrl, it.contrast) } },
    )
}

/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0.
 */

package com.metrolist.shared.ui.metroloop.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.metrolist.shared.settings.PlayerBackgroundStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.metroloop.ResolvedStyle
import com.metrolist.shared.ui.metroloop.SongTransitionKind
import com.metrolist.shared.ui.metroloop.immersive.MetroLoopImmersive
import com.metrolist.shared.ui.metroloop.immersive.immersiveHidesStatusBar
import com.metrolist.shared.ui.metroloop.immersive.movingCoverShown
import com.metrolist.shared.ui.metroloop.immersive.rememberMetroLoopImmersive
import com.metrolist.shared.ui.metroloop.immersive.rememberVideoCoverChange
import com.metrolist.shared.ui.metroloop.layout.isMetroLoopPhone
import com.metrolist.shared.ui.metroloop.layout.metroLoopArtworkShape
import com.metrolist.shared.ui.metroloop.lyrics.LyricsBackdrop
import com.metrolist.shared.ui.metroloop.lyrics.LyricsBackdropDriver
import com.metrolist.shared.ui.metroloop.motionEnabled
import com.metrolist.shared.ui.metroloop.rememberResolvedStyle
import com.metrolist.shared.ui.player.CanvasLayers
import com.metrolist.shared.ui.player.PlayerPlatform
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.viewmodels.PlayerViewModel

/*
 * T17: MetroLoop's player work, kept out of Metrolist's PlayerScreen.kt. PlayerScreen calls three stages, each at the
 * place where the code it replaces used to sit, so composition order and state lifetimes are unchanged:
 *
 *   1. [rememberMetroLoopStyle]  early: the resolved style, the phone check and the Immersive capability.
 *   2. [rememberMetroLoopPlayer] after Metrolist's cover state: the Immersive state, the moving-cover predicate and
 *      the Live Background decision.
 *   3. [MetroLoopPlayer.scene]    inside the player's layout: the layout plan and the song-change transition inputs
 *      (see MetroLoopScene.kt).
 *
 * Nothing here decides anything new. Every rule is the one PlayerScreen had inline.
 */

/** What MetroLoop applies to this player: the resolved style, whether the MetroLoop layout fits, and Immersive. */
@Immutable
internal data class MetroLoopStyle(
    val style: ResolvedStyle,
    /** The MetroLoop layout may be used on this device (a phone, not a TV, layout resolved on). */
    val phone: Boolean,
    /** Immersive Player Mode takes over the artwork area: portrait phone with the option on. */
    val immersiveCapable: Boolean,
    /** The MetroLoop title motion follows the same resolver gate; reduced motion or a zero scale disables it. */
    val motionEnabled: Boolean,
) {
    /** The artwork card's own corner shape in the MetroLoop layout, or null so Metrolist keeps its shape. */
    val artworkShape get() = metroLoopArtworkShape(phone)

    /**
     * Immersive hides the status bar alone (never the navigation bar) while the art is expanded and the lyrics are
     * closed. Metrolist's own rule (hide both) wins when it already applies.
     */
    fun hidesStatusBarOnly(
        isInPipMode: Boolean,
        hidesSystemBars: Boolean,
        sheetExpanded: Boolean,
        lyricsVisible: Boolean,
    ): Boolean =
        !isInPipMode && !hidesSystemBars && immersiveCapable && sheetExpanded &&
            immersiveHidesStatusBar(immersive = immersiveCapable, lyricsOpen = lyricsVisible)
}

/** Stage 1. Resolves the style once, near the top of PlayerScreen, so Immersive can set FULLSCREEN aside below it. */
@Composable
internal fun rememberMetroLoopStyle(
    isTv: Boolean,
    windowSize: IntSize,
    isLandscape: Boolean,
): MetroLoopStyle {
    val style = rememberResolvedStyle()
    val phone =
        isMetroLoopPhone(
            style.metroLoopLayout,
            isTv,
            with(LocalDensity.current) { minOf(windowSize.width, windowSize.height).toDp().value },
        )
    val motionEnabled =
        motionEnabled(
            rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f,
            rememberReducedMotion(),
        )
    return MetroLoopStyle(style, phone, style.immersiveArtwork && phone && !isLandscape, motionEnabled)
}

/**
 * The live MetroLoop state of the player: Immersive, the moving-cover predicate and the Live Background decision.
 * Stable: every property is a value, or a state holder whose reads are observable, and it is remembered by its inputs.
 */
@Stable
internal class MetroLoopPlayer(
    val style: MetroLoopStyle,
    val immersive: MetroLoopImmersive,
    /** True once the Immersive layer has any progress; a state read, so read it where the layer is drawn. */
    val immersiveLayerVisible: State<Boolean>,
    /** An animated cover or canvas is on screen, on the playing song, or on either side of a change still cross-fading. */
    val movingCover: Boolean,
    val changeInvolvesMovingCover: Boolean,
    /** The Live Background mesh replaces the background style chain. */
    val liveBackgroundVisible: Boolean,
) {
    val immersiveCapable get() = style.immersiveCapable

    /**
     * The background style the rest of the player reads. BLURRED_ARTWORK is the stand-in while the mesh shows: it
     * already means light text, the dark palette and no gradient overlay. Immersive without the mesh fades its art into
     * the static blurred artwork, which also keeps the text light.
     */
    fun backgroundStyle(chosen: PlayerBackgroundStyle): PlayerBackgroundStyle =
        if (liveBackgroundVisible || immersiveCapable) PlayerBackgroundStyle.BLURRED_ARTWORK else chosen

    /**
     * T31: a lyrics style's dark backdrop is on screen and at least half opaque, on the way in or out. The player's text, controls and
     * status bar icons are light while it is, whatever the background style would choose; they follow the backdrop's own fade.
     */
    val lyricsBackdropLight: Boolean get() = LyricsBackdrop.lightContent

    /** T31: the lyrics style's backdrop covers the player, so the background chain and the contrast scrim are not composed. */
    val lyricsBackdropCovers: Boolean get() = LyricsBackdrop.covers
}

/**
 * Stage 2. Sits right after Metrolist's cover state, because it reads it.
 *
 * Live Background overrides the chosen background style, but only where the mesh can be seen. Static or animated
 * fullscreen artwork (Metrolist's FULLSCREEN and CANVAS thumbnail styles) is drawn over the whole screen, so there the
 * stock background is left alone. Immersive sets FULLSCREEN aside and fades its art into transparent, so the mesh shows
 * under it. Lyrics are not covered, so the mesh shows behind them.
 */
@Composable
internal fun rememberMetroLoopPlayer(
    style: MetroLoopStyle,
    uiState: PlayerViewModel.PlayerUiState,
    platform: PlayerPlatform,
    canvasLayers: CanvasLayers,
    artworkAllowedOnNetwork: Boolean,
    prefersTallCover: Boolean,
    displaysPlayingSong: Boolean,
    usesFullscreenThumbnail: Boolean,
    usesCanvasThumbnail: Boolean,
    renderAnimatedCover: Boolean,
    isArtworkCover: Boolean,
    displayedSongHasMovingCover: Boolean,
    hasArtwork: Boolean,
): MetroLoopPlayer {
    val playingCanvasLayer =
        remember(
            uiState.currentSong,
            platform,
            canvasLayers.failed,
            artworkAllowedOnNetwork,
            Settings.shared.isCanvasEnabled,
            Settings.shared.enableAnimatedCovers,
            Settings.shared.canvasContentOrder,
            Settings.shared.canvasEnabledSources,
            Settings.shared.musicVideoPlaybackEnabled,
            Settings.shared.animatedCoverResolution,
            prefersTallCover,
        ) { if (artworkAllowedOnNetwork) canvasLayers.select(uiState.currentSong, platform, preferTall = prefersTallCover) else null }
    val playingSongHasMovingCover = playingCanvasLayer != null
    val changeInvolvesMovingCover =
        rememberVideoCoverChange(uiState.currentSong?.id, playingSongHasMovingCover, displaysPlayingSong)
    val movingCover =
        movingCoverShown(
            canvasThumbnailShown = usesCanvasThumbnail,
            animatedCoverRendered = renderAnimatedCover && isArtworkCover,
            displayedSongHasMovingCover = displayedSongHasMovingCover,
            playingSongHasMovingCover = playingSongHasMovingCover,
            changeInvolvesMovingCover = changeInvolvesMovingCover,
        )
    // Immersive Player Mode: the art is full bleed whenever it applies; only the lyrics fade it out.
    val immersive =
        rememberMetroLoopImmersive(
            immersive = style.immersiveCapable,
            lyricsOpen = uiState.isLyricsVisible,
            motionEnabled = style.style.transition != SongTransitionKind.NONE,
        )
    val immersiveLayerVisible = remember(immersive) { derivedStateOf { immersive.progress.value > 0.001f } }
    // T31: which lyrics style's backdrop the player shows, and its open progress.
    LyricsBackdropDriver(
        lyricsOpen = uiState.isLyricsVisible,
        lyricsEmpty = uiState.lyrics.isEmpty(),
        lyricsLoading = uiState.isLyricsLoading,
    )
    val meshCoveredByArtwork = !uiState.isLyricsVisible && ((usesFullscreenThumbnail && hasArtwork) || usesCanvasThumbnail)
    val liveBackgroundVisible = style.style.liveBackground && !meshCoveredByArtwork
    // Remembered by its inputs, so the instance only changes when one of them does and the hooks that take it can skip.
    return remember(style, immersive, immersiveLayerVisible, movingCover, changeInvolvesMovingCover, liveBackgroundVisible) {
        MetroLoopPlayer(
            style = style,
            immersive = immersive,
            immersiveLayerVisible = immersiveLayerVisible,
            movingCover = movingCover,
            changeInvolvesMovingCover = changeInvolvesMovingCover,
            liveBackgroundVisible = liveBackgroundVisible,
        )
    }
}

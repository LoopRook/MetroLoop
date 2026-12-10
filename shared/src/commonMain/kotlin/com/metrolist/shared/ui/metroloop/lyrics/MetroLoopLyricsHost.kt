/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Lyrics style host (T22). One tagged hook in Metrolist's LyricsViewWithPosition calls [MetroLoopLyricsHost]; when it returns
 * false Metrolist's own view draws, untouched. Everything else lives in this folder. Style design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.flow.StateFlow

/** The inputs of Metrolist's `LyricsViewWithPosition`, passed on unchanged to the style that draws. Built only when one does. */
@Stable
internal class LyricsHostParams(
    val viewModel: PlayerViewModel,
    val lyrics: List<LyricsEntry>,
    val songwriters: List<String>,
    val agents: Map<String, AgentInfo>,
    val provider: String?,
    val timingOffsetMs: Int,
    val onSeek: (Long, PlaybackSeekSource) -> Unit,
    val isLoading: Boolean,
    val textColor: Color,
    val isCasting: Boolean,
    val isBuffering: Boolean,
    val modifier: Modifier,
)

/**
 * What a style reads about playback besides the lyrics. The player fills it from its view model; the Lyrics settings preview (T32)
 * fills it from its own clock, so the same style code draws in both.
 */
@Stable
internal class LyricsPlayback(
    val songKey: String?,
    val isPlaying: Boolean,
    val playbackSpeed: Float,
    val positionFlow: StateFlow<Long>,
    val positionReader: () -> Long,
    /** False while the player is hidden: the position stops updating and the list stops following. */
    val active: Boolean,
    val isCasting: Boolean,
    val isBuffering: Boolean,
    val providerUrl: String?,
    /** Long press on a line (share or copy), or null where there is none. */
    val shareLyrics: ((String) -> Unit)?,
)

/**
 * The styles whose renderer has landed. Each style task flips the flag in its own file (`FluidLyricsReady` and so on), so no
 * shared registry is edited. Until then the style behaves as Metrolist's, and the Lyrics page locks nothing for it.
 */
internal fun readyLyricsStyles(): Set<MetroLoopLyricsStyle> =
    buildSet {
        if (FluidLyricsReady) add(MetroLoopLyricsStyle.FLUID)
        if (KineticLyricsReady) add(MetroLoopLyricsStyle.KINETIC)
        if (TimelineLyricsReady) add(MetroLoopLyricsStyle.TIMELINE)
    }

/** True on the portrait phone player (smallest width under 600 dp, not a TV, portrait window). Tablets and landscape say false. */
@Composable
internal fun rememberLyricsPhonePortraitHost(): Boolean {
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val smallestWidthDp = with(density) { minOf(windowSize.width, windowSize.height).toDp().value }
    return isLyricsPhonePortraitHost(
        isTv = LocalIsTv.current,
        smallestWidthDp = smallestWidthDp,
        isPortrait = windowSize.width <= windowSize.height,
    )
}

/**
 * For T31: whether the player's mesh and contrast scrim must be hidden right now because a fork lyrics style draws its own
 * backdrop. Uses the same gate as the host, so it is false for the Metrolist style, a stub, landscape, tablets, unsynced and
 * loading lyrics.
 */
internal fun lyricsOwnsBackdropNow(
    hostIsPhonePortrait: Boolean,
    lyrics: List<LyricsEntry>,
    isLoading: Boolean,
): Boolean = lyricsOwnsBackdropNow(Settings.shared.metroLoopLyricsStyle, readyLyricsStyles(), hostIsPhonePortrait, lyrics, isLoading)

/** [lyricsOwnsBackdropNow] with the style and the ready renderers passed in, so it can be tested without the settings. */
internal fun lyricsOwnsBackdropNow(
    style: MetroLoopLyricsStyle,
    ready: Set<MetroLoopLyricsStyle>,
    hostIsPhonePortrait: Boolean,
    lyrics: List<LyricsEntry>,
    isLoading: Boolean,
): Boolean {
    if (!hostIsPhonePortrait || style == MetroLoopLyricsStyle.METROLIST || style !in ready) return false
    return lyricsOwnsBackdrop(style, hostIsPhonePortrait, lyricsCanUseForkStyle(lyrics, isLoading), ready)
}

/**
 * Draws the chosen fork lyrics style and returns true, or returns false and draws nothing, so the caller shows Metrolist's view.
 * Falls back (false) for the Metrolist style, anywhere but the portrait phone host, a style whose renderer has not landed, and
 * unsynced, placeholder or loading lyrics. The cheap checks come first, so the common case (Metrolist style) reads one setting
 * and never looks at the lyrics or builds anything.
 */
@Composable
internal fun MetroLoopLyricsHost(
    hostIsPhonePortrait: Boolean,
    viewModel: PlayerViewModel,
    lyrics: List<LyricsEntry>,
    songwriters: List<String>,
    agents: Map<String, AgentInfo>,
    provider: String?,
    timingOffsetMs: Int,
    onSeek: (Long, PlaybackSeekSource) -> Unit,
    isLoading: Boolean,
    textColor: Color,
    isCasting: Boolean,
    isBuffering: Boolean,
    modifier: Modifier,
): Boolean {
    val style = Settings.shared.metroLoopLyricsStyle
    val ready = readyLyricsStyles()
    if (!hostIsPhonePortrait || style == MetroLoopLyricsStyle.METROLIST || style !in ready) return false
    val synced = remember(lyrics, isLoading) { lyricsCanUseForkStyle(lyrics, isLoading) }
    val renderer = resolveLyricsRenderer(style, hostIsPhonePortrait, synced, ready)
    if (renderer == LyricsRenderer.METROLIST) return false
    val params =
        remember(
            viewModel,
            lyrics,
            songwriters,
            agents,
            provider,
            timingOffsetMs,
            onSeek,
            isLoading,
            textColor,
            isCasting,
            isBuffering,
            modifier,
        ) {
            LyricsHostParams(
                viewModel,
                lyrics,
                songwriters,
                agents,
                provider,
                timingOffsetMs,
                onSeek,
                isLoading,
                textColor,
                isCasting,
                isBuffering,
                modifier,
            )
        }
    when (renderer) {
        LyricsRenderer.FLUID -> FluidLyricsView(params)
        LyricsRenderer.KINETIC -> KineticLyricsView(params)
        LyricsRenderer.TIMELINE -> TimelineLyricsView(params)
        LyricsRenderer.METROLIST -> Unit
    }
    return true
}

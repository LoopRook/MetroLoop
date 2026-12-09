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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.metroloop.rememberResolvedStyle
import com.metrolist.shared.viewmodels.PlayerViewModel

/** The inputs of Metrolist's `LyricsViewWithPosition`, passed on unchanged so a style (or its fallback) can use them. */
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
 * The styles whose renderer has landed. Each style task flips the flag in its own file (`FluidLyricsReady` and so on), so no
 * shared registry is edited. Until then the style behaves as Metrolist's.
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
 * Draws the chosen fork lyrics style and returns true, or returns false and draws nothing, so the caller shows Metrolist's view.
 * Falls back (false) for the Metrolist style, anywhere but the portrait phone host, unsynced, placeholder or loading lyrics,
 * and a style whose renderer has not landed.
 */
@Composable
internal fun MetroLoopLyricsHost(
    hostIsPhonePortrait: Boolean,
    params: LyricsHostParams,
): Boolean {
    val style = rememberResolvedStyle().lyricsStyle
    // Cheapest checks first: the common case (Metrolist style) never looks at the lyrics.
    if (style == MetroLoopLyricsStyle.METROLIST || !hostIsPhonePortrait) return false
    val renderer =
        resolveLyricsRenderer(
            style = style,
            hostIsPhonePortrait = hostIsPhonePortrait,
            hasSyncedLyrics = lyricsCanUseForkStyle(params.lyrics, params.isLoading),
            rendererReady = readyLyricsStyles(),
        )
    when (renderer) {
        LyricsRenderer.METROLIST -> return false
        LyricsRenderer.FLUID -> FluidLyricsView(params)
        LyricsRenderer.KINETIC -> KineticLyricsView(params)
        LyricsRenderer.TIMELINE -> TimelineLyricsView(params)
    }
    return true
}

/**
 * What a stub draws until its style lands: Metrolist's own lyrics view, through the same entry point with the host switched off,
 * so the hook falls through and nothing is duplicated.
 */
@Composable
internal fun MetrolistLyricsFallback(params: LyricsHostParams) {
    com.metrolist.shared.ui.player.LyricsViewWithPosition(
        viewModel = params.viewModel,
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
        modifier = params.modifier,
        hostIsPhonePortrait = false,
    )
}

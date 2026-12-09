/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Which lyrics renderer the host uses (T22). Pure, so the decision is tested on the JVM. Style design after Obsidian Music
 * v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.api.lyrics.LyricsUtils
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.ui.metroloop.layout.isMetroLoopPhone

/** What draws the lyrics list. METROLIST is Metrolist's own view, untouched. */
enum class LyricsRenderer { METROLIST, FLUID, KINETIC, TIMELINE }

/**
 * A fork style is used only on the portrait phone host, only with synced lyrics (word or line), and only once its renderer has
 * landed ([rendererReady]). In every other case, and for the Metrolist style, Metrolist's own view draws the lyrics.
 */
fun resolveLyricsRenderer(
    style: MetroLoopLyricsStyle,
    hostIsPhonePortrait: Boolean,
    hasSyncedLyrics: Boolean,
    rendererReady: Set<MetroLoopLyricsStyle>,
): LyricsRenderer {
    if (!hostIsPhonePortrait || !hasSyncedLyrics || style !in rendererReady) return LyricsRenderer.METROLIST
    return when (style) {
        MetroLoopLyricsStyle.METROLIST -> LyricsRenderer.METROLIST
        MetroLoopLyricsStyle.FLUID -> LyricsRenderer.FLUID
        MetroLoopLyricsStyle.KINETIC -> LyricsRenderer.KINETIC
        MetroLoopLyricsStyle.TIMELINE -> LyricsRenderer.TIMELINE
    }
}

/**
 * Whether the lyrics are real timed lyrics a fork style can draw. Loading, empty lyrics, the "not found" placeholder, one blank
 * line and plain (untimed) text all fall back to Metrolist's view, so a half-built style is never shown.
 */
fun lyricsCanUseForkStyle(
    lyrics: List<LyricsEntry>,
    isLoading: Boolean,
): Boolean = !isLoading && LyricsUtils.hasPlaybackTiming(lyrics)

/**
 * The portrait phone host: the same phone check the player uses for the MetroLoop layout (smallest width under 600 dp, not a TV),
 * and a portrait window. The lyrics style is its own setting, so the MetroLoop layout option is not part of it.
 */
fun isLyricsPhonePortraitHost(
    isTv: Boolean,
    smallestWidthDp: Float,
    isPortrait: Boolean,
): Boolean = isPortrait && isMetroLoopPhone(metroLoopLayout = true, isTv = isTv, smallestWidthDp = smallestWidthDp)

/** The fork style that actually draws, or null while Metrolist's own view does (any gate above says no). */
fun drawnForkStyle(
    style: MetroLoopLyricsStyle,
    hostIsPhonePortrait: Boolean,
    hasSyncedLyrics: Boolean,
    rendererReady: Set<MetroLoopLyricsStyle>,
): MetroLoopLyricsStyle? =
    when (resolveLyricsRenderer(style, hostIsPhonePortrait, hasSyncedLyrics, rendererReady)) {
        LyricsRenderer.METROLIST -> null
        LyricsRenderer.FLUID -> MetroLoopLyricsStyle.FLUID
        LyricsRenderer.KINETIC -> MetroLoopLyricsStyle.KINETIC
        LyricsRenderer.TIMELINE -> MetroLoopLyricsStyle.TIMELINE
    }

/**
 * Whether the player's own backdrop (mesh and contrast scrim) must be hidden because a fork style draws its own. True only for a
 * style that is really drawing here ([drawnForkStyle]), so a stub, landscape, a tablet, unsynced lyrics or the Metrolist style
 * never hide the backdrop. T31 reads this, not `traitsOf(...).ownsBackdrop` on its own, which is look data only.
 */
fun lyricsOwnsBackdrop(
    style: MetroLoopLyricsStyle,
    hostIsPhonePortrait: Boolean,
    hasSyncedLyrics: Boolean,
    rendererReady: Set<MetroLoopLyricsStyle>,
): Boolean = drawnForkStyle(style, hostIsPhonePortrait, hasSyncedLyrics, rendererReady)?.let { traitsOf(it).ownsBackdrop } ?: false

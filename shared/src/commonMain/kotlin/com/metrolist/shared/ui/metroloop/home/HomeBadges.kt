/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the small heart, library, download and explicit marks beside a song. Metrolist's icons carry colours made for a
 * dark page, so on a light home style they all but vanish; here they take the style's colours instead.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.metrolist.shared.ui.theme.contrastRatio

/** What a small mark needs against the surface it sits on to be made out. */
internal const val BADGE_CONTRAST = 3.0

/**
 * The colour of a song mark on this look's pages, cards and current-song row: the red for the heart and the soft ink for
 * the rest, each moved towards the ink until it reads.
 */
internal fun HomeLook.badgeTint(liked: Boolean): Color {
    // The strongest card and the current song's row are the hardest surfaces, so what reads there reads on the page too.
    val card = mixSrgb(ink, background, CONTAINER_HIGHEST_SHARE)
    val currentSong = mixSrgb(schemePrimary, background, PRIMARY_CONTAINER_SHARE)
    return walkTowards(if (liked) heart else inkSoft, ink) {
        contrastRatio(it, card) >= BADGE_CONTRAST && contrastRatio(it, currentSong) >= BADGE_CONTRAST
    }
}

/**
 * The tint for one of Metrolist's song marks: the home style's colour while one is active, else unspecified, which
 * keeps the icon's own colours. Marks drawn over artwork opt out by providing a null [LocalHomeLook].
 */
@Composable
@ReadOnlyComposable
fun songBadgeTint(liked: Boolean = false): Color = LocalHomeLook.current?.badgeTint(liked) ?: Color.Unspecified

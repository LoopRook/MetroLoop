/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the small heart, library, download and explicit marks beside a song. Metrolist's icons carry colours made for a
 * dark page, so on a light home style they all but vanish; here they take the style's colours instead.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

/** What a small mark needs against the surface it sits on to be made out. */
internal const val BADGE_CONTRAST = 3.0

/** The colour of a song mark on this look's pages and cards: a readable red for the heart, the soft ink for the rest. */
internal fun HomeLook.badgeTint(liked: Boolean): Color {
    if (!liked) return inkSoft
    // The strongest card is the hardest surface for the red, so what reads there reads on the page too.
    val card = mixSrgb(ink, background, CONTAINER_HIGHEST_SHARE)
    return moveUntilReadable(heart, card, BADGE_CONTRAST).color
}

/**
 * The tint for one of Metrolist's song marks: the home style's colour while one is active, else unspecified, which
 * keeps the icon's own colours. Marks drawn over artwork opt out by providing a null [LocalHomeLook].
 */
@Composable
@ReadOnlyComposable
fun songBadgeTint(liked: Boolean = false): Color = LocalHomeLook.current?.badgeTint(liked) ?: Color.Unspecified

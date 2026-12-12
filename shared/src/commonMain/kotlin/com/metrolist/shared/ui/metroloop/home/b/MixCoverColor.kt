/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T50: the colour of one cover, for the cube sides. It is the same extraction the player's cover colour uses
 * (`rememberArtworkSeedColor`), kept per picture address so a cover that moves or comes back is never read twice.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.metrolist.shared.ui.theme.rememberArtworkSeedColor

private const val COLOUR_CACHE_SIZE = 32

/** Only touched from the UI thread. */
private val coverColours = LinkedHashMap<String, Color>()

/** The cover's colour, or [fallback] until it has been read (or when there is no picture). */
@Composable
internal fun rememberCoverColour(
    url: String?,
    fallback: Color,
): Color {
    if (url == null) return fallback
    coverColours[url]?.let { return it }
    val seed = rememberArtworkSeedColor(url) ?: return fallback
    coverColours[url] = seed
    while (coverColours.size > COLOUR_CACHE_SIZE) coverColours.remove(coverColours.keys.first())
    return seed
}

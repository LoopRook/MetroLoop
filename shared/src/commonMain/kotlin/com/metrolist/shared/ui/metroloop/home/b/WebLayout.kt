/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T52: where the web's covers sit. Pure: one centre cover and up to five around it, in the mockup's places.
 * Coordinates are inside the web's own 392 x 404 area, which starts 142 design units into the part.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.ui.metroloop.home.picks.WebStop

/** One cover of the web, centred on ([x], [y]) inside the web area. */
data class WebNode(
    val artistId: String,
    val x: Float,
    val y: Float,
    val scale: Float,
    val centre: Boolean,
)

/** The web area, design units, from measurements section 7. */
const val WEB_AREA_WIDTH = 392f
const val WEB_AREA_HEIGHT = 404f

/** The cover's draw size before [WebNode.scale], design units. */
const val WEB_NODE_SIZE = 124f

/** Where the middle cover sits, in the web area. */
internal const val WEB_CENTRE_X = 196f
internal const val WEB_CENTRE_Y = 184f

/** How big the covers around the middle are; their names are drawn inside this scale. */
internal const val WEB_AROUND_SCALE = 0.6f

private const val CENTRE_SCALE = 1.22f

/** Where the covers around the middle go, in the order the picks list them: above, right, below right, below left, left. */
private val AroundPlaces =
    listOf(
        196f to 42f,
        328f to 140f,
        290f to 318f,
        102f to 318f,
        64f to 140f,
    )

/**
 * The covers drawn for [stop]: the middle one first, then the ones around it in the places above. Each artist appears
 * once: a repeat of the middle, a repeat of another cover or an artist without an id is left out, and the covers after
 * it close up so no place is left empty.
 */
fun webNodes(stop: WebStop): List<WebNode> {
    val out = ArrayList<WebNode>(AroundPlaces.size + 1)
    out += WebNode(stop.centre.id, WEB_CENTRE_X, WEB_CENTRE_Y, CENTRE_SCALE, centre = true)
    val seen = HashSet<String>(AroundPlaces.size + 1)
    seen += stop.centre.id
    for (artist in stop.around) {
        if (out.size > AroundPlaces.size) break
        if (artist.id.isBlank() || !seen.add(artist.id)) continue
        val (x, y) = AroundPlaces[out.size - 1]
        out += WebNode(artist.id, x, y, WEB_AROUND_SCALE, centre = false)
    }
    return out
}

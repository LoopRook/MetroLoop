/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T52: the pure numbers behind the web: one centre cover, up to five around it, all inside the web's 392 x 404 area.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.ui.metroloop.home.picks.WebStop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WebLayoutTest {
    private fun artist(id: String) = ArtistItem(id = id, title = id.replaceFirstChar { it.uppercase() }, thumbnail = null)

    @Test
    fun fiveAroundTakeTheMockupPlaces() {
        val stop = WebStop(artist("lead"), listOf(artist("a"), artist("b"), artist("c"), artist("d"), artist("e")))
        val nodes = webNodes(stop)
        assertEquals(6, nodes.size)
        assertEquals(WebNode("lead", 196f, 184f, 1.22f, centre = true), nodes[0])
        assertEquals(
            listOf(
                WebNode("a", 196f, 42f, 0.6f, centre = false),
                WebNode("b", 328f, 140f, 0.6f, centre = false),
                WebNode("c", 290f, 318f, 0.6f, centre = false),
                WebNode("d", 102f, 318f, 0.6f, centre = false),
                WebNode("e", 64f, 140f, 0.6f, centre = false),
            ),
            nodes.drop(1),
        )
    }

    @Test
    fun fewerThanFiveLeaveNoEmptyNode() {
        val two = webNodes(WebStop(artist("lead"), listOf(artist("a"), artist("b"))))
        assertEquals(listOf("lead", "a", "b"), two.map { it.artistId })
        val one = webNodes(WebStop(artist("lead"), listOf(artist("a"))))
        assertEquals(listOf("lead", "a"), one.map { it.artistId })
        assertEquals(two[1], one[1])
        assertEquals(listOf("lead"), webNodes(WebStop(artist("lead"), emptyList())).map { it.artistId })
    }

    @Test
    fun theCentreIsNeverAlsoAround() {
        val nodes = webNodes(WebStop(artist("lead"), listOf(artist("a"), artist("lead"), artist("b"))))
        assertEquals(listOf("lead", "a", "b"), nodes.map { it.artistId })
        // A dropped repeat leaves no gap: the next artist still takes the second place.
        assertEquals(WebNode("b", 328f, 140f, 0.6f, centre = false), nodes[2])
    }

    @Test
    fun everyNodeStaysOnScreen() {
        val around = List(5) { artist("a$it") }
        for (node in webNodes(WebStop(artist("lead"), around))) {
            val half = WEB_NODE_SIZE * node.scale / 2f
            assertTrue(node.x - half >= 0f, "${node.artistId} leaves the left edge")
            assertTrue(node.x + half <= 392f, "${node.artistId} leaves the right edge")
            assertTrue(node.y - half >= 0f, "${node.artistId} leaves the top")
            assertTrue(node.y + half <= 404f, "${node.artistId} leaves the bottom")
        }
    }

    @Test
    fun aNameIsCentredOnItsCoverAndNoWiderThan120() {
        val nodes = webNodes(WebStop(artist("lead"), List(5) { artist("a$it") }))
        for (node in nodes.filter { !it.centre }) {
            val rect = webLabelRect(node.x, node.y, node.scale)
            assertEquals(node.x, rect.left + rect.width / 2f, 0.001f)
            assertTrue(rect.width <= 120f)
            // Under the cover: below its bottom edge, and not further than a name's height from it.
            val coverBottom = node.y + WEB_NODE_SIZE * node.scale / 2f
            assertTrue(rect.top > coverBottom && rect.top < coverBottom + 12f)
        }
        assertEquals(140f + 43.2f, webLabelRect(328f, 140f, 0.6f).top, 0.01f)
    }

    @Test
    fun theTappedCoverGoesToTheMiddleAtOnceAndTheRestAreLeftOut() {
        val nodes = webNodes(WebStop(artist("lead"), listOf(artist("a"), artist("b"))))
        val moved = optimisticWebNodes(nodes, "b")
        assertEquals(listOf(WebNode("b", 196f, 184f, 1.22f, centre = true)), moved)
        assertEquals(nodes, optimisticWebNodes(nodes, "nobody"))
    }
}

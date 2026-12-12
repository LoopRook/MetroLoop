/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T50: where each leader's cover goes in Your Mix, in each of the three looks.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.HomeMixLook
import com.metrolist.shared.ui.metroloop.home.picks.YourMix
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MixSlotsTest {
    private fun at(
        x: Float,
        y: Float,
        size: Float,
    ) = { s: CoverSlot -> s.x == x && s.y == y && s.size == size }

    private val lead = at(196f, 320f, 232f)
    private val back0 = at(344f, 318f, 100f)
    private val back1 = at(352f, 214f, 76f)
    private val back2 = at(290f, 140f, 80f)
    private val back3 = at(38f, 334f, 60f)
    private val back4 = at(46f, 250f, 112f)
    private val hid0 = at(352f, 96f, 50f)
    private val hid1 = at(14f, 372f, 44f)
    private val hid2 = at(60f, 388f, 44f)

    @Test
    fun nineLeadersFillTheSlotsLikeTheMockup() {
        val slots = mixSlots(HomeMixLook.NAMES, 9, 0, (0 until 9).toList())
        assertEquals(9, slots.size)
        val expected = listOf(lead, back0, back1, back2, hid0, hid2, hid1, back3, back4)
        expected.forEachIndexed { i, check -> assertTrue(check(slots[i]), "index $i is at ${slots[i]}") }
        // The offset rule follows the leader: leader 3 puts index 4 on BACK0 and index 2 on BACK4.
        val moved = mixSlots(HomeMixLook.NAMES, 9, 3, (0 until 9).toList())
        assertTrue(lead(moved[3]))
        assertTrue(back0(moved[4]))
        assertTrue(back4(moved[2]))
    }

    @Test
    fun threeBackCoversHideTwoSlots() {
        val slots = mixSlots(HomeMixLook.NAMES, 9, 0, (0 until 9).toList())
        assertFalse(slots[3].shown, "BACK2")
        assertFalse(slots[7].shown, "BACK3")
        assertTrue(slots[0].shown && slots[1].shown && slots[2].shown && slots[8].shown)
        assertFalse(slots[4].shown || slots[5].shown || slots[6].shown, "hidden slots")
        assertTrue(slots[2].blurred && slots[3].blurred && slots[7].blurred)
        assertFalse(slots[0].blurred || slots[1].blurred || slots[8].blurred)
    }

    @Test
    fun fewLeadersLeaveSlotsEmpty() {
        for (n in 1..3) {
            for (look in HomeMixLook.entries) {
                for (leader in 0 until n) {
                    val slots = mixSlots(look, n, leader, (0 until n).toList())
                    assertEquals(n, slots.size)
                    assertTrue(slots[leader].shown, "the leader is always shown")
                    if (look == HomeMixLook.NAMES) assertTrue(lead(slots[leader]))
                    assertEquals(n, slots.map { it.x to it.y }.toSet().size, "no slot twice for $n leaders in $look")
                }
            }
        }
        assertTrue(mixSlots(HomeMixLook.NAMES, 0, 0, emptyList()).isEmpty())
    }

    @Test
    fun floatingOrderPutsTheOldLeaderLast() {
        assertEquals(listOf(2, 1, 3, 4, 5, 6, 7, 8, 0), nextOrder((0..8).toList(), 2))
        assertEquals((0..8).toList(), nextOrder((0..8).toList(), 0), "tapping the leader changes nothing")
        val slots = mixSlots(HomeMixLook.FLOATING, 9, 0, nextOrder((0..8).toList(), 2))
        assertTrue(lead(slots[2]))
        assertFalse(slots[0].shown, "the old leader is hidden at the end")
        assertEquals(70f, slots[1].x)
    }

    @Test
    fun noCoverMiddleUnderAButton() {
        // Red play button: x 18..121, y 364..467. Info panel: x 240..382, y 374..464.
        for (look in HomeMixLook.entries) {
            for (n in 1..9) {
                for (leader in 0 until n) {
                    val order = if (look == HomeMixLook.NAMES) (0 until n).toList() else nextOrder((0 until n).toList(), leader)
                    mixSlots(look, n, leader, order).filter { it.shown }.forEach {
                        val redHit = it.x in 18f..121f && it.y in 364f..467f
                        val infoHit = it.x in 240f..382f && it.y in 374f..464f
                        assertFalse(redHit || infoHit, "$look n=$n leader=$leader: $it")
                    }
                }
            }
        }
    }

    @Test
    fun cubesPlaceTheFrontOnes() {
        val slots = mixSlots(HomeMixLook.CUBES, 9, 0, (0..8).toList())
        assertEquals(66f, slots[1].size)
        assertEquals(24f, slots[1].rotateY)
        assertEquals(-14f, slots[2].rotateY)
        assertEquals(-30f, slots[3].rotateY)
        assertTrue(abs(slots[2].y - 566f) < 0.01f)
    }

    @Test
    fun wheelRowsShrinkAndFade() {
        val (s0, a0) = wheelRow(0f)
        assertEquals(1f, s0, 0.001f)
        assertEquals(1f, a0, 0.001f)
        val (s1, a1) = wheelRow(1f)
        assertEquals(0.83f, s1, 0.001f)
        assertEquals(0.72f, a1, 0.001f)
        val (s3, a3) = wheelRow(3f)
        assertEquals(0.626f, s3, 0.001f)
        assertEquals(0.4f, a3, 0.001f)
        assertEquals(wheelRow(1f), wheelRow(-1f))
    }

    @Test
    fun countsNeverBelongToAnotherLeader() {
        fun song(i: Int) = SongItem(id = "s$i", title = "t", thumbnail = null, artists = emptyList(), album = null)
        val mix = YourMix("a", (0 until 30).map(::song), (0 until 10).map { "s$it" }.toSet())
        assertNull(mixCounts("b", mix))
        assertNull(mixCounts("b", null))
        assertEquals(30 to 10, mixCounts("a", mix))
        assertNotNull(mixCounts("a", mix))
    }

    @Test
    fun theShownLeaderFollowsTheMixThatArrives() {
        // Nothing asked for yet: take the leader the mix belongs to.
        assertEquals("a", mixFollowTarget(null, "a", loading = true))
        assertEquals("a", mixFollowTarget(null, "a", loading = false))
        // The asked-for leader's mix is here, or none is: nothing to do.
        assertNull(mixFollowTarget("b", "b", loading = false))
        assertNull(mixFollowTarget("b", null, loading = false))
        assertNull(mixFollowTarget(null, null, loading = false))
        // Still loading: wait.
        assertNull(mixFollowTarget("b", "a", loading = true))
        // Loading is over and the mix is still another leader's: go back to it, so the counts and play work again.
        assertEquals("a", mixFollowTarget("b", "a", loading = false))
    }
}

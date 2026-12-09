/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): mini to full player morph.
 */

package com.metrolist.shared.ui.metroloop.morph

import kotlin.test.Test
import kotlin.test.assertEquals

class SheetReleasePolicyTest {
    private val policy = SheetReleasePolicy()

    @Test
    fun fastUpwardFlingOpensEvenFromLowProgress() {
        assertEquals(SheetSettle.OPEN, policy.settle(421f, 0.01f, startedExpanded = false))
        assertEquals(SheetSettle.OPEN, policy.settle(421f, 0.01f, startedExpanded = true))
    }

    @Test
    fun flingExactlyAtTheThresholdDoesNotDecide() {
        assertEquals(SheetSettle.CLOSE, policy.settle(420f, 0.21f, startedExpanded = false))
        assertEquals(SheetSettle.OPEN, policy.settle(-420f, 0.23f, startedExpanded = false))
    }

    @Test
    fun fastDownwardFlingClosesEvenFromHighProgress() {
        assertEquals(SheetSettle.CLOSE, policy.settle(-421f, 0.99f, startedExpanded = false))
        assertEquals(SheetSettle.CLOSE, policy.settle(-421f, 0.99f, startedExpanded = true))
    }

    @Test
    fun slowReleaseUsesProgressWhenStartedCollapsed() {
        assertEquals(SheetSettle.CLOSE, policy.settle(0f, 0.21f, startedExpanded = false))
        assertEquals(SheetSettle.OPEN, policy.settle(0f, 0.23f, startedExpanded = false))
        assertEquals(SheetSettle.CLOSE, policy.settle(419f, 0.21f, startedExpanded = false))
        assertEquals(SheetSettle.OPEN, policy.settle(-419f, 0.23f, startedExpanded = false))
    }

    @Test
    fun slowReleaseNeedsMoreProgressWhenStartedExpanded() {
        assertEquals(SheetSettle.CLOSE, policy.settle(0f, 0.77f, startedExpanded = true))
        assertEquals(SheetSettle.OPEN, policy.settle(0f, 0.79f, startedExpanded = true))
    }
}

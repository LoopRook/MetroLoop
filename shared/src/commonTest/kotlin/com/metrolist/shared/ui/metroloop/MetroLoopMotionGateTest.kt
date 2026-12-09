/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetroLoopMotionGateTest {
    @Test
    fun motionRunsOnlyWithPositiveScaleAndNoReducedMotion() {
        assertTrue(motionEnabled(durationScale = 1f, reducedMotion = false))
        assertTrue(motionEnabled(durationScale = 0.5f, reducedMotion = false))
        assertFalse(motionEnabled(durationScale = 0f, reducedMotion = false))
        assertFalse(motionEnabled(durationScale = 1f, reducedMotion = true))
        assertFalse(motionEnabled(durationScale = 0.5f, reducedMotion = true))
        assertFalse(motionEnabled(durationScale = 0f, reducedMotion = true))
    }
}

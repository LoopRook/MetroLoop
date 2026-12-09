// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): how lines fade, blur and shrink.
package com.metrolist.shared.ui.metroloop.lyrics.core

import kotlin.test.Test
import kotlin.test.assertEquals

class LineFalloffTest {
    private fun fluidAlpha(distance: Int) = FluidFalloff.alpha(distance, synced = true, browsing = false)

    private fun fluidBlur(
        distance: Int,
        synced: Boolean = true,
        enabled: Boolean = true,
        browsing: Boolean = false,
        active: Boolean = false,
    ) = FluidFalloff.blurDp(distance, synced, enabled, browsing, active)

    @Test
    fun fluidAlphaFollowsTheRecordedTable() {
        assertEquals(listOf(1f, 0.8f, 0.7f, 0.58f, 0.46f), (0..4).map(::fluidAlpha))
    }

    @Test
    fun fluidBlurFollowsTheRecordedTable() {
        assertEquals(listOf(0f, 1f, 1f, 1.7f, 2.4f), (0..4).map { fluidBlur(it) })
    }

    @Test
    fun fluidDistanceIsClampedAndSignless() {
        assertEquals(fluidAlpha(4), fluidAlpha(9))
        assertEquals(fluidAlpha(4), fluidAlpha(Int.MAX_VALUE))
        assertEquals(fluidAlpha(3), fluidAlpha(-3))
        assertEquals(fluidBlur(4), fluidBlur(-12))
        assertEquals(fluidAlpha(0), fluidAlpha(-0))
    }

    @Test
    fun fluidAlphaOverridesForUnsyncedAndBrowsing() {
        assertEquals(0.95f, FluidFalloff.alpha(3, synced = false, browsing = false))
        assertEquals(0.95f, FluidFalloff.alpha(3, synced = false, browsing = true))
        assertEquals(0.8f, FluidFalloff.alpha(3, synced = true, browsing = true))
        assertEquals(0.8f, FluidFalloff.alpha(0, synced = true, browsing = true))
    }

    @Test
    fun fluidBlurOnlyForInactiveSyncedLinesWithBlurOn() {
        assertEquals(1.7f, fluidBlur(3))
        assertEquals(0f, fluidBlur(3, synced = false))
        assertEquals(0f, fluidBlur(3, enabled = false))
        assertEquals(0f, fluidBlur(3, browsing = true))
        assertEquals(0f, fluidBlur(3, active = true), "an active line is sharp even when it is not the focus line")
    }

    @Test
    fun fluidScaleShrinksInactiveAndPressedLines() {
        assertEquals(1f, FluidFalloff.scale(active = true, pressed = false))
        assertEquals(0.98f, FluidFalloff.scale(active = false, pressed = false))
        assertEquals(0.96f, FluidFalloff.scale(active = false, pressed = true))
        assertEquals(0.96f, FluidFalloff.scale(active = true, pressed = true))
    }

    private fun kineticAlpha(
        distance: Int,
        active: Boolean = false,
        upcoming: Boolean = true,
        synced: Boolean = true,
        browsing: Boolean = false,
    ) = KineticFalloff.alpha(distance, active, upcoming, synced, browsing)

    @Test
    fun kineticAlphaFollowsTheRecordedSteps() {
        assertEquals(1f, kineticAlpha(0, active = true))
        assertEquals(0.46f, kineticAlpha(1, upcoming = true))
        assertEquals(0.36f, kineticAlpha(1, upcoming = false))
        assertEquals(0.26f, kineticAlpha(2))
        assertEquals(0.14f, kineticAlpha(3))
        assertEquals(0.14f, kineticAlpha(50))
        assertEquals(kineticAlpha(2), kineticAlpha(-2))
    }

    @Test
    fun kineticAlphaPrecedence() {
        assertEquals(0.92f, kineticAlpha(1, synced = false, active = true))
        assertEquals(1f, kineticAlpha(0, active = true, browsing = true))
        assertEquals(0.8f, kineticAlpha(3, browsing = true))
    }

    private fun kineticScale(
        distance: Int,
        active: Boolean = false,
        background: Boolean = false,
        synced: Boolean = true,
        browsing: Boolean = false,
    ) = KineticFalloff.scale(distance, active, background, synced, browsing)

    @Test
    fun kineticScaleFollowsTheRecordedSteps() {
        assertEquals(1f, kineticScale(0, active = true))
        assertEquals(0.88f, kineticScale(0, active = true, background = true))
        assertEquals(0.85f, kineticScale(1))
        assertEquals(0.78f, kineticScale(2))
        assertEquals(0.72f, kineticScale(3))
        assertEquals(0.72f, kineticScale(40))
        assertEquals(0.88f, kineticScale(2, browsing = true))
        assertEquals(0.9f, kineticScale(2, synced = false))
    }

    @Test
    fun kineticBlurHasFourLevelsAndTheSameGates() {
        val levels = (0..5).map { KineticFalloff.blurDp(it, synced = true, blurEnabled = true, browsing = false, active = false) }
        assertEquals(listOf(0f, 1.15f, 1.85f, 2.5f, 2.5f, 2.5f), levels)
        assertEquals(0f, KineticFalloff.blurDp(2, synced = true, blurEnabled = false, browsing = false, active = false))
        assertEquals(0f, KineticFalloff.blurDp(2, synced = true, blurEnabled = true, browsing = true, active = false))
        assertEquals(0f, KineticFalloff.blurDp(2, synced = true, blurEnabled = true, browsing = false, active = true))
        assertEquals(0f, KineticFalloff.blurDp(2, synced = false, blurEnabled = true, browsing = false, active = false))
    }
}

// MetroLoop (Metrolist fork), GPL-3.0.
package com.metrolist.shared.ui.metroloop.lyrics.core

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.LongState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class PositionDerivedTest {
    private object NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertBottomUp(
            index: Int,
            instance: Unit,
        ) = Unit

        override fun insertTopDown(
            index: Int,
            instance: Unit,
        ) = Unit

        override fun move(
            from: Int,
            to: Int,
            count: Int,
        ) = Unit

        override fun remove(
            index: Int,
            count: Int,
        ) = Unit

        override fun onClear() = Unit
    }

    /** The owner's report of 2026-12-10: after the queue covered the player, the lit line stayed where it was. */
    @Test
    fun theLitLineFollowsThePositionThatReplacesTheOldOneWhenThePlayerReturns() =
        runTest {
            val clock = BroadcastFrameClock()
            val recomposer = Recomposer(coroutineContext + clock)
            val composition = Composition(NoNodes, recomposer)
            val before = mutableLongStateOf(1_000L)
            val after = mutableLongStateOf(5_000L)
            var position: LongState by mutableStateOf(before)
            val lines = listOf(0L, 4_000L, 8_000L)
            var lit: State<Int>? = null
            backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
            try {
                composition.setContent {
                    lit = rememberAtPosition(lines, position) { now -> lines.indexOfLast { it <= now } }
                }
                runCurrent()
                assertEquals(0, lit!!.value)

                position = after
                Snapshot.sendApplyNotifications()
                runCurrent()
                clock.sendFrame(1L)
                runCurrent()
                assertEquals(1, lit!!.value, "the line at the new position")

                after.longValue = 9_000L
                assertEquals(2, lit!!.value, "and it keeps following it")
            } finally {
                composition.dispose()
                recomposer.close()
            }
        }
}

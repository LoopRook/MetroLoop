package com.metrolist.shared.playback.automix

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AutomixPlannerTest {
    private var now = 1_000L
    private var enabled = true
    private val planner = AutomixPlanner<String>(clock = { now }, isEnabled = { enabled })

    private fun track(id: String) = AutomixTrack(id, "song-$id")

    private fun playing(
        current: String?,
        next: String? = null,
    ): AutomixChange<String> = planner.tracksChanged(current?.let(::track), next?.let(::track))

    /** Applies a change the way the scheduler does: every offered track is queued; returns the queued ids. */
    private fun queue(
        change: AutomixChange<String>,
        local: (String) -> Boolean = { true },
    ): List<String> = change.offer.mapNotNull { (t, kind) -> planner.offer(t, kind, local(t.id))?.id }

    private fun takeAll(): List<String> {
        val ids = ArrayList<String>()
        while (true) {
            val job = planner.take() ?: return ids
            ids += job.id
            planner.finish(job, AutomixOutcome.DONE)
        }
    }

    // ---- order -------------------------------------------------------------------------------------------------

    @Test
    fun currentThenNextThenDownloadBacklog() {
        planner.offer(track("d1"), AutomixKind.DOWNLOAD, local = true)
        planner.offer(track("d2"), AutomixKind.DOWNLOAD, local = true)
        queue(playing("c", "n"))
        assertEquals(listOf("c", "n", "d1", "d2"), takeAll())
    }

    @Test
    fun filesComeBeforeStreams() {
        queue(playing("c", "n")) { it == "n" }
        planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true)
        assertEquals(listOf("n", "d", "c"), takeAll())
    }

    @Test
    fun onlyOneJobRunsAtATime() {
        queue(playing("c", "n"))
        val first = assertNotNull(planner.take())
        assertNull(planner.take())
        planner.finish(first, AutomixOutcome.DONE)
        assertEquals("n", planner.take()?.id)
    }

    @Test
    fun nextBecomesCurrentWhenPlaybackAdvances() {
        queue(playing("a", "b"))
        planner.finish(assertNotNull(planner.take()), AutomixOutcome.DONE) // a
        queue(playing("b", "c"))
        assertEquals(listOf("b", "c"), takeAll())
    }

    // ---- skips ---------------------------------------------------------------------------------------------------

    @Test
    fun trackChangeDropsPlaybackJobsThatAreNoLongerWanted() {
        queue(playing("a", "b"))
        queue(playing("x", "y"))
        assertEquals(listOf("x", "y"), planner.pendingIds.sorted())
    }

    @Test
    fun skipCancelsTheRunningJobOfAnUnwantedTrack() {
        queue(playing("a", "b"))
        val running = assertNotNull(planner.take())
        val change = playing("x", "y")
        assertSame(running, change.cancel)
    }

    @Test
    fun skipKeepsTheRunningJobWhenItsTrackIsStillWanted() {
        queue(playing("a", "b"))
        planner.take() // a runs
        val change = playing("a", "c")
        assertNull(change.cancel)
        assertEquals("a", planner.running?.id)
        assertEquals(emptyList(), planner.pendingIds)
    }

    @Test
    fun aRunningNextTrackBecomesTheCurrentOneWhenPlaybackReachesIt() {
        queue(playing("a", "b"))
        planner.finish(assertNotNull(planner.take()), AutomixOutcome.DONE)
        val b = assertNotNull(planner.take())
        assertEquals(AutomixKind.NEXT, b.kind)
        assertNull(playing("b", "c").cancel)
        assertEquals(AutomixKind.CURRENT, b.kind)
    }

    @Test
    fun runningDownloadIsCancelledAndQueuedAgainOnATrackChange() {
        val download = assertNotNull(planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        assertSame(download, planner.take())
        val change = playing("a", "b")
        assertSame(download, change.cancel)
        planner.finish(download, AutomixOutcome.CANCELLED)
        queue(change)
        assertEquals(listOf("a", "b", "d"), takeAll())
    }

    @Test
    fun aDownloadIsQueuedAgainOnlyOncePerChange() {
        val download = assertNotNull(planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        planner.take()
        playing("a", "b")
        playing("c", "d2")
        assertEquals(1, planner.pendingIds.count { it == "d" })
        assertSame(download, planner.running)
    }

    @Test
    fun repeatedIdenticalTrackChangesDoNothing() {
        queue(playing("a", "b"))
        val again = playing("a", "b")
        assertTrue(again.offer.isEmpty())
        assertNull(again.cancel)
    }

    @Test
    fun aDownloadIsNotOfferedTwice() {
        assertNotNull(planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        assertNull(planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
    }

    @Test
    fun playbackOffersForUnwantedTracksAreRefused() {
        playing("a", "b")
        assertNull(planner.offer(track("zzz"), AutomixKind.NEXT, local = true))
    }

    @Test
    fun theDownloadBacklogIsBounded() {
        val small = AutomixPlanner<String>({ now }, { enabled }, maxDownloadBacklog = 3)
        val accepted = (1..10).count { small.offer(track("d$it"), AutomixKind.DOWNLOAD, local = true) != null }
        assertEquals(3, accepted)
    }

    // ---- failures, back-off and the attempt cap ------------------------------------------------------------------

    private fun failOnce(
        id: String,
        outcome: AutomixOutcome,
    ) {
        val job = assertNotNull(planner.take(), "a job for $id")
        assertEquals(id, job.id)
        planner.finish(job, outcome)
    }

    @Test
    fun aFailedTrackWaitsBeforeItIsOfferedAgain() {
        queue(playing("a"))
        failOnce("a", AutomixOutcome.FAILED)
        assertFalse(planner.canOffer("a", AutomixKind.CURRENT))
        now += AutomixPlanner.FAILED_BACKOFF_MS - 1
        assertFalse(planner.canOffer("a", AutomixKind.CURRENT))
        now += 1
        assertTrue(planner.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun backOffGrowsWithEveryFailure() {
        var expected = AutomixPlanner.FAILED_BACKOFF_MS
        queue(playing("a"))
        failOnce("a", AutomixOutcome.FAILED)
        now += expected
        assertNotNull(planner.offer(track("a"), AutomixKind.CURRENT, local = true))
        failOnce("a", AutomixOutcome.FAILED)
        expected *= 2
        now += expected - 1
        assertFalse(planner.canOffer("a", AutomixKind.CURRENT))
        now += 1
        assertTrue(planner.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun aTrackIsGivenUpAfterTheAttemptCap() {
        queue(playing("a"))
        repeat(AutomixPlanner.MAX_ATTEMPTS) {
            if (it > 0) {
                now += 10 * 60 * 60_000L
                assertNotNull(planner.offer(track("a"), AutomixKind.CURRENT, local = true))
            }
            failOnce("a", AutomixOutcome.FAILED)
        }
        assertTrue(planner.gaveUp("a"))
        now += 1000L * 60 * 60 * 24 * 365
        assertFalse(planner.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun unsupportedTracksAreRetriedMoreRarelyAndAlsoGiveUp() {
        queue(playing("a"))
        failOnce("a", AutomixOutcome.UNSUPPORTED)
        now += AutomixPlanner.FAILED_BACKOFF_MS
        assertFalse(planner.canOffer("a", AutomixKind.CURRENT))
        now += AutomixPlanner.UNSUPPORTED_BACKOFF_MS - AutomixPlanner.FAILED_BACKOFF_MS
        assertTrue(planner.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun aSuccessForgetsEarlierFailures() {
        queue(playing("a"))
        failOnce("a", AutomixOutcome.FAILED)
        now += AutomixPlanner.FAILED_BACKOFF_MS
        planner.offer(track("a"), AutomixKind.CURRENT, local = true)
        failOnce("a", AutomixOutcome.DONE)
        assertFalse(planner.gaveUp("a"))
        planner.offer(track("a"), AutomixKind.CURRENT, local = true)
        failOnce("a", AutomixOutcome.FAILED)
        now += AutomixPlanner.FAILED_BACKOFF_MS // the first back-off again, not the doubled one
        assertTrue(planner.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun aCancelledJobIsNotCountedAsAFailure() {
        queue(playing("a", "b"))
        val job = assertNotNull(planner.take())
        planner.finish(job, AutomixOutcome.CANCELLED)
        assertTrue(planner.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun failureRecordsAreBounded() {
        repeat(AutomixPlanner.MAX_RECORDS * 3) { i ->
            val job = assertNotNull(planner.offer(track("t$i"), AutomixKind.DOWNLOAD, local = true))
            assertSame(job, planner.take())
            planner.finish(job, AutomixOutcome.FAILED)
        }
        // The oldest records were forgotten (so that track may be tried again); the newest are still remembered.
        assertTrue(planner.canOffer("t0", AutomixKind.DOWNLOAD))
        assertFalse(planner.canOffer("t${AutomixPlanner.MAX_RECORDS * 3 - 1}", AutomixKind.DOWNLOAD))
    }

    // ---- metered gating ------------------------------------------------------------------------------------------

    @Test
    fun aStreamOnAMeteredNetworkWaitsAndIsReleasedByAnUnmeteredOne() {
        queue(playing("a")) { false }
        val job = assertNotNull(planner.take())
        planner.finish(job, AutomixOutcome.METERED)
        assertEquals(1, planner.waitingCount)
        assertNull(planner.take())

        val cellular = planner.networkChanged(connected = true, unmetered = false)
        assertEquals(0, cellular.released)
        assertNull(planner.take())

        val wifi = planner.networkChanged(connected = true, unmetered = true)
        assertEquals(1, wifi.released)
        assertEquals("a", planner.take()?.id)
    }

    @Test
    fun meteredWaitsDoNotCountAsFailures() {
        queue(playing("a")) { false }
        repeat(10) {
            val job = assertNotNull(planner.take())
            planner.finish(job, AutomixOutcome.METERED)
            planner.networkChanged(connected = true, unmetered = true)
        }
        assertFalse(planner.gaveUp("a"))
        assertEquals(1, planner.pendingCount)
    }

    @Test
    fun goingToCellularPausesARunningStreamButNotAFile() {
        queue(playing("a", "b")) { it == "b" } // a is a stream, b is a file
        val file = assertNotNull(planner.take()) // files first: b
        assertEquals("b", file.id)
        assertNull(planner.networkChanged(connected = true, unmetered = false).pause)
        planner.finish(file, AutomixOutcome.DONE)

        val remote = assertNotNull(planner.take())
        assertEquals("a", remote.id)
        val effect = planner.networkChanged(connected = true, unmetered = false)
        assertSame(remote, effect.pause)
        planner.finish(remote, AutomixOutcome.CANCELLED) // the pause cancels it; that counts as metered
        assertEquals(1, planner.waitingCount)
        planner.networkChanged(connected = true, unmetered = true)
        assertEquals("a", planner.take()?.id)
    }

    @Test
    fun losingTheNetworkAlsoPausesAStream() {
        queue(playing("a")) { false }
        val job = assertNotNull(planner.take())
        assertSame(job, planner.networkChanged(connected = false, unmetered = false).pause)
    }

    @Test
    fun aMissingStreamRetriesWhenAnyNetworkReturnsThenStopsWaiting() {
        queue(playing("a")) { false }
        repeat(AutomixPlanner.MAX_ATTEMPTS - 1) {
            planner.finish(assertNotNull(planner.take()), AutomixOutcome.NO_RESOURCE)
            assertEquals(1, planner.networkChanged(connected = true, unmetered = false).released)
        }
        planner.finish(assertNotNull(planner.take()), AutomixOutcome.NO_RESOURCE)
        assertEquals(0, planner.waitingCount)
        assertEquals(0, planner.networkChanged(connected = true, unmetered = true).released)
    }

    @Test
    fun waitingTracksThatAreNoLongerWantedAreDropped() {
        queue(playing("a", "b")) { false }
        planner.finish(assertNotNull(planner.take()), AutomixOutcome.METERED) // a waits
        playing("x", "y")
        assertEquals(0, planner.waitingCount)
        assertEquals(0, planner.networkChanged(connected = true, unmetered = true).released)
    }

    @Test
    fun aDownloadThatWasPausedByATrackChangeIsNotLostWhenTheNetworkChanges() {
        val download = assertNotNull(planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        planner.take()
        playing("a")
        planner.finish(download, AutomixOutcome.CANCELLED)
        assertEquals(1, planner.pendingIds.count { it == "d" })
        planner.networkChanged(connected = true, unmetered = true)
        assertEquals(1, planner.pendingIds.count { it == "d" })
    }

    // ---- the Automix switch ------------------------------------------------------------------------------------

    @Test
    fun nothingIsQueuedWhileTheSwitchIsOff() {
        enabled = false
        val change = playing("a", "b")
        assertTrue(change.offer.isEmpty())
        assertNull(planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        assertEquals(0, planner.pendingCount)
    }

    @Test
    fun turningTheSwitchOnQueuesTheCurrentAndNextTrack() {
        enabled = false
        playing("a", "b")
        enabled = true
        val change = planner.enabledChanged()
        assertEquals(listOf("a", "b"), queue(change))
        assertEquals("a", planner.take()?.id)
    }

    @Test
    fun turningTheSwitchOffDrainsTheQueueAndCancelsTheRunningJob() {
        queue(playing("a", "b"))
        planner.offer(track("d"), AutomixKind.DOWNLOAD, local = true)
        val running = assertNotNull(planner.take())
        enabled = false
        val change = planner.enabledChanged()
        assertSame(running, change.cancel)
        assertEquals(0, planner.pendingCount)
        planner.finish(running, AutomixOutcome.CANCELLED)
        assertNull(planner.take())
    }

    @Test
    fun aTrackChangeWhileOffClearsLeftoverWork() {
        queue(playing("a", "b"))
        enabled = false
        val change = playing("c", "d")
        assertTrue(change.offer.isEmpty())
        assertEquals(0, planner.pendingCount)
    }

    @Test
    fun turningTheSwitchOffAndOnGivesGivenUpTracksAnotherChance() {
        queue(playing("a"))
        repeat(AutomixPlanner.MAX_ATTEMPTS) {
            if (it > 0) {
                now += 10 * 60 * 60_000L
                planner.offer(track("a"), AutomixKind.CURRENT, local = true)
            }
            planner.finish(assertNotNull(planner.take()), AutomixOutcome.FAILED)
        }
        assertTrue(planner.gaveUp("a"))
        enabled = false
        planner.enabledChanged()
        enabled = true
        // The tracks last reported were dropped by the switch-off, so the next report queues them again.
        queue(playing("a"))
        assertEquals("a", planner.take()?.id)
    }

    // ---- source policy -----------------------------------------------------------------------------------------

    @Test
    fun httpSourcesNeedTheNetwork() {
        assertTrue(AutomixSourcePolicy.needsNetwork("https://rr1.googlevideo.com/videoplayback?x=1"))
        assertTrue(AutomixSourcePolicy.needsNetwork("http://host/a.m4a"))
    }

    @Test
    fun filesAndLocalStorageDocumentsDoNot() {
        assertFalse(AutomixSourcePolicy.needsNetwork("file:///data/user/0/app/files/a.m4a"))
        assertFalse(AutomixSourcePolicy.needsNetwork("legacy-audio:/data/user/0/app/files/a"))
        val tree = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fa.m4a"
        assertFalse(AutomixSourcePolicy.needsNetwork(tree))
        assertFalse(AutomixSourcePolicy.needsNetwork("content://com.android.providers.media.documents/document/audio%3A12"))
    }

    @Test
    fun cloudProvidersAreTreatedAsStreams() {
        assertTrue(AutomixSourcePolicy.needsNetwork("content://com.google.android.apps.docs.storage/document/acc%3D1%3Bdoc%3Dencoded%3D"))
        assertTrue(AutomixSourcePolicy.needsNetwork("content://com.dropbox.product.android.dbapp.document_provider.documents/document/1"))
    }

    @Test
    fun theAppsOwnProviderCountsAsLocalWhenItIsListed() {
        val own = AutomixSourcePolicy.LOCAL_CONTENT_AUTHORITIES + "com.metroloop.music.fileprovider"
        val url = "content://com.metroloop.music.fileprovider/shared_images/a.m4a"
        assertTrue(AutomixSourcePolicy.needsNetwork(url))
        assertFalse(AutomixSourcePolicy.needsNetwork(url, own))
    }

    @Test
    fun theAuthorityIsReadWithoutUserInfoOrCase() {
        assertEquals("host.provider", AutomixSourcePolicy.contentAuthority("content://user@host.provider/x/y?z=1"))
        assertFalse(AutomixSourcePolicy.needsNetwork("content://COM.ANDROID.EXTERNALSTORAGE.DOCUMENTS/tree/x"))
    }
}

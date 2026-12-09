package com.metrolist.shared.playback.automix

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AnalysisSchedulePolicyTest {
    private var now = 1_000L
    private var enabled = true
    private val policy = AnalysisSchedulePolicy<String>(clock = { now }, isEnabled = { enabled })

    private fun track(id: String) = AutomixTrack(id, "song-$id")

    private fun playing(
        current: String?,
        next: String? = null,
    ): AutomixChange<String> = policy.tracksChanged(current?.let(::track), next?.let(::track))

    /** Applies a change the way the scheduler does: every offered track is queued; returns the queued ids. */
    private fun queue(
        change: AutomixChange<String>,
        local: (String) -> Boolean = { true },
    ): List<String> = change.offer.mapNotNull { (t, kind) -> policy.offer(t, kind, local(t.id))?.id }

    private fun takeAll(): List<String> {
        val ids = ArrayList<String>()
        while (true) {
            val job = policy.take() ?: return ids
            ids += job.id
            policy.finish(job, AutomixOutcome.DONE)
        }
    }

    // ---- order -------------------------------------------------------------------------------------------------

    @Test
    fun currentThenNextThenDownloadBacklog() {
        policy.offer(track("d1"), AutomixKind.DOWNLOAD, local = true)
        policy.offer(track("d2"), AutomixKind.DOWNLOAD, local = true)
        queue(playing("c", "n"))
        assertEquals(listOf("c", "n", "d1", "d2"), takeAll())
    }

    @Test
    fun filesComeBeforeStreams() {
        queue(playing("c", "n")) { it == "n" }
        policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true)
        assertEquals(listOf("n", "d", "c"), takeAll())
    }

    @Test
    fun onlyOneJobRunsAtATime() {
        queue(playing("c", "n"))
        val first = assertNotNull(policy.take())
        assertNull(policy.take())
        policy.finish(first, AutomixOutcome.DONE)
        assertEquals("n", policy.take()?.id)
    }

    @Test
    fun nextBecomesCurrentWhenPlaybackAdvances() {
        queue(playing("a", "b"))
        policy.finish(assertNotNull(policy.take()), AutomixOutcome.DONE) // a
        queue(playing("b", "c"))
        assertEquals(listOf("b", "c"), takeAll())
    }

    // ---- skips ---------------------------------------------------------------------------------------------------

    @Test
    fun trackChangeDropsPlaybackJobsThatAreNoLongerWanted() {
        queue(playing("a", "b"))
        queue(playing("x", "y"))
        assertEquals(listOf("x", "y"), policy.pendingIds.sorted())
    }

    @Test
    fun skipCancelsTheRunningJobOfAnUnwantedTrack() {
        queue(playing("a", "b"))
        val running = assertNotNull(policy.take())
        val change = playing("x", "y")
        assertSame(running, change.cancel)
    }

    @Test
    fun skipKeepsTheRunningJobWhenItsTrackIsStillWanted() {
        queue(playing("a", "b"))
        policy.take() // a runs
        val change = playing("a", "c")
        assertNull(change.cancel)
        assertEquals("a", policy.running?.id)
        assertEquals(emptyList(), policy.pendingIds)
    }

    @Test
    fun aRunningNextTrackBecomesTheCurrentOneWhenPlaybackReachesIt() {
        queue(playing("a", "b"))
        policy.finish(assertNotNull(policy.take()), AutomixOutcome.DONE)
        val b = assertNotNull(policy.take())
        assertEquals(AutomixKind.NEXT, b.kind)
        assertNull(playing("b", "c").cancel)
        assertEquals(AutomixKind.CURRENT, b.kind)
    }

    @Test
    fun runningDownloadIsCancelledAndQueuedAgainOnATrackChange() {
        val download = assertNotNull(policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        assertSame(download, policy.take())
        val change = playing("a", "b")
        assertSame(download, change.cancel)
        policy.finish(download, AutomixOutcome.CANCELLED)
        queue(change)
        assertEquals(listOf("a", "b", "d"), takeAll())
    }

    @Test
    fun aDownloadIsQueuedAgainOnlyOncePerChange() {
        val download = assertNotNull(policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        policy.take()
        playing("a", "b")
        playing("c", "d2")
        assertEquals(1, policy.pendingIds.count { it == "d" })
        assertSame(download, policy.running)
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
        assertNotNull(policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        assertNull(policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
    }

    @Test
    fun playbackOffersForUnwantedTracksAreRefused() {
        playing("a", "b")
        assertNull(policy.offer(track("zzz"), AutomixKind.NEXT, local = true))
    }

    @Test
    fun theDownloadBacklogIsBounded() {
        val small = AnalysisSchedulePolicy<String>({ now }, { enabled }, maxDownloadBacklog = 3)
        val accepted = (1..10).count { small.offer(track("d$it"), AutomixKind.DOWNLOAD, local = true) != null }
        assertEquals(3, accepted)
    }

    // ---- failures, back-off and the attempt cap ------------------------------------------------------------------

    private fun failOnce(
        id: String,
        outcome: AutomixOutcome,
    ) {
        val job = assertNotNull(policy.take(), "a job for $id")
        assertEquals(id, job.id)
        policy.finish(job, outcome)
    }

    @Test
    fun aFailedTrackWaitsBeforeItIsOfferedAgain() {
        queue(playing("a"))
        failOnce("a", AutomixOutcome.FAILED)
        assertFalse(policy.canOffer("a", AutomixKind.CURRENT))
        now += AnalysisSchedulePolicy.FAILED_BACKOFF_MS - 1
        assertFalse(policy.canOffer("a", AutomixKind.CURRENT))
        now += 1
        assertTrue(policy.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun backOffGrowsWithEveryFailure() {
        var expected = AnalysisSchedulePolicy.FAILED_BACKOFF_MS
        queue(playing("a"))
        failOnce("a", AutomixOutcome.FAILED)
        now += expected
        assertNotNull(policy.offer(track("a"), AutomixKind.CURRENT, local = true))
        failOnce("a", AutomixOutcome.FAILED)
        expected *= 2
        now += expected - 1
        assertFalse(policy.canOffer("a", AutomixKind.CURRENT))
        now += 1
        assertTrue(policy.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun aTrackIsGivenUpAfterTheAttemptCap() {
        queue(playing("a"))
        repeat(AnalysisSchedulePolicy.MAX_ATTEMPTS) {
            if (it > 0) {
                now += 10 * 60 * 60_000L
                assertNotNull(policy.offer(track("a"), AutomixKind.CURRENT, local = true))
            }
            failOnce("a", AutomixOutcome.FAILED)
        }
        assertTrue(policy.gaveUp("a"))
        now += 1000L * 60 * 60 * 24 * 365
        assertFalse(policy.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun unsupportedTracksAreRetriedMoreRarelyAndAlsoGiveUp() {
        queue(playing("a"))
        failOnce("a", AutomixOutcome.UNSUPPORTED)
        now += AnalysisSchedulePolicy.FAILED_BACKOFF_MS
        assertFalse(policy.canOffer("a", AutomixKind.CURRENT))
        now += AnalysisSchedulePolicy.UNSUPPORTED_BACKOFF_MS - AnalysisSchedulePolicy.FAILED_BACKOFF_MS
        assertTrue(policy.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun anIncompleteDecodeIsGivenUpAtOnceAndNeverQueuedAgain() {
        queue(playing("a", "b"))
        failOnce("a", AutomixOutcome.INCOMPLETE)
        assertTrue(policy.gaveUp("a"))
        assertEquals(0, policy.waitingCount)
        now += 1000L * 60 * 60 * 24 * 365
        assertFalse(policy.canOffer("a", AutomixKind.CURRENT))
        assertNull(policy.offer(track("a"), AutomixKind.CURRENT, local = true))
        // The next track is unaffected.
        assertEquals("b", policy.take()?.id)
    }

    @Test
    fun anIncompleteDecodeDoesNotBlockTheSameTrackAfterTheSwitchIsToggled() {
        queue(playing("a"))
        failOnce("a", AutomixOutcome.INCOMPLETE)
        enabled = false
        policy.enabledChanged()
        enabled = true
        queue(playing("a"))
        assertEquals("a", policy.take()?.id)
    }

    @Test
    fun aSuccessForgetsEarlierFailures() {
        queue(playing("a"))
        failOnce("a", AutomixOutcome.FAILED)
        now += AnalysisSchedulePolicy.FAILED_BACKOFF_MS
        policy.offer(track("a"), AutomixKind.CURRENT, local = true)
        failOnce("a", AutomixOutcome.DONE)
        assertFalse(policy.gaveUp("a"))
        policy.offer(track("a"), AutomixKind.CURRENT, local = true)
        failOnce("a", AutomixOutcome.FAILED)
        now += AnalysisSchedulePolicy.FAILED_BACKOFF_MS // the first back-off again, not the doubled one
        assertTrue(policy.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun aCancelledJobIsNotCountedAsAFailure() {
        queue(playing("a", "b"))
        val job = assertNotNull(policy.take())
        policy.finish(job, AutomixOutcome.CANCELLED)
        assertTrue(policy.canOffer("a", AutomixKind.CURRENT))
    }

    @Test
    fun failureRecordsAreBounded() {
        repeat(AnalysisSchedulePolicy.MAX_RECORDS * 3) { i ->
            val job = assertNotNull(policy.offer(track("t$i"), AutomixKind.DOWNLOAD, local = true))
            assertSame(job, policy.take())
            policy.finish(job, AutomixOutcome.FAILED)
        }
        // The oldest records were forgotten (so that track may be tried again); the newest are still remembered.
        assertTrue(policy.canOffer("t0", AutomixKind.DOWNLOAD))
        assertFalse(policy.canOffer("t${AnalysisSchedulePolicy.MAX_RECORDS * 3 - 1}", AutomixKind.DOWNLOAD))
    }

    // ---- metered gating ------------------------------------------------------------------------------------------

    @Test
    fun aStreamOnAMeteredNetworkWaitsAndIsReleasedByAnUnmeteredOne() {
        queue(playing("a")) { false }
        val job = assertNotNull(policy.take())
        policy.finish(job, AutomixOutcome.METERED)
        assertEquals(1, policy.waitingCount)
        assertNull(policy.take())

        val cellular = policy.networkChanged(connected = true, unmetered = false)
        assertEquals(0, cellular.released)
        assertNull(policy.take())

        val wifi = policy.networkChanged(connected = true, unmetered = true)
        assertEquals(1, wifi.released)
        assertEquals("a", policy.take()?.id)
    }

    @Test
    fun meteredWaitsDoNotCountAsFailures() {
        queue(playing("a")) { false }
        repeat(10) {
            val job = assertNotNull(policy.take())
            policy.finish(job, AutomixOutcome.METERED)
            policy.networkChanged(connected = true, unmetered = true)
        }
        assertFalse(policy.gaveUp("a"))
        assertEquals(1, policy.pendingCount)
    }

    @Test
    fun goingToCellularPausesARunningStreamButNotAFile() {
        queue(playing("a", "b")) { it == "b" } // a is a stream, b is a file
        val file = assertNotNull(policy.take()) // files first: b
        assertEquals("b", file.id)
        assertNull(policy.networkChanged(connected = true, unmetered = false).pause)
        policy.finish(file, AutomixOutcome.DONE)

        val remote = assertNotNull(policy.take())
        assertEquals("a", remote.id)
        val effect = policy.networkChanged(connected = true, unmetered = false)
        assertSame(remote, effect.pause)
        policy.finish(remote, AutomixOutcome.CANCELLED) // the pause cancels it; that counts as metered
        assertEquals(1, policy.waitingCount)
        policy.networkChanged(connected = true, unmetered = true)
        assertEquals("a", policy.take()?.id)
    }

    @Test
    fun losingTheNetworkAlsoPausesAStream() {
        queue(playing("a")) { false }
        val job = assertNotNull(policy.take())
        assertSame(job, policy.networkChanged(connected = false, unmetered = false).pause)
    }

    @Test
    fun aMissingStreamRetriesWhenAnyNetworkReturnsThenStopsWaiting() {
        queue(playing("a")) { false }
        repeat(AnalysisSchedulePolicy.MAX_ATTEMPTS - 1) {
            policy.finish(assertNotNull(policy.take()), AutomixOutcome.NO_RESOURCE)
            assertEquals(1, policy.networkChanged(connected = true, unmetered = false).released)
        }
        policy.finish(assertNotNull(policy.take()), AutomixOutcome.NO_RESOURCE)
        assertEquals(0, policy.waitingCount)
        assertEquals(0, policy.networkChanged(connected = true, unmetered = true).released)
    }

    @Test
    fun waitingTracksThatAreNoLongerWantedAreDropped() {
        queue(playing("a", "b")) { false }
        policy.finish(assertNotNull(policy.take()), AutomixOutcome.METERED) // a waits
        playing("x", "y")
        assertEquals(0, policy.waitingCount)
        assertEquals(0, policy.networkChanged(connected = true, unmetered = true).released)
    }

    @Test
    fun aDownloadThatWasPausedByATrackChangeIsNotLostWhenTheNetworkChanges() {
        val download = assertNotNull(policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        policy.take()
        playing("a")
        policy.finish(download, AutomixOutcome.CANCELLED)
        assertEquals(1, policy.pendingIds.count { it == "d" })
        policy.networkChanged(connected = true, unmetered = true)
        assertEquals(1, policy.pendingIds.count { it == "d" })
    }

    // ---- the Automix switch ------------------------------------------------------------------------------------

    @Test
    fun nothingIsQueuedWhileTheSwitchIsOff() {
        enabled = false
        val change = playing("a", "b")
        assertTrue(change.offer.isEmpty())
        assertNull(policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true))
        assertEquals(0, policy.pendingCount)
    }

    @Test
    fun turningTheSwitchOnQueuesTheCurrentAndNextTrack() {
        enabled = false
        playing("a", "b")
        enabled = true
        val change = policy.enabledChanged()
        assertEquals(listOf("a", "b"), queue(change))
        assertEquals("a", policy.take()?.id)
    }

    @Test
    fun turningTheSwitchOffDrainsTheQueueAndCancelsTheRunningJob() {
        queue(playing("a", "b"))
        policy.offer(track("d"), AutomixKind.DOWNLOAD, local = true)
        val running = assertNotNull(policy.take())
        enabled = false
        val change = policy.enabledChanged()
        assertSame(running, change.cancel)
        assertEquals(0, policy.pendingCount)
        policy.finish(running, AutomixOutcome.CANCELLED)
        assertNull(policy.take())
    }

    @Test
    fun aTrackChangeWhileOffClearsLeftoverWork() {
        queue(playing("a", "b"))
        enabled = false
        val change = playing("c", "d")
        assertTrue(change.offer.isEmpty())
        assertEquals(0, policy.pendingCount)
    }

    @Test
    fun turningTheSwitchOffAndOnGivesGivenUpTracksAnotherChance() {
        queue(playing("a"))
        repeat(AnalysisSchedulePolicy.MAX_ATTEMPTS) {
            if (it > 0) {
                now += 10 * 60 * 60_000L
                policy.offer(track("a"), AutomixKind.CURRENT, local = true)
            }
            policy.finish(assertNotNull(policy.take()), AutomixOutcome.FAILED)
        }
        assertTrue(policy.gaveUp("a"))
        enabled = false
        policy.enabledChanged()
        enabled = true
        // The tracks last reported were dropped by the switch-off, so the next report queues them again.
        queue(playing("a"))
        assertEquals("a", policy.take()?.id)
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

/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Scheduling policy of the Automix background analysis (task A5).
 */

package com.metrolist.shared.playback.automix

/** Why a track is analysed. The order is the priority order: the playing track, the one after it, then the download backlog. */
enum class AutomixKind { CURRENT, NEXT, DOWNLOAD }

/** A track the policy may be asked to analyse; [payload] is whatever the caller needs to run it (the song). */
class AutomixTrack<T>(
    val id: String,
    val payload: T,
)

/** One unit of work. [local] is true when the audio is a file on this device, so no data is fetched. */
class AutomixJob<T> internal constructor(
    val id: String,
    kind: AutomixKind,
    val local: Boolean,
    val payload: T,
    internal val seq: Long,
) {
    var kind: AutomixKind = kind
        internal set
}

/** How one job ended; see [AnalysisSchedulePolicy.finish]. */
enum class AutomixOutcome {
    /** Analysed, or already cached. */
    DONE,

    /** Stopped on purpose (a skip, the switch turned off): nothing is learnt about the track. */
    CANCELLED,

    /** The audio cannot be analysed (format, too long). Retried rarely, then given up. */
    UNSUPPORTED,

    /**
     * The decode was empty or ended early, so the analysis is not complete and is never stored. The same file decodes
     * the same way again, so the track is given up for this process at once instead of being retried.
     */
    INCOMPLETE,

    /** Decoding or analysis failed. Retried with a growing delay, then given up. */
    FAILED,

    /** The track needs the network and the network is metered; it waits for an unmetered one. */
    METERED,

    /** No stream could be resolved (offline, or the lookup failed); it waits for the network to come back. */
    NO_RESOURCE,
}

/** What the caller has to do after the tracks or the switch changed. */
class AutomixChange<T>(
    /** The running job to cancel, or null. The policy has already queued it again when it should run later. */
    val cancel: AutomixJob<T>?,
    /** Tracks to offer (after checking the analysis cache), in the order given. */
    val offer: List<Pair<AutomixTrack<T>, AutomixKind>>,
)

/**
 * The scheduling policy of the Automix background analysis, with no Android in it.
 *
 * - **Order.** Work on a file comes before work on a stream; among those, the playing track, the next track, then
 *   the download backlog; each group first come, first served.
 * - **Wanted tracks.** Playback jobs exist only for the current and next track. A track change drops the rest
 *   and cancels a running job that is no longer wanted. A running download job is cancelled and queued again so the
 *   playback jobs get the quiet CPU.
 * - **Failures.** A failed or unsupported track is retried after a growing delay and given up after [MAX_ATTEMPTS]
 *   tries; an incomplete decode is given up at once. A track that needed the network (metered, or no stream) waits
 *   and is released by [networkChanged].
 * - **The switch.** Off drops everything. On queues the tracks last reported.
 *
 * Not thread safe: the caller serialises calls. [clock] is any monotonic millisecond clock.
 */
class AnalysisSchedulePolicy<T>(
    private val clock: () -> Long,
    private val isEnabled: () -> Boolean,
    private val maxDownloadBacklog: Int = MAX_DOWNLOAD_BACKLOG,
) {
    private class Record(
        var failures: Int = 0,
        var misses: Int = 0,
        var retryAt: Long = 0L,
    )

    private class Waiting<T>(
        val job: AutomixJob<T>,
        val needsUnmetered: Boolean,
    )

    private val pending = ArrayList<AutomixJob<T>>()
    private val waiting = LinkedHashMap<String, Waiting<T>>()
    private val records = LinkedHashMap<String, Record>()
    private var seq = 0L
    private var wantedIds: Set<String> = emptySet()
    private var lastCurrentId: String? = null
    private var lastNextId: String? = null
    private var latestCurrent: AutomixTrack<T>? = null
    private var latestNext: AutomixTrack<T>? = null
    private var pausedId: String? = null

    /** The job being analysed, or null. */
    var running: AutomixJob<T>? = null
        private set

    val pendingCount: Int get() = pending.size

    val waitingCount: Int get() = waiting.size

    val pendingIds: List<String> get() = pending.map { it.id }

    /** True once [id] failed [MAX_ATTEMPTS] times; it is not retried until the switch is turned off and on. */
    fun gaveUp(id: String): Boolean = (records[id]?.retryAt ?: 0L) == GAVE_UP

    /** Playback moved. [current] and [next] are the playing track and the one after it, either may be null. */
    fun tracksChanged(
        current: AutomixTrack<T>?,
        next: AutomixTrack<T>?,
    ): AutomixChange<T> {
        latestCurrent = current
        latestNext = next
        if (!isEnabled()) return clear()
        return apply(force = false)
    }

    /** The Automix switch changed: drops everything when it is off, queues the latest current and next track when it is on. */
    fun enabledChanged(): AutomixChange<T> = if (isEnabled()) apply(force = true) else clear()

    private fun apply(force: Boolean): AutomixChange<T> {
        val current = latestCurrent
        val next = latestNext
        if (!force && current?.id == lastCurrentId && next?.id == lastNextId) return AutomixChange(null, emptyList())
        lastCurrentId = current?.id
        lastNextId = next?.id
        wantedIds = setOfNotNull(current?.id, next?.id)
        pending.removeAll { it.kind != AutomixKind.DOWNLOAD && it.id !in wantedIds }
        waiting.values.removeAll { it.job.kind != AutomixKind.DOWNLOAD && it.job.id !in wantedIds }
        for (job in pending + waiting.values.map { it.job }) {
            if (job.kind != AutomixKind.DOWNLOAD) job.kind = if (job.id == current?.id) AutomixKind.CURRENT else AutomixKind.NEXT
        }
        var cancel: AutomixJob<T>? = null
        val active = running
        if (active != null && (active.kind == AutomixKind.DOWNLOAD || active.id !in wantedIds)) {
            cancel = active
            if (active.kind == AutomixKind.DOWNLOAD && pending.none { it.id == active.id }) pending += active
        } else if (active != null && active.kind != AutomixKind.DOWNLOAD) {
            active.kind = if (active.id == current?.id) AutomixKind.CURRENT else AutomixKind.NEXT
        }
        val offer =
            listOfNotNull(
                current?.let { it to AutomixKind.CURRENT },
                next?.let { it to AutomixKind.NEXT },
            )
        return AutomixChange(cancel, offer)
    }

    /** True when [id] could be queued right now; a cheap check before the caller looks in the analysis cache. */
    fun canOffer(
        id: String,
        kind: AutomixKind,
    ): Boolean {
        if (!isEnabled()) return false
        if (kind != AutomixKind.DOWNLOAD && id !in wantedIds) return false
        if ((records[id]?.retryAt ?: 0L) > clock()) return false
        if (pending.any { it.id == id } || running?.id == id || id in waiting) return false
        return kind != AutomixKind.DOWNLOAD || pending.count { it.kind == AutomixKind.DOWNLOAD } < maxDownloadBacklog
    }

    /** Queues [track]. Returns the job, or null when [canOffer] says no. */
    fun offer(
        track: AutomixTrack<T>,
        kind: AutomixKind,
        local: Boolean,
    ): AutomixJob<T>? {
        if (!canOffer(track.id, kind)) return null
        val job = AutomixJob(track.id, kind, local, track.payload, ++seq)
        pending += job
        return job
    }

    /** Takes the best queued job and marks it running, or returns null (nothing queued, or a job is already running). */
    fun take(): AutomixJob<T>? {
        if (running != null) return null
        val job = pending.minWithOrNull(PRIORITY) ?: return null
        pending.remove(job)
        running = job
        return job
    }

    /** The running job ended with [outcome]. Applies the retry rules and frees the running slot. */
    fun finish(
        job: AutomixJob<T>,
        outcome: AutomixOutcome,
    ) {
        if (running === job) running = null
        var result = outcome
        if (result == AutomixOutcome.CANCELLED && pausedId == job.id) result = AutomixOutcome.METERED
        if (pausedId == job.id) pausedId = null
        when (result) {
            AutomixOutcome.DONE -> {
                records.remove(job.id)
            }

            AutomixOutcome.CANCELLED -> {
                Unit
            }

            AutomixOutcome.UNSUPPORTED -> {
                fail(job, UNSUPPORTED_BACKOFF_MS)
            }

            AutomixOutcome.INCOMPLETE -> {
                giveUp(job)
            }

            AutomixOutcome.FAILED -> {
                fail(job, FAILED_BACKOFF_MS)
            }

            AutomixOutcome.METERED -> {
                wait(job, needsUnmetered = true)
            }

            AutomixOutcome.NO_RESOURCE -> {
                val record = record(job.id)
                record.misses++
                if (record.misses >= MAX_ATTEMPTS) fail(job, FAILED_BACKOFF_MS) else wait(job, needsUnmetered = false)
            }
        }
    }

    private fun wait(
        job: AutomixJob<T>,
        needsUnmetered: Boolean,
    ) {
        if (!isEnabled()) return
        if (job.kind != AutomixKind.DOWNLOAD && job.id !in wantedIds) return
        if (pending.any { it.id == job.id }) return
        waiting[job.id] = Waiting(job, needsUnmetered)
    }

    private fun fail(
        job: AutomixJob<T>,
        baseMs: Long,
    ) {
        val record = record(job.id)
        record.failures++
        record.retryAt =
            if (record.failures >= MAX_ATTEMPTS) {
                GAVE_UP
            } else {
                clock() + baseMs * (1L shl (record.failures - 1))
            }
    }

    private fun giveUp(job: AutomixJob<T>) {
        val record = record(job.id)
        record.failures = MAX_ATTEMPTS
        record.retryAt = GAVE_UP
    }

    private fun record(id: String): Record {
        val existing = records.remove(id) ?: Record()
        records[id] = existing
        while (records.size > MAX_RECORDS) records.remove(records.keys.first())
        return existing
    }

    /**
     * The network changed. [connected] is false when there is none, [unmetered] when the active one is not metered.
     * Releases the tracks that were waiting for it. Returns the running job that must stop because it streams over a
     * metered or lost network (its [finish] then counts as METERED), or null.
     */
    fun networkChanged(
        connected: Boolean,
        unmetered: Boolean,
    ): NetworkEffect<T> {
        var pause: AutomixJob<T>? = null
        val active = running
        if (active != null && !active.local && !(connected && unmetered)) {
            pause = active
            pausedId = active.id
        }
        var released = 0
        if (connected && isEnabled()) {
            val ready = waiting.values.filter { !it.needsUnmetered || unmetered }
            for (entry in ready) {
                waiting.remove(entry.job.id)
                if (entry.job.kind != AutomixKind.DOWNLOAD && entry.job.id !in wantedIds) continue
                if (pending.none { it.id == entry.job.id } && running?.id != entry.job.id) {
                    pending += entry.job
                    released++
                }
            }
        }
        return NetworkEffect(pause, released)
    }

    /**
     * The switch went off, or the caller wants a clean slate. Drops the queue and the failure history and returns the
     * running job to cancel, if any.
     */
    fun clear(): AutomixChange<T> {
        pending.clear()
        waiting.clear()
        records.clear()
        wantedIds = emptySet()
        lastCurrentId = null
        lastNextId = null
        pausedId = null
        return AutomixChange(running, emptyList())
    }

    /** Result of [networkChanged]. */
    class NetworkEffect<T>(
        val pause: AutomixJob<T>?,
        val released: Int,
    )

    companion object {
        const val MAX_ATTEMPTS = 3
        const val MAX_DOWNLOAD_BACKLOG = 500
        const val MAX_RECORDS = 256
        const val FAILED_BACKOFF_MS = 5 * 60_000L
        const val UNSUPPORTED_BACKOFF_MS = 10 * 60_000L
        private const val GAVE_UP = Long.MAX_VALUE
        private val PRIORITY = compareBy<AutomixJob<*>>({ if (it.local) 0 else 1 }, { it.kind.ordinal }, { it.seq })
    }
}

/**
 * Which sources count as a file on this device. A `content://` document belongs to a provider; only providers that
 * serve local storage are local, a cloud or other remote provider is fetched like a stream and so is subject to the
 * unmetered-network rule.
 */
object AutomixSourcePolicy {
    /** Providers that serve this device's own storage; the app adds its own FileProvider authority. */
    val LOCAL_CONTENT_AUTHORITIES: Set<String> =
        setOf(
            "com.android.externalstorage.documents",
            "com.android.providers.downloads.documents",
            "com.android.providers.media.documents",
            "media",
            "downloads",
        )

    /** Whether reading [url] fetches data from the network (as far as the URL tells). */
    fun needsNetwork(
        url: String,
        localAuthorities: Set<String> = LOCAL_CONTENT_AUTHORITIES,
    ): Boolean =
        when {
            url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> {
                true
            }

            url.startsWith("content://", ignoreCase = true) -> {
                contentAuthority(url).lowercase() !in localAuthorities.map { it.lowercase() }
            }

            else -> {
                false
            }
        }

    /** The authority of a `content://` URL, without user info, or an empty string. */
    fun contentAuthority(url: String): String {
        val rest = url.substringAfter("://", "")
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfterLast('@')
    }
}

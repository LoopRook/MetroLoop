/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Automix B4 fix round (review M7): the engine's frame step of a matched mix, moved out of
 * the Android transition code so it runs in the JVM tests against a fake player. Original code.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.round

/** The player side of a matched mix, as the engine sees it each frame (Android: the Exo player pair; tests: a fake). */
interface MatchPlayer {
    /** The outgoing track's position now, in its media ms. */
    val outgoingPositionMs: Long

    /** The incoming track's position now, in its media ms. */
    val incomingPositionMs: Long

    /** Where both positions come from, and the platform's latency and route for each. */
    fun positionSources(): PositionSources

    /** The incoming track's speed relative to the user's own (the engine keeps it within 0.9..1.1). */
    fun setIncomingRate(rate: Float)

    /** The outgoing track's speed relative to the user's own. */
    fun setOutgoingRate(rate: Float)
}

/**
 * One frame of a matched mix: everything the engine does between reading the two positions and applying the two rates. It
 * reads the position sources (every tick while the nudge is open, about once a second after it: review L5, the latency and the
 * route are platform calls), decides whether the nudge may trust them and whether they move at all, ticks [loop], applies the
 * rates that changed and writes the log lines through [info] (nudge lines) and [debug] (the phase line every [LOG_INTERVAL_MS]).
 */
class MatchStepper(
    private val loop: PhaseLockLoop,
    private val player: MatchPlayer,
    private val info: (String) -> Unit = {},
    private val debug: (String) -> Unit = {},
) {
    private var sources = PositionSources()
    private var sourcesAtMs: Long? = null
    private var lastLogMs = 0L
    private var logged = false

    /** The sources the last frame used (for the `match start` line and the tests). */
    val lastSources: PositionSources get() = sources

    private var calibrationTaken = false

    /**
     * Once per mix: the settled error the engine may calibrate the next mix's start latency from, or null (before it exists,
     * after it was taken, and for a mix whose first settled samples came from sources the nudge could not trust: second
     * review M9, see [PhaseLockLoop.calibrationErrorMs]).
     */
    fun takeCalibrationError(): Double? {
        if (calibrationTaken) return null
        val error = loop.calibrationErrorMs ?: return null
        calibrationTaken = true
        return error
    }

    /** True when the slow lock settled on untrusted samples, so this mix will not calibrate (for the log, once). */
    val calibrationSkipped: Boolean get() = loop.settledErrorMs != null && loop.calibrationErrorMs == null

    /** One frame; true when the outgoing track is now off its own speed (so the caller knows to give it back). */
    fun step(
        nowMs: Long,
        progress: Float,
        incomingGain: Float,
    ): Boolean {
        val outPositionMs = player.outgoingPositionMs
        val incPositionMs = player.incomingPositionMs
        val last = sourcesAtMs
        val refreshMs = if (loop.nudgeOpen) PhaseLock.EASE_INTERVAL_MS else SOURCES_REFRESH_MS
        if (last == null || nowMs - last >= refreshMs) {
            sources = player.positionSources()
            sourcesAtMs = nowMs
        }
        val trusted = MeasurementSource.trusted(sources)
        val measurable = MeasurementSource.measurable(sources)
        val tick = loop.tick(nowMs, progress, outPositionMs, incPositionMs, trusted, measurable)
        while (true) {
            val line = loop.takeNudgeLog() ?: break
            info(
                "$line source=${sources.outgoing}/${sources.incoming} trusted=$trusted measurable=$measurable " +
                    "outLatencyMs=${sources.outgoingLatencyMs ?: "n/a"} incLatencyMs=${sources.incomingLatencyMs ?: "n/a"} " +
                    "outRoute=${sources.outgoingRouteType ?: "n/a"} incRoute=${sources.incomingRouteType ?: "n/a"} " +
                    // Second review (L13): the latency test only runs when both latencies are known.
                    "latencyGate=${if (sources.outgoingLatencyMs != null && sources.incomingLatencyMs != null) "on" else "off"} " +
                    "progress=${two(progress)} incomingGain=${two(incomingGain)}",
            )
        }
        if (tick == null) return loop.outgoingRate != 1f
        if (tick.incomingChanged) player.setIncomingRate(tick.incomingRate)
        if (tick.outgoingChanged) player.setOutgoingRate(tick.outgoingRate)
        if (tick.correctionStarted || !logged || nowMs - lastLogMs >= LOG_INTERVAL_MS) {
            logged = true
            lastLogMs = nowMs
            debug(
                "phase err=${tick.errorMs?.let { tenth(it) } ?: "n/a"}ms${if (tick.settling) "(settling)" else ""} " +
                    "raw=${tick.rawErrorMs?.let { tenth(it) } ?: "n/a"}ms rate=${four(tick.incomingRate)} " +
                    "outgoingRate=${four(tick.outgoingRate)} median=${tick.medianMs?.let { tenth(it) } ?: "n/a"}ms " +
                    "corrections=${loop.corrections} progress=${two(progress)} outPos=$outPositionMs incPos=$incPositionMs " +
                    "src=${sources.outgoing}/${sources.incoming} gain=${two(incomingGain)} " +
                    "nudge=${if (loop.nudgeOpen) "open" else loop.nudgeResult ?: "off"}",
            )
        }
        return loop.outgoingRate != 1f
    }

    companion object {
        const val LOG_INTERVAL_MS = 200L

        /** After the nudge the sources are read about once a second: the slow lock only needs to know a player is paused. */
        const val SOURCES_REFRESH_MS = 1_000L

        private fun tenth(v: Double): Double = round(v * 10.0) / 10.0

        private fun two(v: Float): Double = round(v * 100.0) / 100.0

        private fun four(v: Float): Double = round(v * 10_000.0) / 10_000.0
    }
}

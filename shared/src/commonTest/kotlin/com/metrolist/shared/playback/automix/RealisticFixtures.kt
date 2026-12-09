package com.metrolist.shared.playback.automix

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** A track and the times (seconds) of the things a test checks. Empty arrays when a fixture has no such ground truth. */
internal class SceneFixture(
    val samples: FloatArray,
    val sampleRate: Int,
    val beatTimesSec: DoubleArray,
    val downbeatTimesSec: DoubleArray,
)

/**
 * Fixtures closer to real music than the click tracks: several simultaneous voices, offbeat material, quiet and loud
 * sections, silence. Deterministic and generated in code; nothing is committed as audio.
 */
internal object RealisticFixtures {
    private const val TWO_PI = 2.0 * PI

    /**
     * Four-on-the-floor dance track: a kick on every beat, hi-hats on the offbeat eighth notes, a crash on the first beat
     * of every bar, and a little noise. The kick is the same on every beat, so only the crash tells the bars apart.
     * The default hats are very loud (as loud in the onset envelope as the kick, so a tracker may follow them to the
     * offbeat); [hatAmplitude] 0.06 is a hat well below the kick.
     */
    fun edm(
        bpm: Double = 128.0,
        seconds: Double = 90.0,
        sampleRate: Int = 22_050,
        offsetSec: Double = 0.23,
        withCrash: Boolean = true,
        hatAmplitude: Double = 0.20,
    ): SceneFixture {
        val out = Signals.noise(sampleRate, seconds, amplitude = 0.01, seed = 11L)
        val hatNoise = Signals.noise(sampleRate, seconds, amplitude = 1.0, seed = 23L)
        val crashNoise = Signals.noise(sampleRate, seconds, amplitude = 1.0, seed = 37L)
        val beats = ArrayList<Double>()
        val downbeats = ArrayList<Double>()
        val beatSec = 60.0 / bpm
        var index = 0
        while (offsetSec + index * beatSec < seconds - 0.7) {
            val start = ((offsetSec + index * beatSec) * sampleRate).roundToInt()
            val exact = start.toDouble() / sampleRate
            kick(out, start, sampleRate)
            beats += exact
            if (index % 4 == 0) {
                downbeats += exact
                if (withCrash) burst(out, crashNoise, start, sampleRate, amplitude = 0.30, decaySec = 0.5, lengthSec = 1.2)
            }
            val hat = start + (beatSec / 2 * sampleRate).roundToInt()
            burst(out, hatNoise, hat, sampleRate, amplitude = hatAmplitude, decaySec = 0.02, lengthSec = 0.08)
            index++
        }
        return SceneFixture(out, sampleRate, beats.toDoubleArray(), downbeats.toDoubleArray())
    }

    private fun kick(
        out: FloatArray,
        start: Int,
        sampleRate: Int,
    ) {
        val length = (0.25 * sampleRate).toInt()
        var phase = 0.0
        for (n in 0 until length) {
            if (start + n >= out.size) break
            val t = n.toDouble() / sampleRate
            phase += TWO_PI * (50.0 + 90.0 * exp(-t / 0.03)) / sampleRate
            out[start + n] += (0.7 * sin(phase) * exp(-t / 0.09)).toFloat()
        }
    }

    /** Differenced noise (it has more highs than lows) with an exponential decay: a hat or a crash. */
    private fun burst(
        out: FloatArray,
        noise: FloatArray,
        start: Int,
        sampleRate: Int,
        amplitude: Double,
        decaySec: Double,
        lengthSec: Double,
    ) {
        val length = (lengthSec * sampleRate).toInt()
        for (n in 1 until length) {
            val i = start + n
            if (i >= out.size) break
            out[i] += (amplitude * (noise[i] - noise[i - 1]) * 0.5 * exp(-n / (decaySec * sampleRate))).toFloat()
        }
    }

    /**
     * 87 BPM with a snare-like accent on each beat and hi-hats on every eighth note, as loud as the beat accents: the
     * envelope has as much periodicity at 174 BPM as at 87.
     */
    fun eightySevenWithHats(
        bpm: Double = 87.0,
        seconds: Double = 90.0,
        sampleRate: Int = 22_050,
        offsetSec: Double = 0.23,
    ): SceneFixture {
        val out = FloatArray((seconds * sampleRate).toInt())
        val hatNoise = Signals.noise(sampleRate, seconds, amplitude = 1.0, seed = 5L)
        val beats = ArrayList<Double>()
        val beatSec = 60.0 / bpm
        var index = 0
        while (offsetSec + index * beatSec < seconds - 0.5) {
            val start = ((offsetSec + index * beatSec) * sampleRate).roundToInt()
            beats += start.toDouble() / sampleRate
            val length = (0.04 * sampleRate).toInt()
            for (n in 0 until length) {
                if (start + n >= out.size) break
                out[start + n] += (0.4 * sin(TWO_PI * 800.0 * n / sampleRate) * exp(-n / (0.012 * sampleRate))).toFloat()
            }
            val offbeat = start + (beatSec / 2 * sampleRate).roundToInt()
            burst(out, hatNoise, start, sampleRate, amplitude = 0.30, decaySec = 0.02, lengthSec = 0.08)
            burst(out, hatNoise, offbeat, sampleRate, amplitude = 0.30, decaySec = 0.02, lengthSec = 0.08)
            index++
        }
        return SceneFixture(out, sampleRate, beats.toDoubleArray(), DoubleArray(0))
    }

    /**
     * A tick on every beat that exists only between 8 and 9 kHz (partials at 8.2 and 8.6 kHz): a source that is reduced
     * to 16 kHz cannot see it, one reduced to 22,050 or 24,000 Hz can.
     */
    fun brightGroove(
        bpm: Double,
        seconds: Double,
        sampleRate: Int,
        offsetSec: Double = 0.23,
    ): SceneFixture {
        val out = FloatArray((seconds * sampleRate).toInt())
        val beats = ArrayList<Double>()
        val beatSec = 60.0 / bpm
        var index = 0
        while (offsetSec + index * beatSec < seconds - 0.5) {
            val start = ((offsetSec + index * beatSec) * sampleRate).roundToInt()
            beats += start.toDouble() / sampleRate
            val length = (0.015 * sampleRate).toInt()
            for (n in 0 until length) {
                if (start + n >= out.size) break
                val t = n.toDouble() / sampleRate
                val tone = sin(TWO_PI * 8_200.0 * t) + sin(TWO_PI * 8_600.0 * t)
                out[start + n] += (0.3 * tone * exp(-n / (0.004 * sampleRate))).toFloat()
            }
            index++
        }
        return SceneFixture(out, sampleRate, beats.toDoubleArray(), DoubleArray(0))
    }

    /** [introSec] of a quiet click track at [introBpm] ([gainDb] below the body), then [bodySec] of a click track at [bodyBpm]. */
    fun quietIntroThenBody(
        introBpm: Double = 90.0,
        bodyBpm: Double = 128.0,
        introSec: Double = 40.0,
        bodySec: Double = 80.0,
        gainDb: Double = -18.0,
        sampleRate: Int = 22_050,
    ): SceneFixture {
        val intro = Fixtures.clickTrack(introBpm, seconds = introSec, sampleRate = sampleRate, offsetSec = 0.23)
        val body = Fixtures.clickTrack(bodyBpm, seconds = bodySec, sampleRate = sampleRate, offsetSec = 0.0)
        val gain = 10.0.pow(gainDb / 20.0).toFloat()
        val out = FloatArray(intro.samples.size + body.samples.size)
        for (i in intro.samples.indices) out[i] = intro.samples[i] * gain
        for (i in body.samples.indices) out[intro.samples.size + i] = body.samples[i]
        val shift = intro.samples.size.toDouble() / sampleRate
        return SceneFixture(
            out,
            sampleRate,
            DoubleArray(body.beatTimesSec.size) { body.beatTimesSec[it] + shift },
            DoubleArray(body.downbeatTimesSec.size) { body.downbeatTimesSec[it] + shift },
        )
    }

    /** What the count-in fixture's parts are, in seconds. */
    class CountIn(
        val scene: SceneFixture,
        val bodyStartSec: Double,
        val countInEndSec: Double,
    )

    /**
     * 4 bars of a loud count-in, 8 bars of a quiet intro (18 dB down), then 32 bars of body, all at 128 BPM on one grid
     * (a bar is 1.875 s). The body is the part the music is about; the count-in is a short loud burst before it.
     */
    fun countInQuietIntroBody(sampleRate: Int = 22_050): CountIn {
        val bpm = 128.0
        val bar = 4 * 60.0 / bpm
        val lead = 0.23
        val total = lead + (4 + 8 + 32) * bar
        val clicks = Fixtures.clickTrack(bpm, seconds = total, sampleRate = sampleRate, offsetSec = lead)
        val pad = StructureFixtures.progression(StructureFixtures.aMinor, total, sampleRate = sampleRate)
        val out = FloatArray(clicks.samples.size)
        val quiet = 10.0.pow(-18.0 / 20.0)
        for (i in out.indices) {
            val barIndex = ((i.toDouble() / sampleRate - lead) / bar).toInt()
            val gain = if (barIndex in 4..11) quiet else 1.0
            val bed = if (barIndex >= 12) 1.0 else 0.0
            out[i] = ((clicks.samples[i] + bed * (if (i < pad.size) pad[i] else 0f)) * gain).toFloat()
        }
        return CountIn(SceneFixture(out, sampleRate, clicks.beatTimesSec, clicks.downbeatTimesSec), lead + 12 * bar, lead + 4 * bar)
    }

    /**
     * Music, a silence, music: [firstSec] of a click track at [bpm], [gapSec] of digital silence, then [secondSec] more
     * whose beats are [secondOffsetSec] later in the beat than the first part's grid would have them.
     */
    fun silenceGap(
        bpm: Double = 120.0,
        firstSec: Double = 90.0,
        gapSec: Double = 10.0,
        secondSec: Double = 40.0,
        secondOffsetSec: Double = 0.35,
        sampleRate: Int = 22_050,
    ): SceneFixture {
        val first = Fixtures.clickTrack(bpm, seconds = firstSec, sampleRate = sampleRate)
        val second = Fixtures.clickTrack(bpm, seconds = secondSec, sampleRate = sampleRate, offsetSec = secondOffsetSec)
        val secondStart = firstSec + gapSec
        val out = FloatArray(((firstSec + gapSec + secondSec) * sampleRate).toInt())
        first.samples.copyInto(out)
        second.samples.copyInto(out, (secondStart * sampleRate).toInt())
        return SceneFixture(
            out,
            sampleRate,
            first.beatTimesSec + DoubleArray(second.beatTimesSec.size) { second.beatTimesSec[it] + secondStart },
            DoubleArray(0),
        )
    }

    /**
     * A heavily compressed master at 120 BPM (2 s bars): 8 bars of intro 2 dB below the body, 48 bars of body whose
     * sections of 8 bars alternate between full level and 0.6 dB below it, and 16 bars of outro 2 dB below the body.
     * Clicks and a pad follow the level together, so the bar RMS is the level.
     */
    fun compressedMaster(sampleRate: Int = 22_050): StructureFixture {
        val offset = 0.23
        val barSec = 2.0
        val outroGain = 10.0.pow(-2.0 / 20)
        val dipGain = 10.0.pow(-0.6 / 20)
        val gains =
            DoubleArray(72) { bar ->
                when {
                    bar < 8 || bar >= 56 -> outroGain
                    (bar - 8) / 8 % 2 == 0 -> 1.0
                    else -> dipGain
                }
            }
        val seconds = offset + gains.size * barSec
        val clicks = Fixtures.clickTrack(120.0, seconds = seconds, sampleRate = sampleRate, offsetSec = offset)
        val pad = StructureFixtures.progression(StructureFixtures.aMinor, seconds, sampleRate = sampleRate)
        val out = FloatArray(clicks.samples.size)
        for (i in out.indices) {
            val bar = (((i.toDouble() / sampleRate) - offset) / barSec).toInt().coerceIn(0, gains.size - 1)
            out[i] = ((clicks.samples[i] + pad[i]) * gains[bar]).toFloat()
        }
        return StructureFixture(out, sampleRate, offset + 8 * barSec, offset + 56 * barSec, offset + gains.size * barSec, barSec)
    }
}

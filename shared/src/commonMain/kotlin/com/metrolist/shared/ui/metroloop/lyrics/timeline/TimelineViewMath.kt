/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the pure rules of the Timeline view (focus scale, word growth, the frame clock,
 * hit testing, browsing). Re-implemented from recorded parameters (focus scales 1.0 / 0.88 / 0.8, +13% growth, 1.6 dp
 * lift); no Obsidian source copied. The alpha table, the growth timing, the frame clock and the browse mapping are new
 * design.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The constants of the Timeline view. The ribbon geometry itself is in [TimelineMetrics] and [TimelineWorldLayout]. */
internal object TimelineViewSpec {
    /** The ring sits this far down the stage, so the phrases still to come (above and ahead) have more room than the sung ones. */
    const val ANCHOR_Y_FRACTION = 0.58f

    /** Word scale by focus distance: the active phrase, its neighbours, the rest. */
    const val FOCUS_SCALE_NEAR = 0.88f
    const val FOCUS_SCALE_FAR = 0.8f

    /** Phrase brightness by focus distance (new design): active, 1 away, 2 away, 3 or more away. */
    const val ALPHA_ACTIVE = 1f
    const val ALPHA_NEAR = 0.62f
    const val ALPHA_MID = 0.42f
    const val ALPHA_FAR = 0.26f

    /** In the active phrase, a word not yet sung is drawn at this share of the phrase's alpha. */
    const val UNSUNG_SHARE = 0.5f

    /** A background-vocal phrase is drawn smaller and dimmer. */
    const val BACKGROUND_SCALE = 0.86f
    const val BACKGROUND_ALPHA = 0.78f

    /** The active word grows by [TimelineWorldLayout.ACTIVE_GROWTH] and lifts this much (dp). */
    const val ACTIVE_LIFT_DP = 1.6f

    /** The growth eases in over this long from the word's start and out over [GROW_OUT_MS] after its end. */
    const val GROW_IN_MS = 180.0
    const val GROW_OUT_MS = 260.0

    /** A sung word brightens over this long (genuine word timing only). */
    const val LIGHT_IN_MS = 140.0

    /** The unlit part of a track and a connector still to come. */
    const val TRACK_DIM_ALPHA = 0.2f

    /** The comet glow around the ring: radius = ring radius times this. */
    const val GLOW_RADIUS_FACTOR = 2.3f

    /** The glow breathes by this share of its radius, once per [GLOW_PERIOD_MS] (off with reduced motion). */
    const val GLOW_BREATH = 0.08f
    const val GLOW_PERIOD_MS = 1800.0

    /** After a camera cut the ribbon fades back in from [CUT_FADE_FROM] over [CUT_FADE_MS]. */
    const val CUT_FADE_MS = 240.0
    const val CUT_FADE_FROM = 0.35f

    /** The frame clock re-anchors on a position jump larger than this (a seek), and otherwise pulls in this share per frame. */
    const val CLOCK_JUMP_MS = 150.0
    const val CLOCK_PULL = 0.15

    /** While paused the frame loop keeps running this long after the last change, then sleeps. */
    const val IDLE_SLEEP_MS = 1200L

    /** Horizontal and vertical edge fade of the stage (dp). */
    const val EDGE_FADE_DP = 28f

    /** Lowest and highest text size factor taken from Metrolist's text size setting (value / 36). */
    const val TEXT_SCALE_MIN = 0.75f
    const val TEXT_SCALE_MAX = 1.35f

    /** A browse may run this share of the stage width past the first and the last phrase. */
    const val BROWSE_OVERRUN_SHARE = 0.3
}

/**
 * How far phrase [index] is from the focus, in phrases. The focus is the active phrase, moving on to the next one as the
 * ring crosses the connector ([connectorEased], 0..1), so the scale and alpha of every phrase change smoothly with no
 * animation state.
 */
internal fun timelineFocusDistance(
    index: Int,
    activeIndex: Int,
    connectorEased: Float,
): Float = abs(index - (activeIndex + connectorEased.coerceIn(0f, 1f)))

/** Word scale by focus distance: 1.0 at the focus, 0.88 one phrase away, 0.8 from two away, linear in between. */
internal fun timelineFocusScale(distance: Float): Float {
    val d = distance.coerceAtLeast(0f)
    return when {
        d <= 1f -> lerpF(1f, TimelineViewSpec.FOCUS_SCALE_NEAR, d)
        d <= 2f -> lerpF(TimelineViewSpec.FOCUS_SCALE_NEAR, TimelineViewSpec.FOCUS_SCALE_FAR, d - 1f)
        else -> TimelineViewSpec.FOCUS_SCALE_FAR
    }
}

/** Phrase alpha by focus distance, linear between the table steps (new design). */
internal fun timelineFocusAlpha(distance: Float): Float {
    val d = distance.coerceAtLeast(0f)
    return when {
        d <= 1f -> lerpF(TimelineViewSpec.ALPHA_ACTIVE, TimelineViewSpec.ALPHA_NEAR, d)
        d <= 2f -> lerpF(TimelineViewSpec.ALPHA_NEAR, TimelineViewSpec.ALPHA_MID, d - 1f)
        d <= 3f -> lerpF(TimelineViewSpec.ALPHA_MID, TimelineViewSpec.ALPHA_FAR, d - 2f)
        else -> TimelineViewSpec.ALPHA_FAR
    }
}

/**
 * How grown a genuinely timed word is at [positionMs], 0..1: it eases in from the word's start and out after its end, so the
 * growth needs no animation state and seeking gives the same picture as playing. With [snap] (reduced motion) it is 1 inside
 * the word and 0 outside. A word with no length still grows for the ease-in time, so it is seen.
 */
internal fun timelineWordGrowth(
    positionMs: Double,
    startMs: Long,
    endMs: Long,
    snap: Boolean,
): Float {
    val start = startMs.toDouble()
    val end = max(endMs.toDouble(), start + TimelineViewSpec.GROW_IN_MS)
    if (snap) return if (positionMs >= start && positionMs < end) 1f else 0f
    if (positionMs < start) return 0f
    val rise = smooth01((positionMs - start) / TimelineViewSpec.GROW_IN_MS)
    val fall = smooth01((positionMs - end) / TimelineViewSpec.GROW_OUT_MS)
    return (rise * (1.0 - fall)).toFloat()
}

/** How lit a genuinely timed word is, 0 before its start, 1 from [TimelineViewSpec.LIGHT_IN_MS] after it (a step with [snap]). */
internal fun timelineWordLight(
    positionMs: Double,
    startMs: Long,
    snap: Boolean,
): Float {
    val since = positionMs - startMs
    if (snap) return if (since >= 0.0) 1f else 0f
    return smooth01(since / TimelineViewSpec.LIGHT_IN_MS).toFloat()
}

/**
 * The ring's x inside a phrase whose words are estimated (a line-only lyric): it runs straight from one word centre to the
 * next over the time between their starts, with no dwell and no glide easing, so it never claims to know when a word is
 * sung. It rests on the last word, which is where the connector of [TimelineCamera.ringPose] starts, so the hand-over is
 * continuous. Only for samples off the connector.
 */
internal fun timelineEstimatedRingX(
    node: TimelineNode,
    sample: TimelinePlaybackSample,
): Double {
    val last = node.slots.lastIndex
    if (last < 0) return node.entryX
    val word = sample.activeWordIndex.coerceIn(0, last)
    if (sample.isLeadInBeforeStart || word >= last) return node.slots[word].centerX
    val t = sample.wordGlideFraction.toDouble().coerceIn(0.0, 1.0)
    val from = node.slots[word].centerX
    return from + (node.slots[word + 1].centerX - from) * t
}

/**
 * Turns the lyric position (which Metrolist's clock updates on a timer, not on the display's frames) into a position for
 * each drawn frame. While playing it advances by the frame time and pulls a share of the difference in per frame, so the
 * ring moves the same distance every frame; a difference larger than [TimelineViewSpec.CLOCK_JUMP_MS] (a seek) is taken at
 * once, and it never runs backwards otherwise. Paused, it is the source position. Deterministic: depends only on its inputs.
 */
internal class TimelineFrameClock {
    var positionMs: Double = 0.0
        private set
    private var lastFrameNanos = 0L
    private var initialised = false
    private var wasPlaying = false

    fun advance(
        frameNanos: Long,
        sourceMs: Long,
        playing: Boolean,
        speed: Float,
    ): Double {
        val source = sourceMs.toDouble()
        if (!initialised || !playing || !wasPlaying) {
            // First frame, paused, or the first frame after a pause: the source as it is, and the frame time from here.
            initialised = true
            wasPlaying = playing
            lastFrameNanos = frameNanos
            positionMs = source
            return positionMs
        }
        val dtMs = ((frameNanos - lastFrameNanos) / 1_000_000.0).coerceIn(0.0, 100.0)
        lastFrameNanos = frameNanos
        val rate = if (speed.isFinite() && speed > 0f) speed.toDouble() else 1.0
        val predicted = positionMs + dtMs * rate
        val error = source - predicted
        positionMs =
            if (abs(error) > TimelineViewSpec.CLOCK_JUMP_MS) {
                source
            } else {
                max(positionMs, predicted + error * TimelineViewSpec.CLOCK_PULL)
            }
        return positionMs
    }

    fun reset() {
        initialised = false
        wasPlaying = false
    }
}

/**
 * The phrase whose x range is nearest to [x], looking only within three phrases of [hint] (a mixed left-to-right and
 * right-to-left song doubles back, so far phrases can share an x). Ties go to the phrase nearest the hint.
 */
internal fun timelineNearestPhrase(
    world: TimelineWorld,
    x: Double,
    hint: Int,
): Int {
    if (world.size == 0) return 0
    val h = hint.coerceIn(0, world.size - 1)
    var best = h
    var bestDistance = Double.MAX_VALUE
    for (i in max(0, h - 3)..min(world.size - 1, h + 3)) {
        val node = world.nodes[i]
        val d =
            when {
                x < node.minX -> node.minX - x
                x > node.maxX -> x - node.maxX
                else -> 0.0
            }
        if (d < bestDistance - 1e-9 || (abs(d - bestDistance) <= 1e-9 && abs(i - h) < abs(best - h))) {
            best = i
            bestDistance = d
        }
    }
    return best
}

/**
 * How far along the ribbon (dp of camera x, in the phrase's reading direction) a finger move of ([dxDp], [dyDp]) browses.
 * Moving the finger against the reading direction goes forward, as a list scrolls; moving it down goes forward too, since
 * the phrases still to come sit above. One phrase step of vertical travel moves about one phrase along.
 */
internal fun timelineBrowseForwardDp(
    dxDp: Double,
    dyDp: Double,
    node: TimelineNode,
    metrics: TimelineMetrics,
): Double {
    val perStep = ((node.widthDp + metrics.connectorSpanDp) / max(metrics.stepDropDp.toDouble(), 1.0)).coerceIn(1.5, 6.0)
    return -dxDp * node.direction + dyDp * perStep
}

/** The camera x while browsing, after moving [forwardDp] along the phrase's direction from [startX], kept near the ribbon. */
internal fun timelineBrowseX(
    world: TimelineWorld,
    startX: Double,
    forwardDp: Double,
    direction: Int,
    stageWidthDp: Double,
): Double {
    if (world.size == 0) return startX
    var lo = Double.MAX_VALUE
    var hi = -Double.MAX_VALUE
    for (node in world.nodes) {
        lo = min(lo, node.minX)
        hi = max(hi, node.maxX)
    }
    val overrun = stageWidthDp * TimelineViewSpec.BROWSE_OVERRUN_SHARE
    return (startX + forwardDp * direction).coerceIn(lo - overrun, hi + overrun)
}

/** No word is under the finger. */
internal const val TIMELINE_NO_HIT = -1L

/** Packs a phrase and a word index (word -1 means the phrase, not one word). */
internal fun timelineHit(
    phrase: Int,
    word: Int,
): Long = (phrase.toLong() shl 32) or (word.toLong() and 0xFFFFFFFFL)

internal fun timelineHitPhrase(hit: Long): Int = (hit shr 32).toInt()

internal fun timelineHitWord(hit: Long): Int = hit.toInt()

/**
 * What a touch at world point ([x], [y]) is on, searching phrases [first]..[last]. A phrase's touch band runs from
 * [textHeightDp] + [railOffsetDp] above its track to [belowDp] below it. Inside the band, a word slot (widened by half the
 * word spacing) gives that word; elsewhere on the phrase (padding, an instrumental phrase's dots) gives the phrase with word
 * -1. [TIMELINE_NO_HIT] when nothing is there. Where two bands overlap the phrase whose track is nearer wins.
 */
internal fun timelineHitTest(
    world: TimelineWorld,
    x: Double,
    y: Double,
    first: Int,
    last: Int,
    textHeightDp: Double,
    railOffsetDp: Double,
    belowDp: Double,
): Long {
    if (world.size == 0) return TIMELINE_NO_HIT
    val slack = world.metrics.wordSpacingDp / 2.0
    var best = TIMELINE_NO_HIT
    var bestDistance = Double.MAX_VALUE
    for (i in max(0, first)..min(world.size - 1, last)) {
        val node = world.nodes[i]
        if (y < node.y - railOffsetDp - textHeightDp || y > node.y + belowDp) continue
        if (x < node.minX - slack || x > node.maxX + slack) continue
        val distance = abs(y - (node.y - railOffsetDp))
        if (distance >= bestDistance) continue
        bestDistance = distance
        var word = -1
        if (!node.isInstrumental) {
            for (k in node.slots.indices) {
                val slot = node.slots[k]
                if (x >= slot.leftX - slack && x <= slot.leftX + slot.widthDp + slack) {
                    word = k
                    break
                }
            }
        }
        best = timelineHit(i, word)
    }
    return best
}

/**
 * Where a tap on [phrase] (and [wordIndex], or -1 for the phrase) seeks: the word's start when the provider timed the words,
 * otherwise the phrase start (an estimated word time is a guess, and an instrumental is entered at its start).
 */
internal fun timelineSeekTargetMs(
    phrase: TimelinePhrase,
    wordIndex: Int,
): Long {
    val word = phrase.words.getOrNull(wordIndex)
    return if (word != null && phrase.hasGenuineWordSync && !word.estimated) word.startMs else phrase.startMs
}

/** The text a long press shares: the whole source line (a long line may be cut into several phrases), else the phrase text. */
internal fun timelineShareText(
    phrase: TimelinePhrase,
    sourceText: String?,
): String? {
    if (phrase.isInstrumental) return null
    val source = sourceText?.trim()
    if (!source.isNullOrEmpty()) return source
    return phrase.text.trim().ifEmpty { null }
}

/** The fork's cascade easing applied to a connector fraction, so the focus moves with the ring. */
internal fun timelineEasedConnector(fraction: Float): Float = LyricsMotionTokens.TimelineFluidEasing.transform(fraction.coerceIn(0f, 1f))

/** The alpha of the whole ribbon [elapsedMs] after a camera cut: from [TimelineViewSpec.CUT_FADE_FROM] back to 1. */
internal fun timelineCutFadeAlpha(elapsedMs: Double): Float {
    if (elapsedMs >= TimelineViewSpec.CUT_FADE_MS || elapsedMs.isNaN()) return 1f
    val t = smooth01(elapsedMs / TimelineViewSpec.CUT_FADE_MS).toFloat()
    return lerpF(TimelineViewSpec.CUT_FADE_FROM, 1f, t)
}

/** The breathing of the ring glow, a factor around 1 (exactly 1 with reduced motion). */
internal fun timelineGlowBreath(
    frameMs: Double,
    motion: Boolean,
): Float {
    if (!motion) return 1f
    val phase = frameMs / TimelineViewSpec.GLOW_PERIOD_MS
    val wave = 0.5 - 0.5 * kotlin.math.cos((phase - floor(phase)) * 2.0 * kotlin.math.PI)
    return (1.0 + TimelineViewSpec.GLOW_BREATH * wave).toFloat()
}

private fun smooth01(t: Double): Double {
    val c = if (t.isNaN()) 0.0 else t.coerceIn(0.0, 1.0)
    return c * c * (3.0 - 2.0 * c)
}

private fun lerpF(
    a: Float,
    b: Float,
    t: Float,
): Float = a + (b - a) * t.coerceIn(0f, 1f)

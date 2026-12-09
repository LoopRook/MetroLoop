/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. The numbers below are parameters recorded from the planner of Obsidian Music
 * v3.5.1 by Varun (github.com/Varun7009): fade bounds, the fallback fade table, the 450 ms cue, the 25% skip limit,
 * the candidate weights and the FILTER gain-curve exponents (used only when advanced). Facts and constants only; no Obsidian source is copied.
 * Entries marked "MetroLoop" are our own choices where Obsidian has no equivalent (it has no real analysis).
 */

package com.metrolist.shared.playback.automix

/** Every tunable of [AutomixPlanner] in one place, so the rules can be read and tested against their source. */
object PlannerConstants {
    // ---- Fade bounds (Obsidian AutomixPlanner) ----
    const val MIN_FADE_MS = 4_000L
    const val MAX_FADE_MS = 12_000L

    /** Longest analysed fade without pair traits and without the advanced switch (phase A): Obsidian's 8 s cap. */
    const val MAX_FADE_NO_TRAITS_MS = 8_000L

    /** An analysed window shorter than this is not a mix: the plan falls back to the rescue fade (a content end under ~2 s). */
    const val MIN_VALID_WINDOW_MS = 1_000L

    /** Longest fade the user can ask for when dynamic analysis is off. */
    const val MAX_MANUAL_FADE_MS = 30_000L

    /** Tracks shorter than this get only a short blend. */
    const val MIN_SMART_DURATION_MS = 45_000L

    // ---- Short-track blend: fade = min(3 s, max(duration / 4, 1 s)) ----
    const val SHORT_TRACK_MAX_FADE_MS = 3_000L
    const val SHORT_TRACK_MIN_FADE_MS = 1_000L
    const val SHORT_TRACK_DIVISOR = 4L

    // ---- Fade when there is nothing usable to plan on: 9 s above 4 min, 8 s above 2 min, else 6.5 s ----
    const val FALLBACK_FADE_LONG_MS = 9_000L
    const val FALLBACK_FADE_MEDIUM_MS = 8_000L
    const val FALLBACK_FADE_SHORT_MS = 6_500L
    const val FALLBACK_LONG_TRACK_MS = 240_000L
    const val FALLBACK_MEDIUM_TRACK_MS = 120_000L

    /** Where the incoming track starts when nothing better is known. */
    const val INCOMING_CUE_MS = 450L

    /** Fade of the equal-power transition used for live, podcast and similar material. */
    const val EQUAL_POWER_FADE_MS = 8_000L

    /** Fade when the analysis gave a window the planner cannot use: clamp(duration / 4, 2 s, 6 s). */
    const val RESCUE_FADE_MIN_MS = 2_000L
    const val RESCUE_FADE_MAX_MS = 6_000L
    const val RESCUE_DIVISOR = 4L

    /** Length assumed for the incoming track when neither the queue nor its analysis knows it. */
    const val DEFAULT_NEXT_DURATION_MS = 180_000L

    // ---- Where in the outgoing track the mix may begin ----

    /** The mix may not start earlier than max(fade + 4 s, 18 s) before the end of the track. */
    const val LEAD_EXTRA_MS = 4_000L
    const val MIN_LEAD_MS = 18_000L

    // ---- When to start (position guards, so a restored position of 0 never triggers a mix) ----
    const val MIN_START_POSITION_MS = 1_000L
    const val MIN_START_POSITION_SHORT_MS = 500L

    // ---- Incoming cue ----

    /** The incoming track is never started more than this fraction into itself. */
    const val MAX_INCOMING_SKIP_FRACTION = 0.25

    /**
     * ... nor more than this far past its audible start, whatever the fraction allows: on an 8-minute track 25% is two
     * minutes, and a mix-in "drop" that deep into a song is skipping music the listener expects to hear.
     */
    const val MAX_INCOMING_SKIP_MS = 45_000L

    /** A cue this far past the audible start counts as a real mix-in point rather than "start of the track". */
    const val DISTINCT_MIX_IN_MS = 500L

    /**
     * The intro end or audible start of the incoming track is only used as the cue anchor when it lies more than this
     * before the end of that track (Obsidian's duration - 10 s guard). Obsidian's separate 5 s clearance for the cue is
     * subsumed by the 25% limit.
     */
    const val MIN_ANCHOR_CLEARANCE_MS = 10_000L

    const val BARS_PER_PHRASE_FALLBACK_INDEX = 8

    // ---- Mix-in candidate ranking: score + type weight, +0.1 on a downbeat, -0.2 near the audible start ----
    const val MIX_IN_MAIN_DROP = 0.5
    const val MIX_IN_INTRO_DROP = 0.4
    const val MIX_IN_PICKUP = 0.15
    const val MIX_IN_PHRASE = 0.1
    const val DOWNBEAT_BONUS = 0.1
    const val EARLY_PENALTY = 0.2
    const val EARLY_BEATS = 4

    // ---- Mix-out candidate ranking: score + type weight; drop candidates that would discard too much music ----
    const val MIX_OUT_ENERGY_CLIFF = 0.95
    const val MIX_OUT_OUTRO_START = 0.9
    const val MIX_OUT_CONTENT_END = 0.75
    const val MAX_DISCARDED_MUSIC_MS = 12_000L

    /** Level that counts as music: this fraction of the 85th-percentile energy. */
    const val AUDIBLE_FRACTION = 0.1
    const val AUDIBLE_PERCENTILE = 0.85

    /** After a seek, a mix-out point this close ahead of the position is already gone. */
    const val ANCHOR_PASSED_TOLERANCE_MS = 50L

    /** An interior mix-out point is one more than this before the content end. */
    const val INTERIOR_ANCHOR_MS = 1_000L

    // ---- Fade length without rate changes ----
    const val BEATS_PER_BAR = 4

    /** A metre reported by the analyser outside this range is ignored. */
    const val MIN_BEATS_PER_BAR = 2
    const val MAX_BEATS_PER_BAR = 12
    const val MIN_FADE_BEATS = 4
    const val MAX_FADE_BEATS = 16

    // B2 tuning: the blend is sized in whole bars from the song edges (BlendPlanning.kt), replacing the 16/8 beat table.

    /** Tempos this close (after octave folding) count as "the same tempo" and may blend long even without Match tempo. */
    const val SAME_TEMPO_GAP = 0.01

    /** Without a rate change a tempo gap pulls the beats apart: the blend may let them drift this far at most. */
    const val DRIFT_BUDGET_MS = 60.0
    const val BLEND_MIN_BARS = 2

    /** A tempo gap up to this (the old "close tempo" threshold) may be blended in 2 bars so the drift budget holds. */
    const val DRIFT_FLOOR_GAP = 0.07

    /** A long blend without a lock must start with the two beat grids this close together (predicted offset, ms). */
    const val LONG_BLEND_MAX_OFFSET_MS = 20.0

    /** The cue of a long blend may sit this far before the audible start (grid rounding). */
    const val GRID_CUE_AUDIBLE_SLACK_MS = 50

    /** The ordinary blend (the old 16 beats) and the cap for a pair that may not blend long. */
    const val BLEND_SHORT_BARS = 4

    /** The longest blend by default; 16 bars only when both edges are 16 bars long and steady. */
    const val BLEND_LONG_BARS = 8
    const val BLEND_LONGEST_BARS = 16
    const val FAST_TEMPO_BPM = 140f
    const val OVERLAP_MIN_MS = 4_000.0
    const val OVERLAP_MIN_FAST_MS = 6_000.0
    const val OVERLAP_FALLBACK_MS = 8_000.0

    /** The fade is at least the incoming intro length plus this fraction of the shortest fade. */
    const val INTRO_FADE_SHARE = 0.42
    const val MIN_FADE_FLOOR_MS = 2_000.0
    const val MIN_FADE_CEIL_MS = 5_000.0

    /** The fade is at most this fraction of the mix-out time and of the incoming track. */
    const val MAX_FADE_TRACK_FRACTION = 0.4

    /** A fade that grew by more than this beyond the plain overlap snaps to the earlier phrase or bar. */
    const val EXTENDED_FADE_MS = 500.0

    // ---- Alignment: phrase within max(1 s, 4 beats), else downbeat within max(0.75 s, 2 beats) ----
    const val PHRASE_SNAP_MIN_MS = 1_000.0
    const val PHRASE_SNAP_BEATS = 4
    const val DOWNBEAT_SNAP_MIN_MS = 750.0
    const val DOWNBEAT_SNAP_BEATS = 2

    /** Window end is never put closer than this to the anchor when snapping the start. */
    const val START_MARGIN_MS = 50.0

    // ---- Tempo and key, as far as phase A uses them (bpm is not changed in phase A) ----
    const val TEMPO_OCTAVE_HIGH = 1.5
    const val TEMPO_OCTAVE_LOW = 0.67
    const val KEY_TRUST = 0.25f
    const val SEMITONES = 12

    // ---- Gating on the analysis (MetroLoop: Obsidian has no real analysis to gate on) ----

    /** Below this the beat grid is noise (A1-4 report: noise 0.06-0.08, steady clicks 0.99). */
    const val MIN_BEAT_CONFIDENCE = 0.2f

    /**
     * The beat-only mix ends on the last beat at or before the content end, if that beat is within this many beats of it, or
     * within [BEAT_ONLY_END_SNAP_MAX_MS], whichever is more. The B2 listening test: on real songs the beat grid often ends 1-6 s
     * before the content end (a ring-out, a fade with no beat), and 7 of 20 changes were refused for that and fell back to a
     * timed fade.
     */
    const val BEAT_ONLY_END_SNAP_BEATS = 2
    const val BEAT_ONLY_END_SNAP_MAX_MS = 8_000L

    /** ...but never more than this many beats (a 200 BPM song would otherwise lose 26 beats), and only for a quiet tail. */
    const val BEAT_ONLY_END_SNAP_MAX_BEATS = 16

    /** The tail after the last beat is a ring-out when its mean energy is at most this share of the 16 s before it. */
    const val RING_OUT_MAX_ENERGY_RATIO = 0.5
    const val RING_OUT_BODY_MS = 16_000

    /** Below this the bar phase is a guess (A1-4 review M4: about 0.2; clean clicks 0.74-0.78, noise 0.11): beats may be trusted, bars are not. */
    const val MIN_DOWNBEAT_CONFIDENCE = 0.2f

    /** An analysis whose duration differs from the track's by more than this is stale (same rule as the cache). */
    const val MAX_DURATION_MISMATCH_MS = 5_000L

    // ---- Gain curve: Obsidian's FILTER shape pair, sin(p^0.8 * pi/2) in and cos(p^1.6 * pi/2) out ----
    const val FILTER_RISE_SHAPE = 0.8f
    const val FILTER_FALL_SHAPE = 1.6f

    // ---- Phase B: beat matching (MetroLoop; the tier policy follows the recorded Obsidian one) ----

    /** Tempos outside this range are not matched at all (plain crossfade). */
    const val MATCH_MIN_BPM = 40.0
    const val MATCH_MAX_BPM = 220.0

    /** Both beat confidences below this: no beat to speak of, plain crossfade (the Obsidian policy's 0.2). */
    const val MATCH_NO_BEAT_CONFIDENCE = 0.2f

    /** Either beat confidence below this: the pair is only "assisted", never speed-matched (Obsidian treats under 0.55 as not matched). */
    const val MATCH_MIN_BEAT_CONFIDENCE = 0.55f

    /**
     * The incoming track is played at 0.9 to 1.1 times its speed (at most 10% either way), and a rate within
     * [MATCH_NEUTRAL_BAND] of 1.0 counts as "the same tempo" and is played at 1.0. The user's own speed is multiplied in.
     */
    const val MATCH_MIN_RATE = 0.90
    const val MATCH_MAX_RATE = 1.10
    const val MATCH_NEUTRAL_BAND = 0.005

    /** A beat grid shorter than this many beats is too short to phase-lock on. */
    const val MATCH_MIN_BEATS = 32

    /** A long blend is never longer than 32 s. */
    const val LONG_BLEND_MAX_MS = 32_000.0

    /** Without a rate change a long blend (over 4 bars) may take at most this share of the shorter of the two songs. */
    const val LONG_BLEND_TRACK_FRACTION = 0.25

    /** Steady section: the energy over the span varies by at most this coefficient of variation (standard deviation over mean). */
    const val LONG_BLEND_STEADY_CV = 0.30

    /** Fewest 0.5 s energy samples that can show a section is steady. */
    const val LONG_BLEND_MIN_SAMPLES = 8

    /** How far (in beats) an outro or intro boundary may fall inside the blend and still count as covering it. */
    const val LONG_BLEND_EDGE_BEATS = 2

    /**
     * A matched blend is at least this many beats (4 bars): a blend of 8 beats at 97 BPM is 4.9 s, too short to hear the match
     * (B2 listening test). It is held to [MATCHED_MAX_MS], so a slow song gets fewer beats rather than a longer blend.
     */
    const val MATCHED_MIN_BEATS = 16

    /** A long blend without a trusted downbeat has no bars to count: it is this many beats (32 = what 8 bars would be). */
    const val LONG_BLEND_UNTRUSTED_BEATS = 32
    const val MATCHED_MAX_MS = 12_000.0
}

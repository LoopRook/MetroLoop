package com.metrolist.shared.playback.automix

/** Hand-built analyses for the phase B tests: a steady beat grid with whatever structure a test needs. */
internal fun matchAnalysis(
    id: String,
    durationMs: Long,
    bpm: Float = 120f,
    beatConfidence: Float = 0.9f,
    downbeatConfidence: Float = 0.8f,
    firstBeatMs: Int = 0,
    audibleStartMs: Int = 200,
    contentEndMs: Int = durationMs.toInt(),
    introEndMs: Int? = null,
    outroStartMs: Int? = null,
    mixIn: List<MixCandidate>? = null,
    mixOut: List<MixCandidate>? = null,
    key: MusicalKey? = null,
    keyConfidence: Float = 0f,
    energy: EnergyCurve? = null,
    complete: Boolean = true,
): TrackAnalysis {
    val interval = 60_000f / bpm
    val count = ((durationMs - firstBeatMs) / interval).toInt()
    val barMs = (4 * interval).toInt()
    return TrackAnalysis(
        trackId = id,
        durationMs = durationMs,
        bpm = bpm,
        beatConfidence = beatConfidence,
        beats = BeatGrid(firstBeatMs, interval, List(count) { 0 }),
        downbeatPhase = 0,
        downbeatConfidence = downbeatConfidence,
        phraseBoundariesMs = (firstBeatMs..durationMs.toInt() step barMs * 8).toList(),
        key = key,
        keyConfidence = keyConfidence,
        audibleStartMs = audibleStartMs,
        contentEndMs = contentEndMs,
        introEndMs = introEndMs,
        outroStartMs = outroStartMs,
        mixInCandidates = mixIn ?: listOf(MixCandidate(audibleStartMs, 0.45f, MixCandidateType.PICKUP)),
        mixOutCandidates = mixOut ?: listOf(MixCandidate(contentEndMs, 0.4f, MixCandidateType.CONTENT_END)),
        energyCurve = energy,
        complete = complete,
    )
}

/** A flat energy curve (every 0.5 s sample at [level] per-mille) covering [durationMs]. */
internal fun flatEnergy(
    durationMs: Long,
    level: Int = 600,
): EnergyCurve = EnergyCurve(stepMs = 500, scale = 0.3f, levels = List((durationMs / 500).toInt() + 1) { level })

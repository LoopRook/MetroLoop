// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the recorded numbers of the Kinetic view (T27).
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins every recorded number of the Kinetic view, so none can drift. Each line names where it was read, in the decompile under
 * `research/obsidian-decomp/jadx/sources/com/varun/obsidian/features/player/lyrics/kinetic/`:
 * - `KV` = `KineticLyricsViewKt.java`
 * - `$5` = `KineticLyricsViewKt$KineticStageList$5.java`
 * - `$5$1` = `KineticLyricsViewKt$KineticPhraseBlock$5$1.java`
 * - `$2$1` = `KineticLyricsViewKt$KineticArtworkDiscBackdrop$2$1.java`
 * - `$4$1` = `KineticLyricsViewKt$KineticStageList$4$1.java`
 * Values marked "chosen" in [KineticViewSpec] are not here: they are listed in the T27 report instead.
 */
class KineticViewSpecTest {
    private fun pin(
        expected: Float,
        actual: Float,
        where: String,
    ) = assertEquals(expected, actual, 0f, where)

    private fun pin(
        expected: Int,
        actual: Int,
        where: String,
    ) = assertEquals(expected, actual, where)

    @Test
    fun layout() {
        pin(180f, KineticViewSpec.ANCHOR_MIN_FREE_DP, "KV:304 free height floor; KV:323 centre = top clearance + free / 2")
        pin(8f, KineticViewSpec.BLOCK_PAD_X_DP, "KV:10040 block padding(8, 12)")
        pin(12f, KineticViewSpec.BLOCK_PAD_Y_DP, "KV:10040 block padding(8, 12)")
        pin(110f, KineticViewSpec.LAST_ROW_MIN_DP, "\$5\$1:110 last row width >= 110 dp")
        // Cursor reserve and spacer live in KineticMetrics (T26): 62/50 dp at KV:10075-10077, 10/8 dp at $5$1:151.
        val phone = resolveKineticMetrics(360f, 800f)
        pin(62f, phone.cursorReserveDp, "KV:10077")
        pin(10f, phone.cursorSpacerDp, "\$5\$1:151")
        pin(52f, phone.cursorMaxWidthDp, "KV:12176 cursor box 52 dp (42 landscape, KV:12174)")
    }

    @Test
    fun type() {
        pin(-1.1f, KineticViewSpec.DISPLAY_LETTER_SPACING_SP, "KV:11936 display letter spacing")
        pin(1.38f, KineticViewSpec.SYSTEM_LINE_HEIGHT, "KV:11934 non-Latin line height x size")
        pin(1.15f, KineticViewSpec.CONNECTOR_LINE_HEIGHT, "KV:11012 connector line height x size")
        pin(0.2f, KineticViewSpec.CONNECTOR_LETTER_SPACING_SP, "KV:11140 connector letter spacing")
        pin(2f, KineticViewSpec.CONNECTOR_TOP_PAD_DP, "KV:11145 connector top padding")
        pin(0.92f, KineticViewSpec.CONNECTOR_ALPHA, "KV:11145 connector ink White@0.92 (solid ink is White, KV:11244)")
        pin(0.72f, KineticViewSpec.OUTLINE_REST_ALPHA, "KV:11217 outline before it lights")
    }

    /**
     * T34, a deliberate difference from the recording: in the recorded view every word of the active line is drawn at its full ink
     * (white, connectors White@0.92, outlines White@0.72 until lit; pinned above and unchanged). MetroLoop draws each word of a line
     * with real word times at a share of that ink: dimmer before it is sung, full while it is the current word (with a soft glow),
     * in between after. These shares are chosen, not recorded (see the T34 report); the timings reuse recorded ones.
     */
    @Test
    fun wordFocusIsADeliberateDifference() {
        pin(0.5f, KineticFocusSpec.UPCOMING_LEVEL, "chosen (T34): about the next line's falloff alpha, 0.46")
        pin(1f, KineticFocusSpec.CURRENT_LEVEL, "chosen (T34): the recorded full ink")
        pin(0.75f, KineticFocusSpec.SUNG_LEVEL, "chosen (T34)")
        pin(0.55f, KineticFocusSpec.GLOW_ALPHA, "chosen (T34)")
        pin(10f, KineticFocusSpec.GLOW_RADIUS_DP, "chosen (T34)")
        assertEquals(KineticProgress.LEAD_IN_MS, KineticFocusSpec.LIGHT_IN_MS, "the recorded 95 ms word lead-in")
        assertEquals(KineticProgress.HIGHLIGHT_EXIT_ACTIVE_MS.toLong(), KineticFocusSpec.SETTLE_MS, "the recorded 160 ms highlight exit")
    }

    @Test
    fun wordLook() {
        pin(0.85f, KineticViewSpec.PROGRESS_AT_REST, "KV:11862 progress outside the active and focus blocks")
        pin(10f, KineticViewSpec.BOX_PAD_X_LATIN_DP, "KV:11289 box padding 10 (Latin or combining)")
        pin(4f, KineticViewSpec.BOX_PAD_Y_LATIN_DP, "KV:11296 box padding 4 (Latin or combining)")
        pin(8f, KineticViewSpec.BOX_PAD_X_DP, "KV:11291 box padding 8 (other scripts)")
        pin(3f, KineticViewSpec.BOX_PAD_Y_DP, "KV:11299 box padding 3 (other scripts)")
        pin(6f, KineticViewSpec.BOX_CORNER_DP, "KV:11957 box corner")
        pin(0.01f, KineticViewSpec.BOX_MIN_FILL, "KV:11953 box drawn once eased fill > 0.01")
        pin(0.95f, KineticViewSpec.POP_SCALE_FROM, "KV:11891 pop scale 0.95 + 0.07 * p / 0.35")
        pin(0.07f, KineticViewSpec.POP_SCALE_GAIN, "KV:11891")
        pin(0.01f, KineticViewSpec.POP_SCALE_START, "KV:11890 0.01 <= p <= 0.35")
        pin(0.35f, KineticViewSpec.POP_SCALE_END, "KV:11890")
        pin(0.48f, KineticViewSpec.POP_ALPHA_DIP, "KV:11888 alpha 1 - 0.48 * dip")
        pin(10f, KineticViewSpec.POP_RISE_DP, "KV:11889 rise 10 dp")
        pin(6f, KineticViewSpec.POP_RISE_CONNECTOR_DP, "KV:11889 rise 6 dp for connectors")
        pin(
            0f,
            KineticViewSpec.PRE_BEAT_DIP_SYNCED,
            "pre-beat dip target is 0 when the timeline is synced (KineticPhraseBlock, 'kinetic_pre_beat_dip')",
        )
        // The thresholds and spans below are T26's KineticProgress; pinned here too because the view depends on them.
        pin(0.35f, KineticProgress.BOXED_TEXT_MIN_PROGRESS, "KV:11943")
        pin(0.42f, KineticProgress.BOXED_TEXT_MIN_FILL, "KV:11943")
        pin(0.2f, KineticProgress.OUTLINE_MIN_PROGRESS, "KV:11967")
        pin(0.15f, KineticProgress.OUTLINE_MIN_FILL, "KV:11967")
        pin(1.35f, KineticProgress.MAX_WORD_PROGRESS, "KV:11866")
        assertEquals(140L, KineticProgress.MIN_FILL_MS, "KV:11877")
        assertEquals(260L, KineticProgress.MAX_FILL_MS, "KV:11877")
    }

    @Test
    fun cursor() {
        pin(3f, KineticViewSpec.CURSOR_CORNER_DP, "KV:14109 cursor corner 3 dp")
        pin(0.18f, KineticViewSpec.CURSOR_BLOCK_SHARE, "KV:14103-14104 ease(0.18 * block + 0.82 * tail / 420)")
        pin(0.82f, KineticViewSpec.CURSOR_TAIL_SHARE, "KV:14104")
        pin(420f, KineticViewSpec.CURSOR_TAIL_MS, "KV:14104")
        assertEquals(300L, KineticViewSpec.CURSOR_MIN_BLOCK_MS, "KV:14103 block span >= 300 ms")
        pin(7f, KineticMetrics.CURSOR_MIN_WIDTH_DP, "KV:14096 cursor starts 7 dp wide")
    }

    @Test
    fun edgeFade() {
        pin(34f, KineticViewSpec.FADE_TOP_START_DP, "\$5:157 status top + 34")
        pin(64f, KineticViewSpec.FADE_TOP_FULL_DP, "\$5:157 top clearance + 64")
        pin(68f, KineticViewSpec.FADE_BOTTOM_FULL_DP, "\$5:157 bottom clearance + 68")
        pin(36f, KineticViewSpec.FADE_BOTTOM_END_DP, "\$5:157 nav bottom + 36")
        // KV:14437-14441: stops clamped to [0, 0.3], [a + 0.02, 0.42], [0.12 + b, 0.9], [0.02 + c, 0.99].
        val stops = kineticEdgeFadeStops(1000f, 0f, 0f, 0f, 0f)
        pin(0f, stops[0], "KV:14438")
        pin(0.02f, stops[1], "KV:14439")
        assertEquals(0.9f, stops[2], 1e-6f, "KV:14440")
        assertEquals(0.99f, stops[3], 1e-6f, "KV:14441")
    }

    @Test
    fun instrumentalRow() {
        pin(52f, KineticViewSpec.INSTRUMENTAL_ROW_DP, "KV:9560 row 52 dp x swell")
        pin(380, KineticViewSpec.INSTRUMENTAL_SWELL_ACTIVE_MS, "KV:9558 PlayerEnterMs = 380 (ObsidianMotion.java:16)")
        pin(320, KineticViewSpec.INSTRUMENTAL_SWELL_IDLE_MS, "KV:9558")
        pin(0.01f, KineticViewSpec.INSTRUMENTAL_COLLAPSED, "KV:9562 zero-height spacer under 0.01")
        pin(88f, KineticViewSpec.INSTRUMENTAL_BOX_W_DP, "KV:9647 box 88 x 34")
        pin(34f, KineticViewSpec.INSTRUMENTAL_BOX_H_DP, "KV:9647")
        pin(18f, KineticViewSpec.INSTRUMENTAL_BOX_PAD_X_DP, "KV:9647 padding 18 / 8")
        pin(8f, KineticViewSpec.INSTRUMENTAL_BOX_PAD_Y_DP, "KV:9647")
        pin(14f, KineticViewSpec.INSTRUMENTAL_BOX_CORNER_DP, "KV:9647 clip 14")
        pin(0.78f, KineticViewSpec.INSTRUMENTAL_SCALE_FROM, "KV:9734 scale 0.78 + 0.22 * swell")
        pin(0.55f, KineticViewSpec.INSTRUMENTAL_IDLE_ALPHA, "KV:9737 alpha swell, 0.55 * swell unless active")
        pin(5, KineticViewSpec.INSTRUMENTAL_BARS, "KV:14506 five bars")
        pin(8f, KineticViewSpec.INSTRUMENTAL_BAR_GAP_DP, "KV:14505 gap 8 dp")
        pin(4f, KineticViewSpec.INSTRUMENTAL_BAR_MIN_WIDTH_DP, "KV:14508 bar width >= 4 dp")
        pin(3f, KineticViewSpec.INSTRUMENTAL_BAR_CORNER_DP, "KV:14525 bar corner 3 dp")
        assertEquals(1600L, KineticViewSpec.INSTRUMENTAL_PERIOD_MS, "KV:14515")
        pin(0.72f, KineticViewSpec.INSTRUMENTAL_PHASE_STEP, "KV:14520")
        pin(0.32f, KineticViewSpec.INSTRUMENTAL_BASE, "KV:14520")
        pin(0.42f, KineticViewSpec.INSTRUMENTAL_WAVE, "KV:14520")
        pin(0.26f, KineticViewSpec.INSTRUMENTAL_FILL, "KV:14520")
        pin(0.26f, KineticViewSpec.INSTRUMENTAL_MIN, "KV:14520")
        pin(0.28f, KineticViewSpec.INSTRUMENTAL_ALPHA_BASE, "KV:14522")
        pin(0.72f, KineticViewSpec.INSTRUMENTAL_ALPHA_FILL, "KV:14522")
    }

    @Test
    fun discAndBackdrop() {
        pin(12f, KineticViewSpec.DISC_DEGREES_PER_SECOND, "notes 1.5 (piece2-notes/obsidian-kinetic-timeline.md)")
        pin(0.1f, KineticViewSpec.DISC_MAX_STEP_S, "notes 1.5")
        pin(1.04f, KineticViewSpec.DISC_ART_SCALE, "KV:8011 art scale 1.04 with the rotation")
        pin(8f, KineticViewSpec.DISC_BLUR_DP, "KV:6795 art blur 8 dp (SDK >= 31)")
        pin(0.4f, KineticViewSpec.DISC_TINT_INNER, "KV:6940")
        pin(0.28f, KineticViewSpec.DISC_TINT_MIDDLE, "KV:6941")
        pin(0.14f, KineticViewSpec.DISC_SHADE_OUTER, "KV:6942")
        pin(1.24f, KineticViewSpec.HALO_SIZE_FACTOR, "KV:4752 halo box 1.24 x the disc")
        pin(0.28f, KineticViewSpec.HALO_ACCENT_ALPHA, "KV:6673")
        pin(0.16f, KineticViewSpec.HALO_GLOW_ALPHA, "KV:6673")
        pin(0.5f, KineticViewSpec.WASH_TINT_ALPHA, "KV:482")
        pin(0.14f, KineticViewSpec.WASH_ACCENT_ALPHA, "KV:482")
        pin(0.52f, KineticViewSpec.WASH_RADIUS, "KV:482")
        pin(720, KineticViewSpec.MORPH_MS, "\$2\$1:57 track morph 720 ms")
        pin(0.48f, KineticViewSpec.MORPH_OUT_END, "KV:4867")
        pin(0.35f, KineticViewSpec.MORPH_OUT_FADE_FROM, "KV:4868")
        pin(0.34f, KineticViewSpec.MORPH_IN_FROM, "KV:4871")
        pin(0.28f, KineticViewSpec.MORPH_IN_FADE, "KV:4878")
    }

    @Test
    fun finalScrollCorrection() {
        pin(180, KineticScroll.SETTLE_MS, "\$4\$1:96 animateScrollBy(..., tween(180, KINETIC_SCROLL_EASING))")
        pin(16f, KineticScroll.SETTLE_MIN_DELTA_PX, "\$4\$1:205 re-measured after the lead tween, corrected when |delta| > 16 px")
        pin(260, KineticScroll.CORRECTION_MS, "\$4\$1:241 the correction after a jump")
    }
}

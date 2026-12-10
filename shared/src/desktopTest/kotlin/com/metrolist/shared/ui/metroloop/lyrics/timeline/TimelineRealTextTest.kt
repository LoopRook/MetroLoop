package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsTypeRules
import com.metrolist.shared.ui.metroloop.lyrics.timelineWordStyle
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * T33 review M2: the sung word's room checked against the shipped Inter layouts (Regular and ExtraBold, the word style at
 * phone size) and against what the canvas really draws: the song is stepped frame by frame and drawn into a bitmap by
 * [drawTimelineWords], and every word's ink must lie inside the box the placer gave it.
 */
class TimelineRealTextTest {
    // The desktop text and drawing backend, which a window normally installs.
    @OptIn(InternalComposeUiApi::class)
    private companion object {
        init {
            registerSkikoComposeImplementation()
        }
    }

    private val density = 2.625f
    private val stageW = 390.0
    private val stageH = 560.0
    private val anchor = timelineAnchorYDp(560f, 0f, 0f).toDouble()
    private val metrics = PhoneMetrics

    private val inter: FontFamily by lazy {
        val dir = File("src/commonMain/composeResources/font")
        FontFamily(
            Font("timeline-test-inter-400", File(dir, "inter_regular.ttf").readBytes(), FontWeight.Normal),
            Font("timeline-test-inter-800", File(dir, "inter_extrabold.ttf").readBytes(), FontWeight.ExtraBold),
        )
    }

    private fun textCache(): TimelineTextCache {
        val measurer = TextMeasurer(createFontFamilyResolver(), Density(density), LayoutDirection.Ltr, 0)
        return TimelineTextCache(
            measurer,
            timelineWordStyle(inter, metrics.primaryTextSp, metrics.primaryLineHeightSp),
            timelineWordStyle(FontFamily.SansSerif, metrics.primaryTextSp, metrics.primaryLineHeightSp),
        )
    }

    /** A word-synced phrase of [text] whose words share [start]..[end] evenly. */
    private fun line(
        index: Int,
        start: Long,
        end: Long,
        text: String,
    ): TimelinePhrase {
        val tokens = text.split(' ')
        val step = (end - start) / tokens.size
        val words = tokens.mapIndexed { k, t -> tword(t, start + step * k, if (k == tokens.size - 1) end else start + step * (k + 1), k) }
        return TimelinePhrase(index, start, end, text, words, TimelinePhraseKind.LYRIC, LineTiming.WORD, false, false, index)
    }

    /** Long words, capitals, short and fast words, and one word too wide for the stage (drawn at its fit scale). */
    private fun song(): TimelinePlan =
        planOf(
            line(0, 1_000, 4_000, "Everything you wanted is unbelievable tonight"),
            line(1, 4_100, 6_000, "I remember a midnight heartbreak"),
            line(2, 6_000, 9_000, "Ooh-ooh sweetheart illuminate tomorrow"),
            line(3, 9_000, 11_000, "MOMENTUM WWW ILLUSION minimum"),
            line(4, 11_000, 11_600, "a I a I a I a I"),
            line(5, 11_600, 14_000, "Supercalifragilisticexpialidocious forever"),
            line(6, 14_000, 17_000, "together breathing déjà Łódź"),
        )

    private class Bound(
        val plan: TimelinePlan,
        val world: TimelineWorld,
        val stage: TimelineStage,
        val text: TimelineTextCache,
        val faces: Array<LyricsFace>,
    )

    /** Laid out and bound as the view does: Normal widths first, the ExtraBold ones by the same pass the view runs. */
    private fun bound(): Bound {
        val plan = song()
        val text = textCache()
        val faces = Array(plan.size) { LyricsTypeRules.faceFor(plan.phrases[it].text) }
        val widths = plan.phrases.mapIndexed { i, p -> p.words.map { text.widthDp(faces[i], it.text, density) } }
        val world = TimelineWorldLayout.build(plan, widths, metrics, stageW)
        val stage = TimelineStage()
        stage.bind(plan, world, stageW, stageH, anchor, 0L)
        assertTrue(text.measureTimelineBoldWidths(stage, faces, density))
        return Bound(plan, world, stage, text, faces)
    }

    @Test
    fun theShippedInterExtraBoldRatios() {
        val text = textCache()
        val words =
            listOf(
                "I",
                "a",
                "my",
                "you",
                "love",
                "Mmm",
                "WWW",
                "won't",
                "little",
                "minimum",
                "midnight",
                "together",
                "remember",
                "Everything",
                "heartbreak",
                "illuminate",
                "MOMENTUM",
                "unbelievable",
                "Supercalifragilisticexpialidocious",
            )
        val report = StringBuilder("Inter ExtraBold / Regular at ${metrics.primaryTextSp} sp, density $density:\n")
        var most = 0.0
        var least = 9.0
        for (w in words) {
            val normal = text.widthDp(LyricsFace.INTER, w, density).toDouble()
            val bold = text.boldWidthDp(LyricsFace.INTER, w, density).toDouble()
            val ratio = bold / normal
            most = maxOf(most, ratio)
            least = minOf(least, ratio)
            report.append("  %-36s %7.1f dp  %7.1f dp  x%.3f  +%.1f dp\n".format(w, normal, bold, ratio, bold - normal))
        }
        report.append("  ratio %.3f to %.3f".format(least, most))
        println(report)
        // The synthetic placement test covers 6% to 22%; the shipped fonts must stay inside what it proves.
        assertTrue(least >= 1.0 && most <= 1.22, report.toString())
    }

    @Test
    fun thePlacerWorksFromTheRealLayoutsAtTheDrawnScale() {
        val b = bound()
        val placer = TimelineWordPlacer()
        var nanos = 1_000_000_000L
        var t = 0.0
        var checked = 0
        while (t < 17_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            b.stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            assertTrue(b.text.measureTimelineBoldWidths(b.stage, b.faces, density))
            for (i in b.stage.visibleFirst..b.stage.visibleLast) {
                if (!placer.place(b.stage, i)) continue
                val node = b.world.nodes[i]
                for (k in 0 until placer.count) {
                    val word =
                        b.plan.phrases[i]
                            .words[k]
                            .text
                    val slot = node.slots[k]
                    val face = b.faces[i]
                    val layout = if (k == placer.current) b.text.boldLayout(face, word) else b.text.layout(face, word)
                    // What the canvas draws: the layout scaled by the placer's scale times the slot's fit scale.
                    val drawnHalf = layout.size.width / density * placer.scale[k] * slot.scale / 2.0
                    assertEquals(drawnHalf, placer.halfWidth[k], 1e-3, "phrase $i word $k at $t ms")
                    val bold =
                        b.text
                            .boldLayout(face, word)
                            .size.width / density * slot.scale
                    assertEquals(bold, placer.boldWidth[k], 1e-3, "phrase $i word $k bold width")
                    checked++
                }
            }
        }
        assertTrue(checked > 1_000)
    }

    @Test
    fun theDrawnWordsStayInTheirBoxesAndNeverTouch() {
        val b = bound()
        val w = (stageW * density).toInt()
        val h = (stageH * density).toInt()
        val bitmap = ImageBitmap(w, h)
        val pixels = IntArray(w * h)
        val canvas = Canvas(bitmap)
        val scope = CanvasDrawScope()
        val palette = TimelinePaletteBlend(TimelinePaletteResolver.Default)
        val drawPlacer = TimelineWordPlacer()
        val placer = TimelineWordPlacer()
        val minGapPx = TimelineWordPlacer.minGap(metrics.wordSpacingDp.toDouble()) * density
        var nanos = 1_000_000_000L
        var t = 0.0
        var frame = 0
        var pushedFrames = 0
        var wordsChecked = 0
        while (t < 17_000.0) {
            nanos += 16_666_667L
            t += 16.666667
            b.stage.step(nanos, t.toLong(), playing = true, speed = 1f)
            b.text.measureTimelineBoldWidths(b.stage, b.faces, density)
            if (frame++ % 4 != 0) continue
            scope.draw(Density(density), LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
                drawRect(Color.Black, blendMode = BlendMode.Clear)
                drawTimelineWords(b.stage, b.text, b.faces, palette, drawPlacer)
            }
            bitmap.readPixels(pixels)
            for (i in b.stage.visibleFirst..b.stage.visibleLast) {
                if (!placer.place(b.stage, i)) continue
                val node = b.world.nodes[i]
                val top = (b.stage.screenYDp(node.y) + metrics.railOffsetDp) * density
                val y0 = floor(top - 3 * density).toInt().coerceIn(0, h)
                val y1 = ceil(top + (metrics.primaryLineHeightSp + TimelineViewSpec.ENTRY_DROP_DP + 2) * density).toInt().coerceIn(0, h)
                if (y1 - y0 < (metrics.primaryLineHeightSp * density).toInt()) continue
                // The boxes the placer gave the words that are drawn solidly enough to see, on screen in px.
                val lefts = ArrayList<Double>()
                val rights = ArrayList<Double>()
                for (k in 0 until placer.count) {
                    if (placer.appear[k] < 0.9f || b.stage.phraseAlpha(i) < 0.9f) continue
                    val c = b.stage.screenXDp(placer.centerX[k]) * density
                    val half = placer.halfWidth[k] * density
                    lefts += c - half
                    rights += c + half
                }
                if ((0 until placer.count).any { abs(placer.centerX[it] - node.slots[it].centerX) > 2.0 }) pushedFrames++
                // Ink columns of this phrase's row (alpha at least one half: the glyphs, not the glow's soft edge).
                var x = 0
                while (x < w) {
                    if (!inkAt(pixels, w, x, y0, y1)) {
                        x++
                        continue
                    }
                    val start = x
                    while (x < w && inkAt(pixels, w, x, y0, y1)) x++
                    val end = x - 1
                    if (start == 0 || end == w - 1) continue // cut by the stage edge
                    // Every run of ink belongs to one placed box; a box may hold several runs (gaps inside a word).
                    val owner = lefts.indices.firstOrNull { start >= lefts[it] - 2.0 && end <= rights[it] + 2.0 }
                    if (owner == null) {
                        // Ink of a word still coming in (below the 0.9 reveal) lies near its own slot; it must not sit in another's box.
                        val intruded = lefts.indices.firstOrNull { end >= lefts[it] - 1.0 && start <= rights[it] + 1.0 }
                        assertTrue(intruded == null, "ink $start..$end px of phrase $i runs into word box $intruded at $t ms")
                    } else {
                        wordsChecked++
                    }
                }
                for (k in 0 until lefts.size - 1) {
                    val (a, c) = if (node.direction > 0) rights[k] to lefts[k + 1] else rights[k + 1] to lefts[k]
                    assertTrue(c - a >= minGapPx - 0.01, "words $k and ${k + 1} of phrase $i are ${c - a} px apart at $t ms")
                }
            }
        }
        assertTrue(pushedFrames > 20, "a grown word pushed its neighbours on $pushedFrames checked phrases")
        assertTrue(wordsChecked > 500, "checked $wordsChecked runs of ink")
    }

    private fun inkAt(
        pixels: IntArray,
        w: Int,
        x: Int,
        y0: Int,
        y1: Int,
    ): Boolean {
        for (y in y0 until y1) if ((pixels[y * w + x] ushr 24) >= 128) return true
        return false
    }
}

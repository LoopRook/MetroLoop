/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25): one lyric line. Alpha, blur and scale follow the distance from the lit line; a word-synced line is drawn
 * by Metrolist's own word animation (the user's chosen wipe), a line-only line is lit whole with a soft glow. Style design after
 * Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.words.LyricsAnimationStyle
import com.metrolist.shared.ui.components.lyrics.words.WordLevelLyrics
import com.metrolist.shared.ui.metroloop.lyrics.core.FluidFalloff
import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine

/** The words a word-synced line is drawn with: real, timed, main-voice words only. Empty means the line is lit whole. */
internal fun fluidMainWords(entry: LyricsEntry?): List<WordTimestamp> =
    entry
        ?.words
        ?.filter { !it.isBackground && !it.isLineTimed && it.endTime > it.startTime }
        .orEmpty()

private fun fluidTextStyle(
    sizeScale: Float,
    size: Float,
    lineHeight: Float,
    weight: FontWeight,
): TextStyle =
    TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = weight,
        fontSize = (size * sizeScale).sp,
        lineHeight = (lineHeight * sizeScale).sp,
        fontFeatureSettings = "liga 0",
        textDirection = TextDirection.Content,
    )

internal fun LineAlign.toTextAlign(): TextAlign =
    when (this) {
        LineAlign.START -> TextAlign.Start
        LineAlign.END -> TextAlign.End
        LineAlign.CENTER -> TextAlign.Center
    }

internal fun LineAlign.toHorizontal(): Alignment.Horizontal =
    when (this) {
        LineAlign.START -> Alignment.Start
        LineAlign.END -> Alignment.End
        LineAlign.CENTER -> Alignment.CenterHorizontally
    }

internal fun LineAlign.pivotX(): Float =
    when (this) {
        LineAlign.START -> 0f
        LineAlign.END -> 1f
        LineAlign.CENTER -> 0.5f
    }

@Composable
internal fun FluidLineItem(
    line: StyledLine,
    entry: LyricsEntry?,
    isActive: Boolean,
    distance: Int,
    browsing: Boolean,
    blurEnabled: Boolean,
    platformBlur: Boolean,
    songHasEndLane: Boolean,
    lyricOffsetMs: Int,
    positionMs: () -> Long,
    isPlaying: Boolean,
    textColor: Color,
    textMeasurer: TextMeasurer,
    sizeScale: Float,
    seekEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val lineSpec = tween<Float>(LyricsMotionTokens.FLUID_LINE_MS, easing = LyricsMotionTokens.FluidEasing)
    val lineAlpha by animateFloatAsState(FluidFalloff.alpha(distance, synced = true, browsing = browsing), lineSpec, label = "fluidAlpha")
    val blurDp by animateFloatAsState(
        fluidBlurDp(distance, isActive, blurEnabled, browsing, platformBlur),
        lineSpec,
        label = "fluidBlur",
    )
    val lineScale by animateFloatAsState(FluidFalloff.scale(isActive, pressed), lineSpec, label = "fluidScale")

    val animationStyle = LyricsAnimationStyle.fromString(Settings.shared.lyricsAnimationStyle)
    val mainWords = remember(entry) { fluidMainWords(entry) }
    val wordWipe = line.timing == LineTiming.WORD && animationStyle != LyricsAnimationStyle.NONE && mainWords.isNotEmpty()

    // A word line keeps its unsung part dim while it is lit, and the wipe brightens it. Any other line is lit whole.
    val baseAlpha by animateFloatAsState(
        if (wordWipe && isActive) FluidSpec.DIM_BASE_ALPHA else 1f,
        lineSpec,
        label = "fluidBaseAlpha",
    )
    val glow by animateFloatAsState(
        if (isActive && !wordWipe) LyricsMotionTokens.FLUID_GLOW_ALPHA else 0f,
        tween(LyricsMotionTokens.FLUID_GLOW_MS),
        label = "fluidGlow",
    )

    val mainStyle =
        remember(sizeScale) { fluidTextStyle(sizeScale, FluidSpec.TEXT_SIZE_SP, FluidSpec.LINE_HEIGHT_SP, FontWeight.ExtraBold) }
    val secondaryStyle =
        remember(sizeScale) {
            fluidTextStyle(sizeScale, FluidSpec.SECONDARY_SIZE_SP, FluidSpec.SECONDARY_LINE_HEIGHT_SP, FontWeight.SemiBold)
        }
    val backingStyle =
        remember(sizeScale) {
            fluidTextStyle(sizeScale, FluidSpec.BACKING_SIZE_SP, FluidSpec.BACKING_LINE_HEIGHT_SP, FontWeight.ExtraBold)
        }

    val showTranslations = Settings.shared.lyricsShowTranslations
    val showRomanized = Settings.shared.isLyricsRomanizationActive
    val romanized = line.romanized?.takeIf { showRomanized && !it.equals(line.text, ignoreCase = true) }
    val translation =
        line.translation?.replace(' ', ' ')?.trim()?.takeIf {
            showTranslations && it.isNotBlank() && !it.equals(line.text, ignoreCase = true) && !it.equals(romanized, ignoreCase = true)
        }

    val lane = fluidLanePadding(line.align, songHasEndLane)
    val textAlign = line.align.toTextAlign()
    val density = LocalDensity.current
    val glowPx = with(density) { LyricsMotionTokens.FLUID_GLOW_RADIUS_DP.dp.toPx() }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    start = (FluidSpec.GLOW_ROOM_DP + lane.startDp).dp,
                    end = lane.endDp.dp,
                    bottom = FluidSpec.ITEM_GAP_DP.dp,
                ).graphicsLayer {
                    alpha = lineAlpha
                    scaleX = lineScale
                    scaleY = lineScale
                    transformOrigin = TransformOrigin(line.align.pivotX(), 0.5f)
                    val radius = blurDp.dp.toPx()
                    renderEffect = if (radius > 0.01f) BlurEffect(radius, radius, TileMode.Decal) else null
                }.then(
                    if (seekEnabled) {
                        Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ),
        horizontalAlignment = line.align.toHorizontal(),
    ) {
        if (wordWipe && entry != null) {
            WordLevelLyrics(
                mainText = entry.text,
                words = mainWords,
                isActiveLine = isActive,
                positionProvider = { positionMs() + lyricOffsetMs },
                adjustedEndTimeMs = line.endMs + lyricOffsetMs,
                lyricStyle = mainStyle,
                lineColor = { textColor.copy(alpha = textColor.alpha * baseAlpha) },
                expressiveAccent = textColor,
                isBackground = false,
                focusedAlpha = { FluidSpec.DIM_BASE_ALPHA },
                alignment = textAlign,
                textMeasurer = textMeasurer,
                isPlaying = isPlaying,
                animationStyle = animationStyle,
                romanizedWords = null,
                romanizedText = null,
                showSyllableRomanization = false,
                prewarmMasks = distance <= 1,
            )
        } else {
            val shadow =
                if (glow >
                    0.001f
                ) {
                    Shadow(color = textColor.copy(alpha = textColor.alpha * glow), offset = Offset.Zero, blurRadius = glowPx)
                } else {
                    null
                }
            Text(
                text = line.text,
                style = mainStyle.copy(color = textColor, shadow = shadow),
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        romanized?.let { SecondaryText(it, secondaryStyle, textColor, textAlign) }
        translation?.let { SecondaryText(it, secondaryStyle, textColor, textAlign) }
        line.backing?.let { backing ->
            FluidBackingVocals(
                backing = backing,
                positionMs = positionMs,
                style = backingStyle,
                color = textColor,
                textAlign = textAlign,
                horizontalAlignment = line.align.toHorizontal(),
                pivotX = line.align.pivotX(),
            )
        }
    }
}

@Composable
private fun SecondaryText(
    text: String,
    style: TextStyle,
    color: Color,
    textAlign: TextAlign,
) {
    Text(
        text = text,
        style = style.copy(color = color.copy(alpha = color.alpha * FluidSpec.SECONDARY_ALPHA)),
        textAlign = textAlign,
        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
    )
}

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
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.graphics.RenderEffect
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
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.words.LyricsAnimationStyle
import com.metrolist.shared.ui.components.lyrics.words.WordLevelLyrics
import com.metrolist.shared.ui.metroloop.lyrics.core.FluidFalloff
import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import kotlin.math.roundToInt

/** Caches the blur effect of a row, so a blur that holds still does not allocate a new effect on every draw. */
internal class FluidBlurCache {
    private var radiusPx = -1f
    private var effect: RenderEffect? = null

    fun effectFor(radius: Float): RenderEffect? {
        if (radius <= 0.01f) return null
        // Quantised to a quarter pixel: a blur that is easing in or out reuses an effect for a few frames.
        val quantised = (radius * 4f).roundToInt() / 4f
        if (quantised != radiusPx) {
            radiusPx = quantised
            effect = BlurEffect(quantised, quantised, TileMode.Decal)
        }
        return effect
    }
}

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
    onLongClick: ((String) -> Unit)?,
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
    val romanizationOn = Settings.shared.isLyricsRomanizationActive
    val romanizeAsMain = Settings.shared.lyricsRomanizeAsMain
    val showOriginal = Settings.shared.lyricsShowOriginalLyrics
    val showTranslations = Settings.shared.lyricsShowTranslations
    val texts =
        remember(entry, line, romanizationOn, romanizeAsMain, showOriginal, showTranslations) {
            fluidLineTexts(entry, line, romanizationOn, romanizeAsMain, showOriginal, showTranslations)
        }
    val wordWipe =
        line.timing == LineTiming.WORD &&
            animationStyle != LyricsAnimationStyle.NONE &&
            texts.mainWords.any { it.endTime > it.startTime }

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

    val room = fluidEdgeRoom(line.align)
    val lane = fluidLanePadding(line.align, songHasEndLane)
    val textAlign = line.align.toTextAlign()
    val density = LocalDensity.current
    val glowPx = with(density) { LyricsMotionTokens.FLUID_GLOW_RADIUS_DP.dp.toPx() }
    val blurCache = remember { FluidBlurCache() }
    val shareText = remember(line, texts) { fluidShareText(line, texts) }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(
                    start = (room.startDp + lane.startDp).dp,
                    end = (room.endDp + lane.endDp).dp,
                    bottom = FluidSpec.ITEM_GAP_DP.dp,
                ).graphicsLayer {
                    alpha = lineAlpha
                    scaleX = lineScale
                    scaleY = lineScale
                    transformOrigin = TransformOrigin(line.align.pivotX(), 0.5f)
                    renderEffect = blurCache.effectFor(blurDp.dp.toPx())
                }.then(
                    if (seekEnabled || onLongClick != null) {
                        Modifier.combinedClickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Button,
                            onClick = { if (seekEnabled) onClick() },
                            onLongClick = onLongClick?.let { share -> { share(shareText) } },
                        )
                    } else {
                        Modifier
                    },
                ).padding(vertical = FluidSpec.GLOW_ROOM_DP.dp),
        horizontalAlignment = line.align.toHorizontal(),
    ) {
        if (wordWipe && entry != null) {
            WordLevelLyrics(
                mainText = texts.main,
                words = texts.mainWords,
                isActiveLine = isActive,
                positionProvider = { positionMs() + lyricOffsetMs },
                adjustedEndTimeMs = line.endMs + lyricOffsetMs,
                lyricStyle = mainStyle,
                lineColor = { textColor },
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
                text = texts.main,
                style = mainStyle.copy(color = textColor, shadow = shadow),
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        texts.secondary?.let { SecondaryText(it, secondaryStyle, textColor, textAlign) }
        texts.translation?.let { SecondaryText(it, secondaryStyle, textColor, textAlign) }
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

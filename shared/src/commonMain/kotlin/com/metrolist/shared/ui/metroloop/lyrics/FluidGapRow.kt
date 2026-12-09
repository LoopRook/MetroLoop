/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25): the instrumental gap row, three dots that fill in turn. It has no height until it is the lit row, then
 * swells open. Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded
 * parameters, no source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_lyrics_instrumental_break
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

@Composable
internal fun FluidGapRow(
    startMs: Long,
    endMs: Long,
    active: Boolean,
    positionMs: () -> Long,
    color: Color,
    seekEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val swell by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(if (active) FluidSpec.GAP_OPEN_MS else FluidSpec.GAP_CLOSE_MS, easing = LyricsMotionTokens.FluidEasing),
        label = "fluidGapSwell",
    )
    val description = stringResource(Res.string.metroloop_lyrics_instrumental_break)
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clipToBounds()
                .layout { measurable, constraints ->
                    // Zero height until lit, so a resting gap takes no room between two lines.
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, (placeable.height * swell).roundToInt()) { placeable.place(0, 0) }
                }.graphicsLayer {
                    alpha = swell
                    val s = FluidSpec.GAP_REST_SCALE + (1f - FluidSpec.GAP_REST_SCALE) * swell
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0f, 0.5f)
                }.semantics { contentDescription = description }
                .then(
                    if (seekEnabled) {
                        Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                    } else {
                        Modifier
                    },
                ).height(FluidSpec.GAP_ROW_HEIGHT_DP.dp)
                .padding(start = FluidSpec.GLOW_ROOM_DP.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val dot = FluidSpec.GAP_DOT_DP.dp
        val spacing = FluidSpec.GAP_DOT_SPACING_DP.dp
        Canvas(Modifier.width(dot * 3 + spacing * 2).height(dot)) {
            // Read in the draw phase: the dots fill without recomposing.
            val fill = fluidGapFill(startMs, endMs, positionMs())
            val radius = dot.toPx() / 2f
            for (i in 0 until 3) {
                val x = radius + i * (dot.toPx() + spacing.toPx())
                drawCircle(color = color.copy(alpha = color.alpha * fluidGapDotAlpha(fill, i)), radius = radius, center = Offset(x, radius))
            }
        }
    }
}

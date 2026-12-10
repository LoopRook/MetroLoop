/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25): the backing-vocal line, a smaller second voice that opens under its line shortly before it is sung and
 * closes after. Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded
 * parameters, no source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import kotlin.math.roundToInt

@Composable
internal fun FluidBackingVocals(
    backing: StyledLine,
    positionMs: () -> Long,
    style: TextStyle,
    color: Color,
    textAlign: TextAlign,
    horizontalAlignment: Alignment.Horizontal,
    pivotX: Float,
    modifier: Modifier = Modifier,
) {
    val open by remember(backing, positionMs) { derivedStateOf { fluidBackingOpen(backing, positionMs()) } }
    val progress by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = tween(if (open) FluidSpec.BACKING_OPEN_MS else FluidSpec.BACKING_CLOSE_MS, easing = LyricsMotionTokens.FluidEasing),
        label = "fluidBacking",
    )
    if (progress <= 0.001f && !open) return
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, (placeable.height * progress).roundToInt()) { placeable.place(0, 0) }
                }.graphicsLayer {
                    alpha = FluidSpec.BACKING_ALPHA * progress
                    val s = FluidSpec.BACKING_REST_SCALE + (1f - FluidSpec.BACKING_REST_SCALE) * progress
                    scaleX = s
                    scaleY = s
                    translationY = (1f - progress) * FluidSpec.BACKING_RISE_DP.dp.toPx()
                    transformOrigin = TransformOrigin(pivotX, 0.5f)
                },
        horizontalAlignment = horizontalAlignment,
    ) {
        Text(
            text = backing.text,
            style = style.copy(color = color),
            textAlign = textAlign,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

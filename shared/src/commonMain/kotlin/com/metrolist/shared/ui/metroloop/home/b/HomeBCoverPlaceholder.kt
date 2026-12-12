/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T55: placeholder for an artist cover with no picture or a failed load: a plain panel-coloured square with the
 * artist's initial letter or digit in soft ink, centred, and no shadow.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.compose.rememberConstraintsSizeResolver
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import com.metrolist.shared.ui.components.images.ImageLoadingPlaceholder
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily

private const val INITIAL_SIZE_FRACTION = 0.42f
private val LightPanelSoftInk = Color(0x99141517)
private val DarkPanelSoftInk = Color(0x9CF1F1EF)

/** The artist's first letter or digit for a cover with no picture, or empty when the name has none. */
fun artistCoverInitial(name: String): String {
    val ch = name.firstOrNull { it.isLetterOrDigit() } ?: return ""
    return ch.uppercase()
}

internal fun coverPlaceholderInk(look: HomeLook): Color = if (look.panel.luminance() > 0.5f) LightPanelSoftInk else DarkPanelSoftInk

/** Plain panel-coloured square with the artist's initial letter or digit in soft ink, centred, with no shadow. */
@Composable
internal fun HomeBMissingCover(
    name: String,
    look: HomeLook,
    shape: Shape,
    boxSize: Dp,
    modifier: Modifier = Modifier,
) {
    val initial = remember(name) { artistCoverInitial(name) }
    val fontSize = with(LocalDensity.current) { (boxSize * INITIAL_SIZE_FRACTION).toSp() }
    Box(modifier.background(look.panel, shape), contentAlignment = Alignment.Center) {
        if (initial.isNotEmpty()) {
            Text(
                text = initial,
                modifier = Modifier.clearAndSetSemantics { },
                color = coverPlaceholderInk(look),
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Medium,
                fontSize = fontSize,
                lineHeight = fontSize,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Loads an artist cover at its drawn size and notifies [onError] if the URL fails so the caller can drop its shadow
 * and switch to [HomeBMissingCover].
 */
@Composable
internal fun HomeBCoverImage(
    url: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    shape: Shape? = null,
    saturation: Float = 1f,
    onError: () -> Unit,
) {
    val context = LocalPlatformContext.current
    val sizeResolver = rememberConstraintsSizeResolver()
    val request =
        remember(url, context, sizeResolver) {
            ImageRequest
                .Builder(context)
                .data(url)
                .size(sizeResolver)
                .scale(Scale.FILL)
                .crossfade(true)
                .build()
        }
    val painter = rememberAsyncImagePainter(model = request, contentScale = ContentScale.Crop)
    val state by painter.state.collectAsState()
    LaunchedEffect(state) {
        if (state is AsyncImagePainter.State.Error) onError()
    }
    val saturationFilter =
        remember(saturation) {
            if (saturation == 1f) {
                null
            } else {
                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) })
            }
        }
    Box(
        modifier = (if (shape != null) modifier.clip(shape) else modifier).then(sizeResolver),
    ) {
        if (state !is AsyncImagePainter.State.Success) {
            ImageLoadingPlaceholder(
                modifier = Modifier.fillMaxSize(),
                animated = state !is AsyncImagePainter.State.Error,
            )
        }
        Image(
            painter = painter,
            contentDescription = contentDescription,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            colorFilter = saturationFilter,
        )
    }
}

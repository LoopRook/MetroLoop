/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): style resolver.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import com.metrolist.shared.settings.ObsidianPlayerLayout
import com.metrolist.shared.settings.ObsidianToggle
import com.metrolist.shared.settings.ProgressBarStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongTransitionStyle
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.ui.utils.supportsNativeBlur

/**
 * The stored option values. They are always explicit: the old master switch and Auto were converted when the settings
 * were first read (MetroLoopStyle.kt). A stray AUTO that nothing migrated counts as the Metrolist value.
 */
@Immutable
data class ObsidianPrefs(
    val layout: ObsidianPlayerLayout = ObsidianPlayerLayout.METROLIST,
    val transition: SongTransitionStyle = SongTransitionStyle.METROLIST,
    val progress: ProgressBarStyle = ProgressBarStyle.METROLIST,
    val morph: ObsidianToggle = ObsidianToggle.OFF,
    val squish: ObsidianToggle = ObsidianToggle.OFF,
    val blurIn: ObsidianToggle = ObsidianToggle.OFF,
    val liveBackground: ObsidianToggle = ObsidianToggle.OFF,
    val immersiveArtwork: ObsidianToggle = ObsidianToggle.OFF,
)

/** Device capabilities that change what can be shown. */
@Immutable
data class ObsidianCaps(
    val nativeBlur: Boolean = true,
)

/** Effective song-change transition. NONE is an instant swap (motion disabled). */
enum class SongTransitionKind { METROLIST, CLASSIC, SKETCH_WAVE, NONE }

@Immutable
data class ObsidianStyle(
    val obsidianLayout: Boolean,
    val transition: SongTransitionKind,
    val progress: ProgressBarStyle,
    val morph: Boolean,
    val pressSquish: Boolean,
    val textBlurIn: Boolean,
    // True only when text blur-in is on and the device supports native blur.
    val nativeBlur: Boolean,
    val liveBackground: Boolean,
    val immersiveArtwork: Boolean,
) {
    companion object {
        val Metrolist =
            ObsidianStyle(
                obsidianLayout = false,
                transition = SongTransitionKind.METROLIST,
                progress = ProgressBarStyle.METROLIST,
                morph = false,
                pressSquish = false,
                textBlurIn = false,
                nativeBlur = false,
                liveBackground = false,
                immersiveArtwork = false,
            )
    }
}

private fun ObsidianToggle.isOn(): Boolean = this == ObsidianToggle.ON

/**
 * Reads the explicit values. With motion disabled every transition becomes an instant swap (NONE) and morph, squish and
 * blur-in are off; the layout, the progress bar style and the layout/state flags are unchanged.
 */
fun resolveObsidianStyle(
    prefs: ObsidianPrefs,
    motionEnabled: Boolean,
    caps: ObsidianCaps,
): ObsidianStyle {
    val transition =
        when (prefs.transition) {
            SongTransitionStyle.AUTO, SongTransitionStyle.METROLIST -> SongTransitionKind.METROLIST
            SongTransitionStyle.CLASSIC -> SongTransitionKind.CLASSIC
            SongTransitionStyle.SKETCH_WAVE -> SongTransitionKind.SKETCH_WAVE
        }
    val progress = if (prefs.progress == ProgressBarStyle.AUTO) ProgressBarStyle.METROLIST else prefs.progress
    val textBlurIn = motionEnabled && prefs.blurIn.isOn()
    return ObsidianStyle(
        obsidianLayout = prefs.layout == ObsidianPlayerLayout.OBSIDIAN,
        transition = if (motionEnabled) transition else SongTransitionKind.NONE,
        progress = progress,
        morph = motionEnabled && prefs.morph.isOn(),
        pressSquish = motionEnabled && prefs.squish.isOn(),
        textBlurIn = textBlurIn,
        nativeBlur = textBlurIn && caps.nativeBlur,
        // Layout/state flags are not motion effects: they stay as chosen with motion off.
        liveBackground = prefs.liveBackground.isOn(),
        immersiveArtwork = prefs.immersiveArtwork.isOn(),
    )
}

val LocalObsidianStyle = compositionLocalOf { ObsidianStyle.Metrolist }

@Composable
fun rememberObsidianStyle(): ObsidianStyle {
    val settings = Settings.shared
    val scaleFactor = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val reduced = rememberReducedMotion()
    val nativeBlur = remember { supportsNativeBlur() }
    return resolveObsidianStyle(
        prefs =
            ObsidianPrefs(
                layout = settings.metroLoopPlayerLayout,
                transition = settings.metroLoopSongTransition,
                progress = settings.metroLoopProgressBar,
                morph = settings.metroLoopPlayerMorph,
                squish = settings.metroLoopPressSquish,
                blurIn = settings.metroLoopTextBlurIn,
                liveBackground = settings.metroLoopLiveBackground,
                immersiveArtwork = settings.metroLoopImmersiveArtwork,
            ),
        motionEnabled = scaleFactor > 0f && !reduced,
        caps = ObsidianCaps(nativeBlur = nativeBlur),
    )
}

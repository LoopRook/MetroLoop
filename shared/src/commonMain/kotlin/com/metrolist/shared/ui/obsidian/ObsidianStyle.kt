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

/** Raw preference values, as stored. */
@Immutable
data class ObsidianPrefs(
    val master: Boolean = false,
    val layout: ObsidianPlayerLayout = ObsidianPlayerLayout.AUTO,
    val transition: SongTransitionStyle = SongTransitionStyle.AUTO,
    val progress: ProgressBarStyle = ProgressBarStyle.AUTO,
    val morph: ObsidianToggle = ObsidianToggle.AUTO,
    val squish: ObsidianToggle = ObsidianToggle.AUTO,
    val blurIn: ObsidianToggle = ObsidianToggle.AUTO,
    val liveBackground: ObsidianToggle = ObsidianToggle.AUTO,
    val immersiveArtwork: ObsidianToggle = ObsidianToggle.AUTO,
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

private fun ObsidianToggle.resolve(master: Boolean): Boolean =
    when (this) {
        ObsidianToggle.AUTO -> master
        ObsidianToggle.ON -> true
        ObsidianToggle.OFF -> false
    }

/**
 * AUTO takes the Obsidian value when the master is on and the Metrolist value otherwise.
 * With motion disabled every transition becomes an instant swap (NONE) and morph, squish and blur-in
 * are off; the layout and the progress bar style are unchanged.
 */
fun resolveObsidianStyle(
    prefs: ObsidianPrefs,
    motionEnabled: Boolean,
    caps: ObsidianCaps,
): ObsidianStyle {
    val master = prefs.master
    val layout =
        when (prefs.layout) {
            ObsidianPlayerLayout.AUTO -> master
            ObsidianPlayerLayout.OBSIDIAN -> true
            ObsidianPlayerLayout.METROLIST -> false
        }
    val transition =
        when (prefs.transition) {
            SongTransitionStyle.AUTO -> if (master) SongTransitionKind.SKETCH_WAVE else SongTransitionKind.METROLIST
            SongTransitionStyle.METROLIST -> SongTransitionKind.METROLIST
            SongTransitionStyle.CLASSIC -> SongTransitionKind.CLASSIC
            SongTransitionStyle.SKETCH_WAVE -> SongTransitionKind.SKETCH_WAVE
        }
    // MetroLoop: AUTO now resolves to the linear bar (Obsidian's own default); pending owner confirmation, spec Q8.
    val progress =
        when (prefs.progress) {
            ProgressBarStyle.AUTO -> if (master) ProgressBarStyle.OBSIDIAN_LINEAR else ProgressBarStyle.METROLIST
            ProgressBarStyle.METROLIST -> ProgressBarStyle.METROLIST
            ProgressBarStyle.OBSIDIAN_SQUIGGLY -> ProgressBarStyle.OBSIDIAN_SQUIGGLY
            ProgressBarStyle.OBSIDIAN_LINEAR -> ProgressBarStyle.OBSIDIAN_LINEAR
        }
    val textBlurIn = motionEnabled && prefs.blurIn.resolve(master)
    return ObsidianStyle(
        obsidianLayout = layout,
        transition = if (motionEnabled) transition else SongTransitionKind.NONE,
        progress = progress,
        morph = motionEnabled && prefs.morph.resolve(master),
        pressSquish = motionEnabled && prefs.squish.resolve(master),
        textBlurIn = textBlurIn,
        nativeBlur = textBlurIn && caps.nativeBlur,
        // Layout/state flags are not motion effects: they keep following the master with motion off.
        liveBackground = prefs.liveBackground.resolve(master),
        immersiveArtwork = prefs.immersiveArtwork.resolve(master),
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
                master = settings.metroLoopObsidianMaster,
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

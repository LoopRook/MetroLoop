/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * The MetroLoop style options as one explicit value set: presets, Custom detection, the one-time migration of the
 * old Auto values, the list of Metrolist rows the options override, and the "Between songs" mapping.
 * Pure logic, no UI. Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented.
 */

package com.metrolist.shared.settings

import com.metrolist.shared.constants.MetroLoopImmersiveArtworkKey
import com.metrolist.shared.constants.MetroLoopLiveBackgroundKey
import com.metrolist.shared.constants.MetroLoopPlayerLayoutKey
import com.metrolist.shared.constants.MetroLoopPlayerMorphKey
import com.metrolist.shared.constants.MetroLoopPressSquishKey
import com.metrolist.shared.constants.MetroLoopProgressBarKey
import com.metrolist.shared.constants.MetroLoopSongTransitionKey
import com.metrolist.shared.constants.MetroLoopTextBlurInKey

/** Every style option with one explicit value; there is no Auto. */
data class MetroLoopStyleOptions(
    val layout: MetroLoopPlayerLayout,
    val immersiveArtwork: Boolean,
    val liveBackground: Boolean,
    val transition: SongTransitionStyle,
    val morph: Boolean,
    val pressSquish: Boolean,
    val textBlurIn: Boolean,
    val progress: ProgressBarStyle,
) {
    /** The ordinals as stored, keyed by preference key. */
    internal fun toStoredOrdinals(): Map<String, Int> =
        mapOf(
            MetroLoopPlayerLayoutKey to layout.ordinal,
            MetroLoopImmersiveArtworkKey to immersiveArtwork.toToggle().ordinal,
            MetroLoopLiveBackgroundKey to liveBackground.toToggle().ordinal,
            MetroLoopSongTransitionKey to transition.ordinal,
            MetroLoopPlayerMorphKey to morph.toToggle().ordinal,
            MetroLoopPressSquishKey to pressSquish.toToggle().ordinal,
            MetroLoopTextBlurInKey to textBlurIn.toToggle().ordinal,
            MetroLoopProgressBarKey to progress.ordinal,
        )
}

private fun Boolean.toToggle() = if (this) MetroLoopToggle.ON else MetroLoopToggle.OFF

enum class PlayerStylePreset { METROLIST, METROLOOP, CUSTOM }

object MetroLoopPresets {
    /** Everything Metrolist's own: no MetroLoop layout, motion or progress bar. */
    val Metrolist =
        MetroLoopStyleOptions(
            layout = MetroLoopPlayerLayout.METROLIST,
            immersiveArtwork = false,
            liveBackground = false,
            transition = SongTransitionStyle.METROLIST,
            morph = false,
            pressSquish = false,
            textBlurIn = false,
            progress = ProgressBarStyle.METROLIST,
        )

    /** What the old master switch turned on (every option on Auto, master on). */
    val MetroLoop =
        MetroLoopStyleOptions(
            layout = MetroLoopPlayerLayout.METROLOOP,
            immersiveArtwork = true,
            liveBackground = true,
            transition = SongTransitionStyle.SKETCH_WAVE,
            morph = true,
            pressSquish = true,
            textBlurIn = true,
            progress = ProgressBarStyle.LINEAR_GLOW,
        )

    /** The values a choosable preset writes. CUSTOM has none: it is only ever detected. */
    fun optionsFor(preset: PlayerStylePreset): MetroLoopStyleOptions? =
        when (preset) {
            PlayerStylePreset.METROLIST -> Metrolist
            PlayerStylePreset.METROLOOP -> MetroLoop
            PlayerStylePreset.CUSTOM -> null
        }

    fun detect(options: MetroLoopStyleOptions): PlayerStylePreset =
        when (options) {
            Metrolist -> PlayerStylePreset.METROLIST
            MetroLoop -> PlayerStylePreset.METROLOOP
            else -> PlayerStylePreset.CUSTOM
        }
}

// Readers treat a stray Auto (a stored value nothing migrated) as the Metrolist value.
private fun MetroLoopPlayerLayout.explicit() = if (this == MetroLoopPlayerLayout.AUTO) MetroLoopPlayerLayout.METROLIST else this

private fun SongTransitionStyle.explicit() = if (this == SongTransitionStyle.AUTO) SongTransitionStyle.METROLIST else this

private fun ProgressBarStyle.explicit() = if (this == ProgressBarStyle.AUTO) ProgressBarStyle.METROLIST else this

fun Settings.metroLoopStyleOptions(): MetroLoopStyleOptions =
    MetroLoopStyleOptions(
        layout = metroLoopPlayerLayout.explicit(),
        immersiveArtwork = metroLoopImmersiveArtwork == MetroLoopToggle.ON,
        liveBackground = metroLoopLiveBackground == MetroLoopToggle.ON,
        transition = metroLoopSongTransition.explicit(),
        morph = metroLoopPlayerMorph == MetroLoopToggle.ON,
        pressSquish = metroLoopPressSquish == MetroLoopToggle.ON,
        textBlurIn = metroLoopTextBlurIn == MetroLoopToggle.ON,
        progress = metroLoopProgressBar.explicit(),
    )

/** Writes every option, so no option is left on a hidden value. */
fun Settings.applyMetroLoopStyle(options: MetroLoopStyleOptions) {
    metroLoopPlayerLayout = options.layout
    metroLoopImmersiveArtwork = options.immersiveArtwork.toToggle()
    metroLoopLiveBackground = options.liveBackground.toToggle()
    metroLoopSongTransition = options.transition
    metroLoopPlayerMorph = options.morph.toToggle()
    metroLoopPressSquish = options.pressSquish.toToggle()
    metroLoopTextBlurIn = options.textBlurIn.toToggle()
    metroLoopProgressBar = options.progress
}

// ---- Migration of the old Auto values -------------------------------------------------------------------------------

/** Every stored style option is an enum ordinal and Auto is ordinal 0 in all four enums (never reorder them). */
internal const val LEGACY_AUTO_ORDINAL = 0

internal val METROLOOP_STYLE_KEYS: List<String> =
    MetroLoopPresets.Metrolist
        .toStoredOrdinals()
        .keys
        .toList()

/**
 * The values to write so no option is left on Auto. A missing key counts as Auto, because Auto was the default.
 * Auto took the MetroLoop value with the old master on and the Metrolist value otherwise; explicit values are kept.
 */
internal fun migratedMetroLoopStyleValues(
    master: Boolean,
    stored: Map<String, Int?>,
    missingIsAuto: Boolean = true,
): Map<String, Int> {
    val autoValues = (if (master) MetroLoopPresets.MetroLoop else MetroLoopPresets.Metrolist).toStoredOrdinals()
    return autoValues.filter { (key, _) -> stored[key].let { (it == null && missingIsAuto) || it == LEGACY_AUTO_ORDINAL } }
}

// ---- Between songs --------------------------------------------------------------------------------------------------

/**
 * What plays between two songs. There are two stored keys, Metrolist's `crossfadeEnabled` and `metroLoopAutomix`, and this
 * choice is the only thing that reads them as one value ([betweenSongsOf]); nothing else decides the mode.
 *
 * - OFF: both keys false.
 * - CROSSFADE: `crossfadeEnabled` true, Automix false.
 * - AUTOMIX: Automix true. It also turns `crossfadeEnabled` on, so a platform without an Automix engine (desktop, iOS) falls
 *   back to its ordinary crossfade instead of playing nothing. Automix wins when both keys are true, which is how it takes
 *   priority over crossfade. Metrolist's crossfade toggle can still be switched off afterwards; the choice stays AUTOMIX.
 *
 * The choice is the Between songs row on Settings > Playback. The length slider applies to Crossfade only (Automix picks the
 * length from the music); gapless applies to both. Engine code asks [metroLoopMixesBetweenSongs] (either key), and the
 * Automix engine asks `metroLoopAutomix` alone.
 */
enum class BetweenSongs { OFF, CROSSFADE, AUTOMIX }

fun betweenSongsOf(
    crossfadeEnabled: Boolean,
    automixEnabled: Boolean = false,
): BetweenSongs =
    when {
        automixEnabled -> BetweenSongs.AUTOMIX
        crossfadeEnabled -> BetweenSongs.CROSSFADE
        else -> BetweenSongs.OFF
    }

internal fun BetweenSongs.crossfadeEnabled(): Boolean =
    when (this) {
        BetweenSongs.OFF -> false
        BetweenSongs.CROSSFADE -> true
        BetweenSongs.AUTOMIX -> true
    }

internal fun BetweenSongs.automixEnabled(): Boolean = this == BetweenSongs.AUTOMIX

var Settings.metroLoopBetweenSongs: BetweenSongs
    get() = betweenSongsOf(crossfadeEnabled, metroLoopAutomix)
    set(value) {
        crossfadeEnabled = value.crossfadeEnabled()
        metroLoopAutomix = value.automixEnabled()
    }

/**
 * What Metrolist's own Crossfade switch does where there is no Between songs choice (desktop, iOS): it goes through the
 * choice, so turning it off also clears a stored Automix key (restored from a backup, say) instead of leaving a hidden
 * mode behind. Nothing writes `crossfadeEnabled` on its own.
 */
fun Settings.setMetroLoopCrossfadeSwitch(on: Boolean) {
    metroLoopBetweenSongs = if (on) BetweenSongs.CROSSFADE else BetweenSongs.OFF
}

/** True when songs overlap or are otherwise handled by a between-songs mode: crossfade or Automix. The engines' "mixing" gate. */
val Settings.metroLoopMixesBetweenSongs: Boolean
    get() = crossfadeEnabled || metroLoopAutomix

/**
 * "Match tempo" (Automix phase B). The option only means something while Automix is the chosen mode, so the engine asks this
 * and never the stored key alone: with Automix off, or crossfade chosen, a stored `true` does nothing.
 */
val Settings.metroLoopMatchesTempo: Boolean
    get() = metroLoopAutomix && metroLoopMatchTempo

/**
 * Whether the Playback page shows the Match tempo switch under the Between songs choice: only on Android (the only
 * platform with an Automix engine) and only while Automix is the chosen mode.
 */
fun metroLoopShowsMatchTempo(
    androidPlatform: Boolean,
    mode: BetweenSongs,
): Boolean = androidPlatform && mode == BetweenSongs.AUTOMIX

// ---- Metrolist rows the options override ----------------------------------------------------------------------------

/** Metrolist settings rows that a MetroLoop option overrides at runtime. See [isOverriddenByMetroLoop]. */
enum class MetroLoopOverriddenRow {
    PLAYER_THUMBNAIL_STYLE,
    PLAYER_BACKGROUND_STYLE,
    IMMERSIVE_PLAYER,
    SLIDER_STYLE,
    SLIDER_THICKNESS,
    PLAYER_TYPE,
    PLAYER_ACTIONS_AT_BOTTOM,
    ROUNDED_PLAY_BUTTON,

    // T22: Lyrics page rows that only Metrolist's own lyrics view reads. Decided by [isLyricsRowOverridden], never by the player
    // options. Not here on purpose: the word animation, the text colour and the active-line alignment, because Metrolist's
    // one-line lyric caption and the contrast scrim still read them while a fork style is on (see isLyricsRowOverridden).
    LYRICS_LINE_SPACING,
    LYRICS_TEXT_POSITION,
    LYRICS_AGENT_POSITIONING,
    LYRICS_BACKGROUND_LINES,
    LYRICS_PLUS_LIGHTER,
    LYRICS_PROGRESSIVE_BLUR,
    LYRICS_AUTO_SCROLL,
    LYRICS_REAL_TIMING,
    ;

    /** True for the rows [isLyricsRowOverridden] decides. Listed explicitly, so a row added later is a player row unless named. */
    val isLyricsRow: Boolean
        get() =
            when (this) {
                LYRICS_LINE_SPACING,
                LYRICS_TEXT_POSITION,
                LYRICS_AGENT_POSITIONING,
                LYRICS_BACKGROUND_LINES,
                LYRICS_PLUS_LIGHTER,
                LYRICS_PROGRESSIVE_BLUR,
                LYRICS_AUTO_SCROLL,
                LYRICS_REAL_TIMING,
                -> true

                else -> false
            }
}

/**
 * The device the settings are shown on, as far as the player's MetroLoop layout cares. The MetroLoop layout and Immersive are
 * portrait phone only (`metroLoopPhone && !isLandscape` in PlayerScreen.kt), so elsewhere the Metrolist rows still take effect.
 * [phone] is the player's own gate: smallest width under 600 dp and not a TV.
 */
data class MetroLoopDevice(
    val phone: Boolean,
    val portrait: Boolean,
) {
    companion object {
        val PhonePortrait = MetroLoopDevice(phone = true, portrait = true)
    }
}

/**
 * True when the MetroLoop value wins over the Metrolist row at runtime, so the row is shown disabled.
 * [sectionAvailable] is false where the MetroLoop options are not shown (desktop): nothing can be unlocked there.
 * [device] keeps the rows that depend on the portrait-phone layout editable on tablets, TVs and in landscape.
 *
 * The conditions mirror the player code. Immersive artwork only applies with the MetroLoop layout, because it needs the
 * MetroLoop phone layout (see `immersiveCapable` in PlayerScreen.kt).
 * The lyrics rows are not decided here (they follow the lyrics style, see [isLyricsRowOverridden]), so they are never overridden.
 */
fun isOverriddenByMetroLoop(
    row: MetroLoopOverriddenRow,
    options: MetroLoopStyleOptions,
    sectionAvailable: Boolean = true,
    device: MetroLoopDevice = MetroLoopDevice.PhonePortrait,
): Boolean {
    if (!sectionAvailable) return false
    val layout = options.layout == MetroLoopPlayerLayout.METROLOOP && device.phone && device.portrait
    val immersive = layout && options.immersiveArtwork
    val ownProgressBar = options.progress != ProgressBarStyle.METROLIST
    return when (row) {
        MetroLoopOverriddenRow.PLAYER_THUMBNAIL_STYLE -> immersive
        MetroLoopOverriddenRow.PLAYER_BACKGROUND_STYLE -> options.liveBackground || immersive
        MetroLoopOverriddenRow.IMMERSIVE_PLAYER -> immersive
        MetroLoopOverriddenRow.SLIDER_STYLE -> ownProgressBar
        MetroLoopOverriddenRow.SLIDER_THICKNESS -> ownProgressBar
        MetroLoopOverriddenRow.PLAYER_TYPE -> layout
        MetroLoopOverriddenRow.PLAYER_ACTIONS_AT_BOTTOM -> layout
        MetroLoopOverriddenRow.ROUNDED_PLAY_BUTTON -> layout
        else -> false
    }
}

/**
 * True when a fork lyrics style is drawing and does not read the Metrolist lyrics [row], so the row is shown disabled.
 * The stored Metrolist value is never changed: switching back to Metrolist restores it, so the two never fight (plan §5.3).
 * Only the lyrics rows can be locked this way; the player rows are decided by [isOverriddenByMetroLoop].
 *
 * A row is locked only when [style]'s renderer has landed ([rendererReady], the same set the host gate uses) and nothing else
 * that survives the fork reads the value. While a renderer is a stub, Metrolist's view still draws and reads everything, so
 * nothing locks. The lock does not depend on the device: the style is one global setting, so the rows stay locked in landscape
 * and on tablets, where Metrolist's view still draws and reads them. [sectionAvailable] is false on desktop (no fork renderer).
 *
 * Readers audited per row (T22 fix round). "View" is Metrolist's `LyricsView`, which a fork style replaces.
 * - LINE_SPACING (`lyricsLineSpacing`): `InlineLyricsLine`, only called from the view. Locked for all fork styles.
 * - TEXT_POSITION (`lyricsTextPosition`): the view; `LyricsShareDialog` (opened only from the view's selection); the default of
 *   `ActiveLyricsLineContent`'s alignment, which every caller overrides with `activeLyricsTextPosition`. Locked for all.
 * - AGENT_POSITIONING (`respectAgentPositioning`): the view (`assignLineAlignments`); the desktop player menu (never locked,
 *   desktop has no section). Fluid draws singer lanes, so only Kinetic and Timeline lock it.
 * - BACKGROUND_LINES (`lyricsAlwaysShowBackgroundLines`), PLUS_LIGHTER, PROGRESSIVE_BLUR, REAL_TIMING: the view only. Locked for all.
 * - AUTO_SCROLL (`lyricsAutoScroll`): the view only. Fluid keeps Metrolist's rule, so only Kinetic and Timeline lock it.
 * Never locked, because the caption (`ActiveLyricsLineContent` in PlayerLayout and FullscreenPlayer, and its clock) or the contrast
 * scrim still read them: `lyricsAnimationStyle`, `lyricsNeutralColor`, `activeLyricsTextPosition`.
 */
fun isLyricsRowOverridden(
    row: MetroLoopOverriddenRow,
    style: MetroLoopLyricsStyle,
    rendererReady: Set<MetroLoopLyricsStyle>,
    sectionAvailable: Boolean = true,
): Boolean {
    if (!sectionAvailable || !row.isLyricsRow || style == MetroLoopLyricsStyle.METROLIST || style !in rendererReady) return false
    return when (row) {
        // Fluid is Metrolist's word wipe on the fork's line layout, with singer lanes and Metrolist's auto-scroll rule.
        MetroLoopOverriddenRow.LYRICS_AGENT_POSITIONING,
        MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL,
        -> style != MetroLoopLyricsStyle.FLUID

        // Every fork style fixes its own line height, alignment and active-line rule, and blurs its own lines.
        MetroLoopOverriddenRow.LYRICS_LINE_SPACING,
        MetroLoopOverriddenRow.LYRICS_TEXT_POSITION,
        MetroLoopOverriddenRow.LYRICS_BACKGROUND_LINES,
        MetroLoopOverriddenRow.LYRICS_PLUS_LIGHTER,
        MetroLoopOverriddenRow.LYRICS_PROGRESSIVE_BLUR,
        MetroLoopOverriddenRow.LYRICS_REAL_TIMING,
        -> true

        else -> false
    }
}

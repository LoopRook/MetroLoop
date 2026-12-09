/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): settings UI.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

@file:Suppress("FunctionName", "ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.settings.BetweenSongs
import com.metrolist.shared.settings.MetroLoopDevice
import com.metrolist.shared.settings.MetroLoopOverriddenRow
import com.metrolist.shared.settings.MetroLoopPresets
import com.metrolist.shared.settings.ObsidianPlayerLayout
import com.metrolist.shared.settings.ObsidianToggle
import com.metrolist.shared.settings.PlayerStylePreset
import com.metrolist.shared.settings.ProgressBarStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongTransitionStyle
import com.metrolist.shared.settings.applyMetroLoopStyle
import com.metrolist.shared.settings.isOverriddenByMetroLoop
import com.metrolist.shared.settings.metroLoopBetweenSongs
import com.metrolist.shared.settings.metroLoopShowsMatchTempo
import com.metrolist.shared.settings.metroLoopStyleOptions
import com.metrolist.shared.settings.setMetroLoopCrossfadeSwitch
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.obsidian.layout.isObsidianPhone
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The MetroLoop style options: a Player style preset, then the options in groups. Every option holds an explicit value and
 * can be changed on its own; the preset row shows Custom when the options match neither preset.
 */
@Composable
internal fun SettingsPageRegistryBuilder.obsidianStyleGroup(
    settings: Settings,
    host: SharedSettingsHost,
) {
    val styleName = stringResource(Res.string.metroloop_style_name)
    val metrolist = stringResource(Res.string.metroloop_option_metrolist)
    val styleLabel = stringResource(Res.string.metroloop_option_obsidian, styleName)
    val customLabel = stringResource(Res.string.metroloop_option_custom)
    val options = settings.metroLoopStyleOptions()
    val preset = MetroLoopPresets.detect(options)
    val presetChoices =
        listOf(
            SettingsChoice(PlayerStylePreset.METROLIST.name, metrolist),
            SettingsChoice(PlayerStylePreset.METROLOOP.name, styleLabel),
        )
    val layoutChoices =
        listOf(
            SettingsChoice(ObsidianPlayerLayout.METROLIST.name, metrolist),
            SettingsChoice(ObsidianPlayerLayout.OBSIDIAN.name, styleLabel),
        )
    val transitionChoices =
        listOf(
            SettingsChoice(SongTransitionStyle.METROLIST.name, metrolist),
            SettingsChoice(SongTransitionStyle.CLASSIC.name, stringResource(Res.string.metroloop_option_classic)),
            SettingsChoice(SongTransitionStyle.SKETCH_WAVE.name, stringResource(Res.string.metroloop_option_sketch_wave)),
        )
    val progressChoices =
        listOf(
            SettingsChoice(ProgressBarStyle.METROLIST.name, metrolist),
            SettingsChoice(ProgressBarStyle.OBSIDIAN_SQUIGGLY.name, stringResource(Res.string.metroloop_option_obsidian_squiggly)),
            SettingsChoice(ProgressBarStyle.OBSIDIAN_LINEAR.name, stringResource(Res.string.metroloop_option_obsidian_linear)),
        )

    group("metroloopStyle", styleName) {
        choice(
            id = "metroloopPlayerStyle",
            title = stringResource(Res.string.metroloop_player_style),
            description = stringResource(Res.string.metroloop_player_style_desc),
            valueLabel = presetChoices.firstOrNull { it.id == preset.name }?.label ?: customLabel,
            choices = presetChoices,
            selectedChoiceId = preset.name,
        ) { selected -> MetroLoopPresets.optionsFor(PlayerStylePreset.valueOf(selected))?.let(settings::applyMetroLoopStyle) }
    }
    group("metroloopLayout", stringResource(Res.string.metroloop_group_layout)) {
        choice(
            id = "metroloopPlayerLayout",
            title = stringResource(Res.string.metroloop_player_layout),
            valueLabel = layoutChoices.first { it.id == options.layout.name }.label,
            choices = layoutChoices,
            selectedChoiceId = options.layout.name,
        ) { settings.metroLoopPlayerLayout = ObsidianPlayerLayout.valueOf(it) }
        toggle("metroloopImmersiveArtwork", Res.string.metroloop_immersive_artwork, options.immersiveArtwork) {
            settings.metroLoopImmersiveArtwork = it
        }
    }
    group("metroloopBackground", stringResource(Res.string.metroloop_group_background)) {
        toggle("metroloopLiveBackground", Res.string.metroloop_live_background, options.liveBackground) {
            settings.metroLoopLiveBackground = it
        }
    }
    group("metroloopMotion", stringResource(Res.string.metroloop_group_motion)) {
        choice(
            id = "metroloopSongTransition",
            title = stringResource(Res.string.metroloop_song_transition),
            valueLabel = transitionChoices.first { it.id == options.transition.name }.label,
            choices = transitionChoices,
            selectedChoiceId = options.transition.name,
        ) { settings.metroLoopSongTransition = SongTransitionStyle.valueOf(it) }
        toggle("metroloopPlayerMorph", Res.string.metroloop_player_morph, options.morph) { settings.metroLoopPlayerMorph = it }
        toggle("metroloopPressSquish", Res.string.metroloop_press_squish, options.pressSquish) { settings.metroLoopPressSquish = it }
        toggle("metroloopTextBlurIn", Res.string.metroloop_text_blur_in, options.textBlurIn) { settings.metroLoopTextBlurIn = it }
    }
    group("metroloopProgressBar", stringResource(Res.string.metroloop_group_progress_bar)) {
        choice(
            id = "metroloopProgressBar",
            title = stringResource(Res.string.metroloop_progress_bar),
            valueLabel = progressChoices.first { it.id == options.progress.name }.label,
            choices = progressChoices,
            selectedChoiceId = options.progress.name,
        ) { settings.metroLoopProgressBar = ProgressBarStyle.valueOf(it) }
    }
}

/**
 * The Between songs row on Settings > Playback, in place of Metrolist's Crossfade switch: Off, Crossfade or Automix. Only
 * Android has an Automix engine; desktop and iOS keep Metrolist's own switch, unchanged, so they never show a choice that
 * does nothing. Length and gapless rows stay Metrolist's; see the `crossfadeDuration` and `crossfadeGapless` rows.
 */
@Composable
internal fun SettingsGroupRegistryBuilder.metroLoopBetweenSongsRow(
    settings: Settings,
    host: SharedSettingsHost,
) {
    if (host.platform != SettingsPlatform.ANDROID) {
        switch(
            id = "crossfadeEnabled",
            title = stringResource(Res.string.crossfade),
            description = stringResource(Res.string.track_transition_fade_desc),
            checked = settings.crossfadeEnabled,
        ) {
            settings.setMetroLoopCrossfadeSwitch(it)
            host.onSettingChanged(SettingsChangeEffect.AUDIO, null)
        }
        return
    }
    val choices =
        BetweenSongs.entries.map { mode ->
            SettingsChoice(
                mode.name,
                when (mode) {
                    BetweenSongs.OFF -> stringResource(Res.string.metroloop_option_off)
                    BetweenSongs.CROSSFADE -> stringResource(Res.string.metroloop_option_crossfade)
                    BetweenSongs.AUTOMIX -> stringResource(Res.string.metroloop_automix)
                },
            )
        }
    val selected = settings.metroLoopBetweenSongs
    choice(
        id = "crossfadeEnabled", // keeps Metrolist's row id, so search and the saved scroll position still find it
        title = stringResource(Res.string.metroloop_between_songs),
        description = stringResource(Res.string.metroloop_between_songs_desc),
        valueLabel = choices.first { it.id == selected.name }.label,
        choices = choices,
        selectedChoiceId = selected.name,
    ) {
        settings.metroLoopBetweenSongs = BetweenSongs.valueOf(it)
        host.onSettingChanged(SettingsChangeEffect.AUDIO, null)
    }
    // MetroLoop: Automix phase B. Only under the Automix choice (and this branch is Android only).
    if (metroLoopShowsMatchTempo(androidPlatform = true, mode = selected)) {
        switch(
            id = "metroloopMatchTempo",
            title = stringResource(Res.string.metroloop_match_tempo),
            description = stringResource(Res.string.metroloop_match_tempo_desc),
            checked = settings.metroLoopMatchTempo,
        ) {
            settings.metroLoopMatchTempo = it
            host.onSettingChanged(SettingsChangeEffect.AUDIO, null)
        }
    }
}

@Composable
private fun SettingsGroupRegistryBuilder.toggle(
    id: String,
    title: StringResource,
    checked: Boolean,
    onChange: (ObsidianToggle) -> Unit,
) {
    switch(id = id, title = stringResource(title), checked = checked) {
        onChange(if (it) ObsidianToggle.ON else ObsidianToggle.OFF)
    }
}

/** What a Metrolist row shows while a MetroLoop option overrides it. */
internal class MetroLoopRowLock(
    val enabled: Boolean,
    val description: String?,
)

/**
 * One helper for every overridden Metrolist row: disabled, with "Controlled by <style name> player" as the supporting text,
 * while the MetroLoop value wins at runtime. Otherwise the row keeps its own [description]. See [isOverriddenByMetroLoop].
 */
@Composable
internal fun metroLoopRowLock(
    settings: Settings,
    host: SharedSettingsHost,
    row: MetroLoopOverriddenRow,
    description: String? = null,
): MetroLoopRowLock {
    val available = host.platform != SettingsPlatform.DESKTOP
    // The same gate the player uses for the MetroLoop layout (phone, not TV), and portrait where the override is portrait-only.
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val smallestWidthDp = with(density) { minOf(windowSize.width, windowSize.height).toDp().value }
    val device =
        MetroLoopDevice(
            phone = isObsidianPhone(obsidianLayout = true, isTv = LocalIsTv.current, smallestWidthDp = smallestWidthDp),
            portrait = windowSize.width <= windowSize.height,
        )
    val locked = isOverriddenByMetroLoop(row, settings.metroLoopStyleOptions(), sectionAvailable = available, device = device)
    return MetroLoopRowLock(
        enabled = !locked,
        description =
            if (locked) {
                stringResource(Res.string.metroloop_controlled_by, stringResource(Res.string.metroloop_style_name))
            } else {
                description
            },
    )
}

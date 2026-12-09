/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): settings UI.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

@file:Suppress("FunctionName", "ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.ui.settings

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.settings.ObsidianPlayerLayout
import com.metrolist.shared.settings.ObsidianToggle
import com.metrolist.shared.settings.ProgressBarStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongTransitionStyle
import org.jetbrains.compose.resources.stringResource

/** The master "Obsidian style" switch plus six per-option choices. Auto follows the master. */
@Composable
internal fun SettingsPageRegistryBuilder.obsidianStyleGroup(settings: Settings) {
    val styleName = stringResource(Res.string.metroloop_style_name)
    val auto = stringResource(Res.string.metroloop_option_auto)
    val metrolist = stringResource(Res.string.metroloop_option_metrolist)
    val obsidian = stringResource(Res.string.metroloop_option_obsidian, styleName)
    val on = stringResource(Res.string.metroloop_option_on)
    val off = stringResource(Res.string.metroloop_option_off)
    val layoutChoices =
        listOf(
            SettingsChoice(ObsidianPlayerLayout.AUTO.name, auto),
            SettingsChoice(ObsidianPlayerLayout.METROLIST.name, metrolist),
            SettingsChoice(ObsidianPlayerLayout.OBSIDIAN.name, obsidian),
        )
    val transitionChoices =
        listOf(
            SettingsChoice(SongTransitionStyle.AUTO.name, auto),
            SettingsChoice(SongTransitionStyle.METROLIST.name, metrolist),
            SettingsChoice(SongTransitionStyle.CLASSIC.name, stringResource(Res.string.metroloop_option_classic)),
            SettingsChoice(SongTransitionStyle.SKETCH_WAVE.name, stringResource(Res.string.metroloop_option_sketch_wave)),
        )
    val progressChoices =
        listOf(
            SettingsChoice(ProgressBarStyle.AUTO.name, auto),
            SettingsChoice(ProgressBarStyle.METROLIST.name, metrolist),
            SettingsChoice(ProgressBarStyle.OBSIDIAN_SQUIGGLY.name, stringResource(Res.string.metroloop_option_obsidian_squiggly)),
            SettingsChoice(ProgressBarStyle.OBSIDIAN_LINEAR.name, stringResource(Res.string.metroloop_option_obsidian_linear)),
        )
    val toggleChoices =
        listOf(
            SettingsChoice(ObsidianToggle.AUTO.name, auto),
            SettingsChoice(ObsidianToggle.ON.name, on),
            SettingsChoice(ObsidianToggle.OFF.name, off),
        )
    group("metroloopObsidian", stringResource(Res.string.metroloop_obsidian_style, styleName)) {
        switch(
            id = "metroloopObsidianMaster",
            title = stringResource(Res.string.metroloop_obsidian_style, styleName),
            description = stringResource(Res.string.metroloop_obsidian_style_desc),
            checked = settings.metroLoopObsidianMaster,
        ) { settings.metroLoopObsidianMaster = it }
        choice(
            id = "metroloopPlayerLayout",
            title = stringResource(Res.string.metroloop_player_layout),
            valueLabel = layoutChoices.first { it.id == settings.metroLoopPlayerLayout.name }.label,
            choices = layoutChoices,
            selectedChoiceId = settings.metroLoopPlayerLayout.name,
        ) { settings.metroLoopPlayerLayout = ObsidianPlayerLayout.valueOf(it) }
        choice(
            id = "metroloopSongTransition",
            title = stringResource(Res.string.metroloop_song_transition),
            valueLabel = transitionChoices.first { it.id == settings.metroLoopSongTransition.name }.label,
            choices = transitionChoices,
            selectedChoiceId = settings.metroLoopSongTransition.name,
        ) { settings.metroLoopSongTransition = SongTransitionStyle.valueOf(it) }
        choice(
            id = "metroloopProgressBar",
            title = stringResource(Res.string.metroloop_progress_bar),
            valueLabel = progressChoices.first { it.id == settings.metroLoopProgressBar.name }.label,
            choices = progressChoices,
            selectedChoiceId = settings.metroLoopProgressBar.name,
        ) { settings.metroLoopProgressBar = ProgressBarStyle.valueOf(it) }
        choice(
            id = "metroloopPlayerMorph",
            title = stringResource(Res.string.metroloop_player_morph),
            valueLabel = toggleChoices.first { it.id == settings.metroLoopPlayerMorph.name }.label,
            choices = toggleChoices,
            selectedChoiceId = settings.metroLoopPlayerMorph.name,
        ) { settings.metroLoopPlayerMorph = ObsidianToggle.valueOf(it) }
        choice(
            id = "metroloopPressSquish",
            title = stringResource(Res.string.metroloop_press_squish),
            valueLabel = toggleChoices.first { it.id == settings.metroLoopPressSquish.name }.label,
            choices = toggleChoices,
            selectedChoiceId = settings.metroLoopPressSquish.name,
        ) { settings.metroLoopPressSquish = ObsidianToggle.valueOf(it) }
        choice(
            id = "metroloopTextBlurIn",
            title = stringResource(Res.string.metroloop_text_blur_in),
            valueLabel = toggleChoices.first { it.id == settings.metroLoopTextBlurIn.name }.label,
            choices = toggleChoices,
            selectedChoiceId = settings.metroLoopTextBlurIn.name,
        ) { settings.metroLoopTextBlurIn = ObsidianToggle.valueOf(it) }
        choice(
            id = "metroloopLiveBackground",
            title = stringResource(Res.string.metroloop_live_background),
            valueLabel = toggleChoices.first { it.id == settings.metroLoopLiveBackground.name }.label,
            choices = toggleChoices,
            selectedChoiceId = settings.metroLoopLiveBackground.name,
        ) { settings.metroLoopLiveBackground = ObsidianToggle.valueOf(it) }
        choice(
            id = "metroloopImmersiveArtwork",
            title = stringResource(Res.string.metroloop_immersive_artwork),
            valueLabel = toggleChoices.first { it.id == settings.metroLoopImmersiveArtwork.name }.label,
            choices = toggleChoices,
            selectedChoiceId = settings.metroLoopImmersiveArtwork.name,
        ) { settings.metroLoopImmersiveArtwork = ObsidianToggle.valueOf(it) }
        automixRow(settings)
    }
}

// MetroLoop A5: the Automix switch, kept in its own function so the settings rework (T16, "Between songs":
// Off / Crossfade / Automix) can replace this row with its choice. It only reads and writes `metroLoopAutomix`.
@Composable
internal fun SettingsGroupRegistryBuilder.automixRow(settings: Settings) {
    switch(
        id = "metroloopAutomix",
        title = stringResource(Res.string.metroloop_automix),
        description = stringResource(Res.string.metroloop_automix_desc),
        checked = settings.metroLoopAutomix,
    ) { settings.metroLoopAutomix = it }
}

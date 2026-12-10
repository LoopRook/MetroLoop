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
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.MetroLoopOverriddenRow
import com.metrolist.shared.settings.MetroLoopPlayerLayout
import com.metrolist.shared.settings.MetroLoopPresets
import com.metrolist.shared.settings.MetroLoopToggle
import com.metrolist.shared.settings.PlayerStylePreset
import com.metrolist.shared.settings.ProgressBarStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.SongTransitionStyle
import com.metrolist.shared.settings.TimelineColorSource
import com.metrolist.shared.settings.applyMetroLoopStyle
import com.metrolist.shared.settings.isLyricsRowOverridden
import com.metrolist.shared.settings.isOverriddenByMetroLoop
import com.metrolist.shared.settings.metroLoopBetweenSongs
import com.metrolist.shared.settings.metroLoopShowsMatchTempo
import com.metrolist.shared.settings.metroLoopStyleOptions
import com.metrolist.shared.settings.setMetroLoopCrossfadeSwitch
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.metroloop.layout.isMetroLoopPhone
import com.metrolist.shared.ui.metroloop.lyrics.readyLyricsStyles
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The MetroLoop style options: a Player style preset, then the options in groups. Every option holds an explicit value and
 * can be changed on its own; the preset row shows Custom when the options match neither preset.
 */
@Composable
internal fun SettingsPageRegistryBuilder.metroLoopStyleGroup(
    settings: Settings,
    host: SharedSettingsHost,
) {
    val styleName = stringResource(Res.string.metroloop_style_name)
    val metrolist = stringResource(Res.string.metroloop_option_metrolist)
    val styleLabel = stringResource(Res.string.metroloop_option_metroloop, styleName)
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
            SettingsChoice(MetroLoopPlayerLayout.METROLIST.name, metrolist),
            SettingsChoice(MetroLoopPlayerLayout.METROLOOP.name, styleLabel),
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
            SettingsChoice(ProgressBarStyle.SQUIGGLY.name, stringResource(Res.string.metroloop_option_squiggly)),
            SettingsChoice(ProgressBarStyle.LINEAR_GLOW.name, stringResource(Res.string.metroloop_option_linear_glow)),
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
        ) { settings.metroLoopPlayerLayout = MetroLoopPlayerLayout.valueOf(it) }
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
 * The lyrics style, its blur and (with Timeline) the Timeline colours, at the top of Settings > Lyrics next to the preview, which follows the style (T32; they used to sit
 * in Appearance > MetroLoop style). The style is its own option, outside the presets: choosing a preset never changes it (plan 5.2).
 * Not on desktop, where no fork style draws. The keys (`metroloop_lyrics_style`, `metroloop_lyrics_blur`) are unchanged.
 */
@Composable
internal fun SettingsPageRegistryBuilder.metroLoopLyricsGroup(
    settings: Settings,
    host: SharedSettingsHost,
) {
    if (host.platform == SettingsPlatform.DESKTOP) return
    group("metroloopLyrics", stringResource(Res.string.metroloop_group_lyrics)) {
        val lyricsChoices = MetroLoopLyricsStyle.entries.map { SettingsChoice(it.name, lyricsStyleLabel(it)) }
        val lyricsStyle = settings.metroLoopLyricsStyle
        choice(
            id = "metroloopLyricsStyle",
            title = stringResource(Res.string.metroloop_lyrics_style),
            description = stringResource(Res.string.metroloop_lyrics_style_desc),
            valueLabel = lyricsChoices.first { it.id == lyricsStyle.name }.label,
            choices = lyricsChoices,
            selectedChoiceId = lyricsStyle.name,
        ) { settings.metroLoopLyricsStyle = MetroLoopLyricsStyle.valueOf(it) }
        // The per-line blur belongs to the fork styles, so it is not offered while Metrolist draws the lyrics.
        if (lyricsStyle != MetroLoopLyricsStyle.METROLIST) {
            // Timeline blurs no lines; there the setting blurs the artwork behind the ribbon, as in the original.
            val description =
                if (lyricsStyle ==
                    MetroLoopLyricsStyle.TIMELINE
                ) {
                    stringResource(Res.string.metroloop_lyrics_blur_timeline_desc)
                } else {
                    null
                }
            toggle(
                "metroloopLyricsBlur",
                Res.string.metroloop_lyrics_blur,
                settings.metroLoopLyricsBlur != MetroLoopToggle.OFF,
                description,
            ) {
                settings.metroLoopLyricsBlur = it
            }
        }
        // T33: where Timeline takes its ribbon, word-tint and glow colours. Only Timeline uses it, so only it shows it.
        if (lyricsStyle == MetroLoopLyricsStyle.TIMELINE) {
            val colorChoices =
                TimelineColorSource.entries.map { source ->
                    SettingsChoice(
                        source.name,
                        when (source) {
                            TimelineColorSource.ALBUM_ART -> stringResource(Res.string.metroloop_timeline_colors_album_art)
                            TimelineColorSource.APP_THEME -> stringResource(Res.string.metroloop_timeline_colors_app_theme)
                            TimelineColorSource.BRIGHT -> stringResource(Res.string.metroloop_timeline_colors_bright)
                            TimelineColorSource.ONE_COLOR -> stringResource(Res.string.metroloop_timeline_colors_one)
                        },
                    )
                }
            val colors = settings.metroLoopTimelineColors
            choice(
                id = "metroloopTimelineColors",
                title = stringResource(Res.string.metroloop_timeline_colors),
                description = stringResource(Res.string.metroloop_timeline_colors_desc),
                valueLabel = colorChoices.first { it.id == colors.name }.label,
                choices = colorChoices,
                selectedChoiceId = colors.name,
            ) { settings.metroLoopTimelineColors = TimelineColorSource.valueOf(it) }
            // T38: the picker is the app's own theme colour row, with its own stored colour.
            if (colors == TimelineColorSource.ONE_COLOR) {
                custom(
                    id = "metroloopTimelineOneColor",
                    title = stringResource(Res.string.metroloop_timeline_one_color),
                    description = stringResource(Res.string.metroloop_timeline_one_color_desc),
                ) {
                    ThemeSeedColorSetting(
                        title = stringResource(Res.string.metroloop_timeline_one_color),
                        description = stringResource(Res.string.metroloop_timeline_one_color_desc),
                        selectedValue = settings.metroLoopTimelineOneColor,
                        onColorSelected = { settings.metroLoopTimelineOneColor = it },
                    )
                }
            }
        }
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
    description: String? = null,
    onChange: (MetroLoopToggle) -> Unit,
) {
    switch(id = id, title = stringResource(title), description = description, checked = checked) {
        onChange(if (it) MetroLoopToggle.ON else MetroLoopToggle.OFF)
    }
}

/** The display name of a lyrics style, as the choice row and the lock text show it. */
@Composable
internal fun lyricsStyleLabel(style: MetroLoopLyricsStyle): String =
    when (style) {
        MetroLoopLyricsStyle.METROLIST -> stringResource(Res.string.metroloop_option_metrolist)
        MetroLoopLyricsStyle.FLUID -> stringResource(Res.string.metroloop_lyrics_fluid)
        MetroLoopLyricsStyle.KINETIC -> stringResource(Res.string.metroloop_lyrics_kinetic)
        MetroLoopLyricsStyle.TIMELINE -> stringResource(Res.string.metroloop_lyrics_timeline)
    }

/** What a Metrolist row shows while a MetroLoop option overrides it. */
internal class MetroLoopRowLock(
    val enabled: Boolean,
    val description: String?,
)

/**
 * One helper for every overridden Metrolist row: disabled, with "Controlled by <style name> player" (player rows) or "Not used by
 * the <style> lyrics style" (lyrics rows) as the supporting text,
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
            phone = isMetroLoopPhone(metroLoopLayout = true, isTv = LocalIsTv.current, smallestWidthDp = smallestWidthDp),
            portrait = windowSize.width <= windowSize.height,
        )
    if (row.isLyricsRow) {
        // The lyrics rows follow the lyrics style, not the player options, and ignore the device: the style is one global setting.
        // They lock only for a style whose renderer has landed (the host's own readiness set).
        val style = settings.metroLoopLyricsStyle
        val locked = isLyricsRowOverridden(row, style, readyLyricsStyles(), sectionAvailable = available)
        return MetroLoopRowLock(
            enabled = !locked,
            description = if (locked) stringResource(Res.string.metroloop_lyrics_not_used_by, lyricsStyleLabel(style)) else description,
        )
    }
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

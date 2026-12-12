/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: hidden debug settings group for the home styles ("Home page"). Shown only on Android debug builds.
 */

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.metrolist.shared.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.generated.resources.*
import com.metrolist.shared.settings.HomeAPodcasts // MetroLoop: T59
import com.metrolist.shared.settings.HomeBarMaterial
import com.metrolist.shared.settings.HomeBarShape
import com.metrolist.shared.settings.HomeCubeSides // MetroLoop: T49
import com.metrolist.shared.settings.HomeLettering
import com.metrolist.shared.settings.HomeMixLook // MetroLoop: T49
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.HomeThemeChoice
import com.metrolist.shared.settings.HomeTopButtons // MetroLoop: T49
import com.metrolist.shared.settings.OpenedPageTabs // MetroLoop: T42
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.metroloop.home.ACCENTS_B
import com.metrolist.shared.ui.metroloop.home.BACKGROUNDS_A
import com.metrolist.shared.ui.metroloop.home.CONTROL_CONTRAST
import com.metrolist.shared.ui.metroloop.home.ColorAdjustment
import com.metrolist.shared.ui.metroloop.home.LETTERING_A
import com.metrolist.shared.ui.metroloop.home.TEXT_CONTRAST
import com.metrolist.shared.ui.metroloop.home.WALLS_B
import com.metrolist.shared.ui.metroloop.home.colorAdjustment
import com.metrolist.shared.ui.metroloop.home.colorToRgbLong
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksTestDialog // MetroLoop: T47
import com.metrolist.shared.ui.theme.parseThemeSeedColor
import com.metrolist.shared.ui.utils.supportsNativeBlur // MetroLoop: T41
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val ANY_COLOR_CHOICE_ID = "ANY"

private val BackgroundALabels: List<StringResource> =
    listOf(
        Res.string.metroloop_home_color_light_grey,
        Res.string.metroloop_home_color_white,
        Res.string.metroloop_home_color_cream,
        Res.string.metroloop_home_color_sage,
        Res.string.metroloop_home_color_pale_blue,
        Res.string.metroloop_home_color_pale_pink,
        Res.string.metroloop_home_color_navy,
        Res.string.metroloop_home_color_forest,
        Res.string.metroloop_home_color_near_black,
    )

private val LetteringALabels: List<StringResource> =
    listOf(
        Res.string.metroloop_home_color_black,
        Res.string.metroloop_home_color_red,
        Res.string.metroloop_home_color_blue,
        Res.string.metroloop_home_color_green,
        Res.string.metroloop_home_color_purple,
        Res.string.metroloop_home_color_orange,
        Res.string.metroloop_home_color_white,
    )

private val WallBLabels: List<StringResource> =
    listOf(
        Res.string.metroloop_home_color_grey,
        Res.string.metroloop_home_color_sand,
        Res.string.metroloop_home_color_sage,
        Res.string.metroloop_home_color_blue,
        Res.string.metroloop_home_color_rose,
        Res.string.metroloop_home_color_lilac,
        Res.string.metroloop_home_color_navy,
        Res.string.metroloop_home_color_forest,
        Res.string.metroloop_home_color_wine,
        Res.string.metroloop_home_color_charcoal,
    )

private val AccentBLabels: List<StringResource> =
    listOf(
        Res.string.metroloop_home_color_red,
        Res.string.metroloop_home_color_orange,
        Res.string.metroloop_home_color_yellow,
        Res.string.metroloop_home_color_green,
        Res.string.metroloop_home_color_blue,
        Res.string.metroloop_home_color_purple,
        Res.string.metroloop_home_color_black,
        Res.string.metroloop_home_color_white,
    )

/**
 * Hidden "Home page" settings group for the debug-only home styles. Shown only on Android debug builds; release builds
 * and other platforms register nothing.
 */
@Composable
internal fun SettingsPageRegistryBuilder.metroLoopHomeGroup(
    settings: Settings,
    host: SharedSettingsHost,
) {
    if (!BuildConfig.DEBUG || host.platform != SettingsPlatform.ANDROID) return
    val style = settings.metroLoopHomeStyle
    val styleChoices =
        listOf(
            SettingsChoice(HomeStyle.METROLIST.name, stringResource(Res.string.metroloop_option_metrolist)),
            SettingsChoice(HomeStyle.HOME_A.name, stringResource(Res.string.metroloop_home_style_a)),
            SettingsChoice(HomeStyle.HOME_B.name, stringResource(Res.string.metroloop_home_style_b)),
        )
    val themeChoices =
        listOf(
            SettingsChoice(HomeThemeChoice.LIGHT.name, stringResource(Res.string.metroloop_home_theme_light)),
            SettingsChoice(HomeThemeChoice.DARK.name, stringResource(Res.string.metroloop_home_theme_dark)),
            SettingsChoice(HomeThemeChoice.FROM_COVER.name, stringResource(Res.string.metroloop_home_theme_from_cover)),
            SettingsChoice(HomeThemeChoice.SYSTEM.name, stringResource(Res.string.metroloop_home_theme_system)),
            SettingsChoice(HomeThemeChoice.CUSTOM.name, stringResource(Res.string.metroloop_option_custom)),
        )
    val barShapeChoices =
        listOf(
            SettingsChoice(HomeBarShape.FLOATING.name, stringResource(Res.string.metroloop_home_bar_shape_floating)),
            SettingsChoice(HomeBarShape.EDGE.name, stringResource(Res.string.metroloop_home_bar_shape_edge)),
        )
    val barMaterialChoices =
        listOf(
            SettingsChoice(HomeBarMaterial.FROSTED.name, stringResource(Res.string.metroloop_home_bar_material_frosted)),
            SettingsChoice(HomeBarMaterial.ACRYLIC.name, stringResource(Res.string.metroloop_home_bar_material_acrylic)),
            SettingsChoice(HomeBarMaterial.MICA.name, stringResource(Res.string.metroloop_home_bar_material_mica)),
            SettingsChoice(HomeBarMaterial.SOLID.name, stringResource(Res.string.metroloop_home_bar_material_solid)),
        )
    val openedTabsChoices = // MetroLoop: T42
        listOf(
            SettingsChoice(
                OpenedPageTabs.SHRINK_NOW.name,
                stringResource(Res.string.metroloop_home_opened_tabs_shrink_now),
            ),
            SettingsChoice(OpenedPageTabs.STAY.name, stringResource(Res.string.metroloop_home_opened_tabs_stay)),
            SettingsChoice(
                OpenedPageTabs.SHRINK_ON_SCROLL.name,
                stringResource(Res.string.metroloop_home_opened_tabs_shrink_on_scroll),
            ),
            SettingsChoice(OpenedPageTabs.HIDE.name, stringResource(Res.string.metroloop_home_opened_tabs_hide)),
        )
    group("metroloopHome", stringResource(Res.string.metroloop_group_home)) {
        choice(
            id = "metroloopHomeStyle",
            title = stringResource(Res.string.metroloop_home_style),
            description = stringResource(Res.string.metroloop_home_style_desc),
            valueLabel = styleChoices.first { it.id == style.name }.label,
            choices = styleChoices,
            selectedChoiceId = style.name,
        ) { settings.metroLoopHomeStyle = HomeStyle.valueOf(it) }

        when (style) {
            HomeStyle.METROLIST -> {
                Unit
            }

            HomeStyle.HOME_A -> {
                val themeA = settings.metroLoopHomeThemeA
                choice(
                    id = "metroloopHomeThemeA",
                    title = stringResource(Res.string.metroloop_home_theme),
                    valueLabel = themeChoices.first { it.id == themeA.name }.label,
                    choices = themeChoices,
                    selectedChoiceId = themeA.name,
                ) { settings.metroLoopHomeThemeA = HomeThemeChoice.valueOf(it) }

                if (themeA == HomeThemeChoice.CUSTOM) {
                    homeColorRow(
                        id = "metroloopHomeBackgroundA",
                        title = stringResource(Res.string.metroloop_home_background),
                        readyColors = BACKGROUNDS_A.zip(BackgroundALabels),
                        selectedValue = settings.metroLoopHomeBackgroundA,
                        description = null,
                        onColorSelected = { settings.metroLoopHomeBackgroundA = it },
                    )
                    val letteringChoices =
                        listOf(
                            SettingsChoice(HomeLettering.PLAIN.name, stringResource(Res.string.metroloop_home_lettering_plain)),
                            SettingsChoice(HomeLettering.FROM_COVER.name, stringResource(Res.string.metroloop_home_theme_from_cover)),
                            SettingsChoice(HomeLettering.OWN.name, stringResource(Res.string.metroloop_home_lettering_own)),
                        )
                    val letteringA = settings.metroLoopHomeLetteringA
                    choice(
                        id = "metroloopHomeLetteringA",
                        title = stringResource(Res.string.metroloop_home_lettering),
                        valueLabel = letteringChoices.first { it.id == letteringA.name }.label,
                        choices = letteringChoices,
                        selectedChoiceId = letteringA.name,
                    ) { settings.metroLoopHomeLetteringA = HomeLettering.valueOf(it) }

                    if (letteringA == HomeLettering.OWN) {
                        val background = parseThemeSeedColor(settings.metroLoopHomeBackgroundA)
                        val chosen = parseThemeSeedColor(settings.metroLoopHomeLetteringColorA)
                        val adjustmentNote =
                            when (colorAdjustment(chosen, background, TEXT_CONTRAST)) {
                                ColorAdjustment.NONE -> null
                                ColorAdjustment.DARKER -> stringResource(Res.string.metroloop_home_lettering_darker)
                                ColorAdjustment.LIGHTER -> stringResource(Res.string.metroloop_home_lettering_lighter)
                            }
                        homeColorRow(
                            id = "metroloopHomeLetteringColorA",
                            title = stringResource(Res.string.metroloop_home_lettering_color),
                            readyColors = LETTERING_A.zip(LetteringALabels),
                            selectedValue = settings.metroLoopHomeLetteringColorA,
                            description = adjustmentNote,
                            onColorSelected = { settings.metroLoopHomeLetteringColorA = it },
                        )
                    }
                }

                // MetroLoop: T59 where the Music/Podcasts choice sits on style A's page
                val podcastsChoices =
                    listOf(
                        SettingsChoice(HomeAPodcasts.SWITCH_AT_TOP.name, stringResource(Res.string.metroloop_home_podcasts_switch)),
                        SettingsChoice(HomeAPodcasts.BUTTON_IN_BAR.name, stringResource(Res.string.metroloop_home_podcasts_button)),
                    )
                val podcastsA = settings.metroLoopHomePodcastsA
                choice(
                    id = "metroloopHomePodcastsA",
                    title = stringResource(Res.string.metroloop_home_podcasts_sits),
                    valueLabel = podcastsChoices.first { it.id == podcastsA.name }.label,
                    choices = podcastsChoices,
                    selectedChoiceId = podcastsA.name,
                ) { settings.metroLoopHomePodcastsA = HomeAPodcasts.valueOf(it) }

                homeBarRows(
                    settings = settings,
                    shapeChoices = barShapeChoices,
                    materialId = "metroloopHomeBarMaterialA",
                    material = settings.metroLoopHomeBarMaterialA,
                    materialChoices = barMaterialChoices,
                    openedTabsChoices = openedTabsChoices,
                    onMaterialSelected = { settings.metroLoopHomeBarMaterialA = it },
                )
            }

            HomeStyle.HOME_B -> {
                val themeB = settings.metroLoopHomeThemeB
                choice(
                    id = "metroloopHomeThemeB",
                    title = stringResource(Res.string.metroloop_home_theme),
                    valueLabel = themeChoices.first { it.id == themeB.name }.label,
                    choices = themeChoices,
                    selectedChoiceId = themeB.name,
                ) { settings.metroLoopHomeThemeB = HomeThemeChoice.valueOf(it) }

                if (themeB == HomeThemeChoice.CUSTOM) {
                    homeColorRow(
                        id = "metroloopHomeWallB",
                        title = stringResource(Res.string.metroloop_home_wall),
                        readyColors = WALLS_B.zip(WallBLabels),
                        selectedValue = settings.metroLoopHomeWallB,
                        description = null,
                        onColorSelected = { settings.metroLoopHomeWallB = it },
                    )
                    val wall = parseThemeSeedColor(settings.metroLoopHomeWallB)
                    val accent = parseThemeSeedColor(settings.metroLoopHomeAccentB)
                    val adjustmentNote =
                        when (colorAdjustment(accent, wall, CONTROL_CONTRAST)) {
                            ColorAdjustment.NONE -> null
                            ColorAdjustment.DARKER -> stringResource(Res.string.metroloop_home_accent_darker)
                            ColorAdjustment.LIGHTER -> stringResource(Res.string.metroloop_home_accent_lighter)
                        }
                    homeColorRow(
                        id = "metroloopHomeAccentB",
                        title = stringResource(Res.string.metroloop_home_accent),
                        readyColors = ACCENTS_B.zip(AccentBLabels),
                        selectedValue = settings.metroLoopHomeAccentB,
                        description = adjustmentNote,
                        onColorSelected = { settings.metroLoopHomeAccentB = it },
                    )
                }

                homeBPageRows(settings)

                homeBarRows(
                    settings = settings,
                    shapeChoices = barShapeChoices,
                    materialId = "metroloopHomeBarMaterialB",
                    material = settings.metroLoopHomeBarMaterialB,
                    materialChoices = barMaterialChoices,
                    openedTabsChoices = openedTabsChoices,
                    onMaterialSelected = { settings.metroLoopHomeBarMaterialB = it },
                )
            }
        }
        var picksOpen by rememberSaveable("metroloopHomePicksTest") { mutableStateOf(false) }
        custom(
            id = "metroloopHomePicksTest",
            title = stringResource(Res.string.metroloop_picks_test_title),
        ) {
            Text(
                text = stringResource(Res.string.metroloop_picks_test_title),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { picksOpen = true }
                        .padding(horizontal = 16.dp, vertical = 20.dp),
            )
        }
        if (picksOpen) HomePicksTestDialog(onDismiss = { picksOpen = false })
    }
}

/** Style B's page: the top buttons, how Your Mix looks and, for cubes, what the sides are made of (T49). */
@Composable
private fun SettingsGroupRegistryBuilder.homeBPageRows(settings: Settings) {
    val topChoices =
        listOf(
            SettingsChoice(HomeTopButtons.WITH_NAMES.name, stringResource(Res.string.metroloop_home_top_buttons_with_names)),
            SettingsChoice(HomeTopButtons.ICONS_ONLY.name, stringResource(Res.string.metroloop_home_top_buttons_icons_only)),
        )
    val mixChoices =
        listOf(
            SettingsChoice(HomeMixLook.NAMES.name, stringResource(Res.string.metroloop_home_mix_look_names)),
            SettingsChoice(HomeMixLook.FLOATING.name, stringResource(Res.string.metroloop_home_mix_look_floating)),
            SettingsChoice(HomeMixLook.CUBES.name, stringResource(Res.string.metroloop_home_mix_look_cubes)),
        )
    val sideChoices =
        listOf(
            SettingsChoice(HomeCubeSides.ACRYLIC.name, stringResource(Res.string.metroloop_home_cube_sides_acrylic)),
            SettingsChoice(HomeCubeSides.PLAIN.name, stringResource(Res.string.metroloop_home_cube_sides_plain)),
            SettingsChoice(HomeCubeSides.COVER_ART.name, stringResource(Res.string.metroloop_home_cube_sides_cover_art)),
        )
    val top = settings.metroLoopHomeTopButtonsB
    val mix = settings.metroLoopHomeMixLookB
    val sides = settings.metroLoopHomeCubeSidesB
    choice(
        id = "metroloopHomeTopButtonsB",
        title = stringResource(Res.string.metroloop_home_top_buttons),
        valueLabel = topChoices.first { it.id == top.name }.label,
        choices = topChoices,
        selectedChoiceId = top.name,
    ) { settings.metroLoopHomeTopButtonsB = HomeTopButtons.valueOf(it) }
    choice(
        id = "metroloopHomeMixLookB",
        title = stringResource(Res.string.metroloop_home_mix_look),
        valueLabel = mixChoices.first { it.id == mix.name }.label,
        choices = mixChoices,
        selectedChoiceId = mix.name,
    ) { settings.metroLoopHomeMixLookB = HomeMixLook.valueOf(it) }
    if (mix == HomeMixLook.CUBES) {
        choice(
            id = "metroloopHomeCubeSidesB",
            title = stringResource(Res.string.metroloop_home_cube_sides),
            valueLabel = sideChoices.first { it.id == sides.name }.label,
            choices = sideChoices,
            selectedChoiceId = sides.name,
        ) { settings.metroLoopHomeCubeSidesB = HomeCubeSides.valueOf(it) }
    }
}

@Composable
private fun SettingsGroupRegistryBuilder.homeBarRows(
    settings: Settings,
    shapeChoices: List<SettingsChoice>,
    materialId: String,
    material: HomeBarMaterial,
    materialChoices: List<SettingsChoice>,
    openedTabsChoices: List<SettingsChoice>,
    onMaterialSelected: (HomeBarMaterial) -> Unit,
) {
    val openedTabs = settings.metroLoopHomeOpenedTabs // MetroLoop: T42
    choice(
        id = "metroloopHomeOpenedTabs",
        title = stringResource(Res.string.metroloop_home_opened_tabs),
        description = stringResource(Res.string.metroloop_home_opened_tabs_desc),
        valueLabel = openedTabsChoices.first { it.id == openedTabs.name }.label,
        choices = openedTabsChoices,
        selectedChoiceId = openedTabs.name,
    ) { settings.metroLoopHomeOpenedTabs = OpenedPageTabs.valueOf(it) }
    val barShape = settings.metroLoopHomeBarShape
    choice(
        id = "metroloopHomeBarShape",
        title = stringResource(Res.string.metroloop_home_bar_shape),
        valueLabel = shapeChoices.first { it.id == barShape.name }.label,
        choices = shapeChoices,
        selectedChoiceId = barShape.name,
    ) { settings.metroLoopHomeBarShape = HomeBarShape.valueOf(it) }
    switch(
        id = "metroloopHomeBarNames", // MetroLoop: T48
        title = stringResource(Res.string.metroloop_home_bar_names),
        description = stringResource(Res.string.metroloop_home_bar_names_desc),
        checked = settings.metroLoopHomeBarNames,
    ) { settings.metroLoopHomeBarNames = it }
    choice(
        id = materialId,
        title = stringResource(Res.string.metroloop_home_bar_material),
        // MetroLoop: T41 below Android 12 Frosted and Acrylic cannot blur the page
        description = if (supportsNativeBlur()) null else stringResource(Res.string.metroloop_home_bar_no_blur),
        valueLabel = materialChoices.first { it.id == material.name }.label,
        choices = materialChoices,
        selectedChoiceId = material.name,
    ) { onMaterialSelected(HomeBarMaterial.valueOf(it)) }
}

@Composable
private fun SettingsGroupRegistryBuilder.homeColorRow(
    id: String,
    title: String,
    readyColors: List<Pair<Color, StringResource>>,
    selectedValue: Long,
    description: String?,
    onColorSelected: (Long) -> Unit,
) {
    val anyLabel = stringResource(Res.string.metroloop_home_any_color)
    val currentColor = parseThemeSeedColor(selectedValue)
    val matchedIndex = readyColors.indexOfFirst { it.first == currentColor }
    var pickerOpen by rememberSaveable(id) { mutableStateOf(false) }
    val showPicker = pickerOpen || matchedIndex < 0
    val choices =
        buildList {
            readyColors.forEachIndexed { index, (_, labelRes) ->
                add(SettingsChoice(index.toString(), stringResource(labelRes)))
            }
            add(SettingsChoice(ANY_COLOR_CHOICE_ID, anyLabel))
        }
    val selectedChoiceId = if (showPicker) ANY_COLOR_CHOICE_ID else matchedIndex.toString()
    val valueLabel = choices.first { it.id == selectedChoiceId }.label
    choice(
        id = id,
        title = title,
        description = description,
        valueLabel = valueLabel,
        choices = choices,
        selectedChoiceId = selectedChoiceId,
    ) { picked ->
        if (picked == ANY_COLOR_CHOICE_ID) {
            pickerOpen = true
        } else {
            pickerOpen = false
            picked.toIntOrNull()?.let { index ->
                readyColors.getOrNull(index)?.first?.let { color ->
                    onColorSelected(colorToRgbLong(color))
                }
            }
        }
    }
    if (showPicker) {
        val pickerDesc = description ?: stringResource(Res.string.metroloop_home_any_color_desc)
        custom(
            id = "${id}Picker",
            title = anyLabel,
            description = pickerDesc,
        ) {
            ThemeSeedColorSetting(
                title = title,
                description = pickerDesc,
                selectedValue = selectedValue,
                onColorSelected = onColorSelected,
            )
        }
    }
}

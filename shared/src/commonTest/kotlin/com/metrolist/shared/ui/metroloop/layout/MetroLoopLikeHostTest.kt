/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0.
 */

package com.metrolist.shared.ui.obsidian.layout

import kotlin.test.Test
import kotlin.test.assertEquals

class ObsidianLikeHostTest {
    @Test
    fun topBarHostsTheHeartWhenItIsOnScreen() {
        assertEquals(
            ObsidianLikeHost.TOP_BAR,
            obsidianLikeHost(portrait = true, immersiveCapable = false, lyricsVisible = false),
        )
    }

    @Test
    fun immersiveHidesTheTopBarSoTheTitleRowHostsTheHeart() {
        assertEquals(
            ObsidianLikeHost.TITLE_ROW,
            obsidianLikeHost(portrait = true, immersiveCapable = true, lyricsVisible = false),
        )
    }

    @Test
    fun openLyricsReplaceTheTopBarSoTheTitleRowHostsTheHeart() {
        // The top bar sits in the cover branch of the lyrics toggle: with lyrics open it is not composed at all.
        assertEquals(
            ObsidianLikeHost.TITLE_ROW,
            obsidianLikeHost(portrait = true, immersiveCapable = false, lyricsVisible = true),
        )
        assertEquals(
            ObsidianLikeHost.TITLE_ROW,
            obsidianLikeHost(portrait = true, immersiveCapable = true, lyricsVisible = true),
        )
    }

    @Test
    fun landscapeKeepsMetrolistsOwnLikeButton() {
        for (immersive in listOf(false, true)) {
            for (lyrics in listOf(false, true)) {
                assertEquals(
                    ObsidianLikeHost.NONE,
                    obsidianLikeHost(portrait = false, immersiveCapable = immersive, lyricsVisible = lyrics),
                )
            }
        }
    }

    @Test
    fun titleRowShowsTheHeartBesideThePlayerMenuOnlyWhenItHostsIt() {
        assertEquals(
            listOf(ObsidianTitleAction.LIKE, ObsidianTitleAction.PLAYER_MENU),
            planObsidianTitleActions(isLyricsVisible = false, likeInTitleRow = true),
        )
        assertEquals(
            listOf(
                ObsidianTitleAction.LYRICS_EXPAND,
                ObsidianTitleAction.LYRICS_MENU,
                ObsidianTitleAction.LIKE,
                ObsidianTitleAction.PLAYER_MENU,
            ),
            planObsidianTitleActions(isLyricsVisible = true, likeInTitleRow = true),
        )
        assertEquals(listOf(ObsidianTitleAction.PLAYER_MENU), planObsidianTitleActions(isLyricsVisible = false, likeInTitleRow = false))
    }
}

/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0.
 */

package com.metrolist.shared.ui.metroloop.layout

import kotlin.test.Test
import kotlin.test.assertEquals

class MetroLoopLikeHostTest {
    @Test
    fun topBarHostsTheHeartWhenItIsOnScreen() {
        assertEquals(
            MetroLoopLikeHost.TOP_BAR,
            metroLoopLikeHost(portrait = true, immersiveCapable = false, lyricsVisible = false),
        )
    }

    @Test
    fun immersiveHidesTheTopBarSoTheTitleRowHostsTheHeart() {
        assertEquals(
            MetroLoopLikeHost.TITLE_ROW,
            metroLoopLikeHost(portrait = true, immersiveCapable = true, lyricsVisible = false),
        )
    }

    @Test
    fun openLyricsReplaceTheTopBarSoTheTitleRowHostsTheHeart() {
        // The top bar sits in the cover branch of the lyrics toggle: with lyrics open it is not composed at all.
        assertEquals(
            MetroLoopLikeHost.TITLE_ROW,
            metroLoopLikeHost(portrait = true, immersiveCapable = false, lyricsVisible = true),
        )
        assertEquals(
            MetroLoopLikeHost.TITLE_ROW,
            metroLoopLikeHost(portrait = true, immersiveCapable = true, lyricsVisible = true),
        )
    }

    @Test
    fun landscapeKeepsMetrolistsOwnLikeButton() {
        for (immersive in listOf(false, true)) {
            for (lyrics in listOf(false, true)) {
                assertEquals(
                    MetroLoopLikeHost.NONE,
                    metroLoopLikeHost(portrait = false, immersiveCapable = immersive, lyricsVisible = lyrics),
                )
            }
        }
    }

    @Test
    fun titleRowShowsTheHeartBesideThePlayerMenuOnlyWhenItHostsIt() {
        assertEquals(
            listOf(MetroLoopTitleAction.LIKE, MetroLoopTitleAction.PLAYER_MENU),
            planMetroLoopTitleActions(isLyricsVisible = false, likeInTitleRow = true),
        )
        assertEquals(
            listOf(
                MetroLoopTitleAction.LYRICS_EXPAND,
                MetroLoopTitleAction.LYRICS_MENU,
                MetroLoopTitleAction.LIKE,
                MetroLoopTitleAction.PLAYER_MENU,
            ),
            planMetroLoopTitleActions(isLyricsVisible = true, likeInTitleRow = true),
        )
        assertEquals(listOf(MetroLoopTitleAction.PLAYER_MENU), planMetroLoopTitleActions(isLyricsVisible = false, likeInTitleRow = false))
    }
}

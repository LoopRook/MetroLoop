/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T32: what the Lyrics settings preview shows for each lyrics style, and where the style rows sit (first on Settings > Lyrics, found
 * there by the settings search).
 */

package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.MetroLoopLyricsStyle.FLUID
import com.metrolist.shared.settings.MetroLoopLyricsStyle.KINETIC
import com.metrolist.shared.settings.MetroLoopLyricsStyle.METROLIST
import com.metrolist.shared.settings.MetroLoopLyricsStyle.TIMELINE
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.settings.SettingsChoice
import com.metrolist.shared.ui.settings.SettingsControl
import com.metrolist.shared.ui.settings.SettingsGroupRegistration
import com.metrolist.shared.ui.settings.SettingsItemRegistration
import com.metrolist.shared.ui.settings.SettingsPageId
import com.metrolist.shared.ui.settings.SettingsPageRegistration
import com.metrolist.shared.ui.settings.SettingsTone
import com.metrolist.shared.ui.settings.SettingsUiRegistry
import com.metrolist.shared.ui.settings.prioritized
import com.metrolist.shared.ui.settings.settingsSearchResults
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsPreviewTest {
    private val ready = MetroLoopLyricsStyle.entries.toSet()
    private val synced = listOf(LyricsEntry(time = 0, text = "a"), LyricsEntry(time = 4000, text = "b"))
    private val unsynced = listOf(LyricsEntry(time = 0, text = "a"), LyricsEntry(time = 0, text = "b"))

    @Test
    fun fluidDrawsInThePreviewWhereThePlayerWouldDrawIt() {
        assertTrue(lyricsPreviewDrawsStyle(FLUID, ready, hostIsPhonePortrait = true, synced))
        assertNull(lyricsPreviewNote(FLUID, ready, hostIsPhonePortrait = true))
        // Unsynced lyrics: Metrolist's view, as in the player, and nothing to explain.
        assertFalse(lyricsPreviewDrawsStyle(FLUID, ready, hostIsPhonePortrait = true, unsynced))
        assertNull(lyricsPreviewNote(FLUID, ready, hostIsPhonePortrait = true))
    }

    @Test
    fun kineticAndTimelineKeepMetrolistsPreviewAndSayWhy() {
        for (style in listOf(KINETIC, TIMELINE)) {
            assertFalse(lyricsPreviewDrawsStyle(style, ready, hostIsPhonePortrait = true, synced), style.name)
            assertEquals(LyricsPreviewNote.FULL_SCREEN, lyricsPreviewNote(style, ready, hostIsPhonePortrait = true), style.name)
        }
    }

    @Test
    fun anyOtherWindowShowsMetrolistsPreviewWithTheReason() {
        for (style in listOf(FLUID, KINETIC, TIMELINE)) {
            assertFalse(lyricsPreviewDrawsStyle(style, ready, hostIsPhonePortrait = false, synced), style.name)
            assertEquals(LyricsPreviewNote.NOT_HERE, lyricsPreviewNote(style, ready, hostIsPhonePortrait = false), style.name)
        }
    }

    @Test
    fun metrolistAndStylesWithoutARendererChangeNothing() {
        assertFalse(lyricsPreviewDrawsStyle(METROLIST, ready, hostIsPhonePortrait = true, synced))
        assertNull(lyricsPreviewNote(METROLIST, ready, hostIsPhonePortrait = true))
        assertNull(lyricsPreviewNote(METROLIST, ready, hostIsPhonePortrait = false))
        assertFalse(lyricsPreviewDrawsStyle(FLUID, emptySet(), hostIsPhonePortrait = true, synced))
        assertNull(lyricsPreviewNote(KINETIC, emptySet(), hostIsPhonePortrait = true))
    }

    private fun group(id: String) = SettingsGroupRegistration(id = id, title = id, items = emptyList())

    @Test
    fun theStyleGroupIsFirstOnTheLyricsPage() {
        val registered = listOf("alignment", "behavior", "display", "accessibility", "lyricsAdvanced", "metroloopLyrics").map(::group)
        assertEquals("metroloopLyrics", registered.prioritized(SettingsPageId.LYRICS).first().id)
    }

    @Test
    fun theSearchFindsTheStyleRowsOnTheLyricsPage() {
        val styleRow =
            SettingsItemRegistration(
                id = "metroloopLyricsStyle",
                title = "Lyrics style",
                control = SettingsControl.CHOICE,
                choices = listOf(SettingsChoice("KINETIC", "Kinetic")),
            )
        val blurRow = SettingsItemRegistration(id = "metroloopLyricsBlur", title = "Blur unfocused lines", control = SettingsControl.SWITCH)
        val lyricsPage =
            SettingsPageRegistration(
                id = SettingsPageId.LYRICS,
                title = "Lyrics",
                icon = MetrolistIcons.Outlined.Lyrics,
                tone = SettingsTone.ROSE,
                groups = listOf(SettingsGroupRegistration("metroloopLyrics", "Lyrics", items = listOf(styleRow, blurRow))),
            )
        val registry = SettingsUiRegistry(listOf(lyricsPage), emptyList())
        for (query in listOf("lyrics style", "blur unfocused", "kinetic")) {
            val hits = settingsSearchResults(registry, query, listenTogetherEnabled = false).filter { it.item != null }
            assertTrue(hits.isNotEmpty(), query)
            assertTrue(hits.all { it.page.id == SettingsPageId.LYRICS }, query)
        }
    }
}

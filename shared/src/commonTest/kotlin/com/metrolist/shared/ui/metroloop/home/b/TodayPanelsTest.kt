/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T51: pure placement, tap rules and title fit for "Three for today".
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.metroloop.home.picks.PickKind
import com.metrolist.shared.ui.metroloop.home.picks.PickReason
import com.metrolist.shared.ui.metroloop.home.picks.TodayPick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TodayPanelsTest {
    private val album = AlbumItem(id = "al", title = "Dysmn", thumbnail = null, artists = emptyList())
    private val song = SongItem(id = "s", title = "Feel The Razor", thumbnail = null, artists = emptyList(), album = null)
    private val artist = ArtistItem(id = "ar", title = "North Posse", thumbnail = null)
    private val playlist = PlaylistItem(id = "pl", title = "Mix", thumbnail = null)

    private val nearPick = TodayPick(PickKind.SOMEWHERE_NEAR, album, PickReason.FansAlsoLike("f", "Three 6 Mafia", "Second Window"))
    private val deeperPick = TodayPick(PickKind.GO_DEEPER, album, PickReason.FewSongs("Dysmn", 4))
    private val backPick = TodayPick(PickKind.COME_BACK, song, PickReason.PlayedALot(12))

    @Test
    fun panelsTakeTheMockupPlaces() {
        // Input in PickKind order; output is back-to-front so panel 3 draws over 2 over 1.
        val spots = todayPanels(listOf(deeperPick, nearPick, backPick))
        assertEquals(
            listOf(
                PanelSpot(PickKind.SOMEWHERE_NEAR, 235.4f, 81.1f, 146.3f, 217.5f, -60f, dark = true, titleSp = 24f, picture = 84f),
                PanelSpot(PickKind.GO_DEEPER, 16.0f, 108.9f, 245.5f, 345.7f, 20f, dark = false, titleSp = 52f, picture = 206f),
                PanelSpot(PickKind.COME_BACK, 185.0f, 406.1f, 199.8f, 160.2f, 80f, dark = false, titleSp = 27f, picture = 62f),
            ),
            spots,
        )
    }

    @Test
    fun aMissingPickLeavesItsPlaceEmpty() {
        val full = todayPanels(listOf(nearPick, deeperPick, backPick))
        val withoutBack = todayPanels(listOf(nearPick, deeperPick))
        assertEquals(2, withoutBack.size)
        assertEquals(full.take(2), withoutBack)
        assertTrue(todayPanels(emptyList()).isEmpty())
    }

    @Test
    fun tapsFollowTheDesignDoc() {
        assertEquals(TodayTap.OPEN_ALBUM, todayTap(TodayPick(PickKind.GO_DEEPER, album, PickReason.FewSongs("Dysmn", 4))))
        assertEquals(
            TodayTap.OPEN_ALBUM,
            todayTap(TodayPick(PickKind.SOMEWHERE_NEAR, album, PickReason.FansAlsoLike("f", "Fav", "Other"))),
        )
        assertEquals(TodayTap.PLAY_SONG, todayTap(TodayPick(PickKind.COME_BACK, song, PickReason.PlayedALot(9))))
        assertEquals(
            TodayTap.PLAY_SONG,
            todayTap(TodayPick(PickKind.SOMEWHERE_NEAR, song, PickReason.FansAlsoLike("f", "Fav", "Other"))),
        )
        assertEquals(TodayTap.OPEN_ARTIST, todayTap(TodayPick(PickKind.SOMEWHERE_NEAR, artist, PickReason.LikedNotRecent)))
        assertEquals(TodayTap.OPEN_PLAYLIST, todayTap(TodayPick(PickKind.COME_BACK, playlist, PickReason.YouTubeForgotten)))
    }

    @Test
    fun panelTitlesFitTheirPanel() {
        val panel1 = todayPanels(listOf(nearPick)).single()
        val innerWidth = panel1.w - 40f - 16f
        val longTitle = "A Very Long Album Name That Keeps Going!"
        assertEquals(40, longTitle.length)

        // Fake measure: two lines at 0.58 * sp per character.
        fun fitsInTwoLines(
            title: String,
            sp: Float,
        ): Boolean = title.length * sp * 0.58f <= innerWidth * 2f

        val longFit = fitPanelTitle(panel1) { sp -> fitsInTwoLines(longTitle, sp) }
        assertEquals(16f, longFit.sp)
        assertTrue(longFit.ellipsize)

        val shortFit = fitPanelTitle(panel1) { sp -> fitsInTwoLines("Hi", sp) }
        assertEquals(24f, shortFit.sp)
        assertFalse(shortFit.ellipsize)
        assertTrue(shortFit.sp <= panel1.titleSp)
    }

    @Test
    fun narrowScreenAtLargeTextDropsTitleToOneLine() {
        val fontScale = 1.3f
        val narrowScale = homeBMetrics(320f).scale
        val panel1 = todayPanels(listOf(nearPick)).single()

        fun fakeMeasure(
            title: String,
            widthDp: Float,
            sp: Float,
            maxLines: Int,
            lineHeightFactor: Float,
        ): TitleMeasure {
            val lineH = sp * lineHeightFactor * fontScale
            val charsPerLine = (widthDp / (sp * fontScale * 0.58f)).toInt().coerceAtLeast(1)
            val neededLines = (title.length + charsPerLine - 1) / charsPerLine
            val drawnLines = neededLines.coerceAtMost(maxLines)
            return TitleMeasure(height = drawnLines * lineH, overflow = neededLines > maxLines)
        }

        // Panel 1 on 320 dp at 1.3x text with a three-line reason: two 16 sp lines would overlap the reason.
        val reasonHeight3 = 11.5f * 1.35f * fontScale * 3f
        val panelAvailable = (panel1.h - panel1.picture - 15f - 9f - 4f) * narrowScale - reasonHeight3
        val panelOneLineFloor = PANEL_TITLE_MIN_SP * 0.92f * fontScale
        val panelWidth = (panel1.w - 40f - 16f) * narrowScale
        val panelFit =
            fitTitleForBudget(panel1.titleSp, PANEL_TITLE_MIN_SP, 1f, PANEL_TITLE_MAX_LINES, panelAvailable, panelOneLineFloor) { sp, max ->
                fakeMeasure("Second Window Extended", panelWidth, sp, max, 0.92f)
            }
        assertEquals(PANEL_TITLE_MIN_SP, panelFit.sp)
        assertEquals(1, panelFit.maxLines)
        assertTrue(panelFit.ellipsize)
        assertTrue(panelFit.maxLines * panelOneLineFloor <= panelAvailable)

        // New-this-week caption on 320 dp at 1.3x text with a two-line reason: drops to one line cleanly.
        val capReasonHeight2 = 11.5f * 1.3f * fontScale * 2f
        val capAvailable = (116f - 14f - 12f - 4f) * narrowScale - capReasonHeight2
        val capOneLineFloor = 16f * 0.98f * fontScale
        val capWidth = (196f - 30f) * narrowScale
        val capFit =
            fitTitleForBudget(25f, 16f, 1f, 2, capAvailable, capOneLineFloor) { sp, max ->
                fakeMeasure("A Very Long Release Title", capWidth, sp, max, 0.98f)
            }
        assertEquals(16f, capFit.sp)
        assertEquals(1, capFit.maxLines)
        assertTrue(capFit.ellipsize)
        assertTrue(capFit.maxLines * capOneLineFloor <= capAvailable)

        // At 392 dp design width with 1.3x text, Panel 1 still has vertical budget for two lines.
        val wideAvailable = (panel1.h - panel1.picture - 15f - 9f - 4f) - reasonHeight3
        val wideFit =
            fitTitleForBudget(panel1.titleSp, PANEL_TITLE_MIN_SP, 1f, PANEL_TITLE_MAX_LINES, wideAvailable, panelOneLineFloor) { sp, max ->
                fakeMeasure("Second Window", panel1.w - 56f, sp, max, 0.92f)
            }
        assertEquals(2, wideFit.maxLines)
        assertTrue(wideFit.maxLines * panelOneLineFloor <= wideAvailable)
    }
}

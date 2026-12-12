/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: the pure numbers behind style B's page: scale, tilt, text fit and where each part sits.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.ui.unit.dp
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.HomeTopButtons
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.picks.KnownArtist
import com.metrolist.shared.ui.metroloop.home.picks.NewRelease
import com.metrolist.shared.ui.metroloop.home.picks.PickKind
import com.metrolist.shared.ui.metroloop.home.picks.PickReason
import com.metrolist.shared.ui.metroloop.home.picks.ReleaseReason
import com.metrolist.shared.ui.metroloop.home.picks.TodayPick
import com.metrolist.shared.ui.metroloop.home.picks.WebStop
import com.metrolist.shared.ui.metroloop.home.picks.YourMix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeBMetricsTest {
    private val song = SongItem(id = "s", title = "Song", thumbnail = null, artists = emptyList(), album = null)
    private val artist = ArtistItem(id = "a", title = "Artist", thumbnail = null)
    private val otherArtist = ArtistItem(id = "b", title = "Other Artist", thumbnail = null)
    private val album = AlbumItem(id = "al", title = "Album", thumbnail = null, artists = emptyList())

    private val full =
        HomePicksState(
            mix = YourMix(leaderId = "a", songs = listOf(song), newIds = emptySet()),
            today = listOf(TodayPick(PickKind.GO_DEEPER, album, PickReason.LikedNotRecent)),
            releases = listOf(NewRelease(album, ReleaseReason.ON_YOUTUBE_MUSIC, artistId = null, artist = null)),
            web = WebStop(centre = artist, around = listOf(otherArtist)),
        )

    @Test
    fun scenesScaleWithTheScreen() {
        assertEquals(1f, homeBMetrics(392f).scale)
        assertEquals(232.dp, homeBMetrics(392f).dp(232f))
        assertEquals(412.dp, homeBMetrics(412f).dp(392f))
    }

    @Test
    fun tiltFollowsTheMockup() {
        assertEquals(0.57f, sceneTiltX(0f, 692f, 0f, true), 0.01f)
        assertEquals(9f, sceneTiltX(0f, 692f, 506f, true), 0.01f)
        assertEquals(-9f, sceneTiltX(692f, 590f, 0f, true), 0.01f)
        assertEquals(0f, sceneTiltX(692f, 590f, 607f, true), 0.01f)
    }

    @Test
    fun noTiltWhenAnimationsAreOff() {
        assertEquals(0f, sceneTiltX(0f, 692f, 506f, false))
        assertEquals(0f, sceneTiltX(692f, 590f, 0f, false))
    }

    @Test
    fun fitTextSizeStopsAtTheFloor() {
        assertEquals(28f, fitTextSize(54f, 24f, 2f) { it < 30f })
        assertEquals(24f, fitTextSize(54f, 24f, 2f) { false })
        assertEquals(54f, fitTextSize(54f, 24f, 2f) { true })
    }

    @Test
    fun sectionsMatchTheMockup() {
        val s = homeBSections(full, HomeTopButtons.WITH_NAMES)
        assertEquals(
            listOf(
                HomeBSection(HomeBPart.MIX, 0f, 692f),
                HomeBSection(HomeBPart.TODAY, 692f, 590f),
                HomeBSection(HomeBPart.NEW, 1292f, 480f),
                HomeBSection(HomeBPart.WEB, 1738f, 546f),
            ),
            s,
        )
    }

    @Test
    fun iconsOnlyMovesThePageUp() {
        val with = homeBSections(full, HomeTopButtons.WITH_NAMES)
        val icons = homeBSections(full, HomeTopButtons.ICONS_ONLY)
        assertEquals(with.size, icons.size)
        with.zip(icons).forEach { (a, b) ->
            assertEquals(a.top - 46f, b.top)
            assertEquals(a.height, b.height)
        }
    }

    @Test
    fun emptyPartsAreLeftOut() {
        val noToday = homeBSections(full.copy(today = emptyList()), HomeTopButtons.WITH_NAMES)
        assertEquals(listOf(HomeBPart.MIX, HomeBPart.NEW, HomeBPart.WEB), noToday.map { it.part })
        assertEquals(702f, noToday.first { it.part == HomeBPart.NEW }.top)
        assertEquals(1148f, noToday.first { it.part == HomeBPart.WEB }.top)
        assertTrue(homeBSections(HomePicksState(), HomeTopButtons.WITH_NAMES).isEmpty())
    }

    @Test
    fun topRowIsNeverOverAPart() {
        val noMix = full.copy(mix = null)
        for (top in HomeTopButtons.entries) {
            val shift = if (top == HomeTopButtons.ICONS_ONLY) 46f else 0f
            val first = homeBSections(noMix, top).first()
            assertEquals(HomeBPart.TODAY, first.part)
            assertEquals(92f - shift, first.top)
            assertEquals(92f - shift, homeBSections(HomePicksState(web = full.web), top).first().top)
        }
        assertEquals(1138f, homeBSections(noMix, HomeTopButtons.WITH_NAMES).first { it.part == HomeBPart.WEB }.top)
    }

    @Test
    fun theWebOnlyOverlapsNewWhenNewIsThere() {
        val noReleases = homeBSections(full.copy(releases = emptyList()), HomeTopButtons.WITH_NAMES)
        assertEquals(1282f, noReleases.first { it.part == HomeBPart.WEB }.top)
        val iconsNoToday = homeBSections(full.copy(today = emptyList()), HomeTopButtons.ICONS_ONLY)
        assertEquals(656f, iconsNoToday.first { it.part == HomeBPart.NEW }.top)
    }

    @Test
    fun theLayoutIsHeldWhileLoading() {
        val before = homeBSections(full.copy(mix = null), HomeTopButtons.WITH_NAMES)
        val held = stableSections(before, full, HomeTopButtons.WITH_NAMES, loading = true)
        assertEquals(before, held)
        val after = stableSections(before, full, HomeTopButtons.WITH_NAMES, loading = false)
        assertEquals(homeBSections(full, HomeTopButtons.WITH_NAMES), after)
    }

    @Test
    fun theFirstStateIsTakenEvenWhileLoading() {
        val first = stableSections(null, full.copy(mix = null), HomeTopButtons.WITH_NAMES, loading = true)
        assertEquals(listOf(HomeBPart.MIX, HomeBPart.TODAY, HomeBPart.NEW, HomeBPart.WEB), first.map { it.part })
        val saved = stableSections(emptyList(), full, HomeTopButtons.WITH_NAMES, loading = true)
        assertEquals(homeBSections(full, HomeTopButtons.WITH_NAMES), saved)
    }

    @Test
    fun theMixSlotIsReservedWhileTheFirstRefreshRunsWithNothing() {
        val reserved = stableSections(null, HomePicksState(loading = true), HomeTopButtons.WITH_NAMES, loading = true)
        assertEquals(listOf(HomeBSection(HomeBPart.MIX, 0f, 692f)), reserved)
        assertTrue(drawnSections(reserved, HomePicksState(loading = true)).isEmpty())
        assertTrue(stableSections(null, HomePicksState(), HomeTopButtons.WITH_NAMES, loading = false).isEmpty())
    }

    @Test
    fun dataInAHeldSlotDrawsAndDataWithoutASlotWaits() {
        val layout = homeBSections(full.copy(mix = null), HomeTopButtons.WITH_NAMES)
        assertEquals(listOf(HomeBPart.TODAY, HomeBPart.NEW, HomeBPart.WEB), drawnSections(layout, full).map { it.part })
        val reserved = listOf(HomeBSection(HomeBPart.MIX, 0f, 692f))
        assertEquals(listOf(HomeBPart.MIX), drawnSections(reserved, full).map { it.part })
        assertTrue(drawnSections(layout, full.copy(today = emptyList())).none { it.part == HomeBPart.TODAY })
    }

    private val knownArtist = KnownArtist("UCa", "Artist", null, 5, 5, 1)

    @Test
    fun leadersAloneKeepTheMixPart() {
        val onlyLeaders = HomePicksState(leaders = listOf(knownArtist))
        assertTrue(homeBPartHasData(HomeBPart.MIX, onlyLeaders))
        assertEquals(listOf(HomeBSection(HomeBPart.MIX, 0f, 692f)), homeBSections(onlyLeaders, HomeTopButtons.WITH_NAMES))
        // The mix going away while a new leader's radio is asked for does not take the part away.
        assertTrue(homeBPartHasData(HomeBPart.MIX, full.copy(mix = null, leaders = listOf(knownArtist))))
    }

    @Test
    fun noLeaderHidesTheMix() {
        assertTrue(!homeBPartHasData(HomeBPart.MIX, HomePicksState()))
        assertTrue(homeBSections(HomePicksState(), HomeTopButtons.WITH_NAMES).isEmpty())
        assertTrue(homeBPartHasData(HomeBPart.MIX, full), "a mix alone still shows its numbers")
    }

    @Test
    fun theStatusBarIsPartOfTheDesignsTopBand() {
        // 44 design units are the status bar: a taller bar only moves the page by the difference.
        assertEquals(0f, statusShiftDp(42f, 412f / 392f), 0.001f)
        assertEquals(0f, statusShiftDp(44f, 1f), 0.001f)
        assertEquals(6f, statusShiftDp(50f, 1f), 0.001f)
        assertEquals(0f, statusShiftDp(0f, 1f), 0.001f)
        assertEquals(0f, statusShiftDp(50f, 1.5f), 0.001f)
    }

    @Test
    fun webWithNoAroundIsHidden() {
        val emptyAround = full.copy(web = WebStop(centre = artist, around = emptyList()))
        assertTrue(!homeBPartHasData(HomeBPart.WEB, emptyAround))
        assertTrue(homeBSections(emptyAround, HomeTopButtons.WITH_NAMES).none { it.part == HomeBPart.WEB })

        val onlyCentreAndBlank =
            full.copy(
                web =
                    WebStop(
                        centre = artist,
                        around = listOf(artist, ArtistItem(id = "", title = "Blank", thumbnail = null)),
                    ),
            )
        assertTrue(!homeBPartHasData(HomeBPart.WEB, onlyCentreAndBlank))
        assertTrue(homeBSections(onlyCentreAndBlank, HomeTopButtons.WITH_NAMES).none { it.part == HomeBPart.WEB })

        assertTrue(homeBPartHasData(HomeBPart.WEB, full))
    }

    @Test
    fun iconsOnlyDrawnPositionsMoveEverythingUp46() {
        val withLayout = homeBSections(full, HomeTopButtons.WITH_NAMES)
        val iconsLayout = homeBSections(full, HomeTopButtons.ICONS_ONLY)
        val withDrawn = homeBPagePlacement(withLayout, full, HomeTopButtons.WITH_NAMES, statusInsetDp = 44f, scale = 1f)
        val iconsDrawn = homeBPagePlacement(iconsLayout, full, HomeTopButtons.ICONS_ONLY, statusInsetDp = 44f, scale = 1f)

        assertEquals(withDrawn.sections.size, iconsDrawn.sections.size)
        withDrawn.sections.zip(iconsDrawn.sections).forEach { (a, b) ->
            assertEquals(a.section.part, b.section.part)
            assertEquals(a.top - 46f, b.top, 0.001f)
        }
        assertEquals(-46f, iconsDrawn.sections.first { it.section.part == HomeBPart.MIX }.top, 0.001f)
        assertEquals(withDrawn.contentEnd - 46f, iconsDrawn.contentEnd, 0.001f)
        assertEquals(44f, withDrawn.topRowTop, 0.001f)
        assertEquals(60f, iconsDrawn.topRowTop, 0.001f)
    }

    @Test
    fun statusBarShiftMovesDrawnPositionsAndTiltOrigin() {
        val layout = homeBSections(full, HomeTopButtons.WITH_NAMES)
        val baseline = homeBPagePlacement(layout, full, HomeTopButtons.WITH_NAMES, statusInsetDp = 44f, scale = 1f)
        val tallBar = homeBPagePlacement(layout, full, HomeTopButtons.WITH_NAMES, statusInsetDp = 60f, scale = 1f)

        assertEquals(0f, baseline.statusShift, 0.001f)
        assertEquals(16f, tallBar.statusShift, 0.001f)
        baseline.sections.zip(tallBar.sections).forEach { (a, b) ->
            assertEquals(a.top + 16f, b.top, 0.001f)
        }
        assertEquals(baseline.topRowTop + 16f, tallBar.topRowTop, 0.001f)
        assertEquals(baseline.contentEnd + 16f, tallBar.contentEnd, 0.001f)

        val mixBase = baseline.sections.first { it.section.part == HomeBPart.MIX }
        val mixShifted = tallBar.sections.first { it.section.part == HomeBPart.MIX }
        // At scroll 0, Mix at top 0 leans +34/60 = +0.567 deg; shifted down 16 it leans +18/60 = +0.30 deg.
        assertEquals(0.567f, sceneTiltX(mixBase.top, mixBase.section.height, 0f, animationsOn = true), 0.01f)
        assertEquals(0.30f, sceneTiltX(mixShifted.top, mixShifted.section.height, 0f, animationsOn = true), 0.01f)

        val pixel = homeBPagePlacement(layout, full, HomeTopButtons.WITH_NAMES, statusInsetDp = 42f, scale = 412f / 392f)
        assertEquals(0f, pixel.statusShift, 0.001f)
    }

    @Test
    fun iconsOnlyWithTallStatusBarCombinesBothShifts() {
        val layout = homeBSections(full, HomeTopButtons.ICONS_ONLY)
        val placed = homeBPagePlacement(layout, full, HomeTopButtons.ICONS_ONLY, statusInsetDp = 60f, scale = 1f)

        assertEquals(16f, placed.statusShift, 0.001f)
        val mix = placed.sections.first { it.section.part == HomeBPart.MIX }
        assertEquals(-30f, mix.top, 0.001f)
        assertEquals(662f, placed.sections.first { it.section.part == HomeBPart.TODAY }.top, 0.001f)
        assertEquals(1262f, placed.sections.first { it.section.part == HomeBPart.NEW }.top, 0.001f)
        assertEquals(1708f, placed.sections.first { it.section.part == HomeBPart.WEB }.top, 0.001f)
        assertEquals(76f, placed.topRowTop, 0.001f)
        assertEquals(2254f, placed.contentEnd, 0.001f)
        // Mix at top -30, scroll 0: o = (-30 + 346 - 380) / 420 = -64/420 -> tilt = +64/60 = +1.067 deg.
        assertEquals(1.067f, sceneTiltX(mix.top, mix.section.height, 0f, animationsOn = true), 0.01f)
    }

    @Test
    fun artistInitialTakesFirstLetterOrDigit() {
        assertEquals("A", artistCoverInitial("artist"))
        assertEquals("B", artistCoverInitial("  Beta"))
        assertEquals("5", artistCoverInitial("50 Cent"))
        assertEquals("A", artistCoverInitial("(Alpha) Group"))
        assertEquals("B", artistCoverInitial("\$beta"))
        assertEquals("É", artistCoverInitial("élan"))
        assertEquals("", artistCoverInitial("!!!"))
        assertEquals("", artistCoverInitial("\uD83C\uDFB5\uD83C\uDFB6"))
        assertEquals("", artistCoverInitial(""))
        assertEquals("", artistCoverInitial("   "))
    }
}

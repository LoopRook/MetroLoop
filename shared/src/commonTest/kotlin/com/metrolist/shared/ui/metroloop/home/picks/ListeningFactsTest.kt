/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T43: what counts as a song the owner knows, and how a grouped YouTube date is read.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListeningFactsTest {
    @Test
    fun likedButNeverPlayedIsKnown() {
        val liked = song("audio", "Song", "A")
        val facts = facts(listOf(known(liked, liked = true)))
        assertTrue(facts.knows(liked))
        assertTrue(facts.knows(song("other", "Song", "A")))
        assertTrue(facts.knowsArtist("UCA", "A"))
        assertFalse(facts.knows(song("other", "Different", "A")))
    }

    @Test
    fun sameSongUnderAnotherIdIsKnown() {
        val facts = facts(listOf(known(song("audio", "Song", "A"))))
        assertTrue(facts.knows(song("video", "Song (Official Video)", "A")))
        assertEquals("audio", facts.song(song("video", "Song (Official Video)", "A"))?.song?.id)
    }

    @Test
    fun sameTitleByAnotherArtistIsNotKnown() {
        val facts = facts(listOf(known(song("audio", "Song", "A"))))
        assertFalse(facts.knows(song("video", "Song", "B")))
    }

    @Test
    fun remixAndLiveAreDifferentSongs() {
        val facts = facts(listOf(known(song("audio", "Song", "A"))))
        assertFalse(facts.knows(song("live", "Song (Live)", "A")))
        assertFalse(facts.knows(song("remix", "Song (X Remix)", "A")))
        assertTrue(facts.knows(song("remastered", "Song (Remastered)", "A")))
    }

    @Test
    fun artistsAreKnownByNameToo() {
        val facts =
            facts(
                songs = emptyList(),
                artists = desiredArtists("A") + KnownArtist("", "B", null, 0, 0, 3),
            )
        assertTrue(facts.knowsArtist("UCA", "A"))
        assertTrue(facts.knowsArtist(null, " b "))
        assertTrue(facts.knowsArtist("", "B"))
        assertFalse(facts.knowsArtist("UCC", "C"))
    }

    @Test
    fun aMonthGroupedPlayIsDatedAsLateAsPossible() {
        val now = 1_800_000_000_000L
        val stored = 1_793_000_000_000L
        assertEquals(stored, latestPossiblePlayAt(stored, grouped = false, now))
        assertEquals(stored + 31L * DAY_MS, latestPossiblePlayAt(stored, grouped = true, now))
        assertEquals(stored + 31L * DAY_MS, latestPossiblePlayAt(stored, grouped = true, now = stored + 31L * DAY_MS + 1))
        assertEquals(stored + 10L * DAY_MS, latestPossiblePlayAt(stored, grouped = true, now = stored + 10L * DAY_MS))
    }

    @Test
    fun anEmptyHistoryHasNoCoveredSince() {
        assertEquals(null, facts(emptyList()).coveredSince)
    }

    @Test
    fun artistWithoutPictureTakesTheirSongCover() {
        val artist = KnownArtist("UCA", "A", null, plays90 = 5, songsPlayed90 = 3, likedSongs = 1)
        val featuredMorePlays =
            known(
                songWithCover("s1", "Featured", "https://cover.test/featured", "B", "A"),
                plays = 20,
                liked = true,
                latestPossiblePlay = 9_000L,
            )
        val primaryFewerPlays =
            known(
                songWithCover("s2", "Primary Low", "https://cover.test/low", "A"),
                plays = 2,
                liked = true,
                latestPossiblePlay = 5_000L,
            )
        val primaryMostPlays =
            known(
                songWithCover("s3", "Primary High", "https://cover.test/high", "A"),
                plays = 5,
                liked = false,
                latestPossiblePlay = 1_000L,
            )
        val primaryNoCover =
            known(
                songWithCover("s4", "Primary No Cover", null, "A"),
                plays = 50,
                liked = true,
                latestPossiblePlay = 10_000L,
            )
        val filled =
            fillArtistThumbnails(
                listOf(artist),
                listOf(featuredMorePlays, primaryFewerPlays, primaryMostPlays, primaryNoCover),
            )
        assertEquals("https://cover.test/high", filled.single().thumbnail)

        // Tie on plays: liked wins over unliked.
        val unlikedRecent =
            known(
                songWithCover("s5", "Unliked", "https://cover.test/unliked", "A"),
                plays = 3,
                liked = false,
                latestPossiblePlay = 8_000L,
            )
        val likedOlder =
            known(
                songWithCover("s6", "Liked", "https://cover.test/liked", "A"),
                plays = 3,
                liked = true,
                latestPossiblePlay = 2_000L,
            )
        assertEquals(
            "https://cover.test/liked",
            fillArtistThumbnails(listOf(artist), listOf(unlikedRecent, likedOlder)).single().thumbnail,
        )

        // Tie on plays and liked: most recent wins.
        val older =
            known(
                songWithCover("s7", "Older", "https://cover.test/older", "A"),
                plays = 3,
                liked = true,
                latestPossiblePlay = 2_000L,
            )
        val newer =
            known(
                songWithCover("s8", "Newer", "https://cover.test/newer", "A"),
                plays = 3,
                liked = true,
                latestPossiblePlay = 7_000L,
            )
        assertEquals(
            "https://cover.test/newer",
            fillArtistThumbnails(listOf(artist), listOf(older, newer)).single().thumbnail,
        )

        // When no song has the artist first, fall back to a featured song's cover.
        assertEquals(
            "https://cover.test/featured",
            fillArtistThumbnails(listOf(artist), listOf(featuredMorePlays, primaryNoCover)).single().thumbnail,
        )

        // An artist without an id matches by cleaned name.
        val idlessArtist = KnownArtist("", "Alpha", null, plays90 = 2, songsPlayed90 = 1, likedSongs = 0)
        val byNameSong = known(SongItem("s9", "Named", "https://cover.test/named", listOf(ArtistTiny(null, "  alpha ")), null), plays = 1)
        assertEquals(
            "https://cover.test/named",
            fillArtistThumbnails(listOf(idlessArtist), listOf(byNameSong)).single().thumbnail,
        )
    }

    @Test
    fun artistPictureWinsOverSongCover() {
        val artist = KnownArtist("UCA", "A", "https://artist.test/avatar", plays90 = 5, songsPlayed90 = 1, likedSongs = 1)
        val track = known(songWithCover("s1", "Track", "https://cover.test/track", "A"), plays = 10, liked = true)
        val filled = fillArtistThumbnails(listOf(artist), listOf(track))
        assertEquals("https://artist.test/avatar", filled.single().thumbnail)
    }

    @Test
    fun noSongNoPicture() {
        val artist = KnownArtist("UCA", "A", null, plays90 = 5, songsPlayed90 = 1, likedSongs = 0)
        assertEquals(null, fillArtistThumbnails(listOf(artist), emptyList()).single().thumbnail)
        val noCoverSong = known(songWithCover("s1", "No Cover", null, "A"), plays = 10, liked = true)
        val otherArtistSong = known(songWithCover("s2", "Other", "https://cover.test/other", "B"), plays = 10, liked = true)
        assertEquals(null, fillArtistThumbnails(listOf(artist), listOf(noCoverSong, otherArtistSong)).single().thumbnail)
    }

    private fun facts(
        songs: List<KnownSong>,
        artists: List<KnownArtist> = desiredArtists("A"),
        coveredSince: Long? = null,
    ) = ListeningFacts(songs, artists, coveredSince)
}

internal fun song(
    id: String,
    title: String,
    vararg artists: String,
): SongItem = SongItem(id, title, null, artists.map { ArtistTiny("UC$it", it) }, null)

private fun songWithCover(
    id: String,
    title: String,
    thumbnail: String?,
    vararg artists: String,
): SongItem = SongItem(id, title, thumbnail, artists.map { ArtistTiny("UC$it", it) }, null)

internal fun desiredArtists(vararg names: String): List<KnownArtist> = names.map { KnownArtist("UC$it", it, null, 0, 0, 0) }

internal fun known(
    song: SongItem,
    plays: Int = 0,
    liked: Boolean = false,
    downloaded: Boolean = false,
    ids: Set<String> = setOf(song.id),
    latestPossiblePlay: Long? = null,
): KnownSong = KnownSong(song, ids, plays, latestPossiblePlay, liked, downloaded)

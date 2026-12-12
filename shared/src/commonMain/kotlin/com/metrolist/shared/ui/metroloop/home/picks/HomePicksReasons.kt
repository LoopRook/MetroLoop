/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T51: approved reason texts for "Three for today" and "New this week", shared between the debug picks page and Home.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_pick_fans_also_like
import com.metrolist.shared.generated.resources.metroloop_pick_few_songs
import com.metrolist.shared.generated.resources.metroloop_pick_from_recap
import com.metrolist.shared.generated.resources.metroloop_pick_liked_not_recent
import com.metrolist.shared.generated.resources.metroloop_pick_played_a_lot
import com.metrolist.shared.generated.resources.metroloop_pick_youtube_forgotten
import com.metrolist.shared.generated.resources.metroloop_release_reason_liked_songs
import com.metrolist.shared.generated.resources.metroloop_release_reason_on_youtube
import com.metrolist.shared.generated.resources.metroloop_release_reason_played
import com.metrolist.shared.generated.resources.metroloop_release_reason_played_a_lot
import com.metrolist.shared.generated.resources.metroloop_release_reason_similar
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Plain reason line for a "Three for today" pick, using the approved strings from T44. */
@Composable
fun PickReason.describe(): String =
    when (this) {
        is PickReason.FewSongs -> pluralStringResource(Res.plurals.metroloop_pick_few_songs, songs, songs, artist)
        is PickReason.FansAlsoLike -> stringResource(Res.string.metroloop_pick_fans_also_like, favourite, artist)
        is PickReason.PlayedALot -> stringResource(Res.string.metroloop_pick_played_a_lot)
        is PickReason.FromRecap -> stringResource(Res.string.metroloop_pick_from_recap, year)
        PickReason.YouTubeForgotten -> stringResource(Res.string.metroloop_pick_youtube_forgotten)
        PickReason.LikedNotRecent -> stringResource(Res.string.metroloop_pick_liked_not_recent)
    }

/** Plain reason line for a "New this week" release, using the approved strings from T45. */
@Composable
fun NewRelease.describe(): String =
    when (reason) {
        ReleaseReason.YOU_PLAY_A_LOT -> {
            stringResource(Res.string.metroloop_release_reason_played_a_lot, artist.orEmpty())
        }

        ReleaseReason.YOU_PLAYED -> {
            stringResource(Res.string.metroloop_release_reason_played, artist.orEmpty())
        }

        ReleaseReason.YOU_LIKED_SONGS -> {
            stringResource(Res.string.metroloop_release_reason_liked_songs, artist.orEmpty())
        }

        ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY -> {
            stringResource(
                Res.string.metroloop_release_reason_similar,
                artist.orEmpty(),
                album.artists
                    .firstOrNull()
                    ?.name
                    .orEmpty(),
            )
        }

        ReleaseReason.ON_YOUTUBE_MUSIC -> {
            stringResource(Res.string.metroloop_release_reason_on_youtube)
        }
    }

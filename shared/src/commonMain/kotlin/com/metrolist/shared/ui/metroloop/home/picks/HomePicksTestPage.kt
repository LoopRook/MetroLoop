/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T47: a plain list of today's picks for the lead to read against the real history. Debug builds only, and it plays
 * nothing: it only asks the picks service what it has.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_pick_fans_also_like
import com.metrolist.shared.generated.resources.metroloop_pick_few_songs
import com.metrolist.shared.generated.resources.metroloop_pick_from_recap
import com.metrolist.shared.generated.resources.metroloop_pick_liked_not_recent
import com.metrolist.shared.generated.resources.metroloop_pick_played_a_lot
import com.metrolist.shared.generated.resources.metroloop_pick_youtube_forgotten
import com.metrolist.shared.generated.resources.metroloop_picks_close
import com.metrolist.shared.generated.resources.metroloop_picks_come_back
import com.metrolist.shared.generated.resources.metroloop_picks_day
import com.metrolist.shared.generated.resources.metroloop_picks_empty
import com.metrolist.shared.generated.resources.metroloop_picks_go_deeper
import com.metrolist.shared.generated.resources.metroloop_picks_leaders
import com.metrolist.shared.generated.resources.metroloop_picks_mix
import com.metrolist.shared.generated.resources.metroloop_picks_new
import com.metrolist.shared.generated.resources.metroloop_picks_not_today
import com.metrolist.shared.generated.resources.metroloop_picks_refresh
import com.metrolist.shared.generated.resources.metroloop_picks_releases
import com.metrolist.shared.generated.resources.metroloop_picks_sample
import com.metrolist.shared.generated.resources.metroloop_picks_somewhere_near
import com.metrolist.shared.generated.resources.metroloop_picks_test_title
import com.metrolist.shared.generated.resources.metroloop_picks_today
import com.metrolist.shared.generated.resources.metroloop_picks_used
import com.metrolist.shared.generated.resources.metroloop_picks_web
import com.metrolist.shared.generated.resources.metroloop_release_reason_liked_songs
import com.metrolist.shared.generated.resources.metroloop_release_reason_on_youtube
import com.metrolist.shared.generated.resources.metroloop_release_reason_played
import com.metrolist.shared.generated.resources.metroloop_release_reason_played_a_lot
import com.metrolist.shared.generated.resources.metroloop_release_reason_similar
import com.metrolist.shared.model.SongItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform
import kotlin.time.Clock

/** The debug sheet: one row opens it from Settings > Appearance > Home page. */
@Composable
fun HomePicksTestDialog(onDismiss: () -> Unit) {
    if (!BuildConfig.DEBUG) return
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(Res.string.metroloop_picks_test_title), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onDismiss) { Text(stringResource(Res.string.metroloop_picks_close)) }
                }
                HomePicksTestPage(modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun HomePicksTestPage(modifier: Modifier = Modifier) {
    if (!BuildConfig.DEBUG) return
    val database = remember { KoinPlatform.getKoinOrNull()?.getOrNull<MusicDatabase>() } ?: return
    val scope = rememberCoroutineScope()
    val picks =
        remember(database) {
            HomePicks(
                source = YouTubeHomePicksSource(database),
                clock = Clock.System,
                zone = { TimeZone.currentSystemDefault() },
                scope = scope,
            )
        }
    val state by picks.state.collectAsState()
    LaunchedEffect(picks) { picks.refresh() }
    HomePicksList(state, picks, scope, modifier)
}

@Composable
private fun HomePicksList(
    state: HomePicksState,
    picks: HomePicks,
    scope: CoroutineScope,
    modifier: Modifier,
) {
    val empty =
        state.leaders.isEmpty() && state.mix == null && state.today.isEmpty() && state.used.isEmpty() &&
            state.releases.isEmpty() && state.web == null
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(Res.string.metroloop_picks_day, state.day?.toString().orEmpty()))
                TextButton(onClick = { scope.launch { picks.refresh() } }) {
                    Text(stringResource(Res.string.metroloop_picks_refresh))
                }
            }
        }
        if (state.leaders.isNotEmpty()) {
            item { Section(stringResource(Res.string.metroloop_picks_leaders)) }
            items(state.leaders) { leader ->
                val current = state.mix?.leaderId == leader.id
                Text(
                    text = leader.name,
                    fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.fillMaxWidth().clickable { scope.launch { picks.lead(leader.id) } }.padding(4.dp),
                )
            }
        }
        state.mix?.let { mix ->
            item { Section(stringResource(Res.string.metroloop_picks_mix)) }
            items(mix.songs) { song ->
                val mark = if (song.id in mix.newIds) " " + stringResource(Res.string.metroloop_picks_new) else ""
                Text(text = song.title + artistsOf(song) + mark, modifier = Modifier.padding(4.dp))
            }
        }
        if (state.today.isNotEmpty()) {
            item { Section(stringResource(Res.string.metroloop_picks_today)) }
            items(state.today) { pick ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("${kindText(pick.kind)}: ${pick.item.title}")
                    Text(pick.reason.describe(), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { scope.launch { picks.notToday(pick.kind) } }) {
                        Text(stringResource(Res.string.metroloop_picks_not_today))
                    }
                }
            }
        }
        if (state.used.isNotEmpty()) {
            item { Section(stringResource(Res.string.metroloop_picks_used)) }
            items(state.used) { song -> Text(song.title + artistsOf(song), modifier = Modifier.padding(4.dp)) }
        }
        if (state.releases.isNotEmpty()) {
            item { Section(stringResource(Res.string.metroloop_picks_releases)) }
            items(state.releases) { release ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        release.album.title +
                            release.album.artists
                                .firstOrNull()
                                ?.let { " - " + it.name }
                                .orEmpty(),
                    )
                    Text(release.describe(), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        state.web?.let { web ->
            item { Section(stringResource(Res.string.metroloop_picks_web)) }
            item { Text(web.centre.title, modifier = Modifier.padding(4.dp)) }
            items(web.around) { artist -> Text(artist.title, modifier = Modifier.padding(start = 16.dp, top = 2.dp)) }
        }
        state.sample?.let { sample ->
            item {
                Text(
                    stringResource(Res.string.metroloop_picks_sample, (sample.startMs / 1000L).toInt()),
                    modifier = Modifier.padding(4.dp),
                )
            }
        }
        if (empty && !state.loading) {
            item { Text(stringResource(Res.string.metroloop_picks_empty)) }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
}

@Composable
private fun kindText(kind: PickKind): String =
    when (kind) {
        PickKind.GO_DEEPER -> stringResource(Res.string.metroloop_picks_go_deeper)
        PickKind.SOMEWHERE_NEAR -> stringResource(Res.string.metroloop_picks_somewhere_near)
        PickKind.COME_BACK -> stringResource(Res.string.metroloop_picks_come_back)
    }

@Composable
private fun PickReason.describe(): String =
    when (this) {
        is PickReason.FewSongs -> pluralStringResource(Res.plurals.metroloop_pick_few_songs, songs, songs, artist)
        is PickReason.FansAlsoLike -> stringResource(Res.string.metroloop_pick_fans_also_like, favourite, artist)
        is PickReason.PlayedALot -> stringResource(Res.string.metroloop_pick_played_a_lot)
        is PickReason.FromRecap -> stringResource(Res.string.metroloop_pick_from_recap, year)
        PickReason.YouTubeForgotten -> stringResource(Res.string.metroloop_pick_youtube_forgotten)
        PickReason.LikedNotRecent -> stringResource(Res.string.metroloop_pick_liked_not_recent)
    }

@Composable
private fun NewRelease.describe(): String =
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

private fun artistsOf(song: SongItem): String =
    song.artists
        .firstOrNull()
        ?.let { " - " + it.name }
        .orEmpty()

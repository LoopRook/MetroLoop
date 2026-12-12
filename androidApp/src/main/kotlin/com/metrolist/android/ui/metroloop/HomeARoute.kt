/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: Home while style A is on. The same job as HomeBRoute (the splash contract, the picks and podcast refreshes, one
 * scroll per side, the Home tab scrolling to the top, the side fade, clearing the bottom bar), with style A's pages and its
 * Music/Podcasts switch at the top or the bar button, as the "Podcasts sits" setting says.
 */

package com.metrolist.android.ui.metroloop

import android.provider.Settings.Global
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import com.metrolist.android.LocalAppAccountButton
import com.metrolist.android.LocalMiniPlayerBottomInset
import com.metrolist.android.LocalOpenPlayer
import com.metrolist.android.LocalStartupPresentation
import com.metrolist.android.playback.LocalPlayerConnection
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_picks_mix
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.a.HomeAActions
import com.metrolist.shared.ui.metroloop.home.a.HomeAPage
import com.metrolist.shared.ui.metroloop.home.a.HomeAPodcastActions
import com.metrolist.shared.ui.metroloop.home.a.HomeAPodcastPage
import com.metrolist.shared.ui.metroloop.home.a.HomeATopRowActions
import com.metrolist.shared.ui.metroloop.home.a.homeATopRow
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksHolder
import com.metrolist.shared.ui.metroloop.home.picks.WebMoveResult
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeHolder
import com.metrolist.shared.ui.metroloop.home.side.HomeSide
import com.metrolist.shared.ui.metroloop.home.side.HomeSideHolder
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.navigation.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun HomeARoute(
    look: HomeLook,
    scrollToTopEvents: Flow<Long>,
) {
    val database: MusicDatabase = koinInject()
    val picks = remember(database) { HomePicksHolder.get(database) }
    val state by picks.state.collectAsState()
    val navigator = LocalNavigator.current
    val playerConnection = LocalPlayerConnection.current
    val openPlayer = LocalOpenPlayer.current
    val accountButton = LocalAppAccountButton.current
    val context = LocalContext.current
    val settings = Settings.shared
    val mixTitle = stringResource(Res.string.metroloop_picks_mix)

    // The splash waits for these while Home is the route. There is no cache to restore, and the page is laid out below.
    val startupPresentation = LocalStartupPresentation.current
    SideEffect { startupPresentation?.homeCacheReady = true }

    LaunchedEffect(picks) { picks.refresh() }

    val scroll = rememberScrollState(HomePicksHolder.scrollValue)
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.value }.collect { HomePicksHolder.scrollValue = it }
    }
    // T58: the podcast side keeps its own scroll while the app is open, as music does. Hiding podcasts shows music at once.
    val sideState = HomeSideHolder.state
    val podcastsHidden = settings.hidePodcasts
    LaunchedEffect(podcastsHidden) { sideState.refresh() }
    val sideChoice by sideState.side.collectAsState()
    val side = if (podcastsHidden) HomeSide.MUSIC else sideChoice
    val placement = settings.metroLoopHomePodcastsA
    // Each page has its own copy of the top row, with its own side selected, so neither flips while the fade runs.
    val musicRow = homeATopRow(HomeSide.MUSIC, placement, podcastsHidden)
    val podcastRow = homeATopRow(HomeSide.PODCASTS, placement, podcastsHidden)
    val topRowActions =
        remember(sideState, navigator) {
            HomeATopRowActions(
                selectSide = { sideState.set(it) },
                openLiked = { navigator.navigate(Screen.AutoPlaylist("liked")) },
                openSaved = { navigator.navigate(Screen.AutoPlaylist("SE")) },
            )
        }
    // T57: the podcast side's state, refreshed each time the side is shown (the service keeps its own once-a-day rule).
    val podcastHome = remember(database) { PodcastHomeHolder.get(database) }
    val podcastState by podcastHome.state.collectAsState()
    val podcastScroll = rememberScrollState(HomeSideHolder.podcastScrollValue)
    LaunchedEffect(podcastScroll) {
        snapshotFlow { podcastScroll.value }.collect { HomeSideHolder.podcastScrollValue = it }
    }
    LaunchedEffect(podcastHome, side) { if (side == HomeSide.PODCASTS) podcastHome.refresh() }
    var lastScrollToTopEvent by rememberSaveable { mutableLongStateOf(-1L) }
    LaunchedEffect(scrollToTopEvents) {
        scrollToTopEvents.collect { event ->
            if (event != lastScrollToTopEvent) {
                lastScrollToTopEvent = event
                (if (sideState.current() == HomeSide.PODCASTS) podcastScroll else scroll).scrollTo(0)
            }
        }
    }

    val animationsOn =
        remember(context) {
            Global.getFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        }
    val actions =
        remember(picks, navigator, playerConnection, openPlayer, mixTitle) {
            HomeAActions(
                playSongs = { songs, start ->
                    playerConnection?.playQueue(songs, start, queueTitle = mixTitle, finite = true)
                    openPlayer()
                },
                playAlbum = { album ->
                    playerConnection?.playAlbum(album.id, album.title)
                    openPlayer()
                },
                openAlbum = { navigator.navigate(Screen.Album(it)) },
                openArtist = { navigator.navigate(Screen.Artist(it)) },
                openLiked = { navigator.navigate(Screen.AutoPlaylist("liked")) },
                seeSongs = { mix ->
                    // Metrolist's own list screen shows a section handed to it as plain songs: no network, a play and
                    // shuffle header, and a tap plays the list. The key is per mix so an older one is never reused.
                    val key = "metroloop_mix_${mix.leaderId}_${mix.songs.size}_${mix.songs.firstOrNull()?.id}"
                    val section = HomeSection(title = mixTitle, items = mix.songs, isListStyle = true)
                    navigator.navigate(Screen.HomeSection(key, section.title, section))
                },
                notToday = { kind -> HomePicksHolder.launch { picks.notToday(kind) } },
                lead = { id -> HomePicksHolder.launch { picks.lead(id) } },
                goTo = { artist, done ->
                    HomePicksHolder.launch {
                        var result = WebMoveResult.FAILED
                        try {
                            result = picks.goTo(artist)
                        } finally {
                            withContext(Dispatchers.Main.immediate) { done(result) }
                        }
                    }
                },
            )
        }
    val podcastActions =
        remember(podcastHome, navigator, playerConnection, openPlayer) {
            HomeAPodcastActions(
                // An episode always plays alone: an empty queue, or one that is not finite, makes Metrolist add radio after it. It resumes where it was stopped.
                play = { song ->
                    playerConnection?.playQueue(listOf(song), 0, finite = true)
                    openPlayer()
                },
                openShow = { navigator.navigate(Screen.Podcast(it)) },
                openSaved = { navigator.navigate(Screen.AutoPlaylist("SE")) },
                choose = {},
                fits = { podcastHome.fits(it) },
            )
        }
    // T58: the podcast side fades in over music in 300 ms; instant with animations off. Music stays composed underneath.
    val podcastAlpha by animateFloatAsState(
        targetValue = if (side == HomeSide.PODCASTS) 1f else 0f,
        animationSpec = if (animationsOn) tween(SIDE_FADE_MS) else snap(),
        label = "homeSide",
    )
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { startupPresentation?.homeLaidOut = true },
    ) {
        // The page under the podcast side leaves the tree (and TalkBack and focus) once the fade has covered it.
        if (podcastAlpha < 1f) {
            HomeAPage(
                state = state,
                look = look,
                actions = actions,
                topRow = musicRow,
                topRowActions = topRowActions,
                scroll = scroll,
                bottomInset = LocalMiniPlayerBottomInset.current,
                animationsOn = animationsOn,
                accountButton = accountButton,
            )
        }
        if (podcastAlpha > 0f) {
            // The overlay swallows taps while it fades; the page draws its own opaque background.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = podcastAlpha }
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                HomeAPodcastPage(
                    state = podcastState,
                    look = look,
                    actions = podcastActions,
                    placement = placement,
                    topRow = podcastRow,
                    topRowActions = topRowActions,
                    scroll = podcastScroll,
                    bottomInset = LocalMiniPlayerBottomInset.current,
                    animationsOn = animationsOn,
                    accountButton = accountButton,
                )
            }
        }
    }
}

private const val SIDE_FADE_MS = 300

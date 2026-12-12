/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: Home while style B is on. It stands in for Metrolist's HomeScreen, so it also does what HomeScreen does for the
 * app: it tells the startup splash that home is ready and laid out (without these the app stays on the splash), scrolls
 * to the top when the Home tab is tapped again, and keeps clear of the bottom bar and mini player.
 */

package com.metrolist.android.ui.metroloop

import android.provider.Settings.Global
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.metrolist.android.LocalAppAccountButton
import com.metrolist.android.LocalMiniPlayerBottomInset
import com.metrolist.android.LocalOpenPlayer
import com.metrolist.android.LocalStartupPresentation
import com.metrolist.android.playback.LocalPlayerConnection
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_home_side_podcasts
import com.metrolist.shared.generated.resources.metroloop_picks_mix
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.b.HomeBActions
import com.metrolist.shared.ui.metroloop.home.b.HomeBPage
import com.metrolist.shared.ui.metroloop.home.b.HomeSide
import com.metrolist.shared.ui.metroloop.home.b.HomeSideHolder
import com.metrolist.shared.ui.metroloop.home.b.LocalHomeBAnimations
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksHolder
import com.metrolist.shared.ui.metroloop.home.picks.WebMoveResult
import com.metrolist.shared.ui.navigation.LocalNavigator
import com.metrolist.shared.ui.navigation.Screen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun HomeBRoute(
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
    val podcastScroll = rememberScrollState(HomeSideHolder.podcastScrollValue)
    LaunchedEffect(podcastScroll) {
        snapshotFlow { podcastScroll.value }.collect { HomeSideHolder.podcastScrollValue = it }
    }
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
            HomeBActions(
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
    // T58: the podcast side fades in over music in 300 ms; instant with animations off. Music stays composed underneath.
    val podcastAlpha by animateFloatAsState(
        targetValue = if (side == HomeSide.PODCASTS) 1f else 0f,
        animationSpec = if (animationsOn) tween(SIDE_FADE_MS) else snap(),
        label = "homeSide",
    )
    CompositionLocalProvider(LocalHomeBAnimations provides animationsOn) {
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { startupPresentation?.homeLaidOut = true },
        ) {
            // The page under the podcast side leaves the tree (and TalkBack and focus) once the fade has covered it.
            if (podcastAlpha < 1f) {
                HomeBPage(
                    state = state,
                    look = look,
                    actions = actions,
                    top = settings.metroLoopHomeTopButtonsB,
                    mixLook = settings.metroLoopHomeMixLookB,
                    cubeSides = settings.metroLoopHomeCubeSidesB,
                    scroll = scroll,
                    bottomInset = LocalMiniPlayerBottomInset.current,
                    accountButton = accountButton,
                )
            }
            if (podcastAlpha > 0f) {
                // Plain label until the podcast page is built (T57). The overlay swallows taps while it fades.
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = podcastAlpha }
                        .background(look.background)
                        .pointerInput(Unit) { detectTapGestures { } },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(Res.string.metroloop_home_side_podcasts),
                        color = look.ink,
                        fontFamily = homeFontFamily(),
                        fontWeight = FontWeight.Bold,
                        fontSize = 32.sp,
                    )
                }
            }
        }
    }
}

private const val SIDE_FADE_MS = 300

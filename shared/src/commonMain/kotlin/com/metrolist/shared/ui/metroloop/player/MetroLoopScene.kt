/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0.
 */

package com.metrolist.shared.ui.metroloop.player

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.metrolist.shared.cast.CastState
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.album_art
import com.metrolist.shared.playback.SleepTimerState
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.CrossfadeArtwork
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.metroloop.background.MetroLoopMeshBackground
import com.metrolist.shared.ui.metroloop.immersive.FullBleedTransitionSource
import com.metrolist.shared.ui.metroloop.immersive.IMMERSIVE_ART_OVERLAP_DP
import com.metrolist.shared.ui.metroloop.immersive.MetroLoopImmersiveArtworkLayer
import com.metrolist.shared.ui.metroloop.immersive.artworkSlideEnabled
import com.metrolist.shared.ui.metroloop.immersive.artworkTransitionHostsArtwork
import com.metrolist.shared.ui.metroloop.immersive.expandedArtHeightPx
import com.metrolist.shared.ui.metroloop.immersive.fullBleedLayerPresent
import com.metrolist.shared.ui.metroloop.immersive.fullBleedTransitionRuns
import com.metrolist.shared.ui.metroloop.immersive.fullBleedTransitionSlotAvailable
import com.metrolist.shared.ui.metroloop.immersive.immersiveCardHidden
import com.metrolist.shared.ui.metroloop.immersive.immersiveCardTransitionActive
import com.metrolist.shared.ui.metroloop.immersive.immersivePosterAlpha
import com.metrolist.shared.ui.metroloop.immersive.swipeCompactSlot
import com.metrolist.shared.ui.metroloop.layout.MetroLoopActionPlan
import com.metrolist.shared.ui.metroloop.layout.MetroLoopActionRow
import com.metrolist.shared.ui.metroloop.layout.MetroLoopCodecBadge
import com.metrolist.shared.ui.metroloop.layout.MetroLoopLikeHost
import com.metrolist.shared.ui.metroloop.layout.MetroLoopPlayerControls
import com.metrolist.shared.ui.metroloop.layout.MetroLoopTitleActions
import com.metrolist.shared.ui.metroloop.layout.PlayerTopBar
import com.metrolist.shared.ui.metroloop.layout.metroLoopArtworkBottomFade
import com.metrolist.shared.ui.metroloop.layout.metroLoopCodecLabel
import com.metrolist.shared.ui.metroloop.layout.metroLoopLikeHost
import com.metrolist.shared.ui.metroloop.layout.metroLoopMenuActions
import com.metrolist.shared.ui.metroloop.layout.metroLoopTitleTextStyle
import com.metrolist.shared.ui.metroloop.layout.planMetroLoopActions
import com.metrolist.shared.ui.metroloop.layout.planMetroLoopTitleActions
import com.metrolist.shared.ui.metroloop.layout.useMetroLoopPortraitLayout
import com.metrolist.shared.ui.metroloop.lyrics.MetroLoopLyricsBackdropLayer
import com.metrolist.shared.ui.metroloop.motion.metroLoopBlurIn
import com.metrolist.shared.ui.metroloop.title.metroLoopTitleTransform
import com.metrolist.shared.ui.metroloop.transition.ArtworkChangeTracker
import com.metrolist.shared.ui.metroloop.transition.MetroLoopArtworkTransition
import com.metrolist.shared.ui.metroloop.transition.artworkTransitionEnabled
import com.metrolist.shared.ui.metroloop.transition.artworkTransitionSlotAvailable
import com.metrolist.shared.ui.metroloop.transition.swipeArtworkMode
import com.metrolist.shared.ui.metroloop.transition.swipeVisualDirection
import com.metrolist.shared.ui.player.CANVAS_CROSSFADE_DURATION_MS
import com.metrolist.shared.ui.player.LocalPlayerContentActive
import com.metrolist.shared.ui.player.PlayerArtworkCrossfade
import com.metrolist.shared.ui.player.PlayerPlatform
import com.metrolist.shared.viewmodels.PlayerViewModel
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource

/*
 * Stage 3 of MetroLoop's player hooks (see MetroLoopPlayer.kt): the pieces that live inside the player's layout.
 * One function per hook in PlayerScreen.kt. Each is the code that used to sit inline there, moved without change.
 */

/** What a horizontal swipe on the artwork box needs from MetroLoop. Read field by field; never passed on as a whole. */
internal class MetroLoopSwipe(
    /** False in Classic / Sketch Wave and with Immersive: the swipe only changes the song, no slide, no neighbour panes. */
    val slideEnabled: Boolean,
    /** The box fills its slot while Immersive art is expanded, so it is tappable, seekable and swipeable over the whole art. */
    val boxFillsSlot: Boolean,
    /** Marks the change source and the gesture direction just before a swipe navigates. Takes the settle direction. */
    val onNavigate: (settleDirection: Int) -> Unit,
)

/** The like state of the displayed song, handed over as one value so the player screen needs a single line for it. */
internal class MetroLoopLike(
    val isLiked: Boolean,
    val onToggle: () -> Unit,
)

/**
 * Marks a swipe on [tracker] with the VISUAL direction of the gesture. The swipe box reports the settle direction
 * (+1 when the art settles from the left); the tracker wants the direction the new art enters from, which is the
 * opposite ([swipeVisualDirection]). Dropping this conversion plays the transition against the finger.
 */
internal fun swipeNavigator(tracker: ArtworkChangeTracker): (settleDirection: Int) -> Unit =
    { settleDirection -> tracker.markSwipe(swipeVisualDirection(settleDirection)) }

/**
 * The layout-bound state of MetroLoop's player: the MetroLoop layout plan and the song-change transition inputs.
 * Stable: every property is a value or a stable holder, the modifier getters are pure functions of them, and the
 * instance is remembered by its inputs.
 */
@Stable
internal class MetroLoopScene(
    val player: MetroLoopPlayer,
    /** The MetroLoop layout is portrait phone only; landscape and tablet keep Metrolist's layouts. */
    val portrait: Boolean,
    val plan: MetroLoopActionPlan,
    /** Remembers whether a track change came from an artwork swipe. */
    val tracker: ArtworkChangeTracker,
    /** Classic and Sketch Wave may play: content is active and the lyrics are closed. */
    val transitionOn: Boolean,
    /** The full-bleed layer (FULLSCREEN or Immersive art) hosts the song-change transition like the compact card. */
    val fullBleedSlot: Boolean,
    val fullBleedOn: Boolean,
    /** [swipeNavigator] for [tracker], remembered with it, so the swipe box sees the same callback every time. */
    val onSwipeNavigate: (settleDirection: Int) -> Unit,
) {
    private val style get() = player.style.style

    /** Immersive and the MetroLoop layout set the cover card's modifiers: bottom fade, and never seen with Immersive. */
    val cardModifier: Modifier
        get() = Modifier.metroLoopArtworkBottomFade(portrait).immersiveCardHidden(player.immersiveCapable)

    /** The MetroLoop title style (used in the MetroLoop layout only) and its weight; null keeps Metrolist's weight. */
    val titleStyle: TextStyle @Composable get() = metroLoopTitleTextStyle()
    val titleWeight: FontWeight? get() = if (portrait) FontWeight.Normal else null

    /** Blur-in for the title and artist line; visual only, the marquee is untouched. */
    fun titleBlurIn(songId: String?): Modifier = Modifier.metroLoopBlurIn(key = songId, enabled = portrait && style.textBlurIn)

    /**
     * Live Background: the mesh that replaces the background style chain while [MetroLoopPlayer.liveBackgroundVisible]. While a
     * lyrics style's backdrop covers the player ([MetroLoopPlayer.lyricsBackdropCovers], T31) the player takes this branch with
     * the mesh on or off, and nothing is drawn: the backdrop layer above shows instead.
     */
    @Composable
    fun background(
        artworkUrl: String?,
        crossfade: PlayerArtworkCrossfade,
        playing: Boolean,
        visible: Boolean,
        occluded: Boolean,
        sheetProgress: () -> Float,
    ) {
        if (player.lyricsBackdropCovers) return
        MetroLoopMeshBackground(
            artworkUrl = artworkUrl,
            nextArtworkUrl = crossfade.nextArtworkUrl,
            crossfadeProgress = crossfade.progressProvider,
            playing = playing,
            visible = visible,
            occluded = occluded,
            sheetProgress = sheetProgress,
        )
    }

    /**
     * T31: the backdrop of the lyrics style that draws with the lyrics open (Kinetic, Timeline), full size, over the background
     * and the contrast scrim and under the Immersive art. Draws nothing for every other style and case.
     */
    @Composable
    fun lyricsBackdrop(artworkUrl: String?) {
        MetroLoopLyricsBackdropLayer(artworkUrl)
    }

    /**
     * The full-bleed artwork of Immersive Player Mode, above the background and behind the controls. A still cover is
     * drawn here; an Apple animated cover plays over it in the same box.
     */
    @Composable
    fun immersiveArtwork(
        uiState: PlayerViewModel.PlayerUiState,
        thumbnailUrl: String?,
        showVideoSurface: Boolean,
        animatedCoverReady: Boolean,
        isArtworkCover: Boolean,
        artworkReady: Boolean,
        positionFlow: StateFlow<Long>,
        crossfade: PlayerArtworkCrossfade,
        windowSize: IntSize,
        navigationBarBottomPadding: Dp,
        titleTopPx: () -> Float,
        rootHeightPx: () -> Float,
        artworkOverlay: @Composable (Modifier) -> Unit,
    ) {
        if (!(player.immersiveCapable && player.immersiveLayerVisible.value && thumbnailUrl != null && !showVideoSurface)) return
        val density = LocalDensity.current
        // Before the first layout pass the window height stands in, so the art is never zero tall.
        val rootHeight = rootHeightPx().let { if (it > 0f) it else windowSize.height.toFloat() }
        // The poster steps aside once the animation is showing, so it never covers it.
        val animationShown by animateFloatAsState(
            if (animatedCoverReady && isArtworkCover) 1f else 0f,
            tween(CANVAS_CROSSFADE_DURATION_MS),
            label = "ImmersiveAnimationShown",
        )
        MetroLoopImmersiveArtworkLayer(
            immersive = player.immersive,
            source =
                FullBleedTransitionSource(
                    tracker = tracker,
                    enabled = transitionOn,
                    uiState = uiState,
                    artworkReady = artworkReady,
                    positionFlow = positionFlow,
                ),
            thumbnailUrl = thumbnailUrl,
            crossfade = crossfade,
            artHeightPx =
                expandedArtHeightPx(
                    titleTopPx = titleTopPx(),
                    overlapPx = with(density) { IMMERSIVE_ART_OVERLAP_DP.dp.toPx() },
                    fallbackPx = rootHeight - with(density) { (navigationBarBottomPadding + 296.dp).toPx() },
                    maxPx = rootHeight,
                ),
            transitionOn = fullBleedOn,
            // Only while an animated cover is on screen does the poster step aside. When the song changes to a
            // still the video is gone at once, so the poster is fully there at once, not fading in from nothing.
            posterAlpha = { immersivePosterAlpha(isArtworkCover, animationShown) },
            video = if (isArtworkCover) ({ artworkOverlay(Modifier.fillMaxSize()) }) else null,
        )
    }

    /** Classic / Sketch Wave on Metrolist's FULLSCREEN cover; null keeps Metrolist's own cross-fade. */
    fun fullBleedSource(
        uiState: PlayerViewModel.PlayerUiState,
        artworkReady: Boolean,
        positionFlow: StateFlow<Long>,
    ): FullBleedTransitionSource? =
        if (fullBleedOn) {
            FullBleedTransitionSource(
                tracker = tracker,
                enabled = transitionOn,
                uiState = uiState,
                artworkReady = artworkReady,
                positionFlow = positionFlow,
            )
        } else {
            null
        }

    /**
     * With Immersive the hidden status bar keeps the room it had, so the deck does not jump: the safe drawing insets
     * plus the tallest status bar seen so far.
     */
    @Composable
    fun deckInsets(statusBarTopPadding: Dp): WindowInsets {
        var statusBarPeak by remember { mutableStateOf(0.dp) }
        LaunchedEffect(statusBarTopPadding) {
            if (statusBarTopPadding > statusBarPeak) statusBarPeak = statusBarTopPadding
        }
        return if (player.immersiveCapable) {
            WindowInsets.safeDrawing.union(WindowInsets(top = statusBarPeak))
        } else {
            WindowInsets.safeDrawing
        }
    }

    /**
     * Swipe on the artwork. Classic / Sketch Wave replace the pane slide, but only where they draw the artwork. The slot
     * predicate is the one of Metrolist's compact artwork card (the branch that follows the swipe box), so the swipe and
     * the card cannot disagree: check it when that condition changes upstream.
     */
    fun swipe(
        swipeEnabled: Boolean,
        hasArtwork: Boolean,
        showVideoSurface: Boolean,
        usesFullscreenThumbnail: Boolean,
        usesCanvasThumbnail: Boolean,
        artworkBesideTitle: Boolean,
        videoCollapsed: Boolean,
        showActiveLyrics: Boolean,
    ): MetroLoopSwipe {
        val artworkTransitionSlot =
            artworkTransitionSlotAvailable(
                showVideoSurface = showVideoSurface,
                usesFullscreenThumbnail = usesFullscreenThumbnail,
                usesCanvasThumbnail = usesCanvasThumbnail,
                artworkBesideTitle = artworkBesideTitle,
                videoCollapsed = videoCollapsed,
            )
        // With Immersive the card is never seen and hosts nothing, so the swipe must not count it as hosting a transition.
        val compactSwipeSlot = swipeCompactSlot(artworkTransitionSlot, player.immersiveCapable)
        val immersiveFillsSlot = player.immersiveCapable && !showActiveLyrics
        val artworkSwipeMode =
            swipeArtworkMode(
                swipeEnabled = swipeEnabled,
                transition = style.transition,
                // The full-bleed layer counts as a transition slot too.
                transitionHostsArtwork =
                    artworkTransitionHostsArtwork(
                        compactSlot = compactSwipeSlot,
                        fullBleedSlot = fullBleedSlot,
                        hasArtwork = hasArtwork,
                        transitionEnabled = transitionOn,
                    ),
            )
        return MetroLoopSwipe(
            slideEnabled = artworkSlideEnabled(artworkSwipeMode, player.immersiveCapable),
            boxFillsSlot = usesCanvasThumbnail || usesFullscreenThumbnail || immersiveFillsSlot,
            onNavigate = onSwipeNavigate,
        )
    }

    /** The compact card's song-change transition; Metrolist's own cross-fade is the fallback and is unchanged. */
    @Composable
    fun artworkCard(
        uiState: PlayerViewModel.PlayerUiState,
        artworkUrl: String?,
        artworkReady: Boolean,
        crossfade: PlayerArtworkCrossfade,
        positionFlow: StateFlow<Long>,
    ) {
        val albumArtDescription = stringResource(Res.string.album_art)
        MetroLoopArtworkTransition(
            tracker = tracker,
            enabled = transitionOn, // shared with the swipe gate
            // The expanded layer runs the one transition while the art is out.
            active = immersiveCardTransitionActive(player.immersiveCapable),
            uiState = uiState,
            artworkUrl = artworkUrl,
            artworkReady = artworkReady,
            crossfade = crossfade,
            positionFlow = positionFlow,
            cover = { url, coverModifier ->
                CrossfadeArtwork(
                    animate = LocalPlayerContentActive.current,
                    currentUrl = url,
                    nextUrl = null,
                    progress = { 0f },
                    contentDescription = albumArtDescription,
                    modifier = coverModifier,
                    contentScale = ContentScale.Crop,
                )
            },
            metrolist = {
                CrossfadeArtwork(
                    animate = LocalPlayerContentActive.current,
                    currentUrl = artworkUrl,
                    nextUrl = crossfade.nextArtworkUrl,
                    progress = crossfade.progressProvider,
                    contentDescription = albumArtDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            },
        )
    }

    /** Immersive lets the full-bleed layer be the only host of the animated cover, so the card never plays it. */
    val cardPlaysCover: Boolean get() = !player.immersiveCapable

    /** Packs the displayed song's like state for [titleActions]; a function so the player screen imports nothing new. */
    fun like(
        isLiked: Boolean,
        onToggle: () -> Unit,
    ): MetroLoopLike = MetroLoopLike(isLiked, onToggle)

    /**
     * The title row's menu button; share moves into the menu. Like lives in the top bar, and comes here beside the menu
     * whenever the top bar is not on screen (Immersive's full-bleed art, or open lyrics): see [metroLoopLikeHost].
     */
    @Composable
    fun titleActions(
        isLyricsVisible: Boolean,
        like: MetroLoopLike,
        isLyricsExpanded: Boolean,
        onToggleLyricsExpanded: () -> Unit,
        onShowLyricsMenu: () -> Unit,
        onShowPlayerMenu: () -> Unit,
    ) {
        val likeHost = metroLoopLikeHost(portrait, player.immersiveCapable, isLyricsVisible)
        MetroLoopTitleActions(
            actions = planMetroLoopTitleActions(isLyricsVisible, likeInTitleRow = likeHost == MetroLoopLikeHost.TITLE_ROW),
            isLyricsExpanded = isLyricsExpanded,
            onToggleLyricsExpanded = onToggleLyricsExpanded,
            onShowLyricsMenu = onShowLyricsMenu,
            onShowPlayerMenu = onShowPlayerMenu,
            squish = style.pressSquish,
            isLiked = like.isLiked,
            onToggleLike = like.onToggle,
        )
    }

    /** The real codec and bitrate when the stream reports them, otherwise nothing. */
    @Composable
    fun codecBadge(
        playbackResource: PlaybackResource?,
        contentColor: Color,
    ) {
        if (!portrait) return
        MetroLoopCodecBadge(
            label =
                playbackResource?.let {
                    metroLoopCodecLabel(it.codecs, it.mimeType, it.bitrate)
                },
            contentColor = contentColor,
        )
    }

    /** MetroLoop controls: previous, a white circular play/pause, next. A Listen Together guest keeps Metrolist's. */
    @Composable
    fun controls(
        isListenTogetherGuest: Boolean,
        viewModel: PlayerViewModel,
        isPlaying: Boolean,
        isLoading: Boolean,
        showLoadingIndicator: Boolean,
        isShuffleOn: Boolean,
        repeatMode: Int,
        contentColor: Color,
        compactPortraitHeight: Boolean,
        playPauseFocusRequester: FocusRequester,
    ) {
        if (isListenTogetherGuest || !portrait) return
        Spacer(modifier = Modifier.height(8.dp))
        MetroLoopPlayerControls(
            isPlaying = isPlaying,
            isLoading = isLoading,
            showLoadingIndicator = showLoadingIndicator,
            onSkipPrevious = viewModel::previous,
            onTogglePlay = viewModel::togglePlayPause,
            onSkipNext = viewModel::next,
            isShuffleOn = isShuffleOn,
            onToggleShuffle = viewModel::toggleShuffle,
            repeatMode = repeatMode,
            onToggleRepeat = viewModel::toggleRepeat,
            contentColor = contentColor,
            squish = style.pressSquish,
            playButtonSize = if (compactPortraitHeight) 64.dp else 80.dp,
            playPauseFocusRequester = playPauseFocusRequester,
        )
    }

    /** MetroLoop action row in the queue peek; the whole sheet still drags open. */
    @Composable
    fun actionRow(
        isLyricsVisible: Boolean,
        onLyricsClick: () -> Unit,
        sleepTimerState: SleepTimerState,
        onSleepTimerClick: () -> Unit,
        onQueueClick: () -> Unit,
        castState: CastState,
        onCastClick: () -> Unit,
        onMenuClick: () -> Unit,
        navigationBarBottomPadding: Dp,
    ) {
        MetroLoopActionRow(
            plan = plan,
            isLyricsVisible = isLyricsVisible,
            onLyricsClick = onLyricsClick,
            sleepTimerState = sleepTimerState,
            onSleepTimerClick = onSleepTimerClick,
            onQueueClick = onQueueClick,
            isCasting = castState.isConnected,
            onCastClick = onCastClick,
            onMenuClick = onMenuClick,
            squish = style.pressSquish,
            modifier =
                Modifier
                    .padding(top = 8.dp, bottom = navigationBarBottomPadding)
                    .padding(horizontal = 16.dp),
        )
    }

    /** The audio/video switch moves into the player menu (shuffle and repeat sit by the controls). */
    @Composable
    fun menuActions(
        stock: List<PlayerMenuAction>,
        isVideoModeActive: Boolean,
        isVideoModeResolving: Boolean,
        onToggleVideoMode: () -> Unit,
    ): List<PlayerMenuAction> =
        if (portrait) metroLoopMenuActions(plan, isVideoModeActive, isVideoModeResolving, onToggleVideoMode) else stock
}

/**
 * Stage 3. Sits where the player's layout begins to be composed, after the content-active and video-surface state it
 * reads. [tracker] is remembered here, so it lives exactly as long as the layout does.
 */
@Composable
internal fun MetroLoopPlayer.scene(
    useLandscapeLayout: Boolean,
    platform: PlayerPlatform,
    isTv: Boolean,
    isListenTogetherGuest: Boolean,
    showVideoButton: Boolean,
    contentActive: Boolean,
    uiState: PlayerViewModel.PlayerUiState,
    hasArtwork: Boolean,
    showVideoSurface: Boolean,
    usesFullscreenThumbnail: Boolean,
    usesCanvasThumbnail: Boolean,
    canvasTall: Boolean,
): MetroLoopScene {
    val portrait = useMetroLoopPortraitLayout(style.phone, useLandscapeLayout)
    val castAvailable =
        !isTv && !isListenTogetherGuest && platform.supportsCasting && Settings.shared.isPlayerCastButtonVisible
    val plan = planMetroLoopActions(isListenTogetherGuest, castAvailable, showVideoButton)
    // The full-bleed layer hosts the song-change transition like the compact card.
    val tracker = remember { ArtworkChangeTracker() }
    val transitionOn = artworkTransitionEnabled(contentActive, uiState.isLyricsVisible)
    // Video or animated cover on the playing, incoming or outgoing song keeps Metrolist's cover fade, for the stock
    // FULLSCREEN layer and for Immersive's expanded art alike.
    val fullBleedSlot =
        fullBleedTransitionSlotAvailable(
            usesFullBleedArtwork = fullBleedLayerPresent(usesFullscreenThumbnail, immersiveCapable),
            hasArtwork = hasArtwork,
            isLandscape = useLandscapeLayout,
            lyricsVisible = uiState.isLyricsVisible,
            showVideoSurface = showVideoSurface,
            animatedCoverPresent = movingCover,
            usesCanvasThumbnail = usesCanvasThumbnail,
            canvasTall = canvasTall,
            changeInvolvesVideoCover = changeInvolvesMovingCover,
        )
    // Metrolist style and motion off keep the stock path, so only Classic and Sketch Wave wrap the layer. The swipe gate
    // gets the same enabled input, so the render branch and the slide cannot disagree.
    val fullBleedOn = fullBleedTransitionRuns(style.style.transition, fullBleedSlot, enabled = transitionOn)
    val onSwipeNavigate = remember(tracker) { swipeNavigator(tracker) }
    return remember(this, portrait, plan, tracker, transitionOn, fullBleedSlot, fullBleedOn, onSwipeNavigate) {
        MetroLoopScene(this, portrait, plan, tracker, transitionOn, fullBleedSlot, fullBleedOn, onSwipeNavigate)
    }
}

/**
 * The MetroLoop top bar; cast and the audio/video switch move into the player menu. Hidden by Immersive's full-bleed art,
 * and only composed in the cover branch, so then the title row carries the heart ([metroLoopLikeHost]).
 */
@Composable
internal fun ColumnScope.MetroLoopTopBar(
    scene: MetroLoopScene,
    visible: Boolean,
    enter: EnterTransition,
    exit: ExitTransition,
    isLiked: Boolean,
    onCollapse: () -> Unit,
    onToggleLike: () -> Unit,
    contentColor: Color,
    compactPortraitHeight: Boolean,
) {
    AnimatedVisibility(
        // The artwork has no room for the top bar until the lyrics open.
        visible = scene.portrait && visible && !scene.player.immersiveCapable,
        enter = enter,
        exit = exit,
    ) {
        PlayerTopBar(
            isLiked = isLiked,
            onCollapse = onCollapse,
            onToggleLike = onToggleLike,
            contentColor = contentColor,
            squish = scene.player.style.style.pressSquish,
            modifier = Modifier.padding(bottom = if (compactPortraitHeight) 0.dp else 12.dp),
        )
    }
}

/**
 * The MetroLoop title slide and fade in the MetroLoop layout, null otherwise so Metrolist's fade stays. Reduced motion or
 * a zero duration scale disables the slide.
 */
internal fun <S> AnimatedContentTransitionScope<S>.metroLoopTitleTransition(scene: MetroLoopScene): ContentTransform? =
    if (scene.portrait && scene.player.style.motionEnabled) {
        metroLoopTitleTransform(enabled = true).using(SizeTransform(clip = false))
    } else {
        null
    }

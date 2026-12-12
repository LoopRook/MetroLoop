/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: style B's Home page. One background, the top row, and four fixed-height parts placed from [homeBSections].
 * The parts draw themselves (T50 to T52); this file only decides where each one goes.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_home_liked_music
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.HomeCubeSides
import com.metrolist.shared.settings.HomeMixLook
import com.metrolist.shared.settings.HomeTopButtons
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.picks.PickKind
import com.metrolist.shared.ui.metroloop.home.picks.YourMix
import org.jetbrains.compose.resources.stringResource

/** False when the phone's animations are off: parts then do not tilt and move at once. Provided by the app. */
val LocalHomeBAnimations = staticCompositionLocalOf { true }

/** What the page's parts can ask the app to do. */
class HomeBActions(
    /** Plays [songs] from [start], then opens the full player. */
    val playSongs: (songs: List<SongItem>, start: Int) -> Unit,
    /** Plays an album, then opens the full player. */
    val playAlbum: (AlbumItem) -> Unit,
    val openAlbum: (String) -> Unit,
    val openArtist: (String) -> Unit,
    val openLiked: () -> Unit,
    val seeSongs: (YourMix) -> Unit,
    val notToday: (PickKind) -> Unit,
    val lead: (String) -> Unit,
    /** Moves the web to the artist; calls the second argument when it has finished, whether it worked or not. */
    val goTo: (ArtistItem, done: () -> Unit) -> Unit,
)

private const val ROW_SIDE = 20f
private const val ROW_ICON_BAND_TOP = 44f
private const val ROW_ICONS_ONLY_BAND_TOP = 60f
private const val ROW_BAND_HEIGHT = 48f
private const val ROW_ICON_GAP = 4f

/**
 * Style B's page: the top row, then the parts that have something to show. [scroll] is owned by the caller, so the
 * caller can restore it and scroll it to the top. [bottomInset] is the space the bottom bar and mini player take.
 */
@Composable
fun HomeBPage(
    state: HomePicksState,
    look: HomeLook,
    actions: HomeBActions,
    top: HomeTopButtons,
    mixLook: HomeMixLook,
    cubeSides: HomeCubeSides,
    scroll: ScrollState,
    bottomInset: Dp,
    accountButton: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        val metrics = remember(maxWidth) { homeBMetrics(maxWidth.value) }
        val density = LocalDensity.current
        // The layout last used, so sections do not move while picks are still arriving.
        val layoutHolder = remember(top) { arrayOfNulls<List<HomeBSection>>(1) }
        val layout = stableSections(layoutHolder[0], state, top, state.loading)
        layoutHolder[0] = layout
        val sections = drawnSections(layout, state)
        val iconsOnly = top == HomeTopButtons.ICONS_ONLY
        val shift = if (iconsOnly) HOME_B_ICONS_ONLY_SHIFT else 0f
        // Design y 0 is the top of the screen and its first 44 units are the status bar, so only a taller bar moves the page.
        val realStatusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val statusInset = statusShiftDp(realStatusBar.value, metrics.scale).dp
        val rowEnd = if (iconsOnly) ROW_ICONS_ONLY_BAND_TOP + ROW_BAND_HEIGHT else HOME_B_TOP_ROW_HEIGHT
        val contentEnd = maxOf(layout.maxOfOrNull { it.top + it.height + shift } ?: 0f, rowEnd)
        val pxPerUnit = density.density * metrics.scale
        val scrollUnits: () -> Float = { scroll.value / pxPerUnit }
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportHeight)
                    .height(statusInset + metrics.dp(contentEnd) + bottomInset)
                    .homeBBackground(look, pxPerUnit),
            ) {
                Box(Modifier.fillMaxWidth().offset(y = statusInset)) {
                    sections.forEach { section ->
                        val sceneTop = section.top + shift
                        Box(
                            Modifier
                                .offset(y = metrics.dp(sceneTop))
                                .fillMaxWidth()
                                .height(metrics.dp(section.height)),
                        ) {
                            when (section.part) {
                                HomeBPart.MIX -> HomeBMix(state, look, metrics, sceneTop, scrollUnits, actions, mixLook, cubeSides)
                                HomeBPart.TODAY -> HomeBToday(state, look, metrics, sceneTop, scrollUnits, actions)
                                HomeBPart.NEW -> HomeBNew(state, look, metrics, sceneTop, scrollUnits, actions)
                                HomeBPart.WEB -> HomeBWeb(state, look, metrics, sceneTop, scrollUnits, actions)
                            }
                        }
                    }
                    HomeBTopRow(look, metrics, iconsOnly, actions, accountButton)
                }
            }
        }
    }
}

@Composable
private fun HomeBTopRow(
    look: HomeLook,
    metrics: HomeBMetrics,
    iconsOnly: Boolean,
    actions: HomeBActions,
    accountButton: @Composable (Modifier) -> Unit,
) {
    val label = stringResource(Res.string.metroloop_home_liked_music)
    val bandTop = if (iconsOnly) ROW_ICONS_ONLY_BAND_TOP else ROW_ICON_BAND_TOP
    Box(
        Modifier
            .offset(y = metrics.dp(bandTop))
            .fillMaxWidth()
            .height(metrics.dp(ROW_BAND_HEIGHT))
            .padding(horizontal = metrics.dp(ROW_SIDE)),
    ) {
        if (iconsOnly) {
            Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                LikedButton(look, label, actions.openLiked, withName = false)
                Box(Modifier.width(metrics.dp(ROW_ICON_GAP)))
                accountButton(Modifier.size(metrics.dp(ROW_BAND_HEIGHT)))
            }
        } else {
            LikedButton(look, label, actions.openLiked, withName = true, modifier = Modifier.align(Alignment.CenterStart))
            // The app wraps its button in its own Box, so an align passed to it would land on a child of that Box and do nothing.
            Box(Modifier.align(Alignment.CenterEnd)) { accountButton(Modifier.size(metrics.dp(ROW_BAND_HEIGHT))) }
        }
    }
}

/** The red heart, with "Liked music" beside it when [withName]. At least 48 dp tall and wide. */
@Composable
private fun LikedButton(
    look: HomeLook,
    label: String,
    onClick: () -> Unit,
    withName: Boolean,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.95f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "likedPress")
    Row(
        modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }.clip(RoundedCornerShape(2.dp))
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            MetrolistIcons.Filled.Favorite,
            contentDescription = if (withName) null else label,
            tint = look.heart,
            modifier = Modifier.padding(horizontal = if (withName) 0.dp else 11.5.dp).size(if (withName) 21.dp else 25.dp),
        )
        if (withName) {
            Text(
                label,
                modifier = Modifier.padding(start = 10.dp, end = 8.dp),
                color = look.ink,
                fontFamily = homeFontFamily(),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                letterSpacing = (-0.03).em,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The plain label the stub parts draw, so the page can be seen before the real parts exist. */
@Composable
internal fun HomeBStubLabel(
    text: String,
    look: HomeLook,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = look.inkSoft, fontFamily = homeFontFamily(), fontWeight = FontWeight.Medium, fontSize = 20.sp)
    }
}

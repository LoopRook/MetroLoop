/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T57: style B's podcast side. One background, the top row, and up to four parts placed from [podcastSections]. The
 * parts draw themselves (PodcastCarryOn, PodcastTime, PodcastNew, PodcastShows); this file decides where each one goes.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_home_side_podcasts
import com.metrolist.shared.generated.resources.metroloop_podcast_friday
import com.metrolist.shared.generated.resources.metroloop_podcast_monday
import com.metrolist.shared.generated.resources.metroloop_podcast_saturday
import com.metrolist.shared.generated.resources.metroloop_podcast_saved
import com.metrolist.shared.generated.resources.metroloop_podcast_sunday
import com.metrolist.shared.generated.resources.metroloop_podcast_thursday
import com.metrolist.shared.generated.resources.metroloop_podcast_today
import com.metrolist.shared.generated.resources.metroloop_podcast_tuesday
import com.metrolist.shared.generated.resources.metroloop_podcast_wednesday
import com.metrolist.shared.generated.resources.metroloop_podcast_yesterday
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.HomeCubeSides
import com.metrolist.shared.settings.HomeTopButtons
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.homeFontFamily
import com.metrolist.shared.ui.metroloop.home.podcasts.Episode
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeState
import com.metrolist.shared.ui.metroloop.home.podcasts.TimeChoice
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/** What the podcast side's parts can ask the app to do. */
class HomeBPodcastActions(
    /** Plays the episode alone (a one-item queue), then opens the full player. */
    val play: (SongItem) -> Unit,
    /** Opens a show's page. */
    val openShow: (String) -> Unit,
    /** Opens the saved episodes list. */
    val openSaved: () -> Unit,
    /** Told when a time panel is chosen. */
    val choose: (TimeChoice) -> Unit,
    /** The episode a time panel offers, or null when nothing fits. */
    val fits: (TimeChoice) -> Episode?,
)

private const val ROW_SIDE = 20f
private const val ROW_NAMES_BAND_TOP = 44f
private const val ROW_ICONS_ONLY_BAND_TOP = 72f
private const val ROW_BAND_HEIGHT = 48f
private const val ROW_ICON_GAP = 4f
private const val ANDROID_CAMERA_UNIT = 72f

/**
 * Style B's podcast page: the top row, then the parts that have something to show. [scroll] is owned by the caller, so
 * the caller can restore it and scroll it to the top. [bottomInset] is the space the bottom bar and mini player take.
 */
@Composable
fun HomeBPodcastPage(
    state: PodcastHomeState,
    look: HomeLook,
    actions: HomeBPodcastActions,
    top: HomeTopButtons,
    cubeSides: HomeCubeSides,
    scroll: ScrollState,
    bottomInset: Dp,
    accountButton: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewportHeight = maxHeight
        val metrics = remember(maxWidth) { homeBMetrics(maxWidth.value) }
        val density = LocalDensity.current
        // The layout last used, so parts do not move while the page is still filling.
        val layoutHolder = remember(top) { arrayOfNulls<List<PodcastSection>>(1) }
        val layout = stablePodcastSections(layoutHolder[0], state, top, state.loading)
        layoutHolder[0] = layout
        val sections = drawnPodcastSections(layout, state)
        val iconsOnly = top == HomeTopButtons.ICONS_ONLY
        val realStatusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val statusInset = statusShiftDp(realStatusBar.value, metrics.scale).dp
        val rowEnd = if (iconsOnly) PODCAST_ICONS_ONLY_ROW_END else PODCAST_NAMES_ROW_END
        val contentEnd = maxOf(layout.maxOfOrNull { it.top + it.height } ?: 0f, rowEnd)
        val pxPerUnit = density.density * metrics.scale
        val scrollUnits: () -> Float = { scroll.value / pxPerUnit }
        val today =
            remember(state) {
                Clock.System
                    .now()
                    .toLocalDateTime(TimeZone.currentSystemDefault())
                    .date
            }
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
                    .podcastBackground(look, pxPerUnit),
            ) {
                Box(Modifier.fillMaxWidth().offset(y = statusInset)) {
                    // First in the tree, so TalkBack reads it first; drawn over the parts by its depth.
                    PodcastTopRow(look, metrics, iconsOnly, actions, accountButton, Modifier.zIndex(TOP_ROW_Z))
                    sections.forEach { section ->
                        Box(
                            Modifier
                                .offset(y = metrics.dp(section.top))
                                .fillMaxWidth()
                                .height(metrics.dp(section.height)),
                        ) {
                            when (section.part) {
                                PodcastPart.TITLE -> {
                                    PodcastBareTitle(look, metrics)
                                }

                                PodcastPart.CARRY_ON -> {
                                    PodcastCarryOn(state.carryOn, look, metrics, section.top, scrollUnits, actions, cubeSides)
                                }

                                PodcastPart.TIME -> {
                                    PodcastTime(state, look, metrics, section.top, scrollUnits, actions)
                                }

                                PodcastPart.NEW -> {
                                    PodcastNew(state.newEpisodes, today, look, metrics, rowsThatFit(section), actions)
                                }

                                PodcastPart.SHOWS -> {
                                    PodcastShows(state.shows, today, look, metrics, rowsThatFit(section), actions)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val TOP_ROW_Z = 5f

/** The one background of the side (measurements section 1): wall, floor, deep, and one glow behind Carry on. */
internal fun Modifier.podcastBackground(
    look: HomeLook,
    scale: Float,
): Modifier =
    drawBehind {
        drawRect(look.deep)
        val gradientEnd = 780f * scale
        drawRect(
            brush =
                Brush.verticalGradient(
                    0f to look.background,
                    470f / 780f to look.background,
                    600f / 780f to look.floor,
                    1f to look.deep,
                    startY = 0f,
                    endY = gradientEnd,
                ),
            size = Size(size.width, gradientEnd),
        )
        ellipseGlow(look.wallLight, 196f * scale, 282f * scale, 470f * scale, 436f * scale, 0.72f)
    }

@Composable
private fun PodcastTopRow(
    look: HomeLook,
    metrics: HomeBMetrics,
    iconsOnly: Boolean,
    actions: HomeBPodcastActions,
    accountButton: @Composable (Modifier) -> Unit,
    modifier: Modifier,
) {
    val label = stringResource(Res.string.metroloop_podcast_saved)
    val bandTop = if (iconsOnly) ROW_ICONS_ONLY_BAND_TOP else ROW_NAMES_BAND_TOP
    Box(
        modifier
            .offset(y = metrics.dp(bandTop))
            .fillMaxWidth()
            .height(maxOf(48.dp, metrics.dp(ROW_BAND_HEIGHT)))
            .padding(horizontal = metrics.dp(ROW_SIDE)),
    ) {
        val button = maxOf(48.dp, metrics.dp(ROW_BAND_HEIGHT))
        if (iconsOnly) {
            Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                SavedButton(look, label, actions.openSaved, withName = false)
                Box(Modifier.width(metrics.dp(ROW_ICON_GAP)))
                accountButton(Modifier.size(button))
            }
        } else {
            SavedButton(look, label, actions.openSaved, withName = true, modifier = Modifier.align(Alignment.CenterStart))
            Box(Modifier.align(Alignment.CenterEnd)) { accountButton(Modifier.size(button)) }
        }
    }
}

/** The bookmark in ink, with "Saved episodes" beside it when [withName]. At least 48 dp tall and wide. */
@Composable
private fun SavedButton(
    look: HomeLook,
    label: String,
    onClick: () -> Unit,
    withName: Boolean,
    modifier: Modifier = Modifier,
) {
    val source = remember { MutableInteractionSource() }
    val press by rememberPressScale(source)
    Row(
        modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .graphicsLayer {
                scaleX = press
                scaleY = press
            }.clip(RoundedCornerShape(2.dp))
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { if (!withName) contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookmarkIcon(look, Modifier.padding(horizontal = if (withName) 0.dp else 12.dp).size(if (withName) 21.dp else 24.dp))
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

/** A filled bookmark in the look's ink (the app's icon set has none, so it is drawn). */
@Composable
private fun BookmarkIcon(
    look: HomeLook,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val k = size.width / 24f
        val path =
            Path().apply {
                moveTo(6f * k, 2f * k)
                lineTo(18f * k, 2f * k)
                lineTo(19f * k, 3f * k)
                lineTo(19f * k, 22f * k)
                lineTo(12f * k, 18.5f * k)
                lineTo(5f * k, 22f * k)
                lineTo(5f * k, 3f * k)
                close()
            }
        drawPath(path, look.ink)
    }
}

/** The press spring every tappable thing here uses: down to 95 percent, back with a little overshoot. */
@Composable
internal fun rememberPressScale(source: MutableInteractionSource): State<Float> {
    val pressed by source.collectIsPressedAsState()
    val animationsOn = LocalHomeBAnimations.current
    val target = if (pressed && animationsOn) 0.95f else 1f
    return animateFloatAsState(target, spring(dampingRatio = 0.5f, stiffness = 500f), label = "podcastPress")
}

/**
 * Places a box of a scene at its [place] (design units) and scales it about the scene's perspective origin by its
 * depth, so it lands where the mockup's 3D put it at zero tilt. [z] may change while it animates.
 */
internal fun Modifier.podcastDepth(
    place: Place,
    originY: Float,
    metrics: HomeBMetrics,
    z: () -> Float = { place.z },
): Modifier =
    this
        .offset(x = metrics.dp(place.left), y = metrics.dp(place.top))
        .size(width = metrics.dp(place.width), height = metrics.dp(place.height))
        .graphicsLayer {
            val s = depthScale(z())
            scaleX = s
            scaleY = s
            transformOrigin =
                TransformOrigin((PODCAST_ORIGIN_X - place.left) / place.width, (originY - place.top) / place.height)
        }

/** A scene's tilt with scroll, as part 3's scenes do it; none with animations off. */
internal fun Modifier.podcastSceneTilt(
    sceneTop: Float,
    sceneHeight: Float,
    scroll: () -> Float,
    animationsOn: Boolean,
    metrics: HomeBMetrics,
): Modifier =
    graphicsLayer {
        rotationX = sceneTiltX(sceneTop, sceneHeight, scroll(), animationsOn)
        cameraDistance = (PODCAST_PERSPECTIVE / ANDROID_CAMERA_UNIT) * metrics.scale * density
        transformOrigin = TransformOrigin(0.5f, 0.5f)
    }

/**
 * The largest size from [maxSp] down in one sp steps at which [text] fits [widthPx] by [heightPx] in [maxLines] lines,
 * at the phone's current font scale. Single lines never wrap.
 */
@Composable
internal fun rememberFittedSp(
    text: String,
    maxSp: Float,
    minSp: Float,
    widthPx: Int,
    heightPx: Int,
    maxLines: Int,
    lineHeightFactor: Float,
    letterSpacingEm: Float,
    weight: FontWeight = FontWeight.Bold,
): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val family = homeFontFamily()
    return remember(text, maxSp, minSp, widthPx, heightPx, maxLines, lineHeightFactor, density.density, density.fontScale, family) {
        fitTextSize(maxSp, minSp, 1f) { sp ->
            val result =
                measurer.measure(
                    text = text,
                    style =
                        TextStyle(
                            fontFamily = family,
                            fontWeight = weight,
                            fontSize = sp.sp,
                            letterSpacing = letterSpacingEm.em,
                            lineHeight = (sp * lineHeightFactor).sp,
                        ),
                    maxLines = maxLines,
                    softWrap = maxLines > 1,
                    constraints = Constraints(maxWidth = widthPx.coerceAtLeast(1)),
                )
            !result.hasVisualOverflow && !result.didOverflowWidth && result.size.height <= heightPx
        }
    }
}

/** Design units to whole pixels, for [rememberFittedSp]. */
@Composable
internal fun HomeBMetrics.px(design: Float): Int = with(LocalDensity.current) { dp(design).roundToPx() }

internal fun Episode.showName(): String =
    song.album?.name ?: song.artists
        .firstOrNull()
        ?.name
        .orEmpty()

@Composable
internal fun dayWordText(word: DayWord): String =
    when (word) {
        DayWord.Today -> {
            stringResource(Res.string.metroloop_podcast_today)
        }

        DayWord.Yesterday -> {
            stringResource(Res.string.metroloop_podcast_yesterday)
        }

        is DayWord.Weekday -> {
            stringResource(
                when (word.day) {
                    DayOfWeek.MONDAY -> Res.string.metroloop_podcast_monday
                    DayOfWeek.TUESDAY -> Res.string.metroloop_podcast_tuesday
                    DayOfWeek.WEDNESDAY -> Res.string.metroloop_podcast_wednesday
                    DayOfWeek.THURSDAY -> Res.string.metroloop_podcast_thursday
                    DayOfWeek.FRIDAY -> Res.string.metroloop_podcast_friday
                    DayOfWeek.SATURDAY -> Res.string.metroloop_podcast_saturday
                    DayOfWeek.SUNDAY -> Res.string.metroloop_podcast_sunday
                },
            )
        }
    }

/** The day of [LocalDate] as a calendar number for the New episodes list. */
internal fun LocalDate.dayNumber(): Int = day

/** The title when Carry on is missing: the same "Podcasts", flat, at the place Carry on's lands at zero tilt. */
@Composable
private fun PodcastBareTitle(
    look: HomeLook,
    metrics: HomeBMetrics,
) {
    val text = stringResource(Res.string.metroloop_home_side_podcasts)
    val sp = rememberFittedSp(text, 56f, 30f, metrics.px(PODCAST_TITLE_WIDTH), metrics.px(PODCAST_TITLE_HEIGHT * 1.6f), 1, 0.9f, -0.06f)
    Text(
        text = text,
        color = look.ink,
        fontFamily = homeFontFamily(),
        fontWeight = FontWeight.Bold,
        fontSize = sp.sp,
        letterSpacing = (-0.06).em,
        lineHeight = (sp * 0.9f).sp,
        maxLines = 1,
        softWrap = false,
        modifier =
            Modifier
                .offset(x = metrics.dp(PODCAST_TITLE_LEFT), y = metrics.dp(PODCAST_TITLE_TOP))
                .semantics { heading() },
    )
}

/** A section heading (24 sp bold) at [left] and [top] design units, one line that shrinks to fit, with a right margin. */
@Composable
internal fun PodcastHeading(
    text: String,
    look: HomeLook,
    metrics: HomeBMetrics,
    top: Float,
) {
    val sp = rememberFittedSp(text, 24f, 14f, metrics.px(392f - 2 * HEADING_SIDE), metrics.px(60f), 1, 1.4f, -0.04f)
    Text(
        text = text,
        color = look.ink,
        fontFamily = homeFontFamily(),
        fontWeight = FontWeight.Bold,
        fontSize = sp.sp,
        letterSpacing = (-0.04).em,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .padding(start = metrics.dp(HEADING_SIDE), top = metrics.dp(top), end = metrics.dp(HEADING_SIDE))
                .semantics { heading() },
    )
}

private const val HEADING_SIDE = 20f

/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): player layout. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.metroloop.layout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_like
import com.metrolist.shared.generated.resources.bitrate_value
import com.metrolist.shared.generated.resources.cast
import com.metrolist.shared.generated.resources.collapse
import com.metrolist.shared.generated.resources.expand
import com.metrolist.shared.generated.resources.loading
import com.metrolist.shared.generated.resources.lyrics
import com.metrolist.shared.generated.resources.more_lyrics_options
import com.metrolist.shared.generated.resources.more_options
import com.metrolist.shared.generated.resources.mute
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.now_playing
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.generated.resources.queue
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.switch_to_audio
import com.metrolist.shared.generated.resources.switch_to_video
import com.metrolist.shared.generated.resources.unlike
import com.metrolist.shared.generated.resources.unmute
import com.metrolist.shared.model.RepeatMode
import com.metrolist.shared.playback.LocalPlayerSession
import com.metrolist.shared.playback.SleepTimerState
import com.metrolist.shared.ui.components.PlayerMenuAction
import com.metrolist.shared.ui.components.playerControlBlend
import com.metrolist.shared.ui.components.playerInactiveControlContainerColor
import com.metrolist.shared.ui.components.repeatContentDescription
import com.metrolist.shared.ui.haptics.HapticEvent
import com.metrolist.shared.ui.haptics.rememberMetrolistHaptics
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metroloop.motion.pressSquish
import com.metrolist.shared.ui.navigation.navigationPopupSource
import com.metrolist.shared.ui.player.sleepTimerContentDescription
import org.jetbrains.compose.resources.stringResource

/** Touch target of the round top-bar, title-row and action-row buttons. */
private val MetroLoopRoundButtonSize = 52.dp
private val MetroLoopSideControlSize = 56.dp
private val MetroLoopArtworkCornerRadius = 32.dp

/** The artwork card's large corner radius, or null so the caller keeps Metrolist's own shape. */
fun metroLoopArtworkShape(enabled: Boolean): Shape? = if (enabled) RoundedCornerShape(MetroLoopArtworkCornerRadius) else null

/** Fades the bottom of the artwork into the player background. A no-op when [enabled] is false. */
fun Modifier.metroLoopArtworkBottomFade(enabled: Boolean = true): Modifier =
    if (!enabled) {
        this
    } else {
        graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(0.68f to Color.Transparent, 1f to Color.Black),
                    blendMode = BlendMode.DstOut,
                )
            }
    }

@Composable
fun metroLoopTitleTextStyle(): TextStyle = MaterialTheme.typography.headlineMedium

@Composable
private fun MetroLoopRoundButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    squish: Boolean,
    modifier: Modifier = Modifier,
    // null for a plain action button; a toggle passes its state, which TalkBack then announces.
    active: Boolean? = null,
    size: Dp = MetroLoopRoundButtonSize,
    iconSize: Dp = 24.dp,
) {
    FilledTonalIconButton(
        onClick = onClick,
        shape = CircleShape,
        colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (active == true) MaterialTheme.colorScheme.primary else playerInactiveControlContainerColor(),
                contentColor =
                    if (active == true) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
            ),
        modifier =
            modifier
                .size(size)
                .pressSquish(squish)
                .playerControlBlend()
                .then(if (active != null) Modifier.semantics { selected = active } else Modifier),
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(iconSize))
    }
}

/** Round collapse button, "Now playing", and a round like button. */
@Composable
fun PlayerTopBar(
    isLiked: Boolean,
    onCollapse: () -> Unit,
    onToggleLike: () -> Unit,
    contentColor: Color,
    squish: Boolean,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberMetrolistHaptics()
    // The bar grows with the title instead of clipping it at large font scales.
    Box(modifier = modifier.fillMaxWidth().heightIn(min = MetroLoopRoundButtonSize)) {
        MetroLoopRoundButton(
            onClick = {
                haptics.perform(HapticEvent.PRESS)
                onCollapse()
            },
            icon = MetrolistIcons.Outlined.KeyboardArrowDown,
            contentDescription = stringResource(Res.string.collapse),
            squish = squish,
            modifier = Modifier.align(Alignment.CenterStart),
        )
        Text(
            text = stringResource(Res.string.now_playing),
            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 1.sp),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = MetroLoopRoundButtonSize + 8.dp),
        )
        MetroLoopLikeButton(
            isLiked = isLiked,
            onToggleLike = onToggleLike,
            squish = squish,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

/** The heart toggle, one component for both hosts (the top bar, and the title row when the top bar is hidden). */
@Composable
private fun MetroLoopLikeButton(
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    squish: Boolean,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberMetrolistHaptics()
    MetroLoopRoundButton(
        onClick = {
            haptics.toggle(!isLiked)
            onToggleLike()
        },
        icon = if (isLiked) MetrolistIcons.Rounded.Favorite else MetrolistIcons.Rounded.FavoriteBorder,
        contentDescription = stringResource(if (isLiked) Res.string.unlike else Res.string.action_like),
        squish = squish,
        active = isLiked,
        modifier = modifier,
    )
}

private fun Int.toRepeatMode(): RepeatMode =
    when (this) {
        1 -> RepeatMode.ONE
        2 -> RepeatMode.ALL
        else -> RepeatMode.OFF
    }

/** A bare toggle beside the transport controls: tinted with the accent while on, so its state is visible at a glance. */
@Composable
private fun MetroLoopModeButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    contentColor: Color,
    squish: Boolean,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(MetroLoopRoundButtonSize).pressSquish(squish).semantics { selected = active },
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (active) MaterialTheme.colorScheme.primary else contentColor.copy(alpha = 0.7f),
            modifier = Modifier.size(24.dp),
        )
    }
}

/** Shuffle, previous, a white circular play/pause, next, and repeat. Shuffle and repeat show their state. */
@Composable
fun MetroLoopPlayerControls(
    isPlaying: Boolean,
    isLoading: Boolean,
    showLoadingIndicator: Boolean,
    onSkipPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    isShuffleOn: Boolean,
    onToggleShuffle: () -> Unit,
    repeatMode: Int,
    onToggleRepeat: () -> Unit,
    contentColor: Color,
    squish: Boolean,
    playButtonSize: Dp,
    modifier: Modifier = Modifier,
    playPauseFocusRequester: FocusRequester? = null,
) {
    val haptics = rememberMetrolistHaptics()
    val loadingText = stringResource(Res.string.loading)
    val playPauseText = stringResource(if (isPlaying) Res.string.pause else Res.string.play)
    // White on a dark backdrop and black on a light one.
    val playContainer = contentColor
    val playContent = if (contentColor.luminance() > 0.5f) Color.Black else Color.White
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        MetroLoopModeButton(
            onClick = {
                haptics.toggle(!isShuffleOn)
                onToggleShuffle()
            },
            icon = MetrolistIcons.Rounded.Shuffle,
            contentDescription = stringResource(Res.string.shuffle),
            active = isShuffleOn,
            contentColor = contentColor,
            squish = squish,
        )
        IconButton(
            onClick = {
                haptics.perform(HapticEvent.PRESS)
                onSkipPrevious()
            },
            modifier = Modifier.size(MetroLoopSideControlSize).pressSquish(squish),
        ) {
            Icon(
                MetrolistIcons.Rounded.SkipPrevious,
                contentDescription = stringResource(Res.string.previous),
                tint = contentColor,
                modifier = Modifier.size(40.dp),
            )
        }
        FilledIconButton(
            onClick = {
                haptics.toggle(!isPlaying)
                onTogglePlay()
            },
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = playContainer, contentColor = playContent),
            modifier =
                Modifier
                    .size(playButtonSize)
                    .pressSquish(squish)
                    .then(if (playPauseFocusRequester != null) Modifier.focusRequester(playPauseFocusRequester) else Modifier),
        ) {
            if (isLoading && showLoadingIndicator) {
                LoadingIndicator(
                    modifier = Modifier.size(playButtonSize / 2).semantics { contentDescription = loadingText },
                    color = playContent,
                )
            } else {
                Icon(
                    if (isPlaying) MetrolistIcons.Rounded.Pause else MetrolistIcons.Rounded.PlayArrow,
                    contentDescription = playPauseText,
                    modifier = Modifier.size(playButtonSize / 2),
                )
            }
        }
        IconButton(
            onClick = {
                haptics.perform(HapticEvent.PRESS)
                onSkipNext()
            },
            modifier = Modifier.size(MetroLoopSideControlSize).pressSquish(squish),
        ) {
            Icon(
                MetrolistIcons.Rounded.SkipNext,
                contentDescription = stringResource(Res.string.next),
                tint = contentColor,
                modifier = Modifier.size(40.dp),
            )
        }
        MetroLoopModeButton(
            onClick = {
                haptics.toggle(repeatMode == 0)
                onToggleRepeat()
            },
            icon = if (repeatMode == 1) MetrolistIcons.Rounded.RepeatOne else MetrolistIcons.Rounded.Repeat,
            contentDescription = repeatContentDescription(repeatMode.toRepeatMode()),
            active = repeatMode != 0,
            contentColor = contentColor,
            squish = squish,
        )
    }
}

/** The four round tonal buttons under the controls. [plan] decides which four. */
@Composable
fun MetroLoopActionRow(
    plan: MetroLoopActionPlan,
    isLyricsVisible: Boolean,
    onLyricsClick: () -> Unit,
    sleepTimerState: SleepTimerState,
    onSleepTimerClick: () -> Unit,
    onQueueClick: () -> Unit,
    isCasting: Boolean,
    onCastClick: () -> Unit,
    onMenuClick: () -> Unit,
    squish: Boolean,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberMetrolistHaptics()
    val playerConnection = LocalPlayerSession.current
    val volume by playerConnection?.volume?.collectAsState() ?: remember { mutableFloatStateOf(1f) }
    var lastAudibleVolume by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(volume) {
        if (volume > 0.01f) lastAudibleVolume = volume
    }
    val isMuted = volume <= 0.01f
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        plan.row.forEach { action ->
            when (action) {
                MetroLoopRowAction.LYRICS -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.toggle(!isLyricsVisible)
                            onLyricsClick()
                        },
                        icon = MetrolistIcons.Default.Lyrics,
                        contentDescription = stringResource(Res.string.lyrics),
                        squish = squish,
                        active = isLyricsVisible,
                    )
                }

                MetroLoopRowAction.SLEEP_TIMER -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            onSleepTimerClick()
                        },
                        icon = MetrolistIcons.Default.Bedtime,
                        contentDescription = sleepTimerContentDescription(sleepTimerState),
                        squish = squish,
                        active = sleepTimerState.isActive,
                    )
                }

                MetroLoopRowAction.MUTE -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            if (isMuted) {
                                playerConnection?.setVolume(lastAudibleVolume.coerceAtLeast(0.25f))
                            } else {
                                playerConnection?.setVolume(0f)
                            }
                        },
                        icon =
                            if (isMuted) {
                                MetrolistIcons.AutoMirrored.Filled.VolumeOff
                            } else {
                                MetrolistIcons.AutoMirrored.Filled.VolumeUp
                            },
                        contentDescription = stringResource(if (isMuted) Res.string.unmute else Res.string.mute),
                        squish = squish,
                    )
                }

                MetroLoopRowAction.QUEUE -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            onQueueClick()
                        },
                        icon = MetrolistIcons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = stringResource(Res.string.queue),
                        squish = squish,
                    )
                }

                MetroLoopRowAction.CAST -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            onCastClick()
                        },
                        icon = if (isCasting) MetrolistIcons.Filled.Cast else MetrolistIcons.Outlined.Cast,
                        contentDescription = stringResource(Res.string.cast),
                        squish = squish,
                        active = isCasting,
                        modifier = Modifier.navigationPopupSource(),
                    )
                }

                MetroLoopRowAction.MENU -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            onMenuClick()
                        },
                        icon = MetrolistIcons.Outlined.Tune,
                        contentDescription = stringResource(Res.string.more_options),
                        squish = squish,
                        modifier = Modifier.navigationPopupSource(),
                    )
                }
            }
        }
    }
}

/** The round buttons at the end of the title row: the player menu, plus the lyrics buttons while lyrics show. */
@Composable
fun MetroLoopTitleActions(
    actions: List<MetroLoopTitleAction>,
    isLyricsExpanded: Boolean,
    onToggleLyricsExpanded: () -> Unit,
    onShowLyricsMenu: () -> Unit,
    onShowPlayerMenu: () -> Unit,
    squish: Boolean,
    modifier: Modifier = Modifier,
    isLiked: Boolean = false,
    onToggleLike: () -> Unit = {},
) {
    val haptics = rememberMetrolistHaptics()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { action ->
            when (action) {
                MetroLoopTitleAction.LYRICS_EXPAND -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            onToggleLyricsExpanded()
                        },
                        icon = if (isLyricsExpanded) MetrolistIcons.Default.FullscreenExit else MetrolistIcons.Default.Fullscreen,
                        contentDescription = stringResource(if (isLyricsExpanded) Res.string.collapse else Res.string.expand),
                        squish = squish,
                    )
                }

                MetroLoopTitleAction.LYRICS_MENU -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            onShowLyricsMenu()
                        },
                        icon = MetrolistIcons.Default.MoreHoriz,
                        contentDescription = stringResource(Res.string.more_lyrics_options),
                        squish = squish,
                        modifier = Modifier.navigationPopupSource(),
                    )
                }

                MetroLoopTitleAction.LIKE -> {
                    MetroLoopLikeButton(isLiked = isLiked, onToggleLike = onToggleLike, squish = squish)
                }

                MetroLoopTitleAction.PLAYER_MENU -> {
                    MetroLoopRoundButton(
                        onClick = {
                            haptics.perform(HapticEvent.PRESS)
                            onShowPlayerMenu()
                        },
                        icon = MetrolistIcons.Default.MoreVert,
                        contentDescription = stringResource(Res.string.more_options),
                        squish = squish,
                        modifier = Modifier.navigationPopupSource(),
                    )
                }
            }
        }
    }
}

/** Player-menu entries for the Metrolist actions the MetroLoop row has no room for (see [planMetroLoopActions]). */
@Composable
fun metroLoopMenuActions(
    plan: MetroLoopActionPlan,
    isVideoModeActive: Boolean,
    isVideoModeResolving: Boolean,
    onToggleVideoMode: () -> Unit,
): List<PlayerMenuAction> =
    plan.menu.map { action ->
        when (action) {
            MetroLoopMenuAction.VIDEO_SWITCH -> {
                PlayerMenuAction(
                    icon = if (isVideoModeActive) MetrolistIcons.Outlined.Headphones else MetrolistIcons.Outlined.SmartDisplay,
                    title = stringResource(if (isVideoModeActive) Res.string.switch_to_audio else Res.string.switch_to_video),
                    isLoading = isVideoModeResolving,
                    onClick = onToggleVideoMode,
                )
            }
        }
    }

/** The real codec and bitrate under the seek bar. Nothing is shown when the stream does not report them. */
@Composable
fun MetroLoopCodecBadge(
    label: MetroLoopCodecLabel?,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    if (label == null) return
    val text =
        label.bitrateKbps?.let { kbps -> "${label.codec} · ${stringResource(Res.string.bitrate_value, kbps)}" } ?: label.codec
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Medium,
        color = contentColor.copy(alpha = 0.75f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth(),
    )
}

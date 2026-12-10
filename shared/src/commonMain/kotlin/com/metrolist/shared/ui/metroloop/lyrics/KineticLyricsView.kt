/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Kinetic lyrics style (T27). Condensed kinetic type: each lyric line is a block of one to four words per row in heavy display type,
 * with four word looks (solid, a box that fills in the accent colour, an outline that lights up, a small italic joining word) and a
 * trailing cursor that grows through the line. The active block sits centred on a slowly turning, softened artwork disc; the other
 * blocks fade, shrink and blur with their distance from it. Style design after Obsidian Music v3.5.1 by Varun
 * (github.com/Varun7009); re-implemented from recorded parameters, no source copied.
 *
 * The style draws on its own near-black backdrop ([com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticLyricsBackdrop]), which
 * the player puts in place of the Live Background and the contrast scrim while this style draws ([MetroLoopLyricsBackdropLayer]).
 *
 * Not drawn here, by design for v1: translation and romanization as a second line (plan Q6; "romanize as main" is honoured), text
 * selection, the offset editor. Metrolist's own view still has them (switch the style back, or use landscape).
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.local
import com.metrolist.shared.generated.resources.lyrics_auto_scroll_btn
import com.metrolist.shared.generated.resources.lyrics_not_found
import com.metrolist.shared.generated.resources.lyrics_provided_by
import com.metrolist.shared.generated.resources.metroloop_lyrics_instrumental_break
import com.metrolist.shared.model.lyricsProviderUrl
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.repository.isLocalLyricsProvider
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.MetroLoopToggle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.lyrics.rememberSmoothLyricsPositionState
import com.metrolist.shared.ui.metroloop.lyrics.core.rememberAtPosition
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticBlock
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticStage
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticStageInputs
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticTimeline
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.kineticDisplayEntries
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.kineticMaxCharsPerRow
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.kineticSizeScale
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.planKineticFromEntries
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.rememberKineticPalette
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.resolveKineticMetrics
import com.metrolist.shared.ui.metroloop.lyrics.timeline.LyricsBackdropSignal
import com.metrolist.shared.ui.player.LocalPlayerPlatform
import com.metrolist.shared.ui.player.LocalPlayerPositionActive
import com.metrolist.shared.ui.player.LyricsViewWithPosition
import com.metrolist.shared.ui.player.collectWhilePlayerActive
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.ui.utils.supportsNativeBlur
import org.jetbrains.compose.resources.stringResource

/** True now that the Kinetic renderer is built. Flipped in the same change that implemented [KineticLyricsView]. */
internal val KineticLyricsReady: Boolean get() = true

@Composable
internal fun KineticLyricsView(params: LyricsHostParams) {
    val viewModel = params.viewModel
    val uiState by viewModel.uiState.collectWhilePlayerActive(LocalPlayerPositionActive.current)
    val noLyricsText = stringResource(Res.string.lyrics_not_found)
    val globalOffsetMs = Settings.shared.globalLyricsOffsetMs
    val romanizationOn = Settings.shared.isLyricsRomanizationActive
    val romanizeAsMain = Settings.shared.lyricsRomanizeAsMain
    val sizeScale = kineticSizeScale(Settings.shared.lyricsTextSize)

    // The layout preset and the disc follow the whole window, as recorded; the stage itself fits the lyrics area.
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val windowWidthDp = window.width / density.density
    val windowHeightDp = window.height / density.density
    val statusTopDp = WindowInsets.statusBars.getTop(density) / density.density
    val navBottomDp = WindowInsets.navigationBars.getBottom(density) / density.density
    val metrics =
        remember(windowWidthDp, windowHeightDp, statusTopDp, navBottomDp) {
            resolveKineticMetrics(windowWidthDp, windowHeightDp, statusTopDp, navBottomDp)
        }
    val maxChars = kineticMaxCharsPerRow(metrics.maxCharsPerRow, sizeScale)

    val entries =
        remember(params.lyrics, romanizationOn, romanizeAsMain) { kineticDisplayEntries(params.lyrics, romanizationOn, romanizeAsMain) }
    val blocks =
        remember(entries, params.agents, params.timingOffsetMs, globalOffsetMs, maxChars, noLyricsText) {
            planKineticFromEntries(
                entries = entries,
                agents = params.agents,
                songOffsetMs = params.timingOffsetMs,
                globalOffsetMs = globalOffsetMs,
                maxCharsPerRow = maxChars,
                placeholderTexts = listOf(noLyricsText),
            )
        }
    if (blocks.isEmpty()) {
        // Nothing the style can draw (the host gates this already, so this is a safety net): Metrolist's own view.
        LyricsViewWithPosition(
            viewModel = viewModel,
            lyrics = params.lyrics,
            songwriters = params.songwriters,
            agents = params.agents,
            provider = params.provider,
            timingOffsetMs = params.timingOffsetMs,
            onSeek = params.onSeek,
            isLoading = params.isLoading,
            textColor = params.textColor,
            isCasting = params.isCasting,
            isBuffering = params.isBuffering,
            hostIsPhonePortrait = false,
            modifier = params.modifier,
        )
        return
    }
    val timeline = remember(blocks) { KineticTimeline(blocks) }

    // The player's backdrop gives way to this style's own while the lyrics are open and it really draws here (T31).
    val hostIsPhonePortrait = rememberLyricsPhonePortraitHost()
    val ownsBackdrop = uiState.isLyricsVisible && lyricsOwnsBackdropNow(hostIsPhonePortrait, params.lyrics, params.isLoading)
    DisposableEffect(ownsBackdrop) {
        if (ownsBackdrop) LyricsBackdropSignal.request(MetroLoopLyricsStyle.KINETIC)
        onDispose { if (ownsBackdrop) LyricsBackdropSignal.release(MetroLoopLyricsStyle.KINETIC) }
    }

    val songKey = uiState.currentSong?.id
    val isVisible = LocalPlayerPositionActive.current
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val positionState =
        rememberSmoothLyricsPositionState(
            positionFlow = viewModel.currentPosition,
            isPlaying = uiState.isPlaying,
            songId = songKey,
            playbackSpeed = playbackSpeed,
            isCasting = params.isCasting,
            isBuffering = params.isBuffering,
            enabled = isVisible,
            positionReader = viewModel::currentPositionMs,
        )
    val positionMs: () -> Long = remember(positionState) { { positionState.longValue } }
    // The one focus lookup of a frame; the stage recomposes only when its answer changes (about once a line).
    val focus = rememberAtPosition(timeline, positionState) { timeline.focusAt(it) }

    val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val reducedMotion = rememberReducedMotion() || motionScale == 0f
    val platformBlur = supportsNativeBlur()
    val artworkUrl = uiState.currentSong?.displayThumbnail
    val palette = rememberKineticPalette(artworkUrl, reducedMotion)

    // Long press shares the line through the same platform action Metrolist's own view uses (null where there is none).
    val shareLyrics = LocalPlayerPlatform.current.lyricsShareAction(viewModel)
    val uriHandler = LocalUriHandler.current
    val providerUrl = lyricsProviderUrl(params.provider, uiState.lyricsMeta?.sourceId, uiState.lyricsMeta?.lyricSource)
    val displayedProvider = if (isLocalLyricsProvider(params.provider)) stringResource(Res.string.local) else params.provider
    val providerName = displayedProvider?.takeIf { it.isNotBlank() }
    val providerLabel = providerName?.let { stringResource(Res.string.lyrics_provided_by, it) }

    KineticStage(
        inputs =
            KineticStageInputs(
                blocks = blocks,
                timeline = timeline,
                focus = focus,
                positionMs = positionMs,
                initialPositionMs = viewModel.currentPositionMs(),
                songKey = songKey,
                artworkUrl = artworkUrl,
                metrics = metrics,
                sizeScale = sizeScale,
                windowWidthDp = windowWidthDp,
                windowHeightDp = windowHeightDp,
                statusTopDp = statusTopDp,
                navBottomDp = navBottomDp,
                playing = uiState.isPlaying,
                visible = isVisible,
                reducedMotion = reducedMotion,
                blurOn = platformBlur && Settings.shared.metroLoopLyricsBlur != MetroLoopToggle.OFF,
                seekEnabled = Settings.shared.lyricsClickToSeek,
                instrumentalLabel = stringResource(Res.string.metroloop_lyrics_instrumental_break),
                resumeLabel = stringResource(Res.string.lyrics_auto_scroll_btn),
                providerLabel = providerLabel,
                onProviderClick = providerUrl?.let { url -> { uriHandler.openUri(url) } },
                onSeekBlock = { block -> seekToBlock(params, block) },
                onShareBlock = shareLyrics?.let { share -> { block -> share(block.rawText) } },
            ),
        palette = palette,
        modifier = params.modifier,
    )
}

private fun seekToBlock(
    params: LyricsHostParams,
    block: KineticBlock,
) {
    params.onSeek(
        block.startMs,
        PlaybackSeekSource(
            "lyrics_tap",
            mapOf(
                "style" to "kinetic",
                "blockIndex" to block.index.toString(),
                "rowKind" to if (block.isInstrumental) "gap" else "line",
            ),
        ),
    )
}

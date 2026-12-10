/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * The Lyrics settings preview follows the chosen lyrics style (T32). Fluid draws in the preview through the same code as in the
 * player, fed by the preview's own clock. Kinetic and Timeline are built for the whole player (a full-screen backdrop, and a disc or
 * a camera placed in window coordinates), so a box a few lines tall cannot show them honestly: the preview keeps Metrolist's view
 * and a note says why. New design; nothing here comes from Obsidian.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_lyrics_preview_full_screen
import com.metrolist.shared.generated.resources.metroloop_lyrics_preview_not_here
import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.repository.LYRICS_PREVIEW_VIDEO_ID
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.settings.lyricsStyleLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource

/** Why the preview shows Metrolist's view although a fork style is chosen. */
internal enum class LyricsPreviewNote {
    /** The style fills the whole player (it owns its backdrop), so the small preview cannot show it. */
    FULL_SCREEN,

    /** The style draws only on the portrait phone player, and this window is not one (tablet, landscape, desktop). */
    NOT_HERE,
}

/** The note under the preview's title, or null when the preview shows what the player shows. */
internal fun lyricsPreviewNote(
    style: MetroLoopLyricsStyle,
    ready: Set<MetroLoopLyricsStyle>,
    hostIsPhonePortrait: Boolean,
): LyricsPreviewNote? =
    when {
        style == MetroLoopLyricsStyle.METROLIST || style !in ready -> null
        !hostIsPhonePortrait -> LyricsPreviewNote.NOT_HERE
        traitsOf(style).ownsBackdrop -> LyricsPreviewNote.FULL_SCREEN
        else -> null
    }

/**
 * Whether the preview draws the chosen style itself: the player would draw it here (the host gate, with the preview's lyrics) and
 * it fits in a box (no note). Unsynced preview lyrics fall back to Metrolist's view, as in the player.
 */
internal fun lyricsPreviewDrawsStyle(
    style: MetroLoopLyricsStyle,
    ready: Set<MetroLoopLyricsStyle>,
    hostIsPhonePortrait: Boolean,
    lyrics: List<LyricsEntry>,
): Boolean =
    lyricsPreviewNote(style, ready, hostIsPhonePortrait) == null &&
        resolveLyricsRenderer(style, hostIsPhonePortrait, lyricsCanUseForkStyle(lyrics, isLoading = false), ready) !=
        LyricsRenderer.METROLIST

/** The note under the Lyrics settings preview's title; draws nothing when the preview shows what the player shows. */
@Composable
internal fun MetroLoopLyricsPreviewNote() {
    val style = Settings.shared.metroLoopLyricsStyle
    if (style == MetroLoopLyricsStyle.METROLIST) return
    val note = lyricsPreviewNote(style, readyLyricsStyles(), rememberLyricsPhonePortraitHost()) ?: return
    val text =
        when (note) {
            LyricsPreviewNote.FULL_SCREEN -> Res.string.metroloop_lyrics_preview_full_screen
            LyricsPreviewNote.NOT_HERE -> Res.string.metroloop_lyrics_preview_not_here
        }
    Text(
        text = stringResource(text, lyricsStyleLabel(style)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    )
}

/**
 * What the Lyrics settings preview draws for the chosen style: Fluid, fed by the preview's own values, or null, so the preview shows
 * Metrolist's view. The arguments are the preview's own: [useCurrent] picks the playing song's lyrics and position over the
 * preview's sample and its clock ([previewPosition], [previewPlaying], [onPreviewSeek]). Never touches the player's backdrop.
 * It returns the content instead of drawing it so the hook is a `when` branch: an early return out of the preview's inline `key`
 * block does not dex for Android.
 */
@Composable
internal fun metroLoopLyricsPreview(
    useCurrent: Boolean,
    lyrics: List<LyricsEntry>,
    agents: Map<String, AgentInfo>,
    provider: String?,
    timingOffsetMs: Int,
    previewPosition: Long,
    currentPosition: StateFlow<Long>?,
    positionReader: (() -> Long)?,
    isPlaying: Boolean,
    previewPlaying: Boolean,
    playbackSpeed: Float,
    songId: String?,
    isCasting: Boolean,
    isBuffering: Boolean,
    onSeek: (Long, PlaybackSeekSource) -> Unit,
    onPreviewSeek: (Long) -> Unit,
): (@Composable () -> Unit)? {
    val style = Settings.shared.metroLoopLyricsStyle
    if (style == MetroLoopLyricsStyle.METROLIST) return null
    val host = rememberLyricsPhonePortraitHost()
    if (!lyricsPreviewDrawsStyle(style, readyLyricsStyles(), host, lyrics)) return null
    return {
        FluidPreview(
            useCurrent,
            lyrics,
            agents,
            provider,
            timingOffsetMs,
            previewPosition,
            currentPosition,
            positionReader,
            isPlaying,
            previewPlaying,
            playbackSpeed,
            songId,
            isCasting,
            isBuffering,
            onSeek,
            onPreviewSeek,
        )
    }
}

@Composable
private fun FluidPreview(
    useCurrent: Boolean,
    lyrics: List<LyricsEntry>,
    agents: Map<String, AgentInfo>,
    provider: String?,
    timingOffsetMs: Int,
    previewPosition: Long,
    currentPosition: StateFlow<Long>?,
    positionReader: (() -> Long)?,
    isPlaying: Boolean,
    previewPlaying: Boolean,
    playbackSpeed: Float,
    songId: String?,
    isCasting: Boolean,
    isBuffering: Boolean,
    onSeek: (Long, PlaybackSeekSource) -> Unit,
    onPreviewSeek: (Long) -> Unit,
) {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val previewFlow = remember { MutableStateFlow(previewPosition) }
    SideEffect { previewFlow.value = previewPosition }
    val current = if (useCurrent) currentPosition else null
    val previewReader = remember(previewFlow) { { previewFlow.value } }
    val playback =
        LyricsPlayback(
            songKey = if (useCurrent) songId else LYRICS_PREVIEW_VIDEO_ID,
            isPlaying = if (useCurrent) isPlaying else previewPlaying,
            playbackSpeed = if (useCurrent) playbackSpeed else 1f,
            positionFlow = current ?: previewFlow,
            positionReader = (if (current != null) positionReader else null) ?: previewReader,
            active = lifecycleState == Lifecycle.State.RESUMED,
            isCasting = useCurrent && isCasting,
            isBuffering = useCurrent && isBuffering,
            providerUrl = null,
            shareLyrics = null,
        )
    FluidLyrics(
        lyrics = lyrics,
        agents = agents,
        provider = provider,
        timingOffsetMs = if (useCurrent) timingOffsetMs else 0,
        onSeek = { positionMs, source -> if (useCurrent) onSeek(positionMs, source) else onPreviewSeek(positionMs) },
        textColorIn = MaterialTheme.colorScheme.onSurface,
        playback = playback,
        modifier = Modifier.fillMaxSize(),
        fallback = {},
    )
}

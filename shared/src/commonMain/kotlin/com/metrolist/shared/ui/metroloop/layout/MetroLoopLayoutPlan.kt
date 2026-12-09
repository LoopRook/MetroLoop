/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): player layout. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.layout

/** Portrait phones only: tablets and unfolded foldables (smallest width 600 dp and up) keep Metrolist's layouts. */
const val METROLOOP_PHONE_MAX_SMALLEST_WIDTH_DP = 600

/** Whether the MetroLoop layout may be used on this device at all: a phone, not a TV, with the layout resolved on. */
fun isMetroLoopPhone(
    metroLoopLayout: Boolean,
    isTv: Boolean,
    smallestWidthDp: Float,
): Boolean = metroLoopLayout && !isTv && smallestWidthDp < METROLOOP_PHONE_MAX_SMALLEST_WIDTH_DP

/** The MetroLoop layout is portrait phone only for now; landscape keeps Metrolist's layouts. */
fun useMetroLoopPortraitLayout(
    metroLoopPhone: Boolean,
    useLandscapeLayout: Boolean,
): Boolean = metroLoopPhone && !useLandscapeLayout

/** What one button of the bottom action row does. */
enum class MetroLoopRowAction {
    LYRICS,
    SLEEP_TIMER,
    MUTE,
    QUEUE,
    CAST,
    MENU,
}

/** Metrolist actions the MetroLoop row has no room for; they move into the player menu. */
enum class MetroLoopMenuAction {
    VIDEO_SWITCH,
}

data class MetroLoopActionPlan(
    val row: List<MetroLoopRowAction>,
    val menu: List<MetroLoopMenuAction>,
)

/**
 * Splits Metrolist's player actions between the four-button row and the player menu, so nothing becomes unreachable.
 *
 * Slots: lyrics, a sleep timer (a Listen Together guest cannot use one, so it gets mute), the queue, and either
 * cast or the player menu. Shuffle and repeat sit beside the transport controls, where their state stays visible;
 * the audio/video switch lives in the player menu.
 */
fun planMetroLoopActions(
    isListenTogetherGuest: Boolean,
    castAvailable: Boolean,
    videoSwitchAvailable: Boolean,
): MetroLoopActionPlan {
    val row =
        listOf(
            MetroLoopRowAction.LYRICS,
            if (isListenTogetherGuest) MetroLoopRowAction.MUTE else MetroLoopRowAction.SLEEP_TIMER,
            MetroLoopRowAction.QUEUE,
            if (castAvailable && !isListenTogetherGuest) MetroLoopRowAction.CAST else MetroLoopRowAction.MENU,
        )
    val menu = if (videoSwitchAvailable) listOf(MetroLoopMenuAction.VIDEO_SWITCH) else emptyList()
    return MetroLoopActionPlan(row = row, menu = menu)
}

/** Buttons at the end of the title row. The player menu is always among them. */
enum class MetroLoopTitleAction {
    LYRICS_EXPAND,
    LYRICS_MENU,
    LIKE,
    PLAYER_MENU,
}

/** Where the like button of the MetroLoop layout lives. Exactly one host at a time, so there are never two hearts. */
enum class MetroLoopLikeHost {
    /** The round button at the end of the top bar. */
    TOP_BAR,

    /** The title/artist row, next to the player menu. */
    TITLE_ROW,

    /** Not the MetroLoop layout: Metrolist's own like button stays. */
    NONE,
}

/**
 * The top bar is drawn in the cover branch of the lyrics toggle and is hidden by Immersive's full-bleed art. Whenever it
 * is not on screen the title row carries the heart, so a song can always be liked from the player.
 */
fun metroLoopLikeHost(
    portrait: Boolean,
    immersiveCapable: Boolean,
    lyricsVisible: Boolean,
): MetroLoopLikeHost =
    when {
        !portrait -> MetroLoopLikeHost.NONE
        immersiveCapable || lyricsVisible -> MetroLoopLikeHost.TITLE_ROW
        else -> MetroLoopLikeHost.TOP_BAR
    }

/**
 * While lyrics show, the lyrics-only buttons Metrolist has in that spot stay reachable next to the menu. [likeInTitleRow]
 * adds the heart beside the player menu when the top bar is not there to hold it.
 */
fun planMetroLoopTitleActions(
    isLyricsVisible: Boolean,
    likeInTitleRow: Boolean = false,
): List<MetroLoopTitleAction> =
    buildList {
        if (isLyricsVisible) {
            add(MetroLoopTitleAction.LYRICS_EXPAND)
            add(MetroLoopTitleAction.LYRICS_MENU)
        }
        if (likeInTitleRow) add(MetroLoopTitleAction.LIKE)
        add(MetroLoopTitleAction.PLAYER_MENU)
    }

data class MetroLoopCodecLabel(
    val codec: String,
    val bitrateKbps: Int?,
)

/**
 * The real AUDIO codec of the playing stream, with its bitrate only when that bitrate is the audio's own.
 *
 * A muxed progressive stream lists both codecs ("avc1.42001E, mp4a.40.2") and reports one combined bitrate,
 * so there the audio codec is shown without a bitrate. Nothing is shown when no audio codec is reported.
 * There is no fixed "Lossless" label: only what the stream says is shown.
 */
fun metroLoopCodecLabel(
    codecs: String?,
    mimeType: String?,
    bitrateBps: Int?,
): MetroLoopCodecLabel? {
    val raw =
        codecs?.takeIf { it.isNotBlank() }
            ?: mimeType?.let(::codecsFromMimeType)
            ?: return null
    val entries =
        raw
            .split(',')
            .map { it.trim().trim('"').lowercase() }
            .filter { it.isNotEmpty() }
    if (entries.isEmpty()) return null
    val hasVideoCodec = entries.any { entry -> VideoCodecPrefixes.any(entry::startsWith) }
    val videoMime = mimeType?.trim()?.lowercase()?.startsWith("video/") == true
    val audioOnly = !hasVideoCodec && !videoMime
    val name =
        entries.firstNotNullOfOrNull(::audioCodecName)
            // An unrecognised codec is only trusted when nothing marks the stream as carrying video.
            ?: entries.first().takeIf { audioOnly }?.uppercase()
            ?: return null
    return MetroLoopCodecLabel(codec = name, bitrateKbps = bitrateBps?.takeIf { audioOnly && it >= 1_000 }?.div(1_000))
}

private val VideoCodecPrefixes = listOf("avc", "av01", "vp8", "vp9", "vp09", "hvc", "hev", "dvh", "theora", "mp4v")

private fun audioCodecName(entry: String): String? =
    when {
        entry.startsWith("opus") -> "Opus"
        entry.startsWith("mp4a.40.34") || entry == "mp3" -> "MP3"
        entry.startsWith("mp4a") || entry == "aac" -> "AAC"
        entry.startsWith("flac") -> "FLAC"
        entry.startsWith("alac") -> "ALAC"
        entry.startsWith("vorbis") -> "Vorbis"
        entry.startsWith("ec-3") || entry.startsWith("ac-3") -> "Dolby"
        else -> null
    }

private fun codecsFromMimeType(mimeType: String): String? {
    val value = mimeType.substringAfter("codecs=", "").trim().trim('"')
    return value.takeIf { it.isNotEmpty() }
}

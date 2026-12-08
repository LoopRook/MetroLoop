/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): player layout. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.layout

/** The Obsidian layout is portrait phone only for now; landscape and tablet keep Metrolist's layouts. */
fun useObsidianPortraitLayout(
    obsidianLayout: Boolean,
    isTv: Boolean,
    useLandscapeLayout: Boolean,
): Boolean = obsidianLayout && !isTv && !useLandscapeLayout

/** What one button of the bottom action row does. */
enum class ObsidianRowAction {
    LYRICS,
    SLEEP_TIMER,
    MUTE,
    QUEUE,
    CAST,
    MENU,
}

/** Metrolist actions the Obsidian row has no room for; they move into the player menu. */
enum class ObsidianMenuAction {
    VIDEO_SWITCH,
    SHUFFLE,
    REPEAT,
}

data class ObsidianActionPlan(
    val row: List<ObsidianRowAction>,
    val menu: List<ObsidianMenuAction>,
)

/**
 * Splits Metrolist's player actions between the four-button row and the player menu, so nothing becomes unreachable.
 *
 * Slots: lyrics, a sleep timer (a Listen Together guest cannot use one, so it gets mute), the queue, and either
 * cast or the player menu. Shuffle and repeat are not part of the Obsidian row; they, and the audio/video switch,
 * live in the player menu.
 */
fun planObsidianActions(
    isListenTogetherGuest: Boolean,
    castAvailable: Boolean,
    videoSwitchAvailable: Boolean,
): ObsidianActionPlan {
    val row =
        listOf(
            ObsidianRowAction.LYRICS,
            if (isListenTogetherGuest) ObsidianRowAction.MUTE else ObsidianRowAction.SLEEP_TIMER,
            ObsidianRowAction.QUEUE,
            if (castAvailable && !isListenTogetherGuest) ObsidianRowAction.CAST else ObsidianRowAction.MENU,
        )
    val menu =
        buildList {
            if (videoSwitchAvailable) add(ObsidianMenuAction.VIDEO_SWITCH)
            if (!isListenTogetherGuest) {
                add(ObsidianMenuAction.SHUFFLE)
                add(ObsidianMenuAction.REPEAT)
            }
        }
    return ObsidianActionPlan(row = row, menu = menu)
}

/** Buttons at the end of the title row. The player menu is always among them. */
enum class ObsidianTitleAction {
    LYRICS_EXPAND,
    LYRICS_MENU,
    PLAYER_MENU,
}

/** While lyrics show, the lyrics-only buttons Metrolist has in that spot stay reachable next to the menu. */
fun planObsidianTitleActions(isLyricsVisible: Boolean): List<ObsidianTitleAction> =
    if (isLyricsVisible) {
        listOf(ObsidianTitleAction.LYRICS_EXPAND, ObsidianTitleAction.LYRICS_MENU, ObsidianTitleAction.PLAYER_MENU)
    } else {
        listOf(ObsidianTitleAction.PLAYER_MENU)
    }

data class ObsidianCodecLabel(
    val codec: String,
    val bitrateKbps: Int?,
)

/**
 * The real codec and bitrate of the playing stream, or null when the stream does not report them.
 * There is no fixed "Lossless" label: only what the stream says is shown.
 */
fun obsidianCodecLabel(
    codecs: String?,
    mimeType: String?,
    bitrateBps: Int?,
): ObsidianCodecLabel? {
    val raw =
        codecs?.takeIf { it.isNotBlank() }
            ?: mimeType?.let(::codecsFromMimeType)
            ?: return null
    val first =
        raw
            .substringBefore(',')
            .trim()
            .trim('"')
            .lowercase()
    if (first.isEmpty()) return null
    val name =
        when {
            first.startsWith("opus") -> "Opus"
            first.startsWith("mp4a.40.34") || first == "mp3" -> "MP3"
            first.startsWith("mp4a") || first == "aac" -> "AAC"
            first.startsWith("flac") -> "FLAC"
            first.startsWith("alac") -> "ALAC"
            first.startsWith("vorbis") -> "Vorbis"
            first.startsWith("ec-3") || first.startsWith("ac-3") -> "Dolby"
            else -> first.uppercase()
        }
    return ObsidianCodecLabel(codec = name, bitrateKbps = bitrateBps?.takeIf { it >= 1_000 }?.div(1_000))
}

private fun codecsFromMimeType(mimeType: String): String? {
    val value = mimeType.substringAfter("codecs=", "").trim().trim('"')
    return value.takeIf { it.isNotEmpty() }
}

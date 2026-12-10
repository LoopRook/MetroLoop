// MetroLoop (Metrolist fork), GPL-3.0.
package com.metrolist.shared.ui.metroloop.lyrics.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember

/**
 * What [at] answers for the song position, remembered for [key] and recomputed as the position moves. The smooth position state is
 * replaced whenever the player is hidden and shown again (screen off, player minimised, queue opened), so it must be a key too:
 * remembered for the lines alone, the answer stayed on the state from before and the lit line froze.
 */
@Composable
internal fun <T> rememberAtPosition(
    key: Any,
    position: LongState,
    at: (Long) -> T,
): State<T> = remember(key, position) { derivedStateOf { at(position.longValue) } }

/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: a stub for the \"Today\" part of style B's page. It only names itself in its box so the page can be seen on the
 * phone; a later task replaces the body and keeps this signature.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.metroloop_picks_today
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import org.jetbrains.compose.resources.stringResource

@Suppress("UNUSED_PARAMETER")
@Composable
fun HomeBToday(
    state: HomePicksState,
    look: HomeLook,
    metrics: HomeBMetrics,
    sceneTop: Float,
    scroll: () -> Float,
    actions: HomeBActions,
) {
    HomeBStubLabel(stringResource(Res.string.metroloop_picks_today), look)
}

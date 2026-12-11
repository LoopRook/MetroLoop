/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: the account menu's extra rows while style B is on: Listen Together (when enabled), Devtools (when unlocked) and
 * Recognition, each doing what its Metrolist top bar button does. History is the menu's own row.
 */

package com.metrolist.android.ui.metroloop

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.devtools_title
import com.metrolist.shared.generated.resources.listen_together
import com.metrolist.shared.generated.resources.recognition
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.metroloop.home.b.HomeBMenuRow
import com.metrolist.shared.ui.metroloop.home.b.homeBAccountMenuExtras
import com.metrolist.shared.ui.navigation.Navigator
import com.metrolist.shared.ui.navigation.Screen
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun rememberHomeBAccountExtras(navigator: Navigator): (@Composable ColumnScope.((() -> Unit) -> Unit) -> Unit)? {
    val listenTogether = stringResource(Res.string.listen_together)
    val devtools = stringResource(Res.string.devtools_title)
    val recognition = stringResource(Res.string.recognition)
    val rows = ArrayList<HomeBMenuRow>(3)
    if (Settings.shared.listenTogetherEnabled) {
        rows += HomeBMenuRow(listenTogether, MetrolistIcons.Outlined.Group) { navigator.navigate(Screen.ListenTogether) }
    }
    if (Settings.shared.devtoolsUnlocked) {
        rows += HomeBMenuRow(devtools, MetrolistIcons.Outlined.Settings) { navigator.navigate(Screen.Devtools) }
    }
    rows += HomeBMenuRow(recognition, MetrolistIcons.Rounded.Mic) { navigator.navigate(Screen.Recognition) }
    return homeBAccountMenuExtras(rows)
}

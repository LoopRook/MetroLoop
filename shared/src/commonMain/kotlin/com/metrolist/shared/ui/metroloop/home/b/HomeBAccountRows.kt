/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: the rows added to the account menu while style B is on, for the buttons Metrolist's own top bar has and style B's
 * page does not (Listen Together, Devtools, Recognition). History is the menu's own row.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.settings.SettingsNavigationRow

/** One extra account menu row. */
class HomeBMenuRow(
    val title: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/** The account menu's `afterMenuContent` for [rows]; null when there are none. */
fun homeBAccountMenuExtras(rows: List<HomeBMenuRow>): (@Composable ColumnScope.((() -> Unit) -> Unit) -> Unit)? {
    if (rows.isEmpty()) return null
    return { dismissThen ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEachIndexed { index, row ->
                SettingsNavigationRow(
                    title = row.title,
                    icon = row.icon,
                    iconSize = 28.dp,
                    iconTint = MaterialTheme.colorScheme.primary,
                    trailingContent = null,
                    first = index == 0,
                    last = index == rows.lastIndex,
                    onClick = { dismissThen(row.onClick) },
                )
            }
        }
    }
}

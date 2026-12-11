/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: two things MetrolistApp only knows after the place where it provides its locals: the account button and the way
 * to open the full player. The app fills these in later; style B reads them through [LocalOpenPlayer] and
 * [LocalAppAccountButton], which hand out the stable proxies below.
 */

package com.metrolist.android.ui.metroloop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier

internal class HomeBSlots {
    var openPlayerAction: () -> Unit = {}

    private val account = mutableStateOf<@Composable (Modifier) -> Unit>({})

    fun setAccountButton(content: @Composable (Modifier) -> Unit) {
        account.value = content
    }

    val openPlayer: () -> Unit = { openPlayerAction() }

    val accountButton: @Composable (Modifier) -> Unit = { modifier -> account.value(modifier) }
}

/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T40: debug builds only. Reads and sets the home style options from adb, so a phone check needn't tap through Settings.
 *
 * adb shell am broadcast -n <package>/com.metrolist.android.ui.metroloop.HomeLookDebugReceiver \
 *   --es style HOME_A --es themeA CUSTOM --es backgroundA f6efe2 --es barShape EDGE
 *
 * Every extra is optional; the reply lists all the values after the change, in the form that can be passed back in.
 */

package com.metrolist.android.ui.metroloop

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.metrolist.shared.settings.Settings
import kotlin.reflect.KMutableProperty0

class HomeLookDebugReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val settings = Settings.shared
        val options =
            mapOf(
                "style" to choice(settings::metroLoopHomeStyle),
                "themeA" to choice(settings::metroLoopHomeThemeA),
                "themeB" to choice(settings::metroLoopHomeThemeB),
                "backgroundA" to colour(settings::metroLoopHomeBackgroundA),
                "letteringA" to choice(settings::metroLoopHomeLetteringA),
                "letteringColorA" to colour(settings::metroLoopHomeLetteringColorA),
                "wallB" to colour(settings::metroLoopHomeWallB),
                "accentB" to colour(settings::metroLoopHomeAccentB),
                "barShape" to choice(settings::metroLoopHomeBarShape),
                "materialA" to choice(settings::metroLoopHomeBarMaterialA),
                "materialB" to choice(settings::metroLoopHomeBarMaterialB),
                "openedTabs" to choice(settings::metroLoopHomeOpenedTabs),
                "names" to
                    Option(
                        { settings.metroLoopHomeBarNames.toString() },
                        { settings.metroLoopHomeBarNames = it.toBooleanStrict() },
                    ),
            )
        val problems = mutableListOf<String>()
        for (name in intent.extras?.keySet().orEmpty()) {
            val value = intent.getStringExtra(name)
            val option = options[name]
            if (option == null || value == null || runCatching { option.set(value) }.isFailure) problems += "$name=$value"
        }
        resultCode = if (problems.isEmpty()) 0 else 1
        resultData = (options.map { (name, option) -> "$name=${option.get()}" } + problems.map { "REFUSED $it" }).joinToString(" ")
    }

    private class Option(
        val get: () -> String,
        val set: (String) -> Unit,
    )

    private inline fun <reified T : Enum<T>> choice(property: KMutableProperty0<T>) =
        Option({ property.get().name }, { property.set(enumValueOf<T>(it)) })

    private fun colour(property: KMutableProperty0<Long>) =
        Option(
            { property.get().toString(16).padStart(6, '0') },
            { hex ->
                require(hex.length == 6)
                property.set(hex.toLong(16))
            },
        )
}

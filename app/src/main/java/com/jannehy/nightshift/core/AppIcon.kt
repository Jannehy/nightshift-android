package com.jannehy.nightshift.core

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The icon on the home screen, in one of the colours the app comes with.
 *
 * Android has no call for this. Every colour is a launcher entry of its own in
 * the manifest, all of them open the same activity, and exactly one is switched on.
 */
object AppIcon {

    /** Named as in [Accents.swatches]; the first is on in a fresh installation. */
    private val names = Accents.swatches.map { it.first }

    /** The first keeps the name the app's only entry had up to 1.3, so an update leaves it where it is on the home screen. */
    private fun component(context: Context, name: String) =
        ComponentName(context.packageName, "com.jannehy.nightshift." + if (name == names.first()) "MainActivity" else name + "Icon")

    private fun isOn(context: Context, name: String) = when (context.packageManager.getComponentEnabledSetting(component(context, name))) {
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> name == names.first()
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        else -> false
    }

    /** The one on the home screen now. */
    fun worn(context: Context): String = names.firstOrNull { isOn(context, it) } ?: names.first()

    /**
     * Puts the icon [name] on. Called as the app leaves the screen: the home
     * screen draws itself anew after a change, and the app loses its place
     * among the recent ones.
     */
    fun wear(context: Context, name: String) {
        if (name !in names) return
        fun turn(which: String, on: Boolean) {
            if (isOn(context, which) == on) return
            val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            context.packageManager.setComponentEnabledSetting(component(context, which), state, PackageManager.DONT_KILL_APP)
        }
        // The new one first: there is no moment without a way into the app.
        runCatching {
            turn(name, true)
            names.forEach { if (it != name) turn(it, false) }
        }
    }
}

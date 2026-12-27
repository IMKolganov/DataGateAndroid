package com.imkolganov.datagate.ui.theme

import android.content.ComponentName
import com.imkolganov.datagate.R
import android.os.Build
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import com.imkolganov.datagate.logger.VpnDebugLogger

/** Swaps the home screen icon between the regular and the holiday launcher alias. */
object LauncherIconSwitcher {
    // Class names use the namespace, which differs from the package name in the dev flavor.
    private const val DEFAULT_ALIAS = "com.imkolganov.datagate.MainActivity"
    private const val NEW_YEAR_ALIAS = "com.imkolganov.datagate.LauncherNewYear"

    /**
     * Follows the season and the user's setting. Call while the app is in the background:
     * some launchers close the app's task when its entry changes.
     */
    fun sync(context: Context) {
        val festive = isFestive(context)
        runCatching {
            // Enable the new entry first so the app is never left without one.
            if (festive) {
                set(context, NEW_YEAR_ALIAS, true)
                set(context, DEFAULT_ALIAS, false)
            } else {
                set(context, DEFAULT_ALIAS, true)
                set(context, NEW_YEAR_ALIAS, false)
            }
        }.onFailure { VpnDebugLogger.w("LauncherIcon", "Could not switch the icon", it) }
    }

    /** The splash screen of the next start; the system remembers the choice. */
    fun syncSplash(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        activity.splashScreen.setSplashScreenTheme(
            if (isFestive(activity)) {
                R.style.Theme_DataGateAndroid_NewYearSplash
            } else {
                R.style.Theme_DataGateAndroid
            }
        )
    }

    private fun isFestive(context: Context) =
        isNewYearSeason() && NewYearThemePreferenceStore.isEnabled(context)

    private fun set(context: Context, alias: String, enabled: Boolean) {
        val component = ComponentName(context.packageName, alias)
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        val manager = context.packageManager
        if (manager.getComponentEnabledSetting(component) == state) return
        manager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
    }
}

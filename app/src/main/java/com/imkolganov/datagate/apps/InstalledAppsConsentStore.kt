package com.imkolganov.datagate.apps

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The user's answer to "may the app send the list of installed apps to the server".
 * Nothing is sent until they say yes.
 */
object InstalledAppsConsentStore {
    private const val PREFS = "installed_apps_sharing"
    private const val KEY_CONSENT = "consent"
    private const val KEY_UPLOADED = "uploaded"

    private val state = MutableStateFlow<Boolean?>(null)

    /** `null` — not asked yet. */
    fun consent(context: Context): StateFlow<Boolean?> {
        val prefs = prefs(context)
        state.value = if (prefs.contains(KEY_CONSENT)) prefs.getBoolean(KEY_CONSENT, false) else null
        return state
    }

    fun setConsent(context: Context, granted: Boolean) {
        prefs(context).edit { putBoolean(KEY_CONSENT, granted) }
        state.value = granted
    }

    /** True while the server may still hold a list sent from this device. */
    fun hasUploaded(context: Context): Boolean = prefs(context).getBoolean(KEY_UPLOADED, false)

    fun setUploaded(context: Context, uploaded: Boolean) {
        prefs(context).edit { putBoolean(KEY_UPLOADED, uploaded) }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

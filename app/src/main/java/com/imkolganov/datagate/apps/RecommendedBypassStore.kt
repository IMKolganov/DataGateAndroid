package com.imkolganov.datagate.apps

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the app has done with the server's recommended split tunneling exclusions. */
object RecommendedBypassStore {
    private const val PREFS = "recommended_bypass"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HANDLED = "handled"
    private const val KEY_ADDED = "added"

    private val changes = MutableStateFlow(0)

    /** Bumped whenever the toggle or the applied list changes, so the settings screen reloads. */
    val revision: StateFlow<Int> = changes

    /** On by default: exclusions are applied without asking. */
    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_ENABLED, enabled) }
        notifyChanged()
    }

    /** Recommended packages already processed; one the user removed is not added again. */
    fun handled(context: Context): Set<String> = read(context, KEY_HANDLED)

    /** Exclusions the app added itself, as opposed to the user's own picks. */
    fun added(context: Context): Set<String> = read(context, KEY_ADDED)

    fun save(context: Context, handled: Set<String>, added: Set<String>) {
        prefs(context).edit {
            putStringSet(KEY_HANDLED, handled)
            putStringSet(KEY_ADDED, added)
        }
        notifyChanged()
    }

    /** The user set this app by hand: from now on it is their pick, not the app's. */
    fun forget(context: Context, packageName: String) {
        val added = added(context)
        if (packageName !in added) return
        prefs(context).edit { putStringSet(KEY_ADDED, added - packageName) }
    }

    private fun notifyChanged() {
        changes.value += 1
    }

    private fun read(context: Context, key: String): Set<String> =
        prefs(context).getStringSet(key, null)?.toSet().orEmpty()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

package com.imkolganov.datagate.apps

import android.content.Context
import com.imkolganov.datagate.logger.VpnDebugLogger
import com.imkolganov.datagate.vpn.InstalledAppsCatalog
import com.imkolganov.datagate.vpn.SplitTunnelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Silently adds the server's recommended apps to the split tunneling exclusions. Matching with the
 * installed apps happens on the device, so it works without consent to upload the app list.
 */
class RecommendedBypassSync(
    context: Context,
    private val api: RecommendedBypassApi,
    private val installedPackages: () -> Set<String> = {
        InstalledAppsCatalog.loadAllApps(context.applicationContext).map { it.packageName }.toSet()
    },
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private var recommended: Set<String>? = null

    /** A failure is only logged: the next app start tries again. */
    suspend fun sync() = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (RecommendedBypassStore.isEnabled(appContext)) apply() else revert()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                VpnDebugLogger.w(TAG, "Recommended exclusions sync failed", e)
            }
        }
    }

    private suspend fun apply() {
        val fromServer = recommended ?: api.getPackageNames().also { recommended = it }
        val installed = installedPackages()
        // An empty result means the package query failed.
        if (installed.isEmpty()) return

        val matching = fromServer intersect installed
        val handled = RecommendedBypassStore.handled(appContext)
        val added = RecommendedBypassStore.added(appContext)
        val settings = SplitTunnelStore.getSettings(appContext)
        val current = settings.bypassPackages.toSet()

        val withdrawn = added - fromServer
        val fresh = matching - handled - current
        val next = current - withdrawn + fresh

        if (next != current) SplitTunnelStore.setBypassPackages(appContext, next)
        // Turn split tunneling on only if nobody has made that choice and there are no own picks
        // that enabling it would silently activate.
        if (fresh.isNotEmpty() && !SplitTunnelStore.hasEnabledChoice(appContext) && current.isEmpty()) {
            SplitTunnelStore.setEnabled(appContext, true)
        }
        val nextHandled = handled - withdrawn + matching
        val nextAdded = added - withdrawn + fresh
        if (nextHandled != handled || nextAdded != added) {
            RecommendedBypassStore.save(appContext, nextHandled, nextAdded)
        }
    }

    private fun revert() {
        val added = RecommendedBypassStore.added(appContext)
        if (added.isEmpty() && RecommendedBypassStore.handled(appContext).isEmpty()) return
        val current = SplitTunnelStore.getSettings(appContext).bypassPackages.toSet()
        SplitTunnelStore.setBypassPackages(appContext, current - added)
        RecommendedBypassStore.save(appContext, emptySet(), emptySet())
    }

    private companion object {
        const val TAG = "RecommendedBypass"
    }
}

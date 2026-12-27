package com.imkolganov.datagate.apps

import android.content.Context
import com.imkolganov.datagate.identity.InstallationIdDataStoreProvider
import com.imkolganov.datagate.logger.VpnDebugLogger
import com.imkolganov.datagate.vpn.InstalledAppInfo
import com.imkolganov.datagate.vpn.InstalledAppsCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Sends the installed-apps list once per app process and signed-in user. After consent is
 * withdrawn it sends an empty list, which clears what the server stored for this device.
 */
class InstalledAppsSync(
    context: Context,
    private val api: InstalledAppsApi,
    private val userId: () -> String?,
    private val installationId: suspend () -> String = {
        InstallationIdDataStoreProvider.getOrCreate(context.applicationContext)
    },
    private val loadApps: () -> List<InstalledAppInfo> = {
        InstalledAppsCatalog.loadAllApps(context.applicationContext)
    },
) {
    private val appContext = context.applicationContext
    private var sentForUser: String? = null

    private val mutex = Mutex()

    /** A failure is only logged: the next app start tries again. */
    suspend fun sync(consent: Boolean?) = mutex.withLock {
        val user = userId() ?: return@withLock
        try {
            when (consent) {
                true -> if (sentForUser != user) {
                    val apps = withContext(Dispatchers.IO) { loadApps() }
                    // An empty result means the package query failed; do not wipe the stored list.
                    if (apps.isEmpty()) return@withLock
                    // Set before the request: if it is cut off, the server may still have the list.
                    InstalledAppsConsentStore.setUploaded(appContext, true)
                    api.putInstalledApps(installationId(), apps)
                    sentForUser = user
                }
                false -> if (InstalledAppsConsentStore.hasUploaded(appContext)) {
                    api.putInstalledApps(installationId(), emptyList())
                    InstalledAppsConsentStore.setUploaded(appContext, false)
                    sentForUser = null
                }
                null -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VpnDebugLogger.w(TAG, "Installed apps sync failed", e)
        }
    }

    private companion object {
        const val TAG = "InstalledAppsSync"
    }
}

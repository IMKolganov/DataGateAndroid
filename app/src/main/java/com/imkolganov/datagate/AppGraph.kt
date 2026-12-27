package com.imkolganov.datagate

import OvpnApiClient
import XrayClientLinksApiClient
import android.app.Activity
import android.content.Context
import com.imkolganov.datagate.announcements.AnnouncementsApi
import com.imkolganov.datagate.announcements.AnnouncementsCenter
import com.imkolganov.datagate.apps.InstalledAppsApi
import com.imkolganov.datagate.apps.InstalledAppsSync
import com.imkolganov.datagate.apps.RecommendedBypassApi
import com.imkolganov.datagate.apps.RecommendedBypassSync
import com.imkolganov.datagate.auth.SharedPrefsTokenStore
import com.imkolganov.datagate.auth.TokenStore
import com.imkolganov.datagate.auth.getAuthInfo
import com.imkolganov.datagate.auth.http.BackendAuthApi
import com.imkolganov.datagate.auth.http.OkHttpBackendAuthApi
import com.imkolganov.datagate.configs.AuthConfig
import com.imkolganov.datagate.network.HttpClients
import com.imkolganov.datagate.freetier.FreeTierApi
import com.imkolganov.datagate.profiles.LocalVpnProfilesRepository
import com.imkolganov.datagate.quota.QuotaPlanApi
import com.imkolganov.datagate.servers.OpenVpnServersApi
import com.imkolganov.datagate.servers.OpenVpnServersRepository
import com.imkolganov.datagate.stats.StatsApiClient
import com.imkolganov.datagate.vpn.IpListRoutesRepository
import com.imkolganov.datagate.vpn.VpnConnectInteractor
import com.imkolganov.datagate.vpn.VpnController
import okhttp3.OkHttpClient

class AppGraph(
    activity: Activity,
    appContext: Context,
    private val vpnController: VpnController,
    private val getInstallationId: () -> String?
) {
    val tokenStore: TokenStore = SharedPrefsTokenStore(appContext)

    val httpPlain: OkHttpClient = HttpClients.createPlain()

    val backendAuthApi: BackendAuthApi =
        OkHttpBackendAuthApi(
            http = httpPlain,
            baseUrl = AuthConfig.BACKEND_BASE_URL
        )

    val httpAuth = HttpClients.createAuth(
        tokenStore = tokenStore,
        backendAuthApi = backendAuthApi,
        deviceIdProvider = { getInstallationId() },
        userAgentProvider = { System.getProperty("http.agent") }
    )

    val serversRepository: OpenVpnServersRepository =
        OpenVpnServersRepository(
            api = OpenVpnServersApi(http = httpAuth)
        )

    val quotaPlanApi: QuotaPlanApi = QuotaPlanApi(http = httpAuth)

    val freeTierApi: FreeTierApi = FreeTierApi(http = httpAuth)

    val installedAppsSync: InstalledAppsSync =
        InstalledAppsSync(
            context = appContext,
            api = InstalledAppsApi(http = httpAuth),
            userId = { tokenStore.getAuthInfo().userId?.toString() },
        )

    val recommendedBypassSync: RecommendedBypassSync =
        RecommendedBypassSync(context = appContext, api = RecommendedBypassApi(http = httpAuth))

    val announcementsCenter: AnnouncementsCenter =
        AnnouncementsCenter(context = appContext, api = AnnouncementsApi(http = httpAuth))

    val ovpnApi: OvpnApiClient =
        OvpnApiClient(
            http = httpAuth,
            baseUrl = AuthConfig.BACKEND_BASE_URL,
            tokenProvider = { tokenStore.getAccessToken() }
        )

    val xrayApi: XrayClientLinksApiClient =
        XrayClientLinksApiClient(
            http = httpAuth,
            baseUrl = AuthConfig.BACKEND_BASE_URL,
            tokenProvider = { tokenStore.getAccessToken() }
        )

    val ipListRoutesRepository: IpListRoutesRepository =
        IpListRoutesRepository(
            appContext = appContext,
            http = httpPlain
        )

    fun createConnectInteractor(
        appContext: Context,
        getInstallationId: () -> String?
    ): VpnConnectInteractor =
        VpnConnectInteractor(
            appContext = appContext,
            getExternalId = { tokenStore.getAuthInfo().externalId },
            getInstallationId = getInstallationId,
            serversRepository = serversRepository,
            vpnController = vpnController,
            api = ovpnApi,
            xrayApi = xrayApi,
            ipListRoutesRepository = ipListRoutesRepository,
            profilesRepository = profilesRepository,
        )

    val profilesRepository: LocalVpnProfilesRepository =
        LocalVpnProfilesRepository(appContext)

    val statsApi: StatsApiClient =
        StatsApiClient(
            http = httpAuth,
            baseUrl = AuthConfig.BACKEND_BASE_URL,
            tokenProvider = { tokenStore.getAccessToken() }
        )
}

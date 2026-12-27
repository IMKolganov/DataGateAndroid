package com.imkolganov.datagate

import com.imkolganov.datagate.ui.theme.LauncherIconSwitcher
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.imkolganov.datagate.auth.AuthModule
import com.imkolganov.datagate.auth.AuthViewModel
import com.imkolganov.datagate.auth.getAuthInfo
import com.imkolganov.datagate.identity.InstallationIdDataStoreProvider
import com.imkolganov.datagate.ui.AppRoot
import com.imkolganov.datagate.ui.screens.access.AccessRepositoryImpl
import com.imkolganov.datagate.ui.screens.access.AccessViewModel
import com.imkolganov.datagate.ui.screens.access.AccessViewModelFactory
import com.imkolganov.datagate.ui.screens.profiles.ProfilesViewModel
import com.imkolganov.datagate.ui.screens.profiles.ProfilesViewModelFactory
import com.imkolganov.datagate.ui.screens.stats.StatsViewModel
import com.imkolganov.datagate.ui.screens.stats.StatsViewModelFactory
import com.imkolganov.datagate.ui.theme.AppLocale
import com.imkolganov.datagate.ui.theme.DataGateAndroidTheme
import com.imkolganov.datagate.ui.theme.LanguagePreferenceStore
import com.imkolganov.datagate.ui.theme.ThemeMode
import com.imkolganov.datagate.ui.theme.NewYearThemePreferenceStore
import com.imkolganov.datagate.ui.theme.ThemePreferenceStore
import com.imkolganov.datagate.ui.theme.isNewYearSeason
import com.imkolganov.datagate.vpn.VpnConnectInteractor
import com.imkolganov.datagate.vpn.VpnConnectSource
import com.imkolganov.datagate.vpn.VpnController
import com.imkolganov.datagate.update.UpdateNotificationHelper
import com.imkolganov.datagate.vpn.VpnStatusUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DataGateActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "OpenVPN3"
    }

    private lateinit var authViewModel: AuthViewModel

    private var vpnState by mutableStateOf(VpnStatusUiState())
    private var authVersion by mutableStateOf(0)
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)
    private var newYearThemeEnabled by mutableStateOf(true)
    private var newYearSeason by mutableStateOf(false)
    private var appLocale by mutableStateOf(AppLocale.SYSTEM)

    private lateinit var vpnController: VpnController
    private lateinit var graph: AppGraph
    private lateinit var connectInteractor: VpnConnectInteractor

    private var installationId: String? = null

    private lateinit var accessViewModel: AccessViewModel
    private lateinit var profilesViewModel: ProfilesViewModel
    private lateinit var statsViewModel: StatsViewModel

    private var reconnectJob: kotlinx.coroutines.Job? = null
    private var pendingOpenUpdateFromNotification by mutableStateOf(false)

    private val notificationsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Log.d(TAG, "POST_NOTIFICATIONS granted=$granted")
        }

    private val vpnPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                Log.d(TAG, "VPN permission granted from launcher")
                vpnController.onPermissionGranted()
            } else {
                vpnController.onPermissionDenied()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        LanguagePreferenceStore.apply(applicationContext)
        ThemePreferenceStore.apply(applicationContext)
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                lightScrim = 0xFFFFFFFF.toInt(),
                darkScrim = 0xFF000000.toInt()
            ),
            navigationBarStyle = SystemBarStyle.auto(
                lightScrim = 0xFFFFFFFF.toInt(),
                darkScrim = 0xFF000000.toInt()
            )
        )

        requestNotificationsPermissionIfNeeded()

        if (intent.getBooleanExtra(UpdateNotificationHelper.EXTRA_OPEN_UPDATE_FROM_NOTIF, false)) {
            pendingOpenUpdateFromNotification = true
        }

        vpnController = VpnController(
            activity = this,
            permissionLauncher = vpnPermissionLauncher,
            onStateChange = { vpnState = it },
            getState = { vpnState }
        )

        graph = AppGraph(
            activity = this,
            appContext = applicationContext,
            vpnController = vpnController,
            getInstallationId = { installationId },
        )

        authViewModel = AuthModule.createAuthViewModel(
            this,
            applicationContext,
            graph.httpPlain
        )

        val accessRepo = AccessRepositoryImpl(
            serversRepository = graph.serversRepository,
            tokenStore = graph.tokenStore,
            quotaPlanApi = graph.quotaPlanApi,
            statsApi = graph.statsApi
        )

        val accessFactory = AccessViewModelFactory(accessRepo, applicationContext)
        accessViewModel = androidx.lifecycle.ViewModelProvider(this, accessFactory)
            .get(AccessViewModel::class.java)

        val profilesFactory = ProfilesViewModelFactory(
            application = application,
            repository = graph.profilesRepository,
        )
        profilesViewModel = androidx.lifecycle.ViewModelProvider(this, profilesFactory)
            .get(ProfilesViewModel::class.java)

        val statsFactory = StatsViewModelFactory(
            application = application,
            api = graph.statsApi,
            externalIdProvider = { graph.tokenStore.getAuthInfo().externalId.orEmpty() }
        )

        statsViewModel = androidx.lifecycle.ViewModelProvider(this, statsFactory)
            .get(StatsViewModel::class.java)


        connectInteractor = graph.createConnectInteractor(
            appContext = applicationContext,
            getInstallationId = { installationId }
        )

        lifecycleScope.launch {
            installationId = InstallationIdDataStoreProvider.getOrCreate(applicationContext)
            Log.d(TAG, "InstallationId ready: $installationId")
        }

        themeMode = ThemePreferenceStore.get(applicationContext)
        newYearThemeEnabled = NewYearThemePreferenceStore.isEnabled(applicationContext)
        newYearSeason = isNewYearSeason()
        appLocale = LanguagePreferenceStore.get(applicationContext)

        setContent {
            val systemDark = isSystemInDarkTheme()
            DataGateAndroidTheme(
                darkTheme = themeMode.resolveDark(systemDark),
                newYear = newYearSeason && newYearThemeEnabled,
            ) {
                AppRoot(
                    authViewModel = authViewModel,
                    tokenStore = graph.tokenStore,
                    vpnState = vpnState,
                    onConnectFromHome = {
                        lifecycleScope.launch { connectInteractor.connect(VpnConnectSource.Home) }
                    },
                    onConnectFromAccess = {
                        lifecycleScope.launch { connectInteractor.connect(VpnConnectSource.Access) }
                    },
                    onConnectFromProfile = { profileId ->
                        lifecycleScope.launch { connectInteractor.connectFromLocalProfile(profileId) }
                    },
                    onRequestDisconnect = { vpnController.requestDisconnect() },
                    onRequestPause = { vpnController.requestPause() },
                    onRequestResume = { vpnController.requestResume() },
                    onReconnectVpn = {
                        reconnectJob?.cancel()
                        reconnectJob = lifecycleScope.launch {
                            vpnController.requestDisconnect()
                            delay(2500)
                            connectInteractor.connect(VpnConnectSource.Access)
                        }
                    },
                    onAuthChanged = { authVersion++ },
                    authVersion = authVersion,
                    accessViewModel = accessViewModel,
                    profilesViewModel = profilesViewModel,
                    statsViewModel = statsViewModel,
                    themeMode = themeMode,
                    onThemeModeChange = { next ->
                        ThemePreferenceStore.save(applicationContext, next)
                        ThemePreferenceStore.apply(applicationContext)
                    },
                    newYearThemeEnabled = newYearThemeEnabled,
                    onNewYearThemeEnabledChange = { enabled ->
                        newYearThemeEnabled = enabled
                        NewYearThemePreferenceStore.setEnabled(applicationContext, enabled)
                    },
                    appLocale = appLocale,
                    onAppLocaleChange = { next ->
                        appLocale = next
                        LanguagePreferenceStore.setLocale(applicationContext, next)
                    },
                    http = graph.httpPlain,
                    freeTierApi = graph.freeTierApi,
                    announcements = graph.announcementsCenter,
                    installedAppsSync = graph.installedAppsSync,
                    recommendedBypassSync = graph.recommendedBypassSync,
                    openUpdateFromNotificationPending = pendingOpenUpdateFromNotification,
                    onConsumedOpenUpdateFromNotification = {
                        pendingOpenUpdateFromNotification = false
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        newYearSeason = isNewYearSeason()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(UpdateNotificationHelper.EXTRA_OPEN_UPDATE_FROM_NOTIF, false)) {
            pendingOpenUpdateFromNotification = true
        }
    }

    private fun requestNotificationsPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

        if (!granted) {
            notificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onStart() {
        super.onStart()
        vpnController.onStart()
    }

    override fun onStop() {
        vpnController.onStop()
        super.onStop()
        if (!isChangingConfigurations) {
            LauncherIconSwitcher.syncSplash(this)
            LauncherIconSwitcher.sync(applicationContext)
        }
    }
}

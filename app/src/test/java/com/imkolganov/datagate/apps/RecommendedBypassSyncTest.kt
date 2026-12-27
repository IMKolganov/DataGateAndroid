package com.imkolganov.datagate.apps

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.imkolganov.datagate.vpn.SplitTunnelStore
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RecommendedBypassSyncTest {

    private val server = MockWebServer()
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    /** A new instance stands for a new app start. */
    private fun start() = RecommendedBypassSync(
        context = context,
        api = RecommendedBypassApi(OkHttpClient(), server.url("/").toString()),
        installedPackages = { setOf("ru.bank", "ru.gov", "com.game") },
    )

    private fun recommend(vararg names: String) {
        val list = names.joinToString(",") { "\"$it\"" }
        server.enqueue(MockResponse().setBody("""{"success":true,"data":{"packageNames":[$list]}}"""))
    }

    private fun bypass() = SplitTunnelStore.getSettings(context).bypassPackages.toSet()

    @Test
    fun installedRecommendationsAreAppliedAndSplitTunnelingIsTurnedOn() = runTest {
        recommend("ru.bank", "ru.absent")

        start().sync()

        assertEquals(setOf("ru.bank"), bypass())
        assertTrue(SplitTunnelStore.getSettings(context).enabled)
    }

    @Test
    fun appRemovedByTheUserStaysRemoved() = runTest {
        recommend("ru.bank", "ru.gov")
        start().sync()
        SplitTunnelStore.setBypassPackages(context, listOf("ru.gov"))
        recommend("ru.bank", "ru.gov")

        start().sync()

        assertEquals(setOf("ru.gov"), bypass())
    }

    @Test
    fun splitTunnelingTurnedOffByTheUserStaysOff() = runTest {
        SplitTunnelStore.setEnabled(context, false)
        recommend("ru.bank")

        start().sync()

        assertFalse(SplitTunnelStore.getSettings(context).enabled)
        assertEquals(setOf("ru.bank"), bypass())
    }

    @Test
    fun switchingOffRemovesOnlyWhatTheAppAdded() = runTest {
        SplitTunnelStore.setBypassPackages(context, listOf("com.game"))
        recommend("ru.bank")
        val sync = start()
        sync.sync()
        RecommendedBypassStore.setEnabled(context, false)

        sync.sync()

        assertEquals(setOf("com.game"), bypass())
    }

    @Test
    fun entryWithdrawnByTheServerIsRemovedButAFailedRequestChangesNothing() = runTest {
        recommend("ru.bank", "ru.gov")
        start().sync()
        server.enqueue(MockResponse().setResponseCode(500))
        start().sync()
        assertEquals(setOf("ru.bank", "ru.gov"), bypass())
        recommend("ru.gov")

        start().sync()

        assertEquals(setOf("ru.gov"), bypass())
    }
}

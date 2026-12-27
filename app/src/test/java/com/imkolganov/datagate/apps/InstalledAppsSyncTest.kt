package com.imkolganov.datagate.apps

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.imkolganov.datagate.vpn.InstalledAppInfo
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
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
class InstalledAppsSyncTest {

    private val server = MockWebServer()
    private lateinit var context: Context
    private lateinit var sync: InstalledAppsSync

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server.start()
        sync = InstalledAppsSync(
            context = context,
            api = InstalledAppsApi(OkHttpClient(), server.url("/").toString()),
            userId = { "7" },
            installationId = { "inst-1" },
            loadApps = { listOf(InstalledAppInfo("a.one", "One", isSystemApp = false)) },
        )
    }

    @After
    fun tearDown() = server.shutdown()

    private fun sentBody() = JSONObject(server.takeRequest().body.readUtf8())

    @Test
    fun nothingIsSentWithoutConsent() = runTest {
        sync.sync(null)
        sync.sync(false)

        assertEquals(0, server.requestCount)
    }

    @Test
    fun consentSendsTheListOncePerProcess() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))

        sync.sync(true)
        sync.sync(true)

        assertEquals(1, server.requestCount)
        val body = sentBody()
        assertEquals("inst-1", body.getString("installationId"))
        assertEquals("a.one", body.getJSONArray("apps").getJSONObject(0).getString("packageName"))
    }

    @Test
    fun failedUploadIsRetriedOnTheNextCall() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(200))

        sync.sync(true)
        sync.sync(true)

        assertEquals(2, server.requestCount)
    }

    @Test
    fun withdrawingConsentClearsTheStoredList() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        server.enqueue(MockResponse().setResponseCode(200))

        sync.sync(true)
        assertTrue(InstalledAppsConsentStore.hasUploaded(context))
        sync.sync(false)

        server.takeRequest()
        assertEquals(0, sentBody().getJSONArray("apps").length())
        assertFalse(InstalledAppsConsentStore.hasUploaded(context))
    }
}

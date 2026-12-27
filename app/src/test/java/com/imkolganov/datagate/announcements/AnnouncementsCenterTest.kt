package com.imkolganov.datagate.announcements

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import com.imkolganov.datagate.ui.screens.announcements.badgeText
import com.imkolganov.datagate.ui.screens.announcements.formatDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AnnouncementsCenterTest {

    private val server = MockWebServer()
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun center() =
        AnnouncementsCenter(context, AnnouncementsApi(OkHttpClient(), server.url("/").toString()))

    private fun publish(vararg ids: Int) {
        val items = ids.joinToString(",") {
            """{"id":$it,"title":"T$it","message":"M","createdAt":"2026-12-27T17:00:00.1234567+00:00"}"""
        }
        server.enqueue(MockResponse().setBody("""{"success":true,"data":{"items":[$items]}}"""))
    }

    @Test
    fun unreadCountDropsOnceSeenAndSurvivesRestart() = runTest {
        publish(2, 1)
        val first = center()
        first.refresh()
        assertEquals(2, first.state.value.unreadCount)

        first.markAllSeen()
        publish(3, 2, 1)
        val second = center()
        second.refresh()

        assertEquals(1, second.state.value.unreadCount)
    }

    @Test
    fun failedRefreshKeepsTheLoadedList() = runTest {
        publish(1)
        val center = center()
        center.refresh()
        server.enqueue(MockResponse().setResponseCode(500))

        center.refresh()

        assertTrue(center.state.value.error != null)
        assertEquals(listOf(1), center.state.value.items.map { it.id })
    }

    private suspend fun loaded(body: String, code: Int = 200): AnnouncementsState {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
        return center().also { it.refresh() }.state.value
    }

    private fun envelope(items: String) = """{"success":true,"data":{"items":[$items]}}"""

    @Test
    fun backendWithoutTheEndpointShowsAnEmptyListAndNoError() = runTest {
        val state = loaded("Not Found", code = 404)

        assertTrue(state.items.isEmpty())
        assertEquals(null, state.error)
    }

    @Test
    fun brokenEntriesAreSkippedAndDuplicateIdsCollapsed() = runTest {
        val state = loaded(
            envelope(
                """null,"text",{"title":"no id"},{"id":-1,"title":"bad"},{"id":4},""" +
                    """{"id":2,"title":null,"message":"only text","createdAt":null},""" +
                    """{"id":5,"title":"new"},{"id":5,"title":"again"}""",
            ),
        )

        assertEquals(listOf(5, 2), state.items.map { it.id })
        assertEquals("", state.items.last().title)
        assertEquals("", state.items.last().createdAt)
    }

    @Test
    fun captivePortalPageAndErrorStatusAreReportedNotThrown() = runTest {
        assertTrue(loaded("<html>Sign in to Wi-Fi</html>").error != null)
        assertTrue(loaded("""{"success":true}""").error != null)
        assertTrue(loaded("""{"message":"boom"}""", code = 500).error!!.message!!.contains("500"))
    }

    @Test
    fun droppedConnectionIsReportedAndTheNextRefreshRecovers() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val center = center()
        center.refresh()
        assertTrue(center.state.value.error != null)
        publish(1)

        center.refresh()

        assertEquals(null, center.state.value.error)
        assertEquals(1, center.state.value.items.size)
    }

    @Test
    fun withdrawnAnnouncementDisappears() = runTest {
        publish(2, 1)
        val center = center()
        center.refresh()
        publish(1)

        center.refresh()

        assertEquals(listOf(1), center.state.value.items.map { it.id })
    }

    private fun publishWithMarks(vararg marks: Pair<Int, Boolean>) {
        val items = marks.joinToString(",") { (id, read) -> """{"id":$id,"title":"T","message":"M","isRead":$read}""" }
        server.enqueue(MockResponse().setBody(envelope(items)))
    }

    private fun accepted() = server.enqueue(MockResponse().setBody("""{"success":true,"data":true}"""))

    @Test
    fun announcementReadOnAnotherDeviceIsNotCounted() = runTest {
        publishWithMarks(2 to false, 1 to true)
        val center = center()

        center.refresh()

        assertEquals(1, center.state.value.unreadCount)
    }

    @Test
    fun openingTheListSendsOnlyWhatTheServerDoesNotKnow() = runTest {
        publishWithMarks(3 to false, 2 to false, 1 to true)
        val center = center()
        center.refresh()
        accepted()

        center.markAllSeen()
        center.markAllSeen()

        server.takeRequest()
        val post = server.takeRequest()
        assertEquals("/api/announcements/read", post.path)
        assertEquals("""{"ids":[3,2]}""", post.body.readUtf8())
        assertEquals(2, server.requestCount)
        assertEquals(0, center.state.value.unreadCount)
    }

    @Test
    fun failedMarkIsSentAgainAfterTheNextRefresh() = runTest {
        publishWithMarks(1 to false)
        val center = center()
        center.refresh()
        server.enqueue(MockResponse().setResponseCode(500))
        center.markAllSeen()
        publishWithMarks(1 to false)
        accepted()

        center.refresh()

        assertEquals(4, server.requestCount)
        assertEquals(0, center.state.value.unreadCount)
    }

    @Test
    fun olderBackendIsNeverAskedToStoreMarks() = runTest {
        publish(1)
        val center = center()
        center.refresh()

        center.markAllSeen()

        assertEquals(1, server.requestCount)
    }

    @Test
    fun signingOutForgetsTheMarks() = runTest {
        publish(1)
        val center = center()
        center.refresh()
        center.markAllSeen()

        center.reset()

        assertEquals(0, center.state.value.items.size)
        assertEquals(0, center.state.value.lastSeenId)
    }

    @Test
    fun badgeAndDateCopeWithExtremes() {
        assertEquals("99", badgeText(99))
        assertEquals("99+", badgeText(5_000))
        assertEquals(null, formatDate(""))
        assertEquals(null, formatDate("yesterday"))
    }
}

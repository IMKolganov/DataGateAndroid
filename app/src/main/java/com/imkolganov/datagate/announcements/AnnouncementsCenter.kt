package com.imkolganov.datagate.announcements

import android.content.Context
import androidx.core.content.edit
import com.imkolganov.datagate.logger.VpnDebugLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AnnouncementsState(
    val items: List<Announcement> = emptyList(),
    val lastSeenId: Int = 0,
    val isLoading: Boolean = false,
    /** Why the last refresh failed; `null` when it did not. */
    val error: Throwable? = null,
) {
    val unreadCount: Int get() = items.count { it.isRead != true && it.id > lastSeenId }
}

/**
 * Latest announcements and which of them the user has already opened. The server keeps the marks;
 * the newest opened id is also stored here, for older backends and until the server has been told.
 */
class AnnouncementsCenter(context: Context, private val api: AnnouncementsApi) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mutableState =
        MutableStateFlow(AnnouncementsState(lastSeenId = prefs.getInt(KEY_LAST_SEEN, 0)))
    val state: StateFlow<AnnouncementsState> = mutableState

    private val mutex = Mutex()

    /** Ids the server has accepted as read since the app started. Guarded by [mutex]. */
    private val sent = mutableSetOf<Int>()

    /** On failure the previously loaded list stays on screen. */
    suspend fun refresh() = mutex.withLock {
        mutableState.update { it.copy(isLoading = true, error = null) }
        try {
            val items = api.getLatest()
            mutableState.update { it.copy(items = items, isLoading = false) }
            sendReadMarks()
        } catch (e: CancellationException) {
            mutableState.update { it.copy(isLoading = false) }
            throw e
        } catch (e: Exception) {
            VpnDebugLogger.w(TAG, "Announcements refresh failed", e)
            mutableState.update { it.copy(isLoading = false, error = e) }
        }
    }

    suspend fun markAllSeen() {
        val newest = mutableState.value.items.maxOfOrNull { it.id } ?: return
        if (newest > mutableState.value.lastSeenId) {
            prefs.edit { putInt(KEY_LAST_SEEN, newest) }
            mutableState.update { it.copy(lastSeenId = newest) }
        }
        mutex.withLock { sendReadMarks() }
    }

    /** Forget everything on sign out, so one account's marks are never sent for another. */
    fun reset() {
        prefs.edit { clear() }
        sent.clear()
        mutableState.value = AnnouncementsState()
    }

    /**
     * Tells the server about what was opened here and it does not know yet. That covers marks made
     * before the server kept them, and a failed call: the next refresh sends the same ids again.
     */
    private suspend fun sendReadMarks() {
        val state = mutableState.value
        val ids = state.items
            .filter { it.isRead == false && it.id <= state.lastSeenId && it.id !in sent }
            .map { it.id }
        try {
            ids.chunked(MAX_READ_IDS).forEach {
                api.markRead(it)
                sent += it
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VpnDebugLogger.w(TAG, "Could not send read marks", e)
        }
    }

    private companion object {
        const val TAG = "Announcements"
        const val PREFS = "announcements"
        const val KEY_LAST_SEEN = "last_seen_id"
    }
}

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
    val unreadCount: Int get() = items.count { it.id > lastSeenId }
}

/** Latest announcements and which of them the user has already opened on this device. */
class AnnouncementsCenter(context: Context, private val api: AnnouncementsApi) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mutableState =
        MutableStateFlow(AnnouncementsState(lastSeenId = prefs.getInt(KEY_LAST_SEEN, 0)))
    val state: StateFlow<AnnouncementsState> = mutableState

    private val mutex = Mutex()

    /** On failure the previously loaded list stays on screen. */
    suspend fun refresh() = mutex.withLock {
        mutableState.update { it.copy(isLoading = true, error = null) }
        try {
            val items = api.getLatest()
            mutableState.update { it.copy(items = items, isLoading = false) }
        } catch (e: CancellationException) {
            mutableState.update { it.copy(isLoading = false) }
            throw e
        } catch (e: Exception) {
            VpnDebugLogger.w(TAG, "Announcements refresh failed", e)
            mutableState.update { it.copy(isLoading = false, error = e) }
        }
    }

    fun markAllSeen() {
        val newest = mutableState.value.items.maxOfOrNull { it.id } ?: return
        if (newest <= mutableState.value.lastSeenId) return
        prefs.edit { putInt(KEY_LAST_SEEN, newest) }
        mutableState.update { it.copy(lastSeenId = newest) }
    }

    private companion object {
        const val TAG = "Announcements"
        const val PREFS = "announcements"
        const val KEY_LAST_SEEN = "last_seen_id"
    }
}

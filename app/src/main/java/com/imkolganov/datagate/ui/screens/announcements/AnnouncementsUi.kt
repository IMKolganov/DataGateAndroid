package com.imkolganov.datagate.ui.screens.announcements

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.imkolganov.datagate.R
import com.imkolganov.datagate.announcements.Announcement
import com.imkolganov.datagate.announcements.AnnouncementsCenter
import com.imkolganov.datagate.ui.tv.tvFocusBorder
import com.imkolganov.datagate.util.userFriendlyApiError
import kotlinx.coroutines.launch
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The bell in the top left corner of the home screen, with the number of unread announcements. */
@Composable
fun AnnouncementsBell(center: AnnouncementsCenter, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val state by center.state.collectAsState()

    // Runs on every return to the foreground as well: there is no push.
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { center.refresh() } }

    IconButton(onClick = onClick, modifier = modifier.tvFocusBorder()) {
        BadgedBox(
            badge = {
                if (state.unreadCount > 0) Badge { Text(badgeText(state.unreadCount)) }
            },
        ) {
            Icon(
                Icons.Outlined.Notifications,
                contentDescription = stringResource(R.string.announcements_title),
            )
        }
    }
}

@Composable
fun AnnouncementsScreen(center: AnnouncementsCenter, onBack: () -> Unit) {
    val state by center.state.collectAsState()
    val scope = rememberCoroutineScope()
    // What was unread when the screen opened stays highlighted while it is open.
    val seenBefore = remember { mutableIntStateOf(center.state.value.lastSeenId) }

    BackHandler(onBack = onBack)
    LaunchedEffect(center) { center.refresh() }
    LaunchedEffect(state.items) { center.markAllSeen() }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.tvFocusBorder()) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                )
            }
            Text(
                stringResource(R.string.announcements_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            if (state.isLoading) CircularProgressIndicator(modifier = Modifier.padding(8.dp))
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val error = state.error
            if (error != null) {
                item(key = "error") {
                    Text(
                        stringResource(R.string.announcements_load_failed),
                        color = MaterialTheme.colorScheme.error,
                    )
                    // Says what went wrong (offline, timeout, server) without raw exception text.
                    Text(
                        LocalContext.current.resources.userFriendlyApiError(error),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(
                        onClick = { scope.launch { center.refresh() } },
                        modifier = Modifier.tvFocusBorder(),
                    ) {
                        Text(stringResource(R.string.announcements_retry))
                    }
                }
            } else if (state.items.isEmpty() && !state.isLoading) {
                item(key = "empty") { Text(stringResource(R.string.announcements_empty)) }
            }
            items(state.items, key = { it.id }) { announcement ->
                AnnouncementCard(announcement, isNew = announcement.isRead != true && announcement.id > seenBefore.intValue)
            }
        }
    }
}

@Composable
private fun AnnouncementCard(announcement: Announcement, isNew: Boolean) {
    // Focusable so that a TV remote can scroll the list.
    Card(onClick = {}, modifier = Modifier.fillMaxWidth().tvFocusBorder()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isNew) Badge(modifier = Modifier.padding(end = 8.dp))
                if (announcement.title.isNotEmpty()) Text(announcement.title, style = MaterialTheme.typography.titleMedium)
            }
            Text(announcement.message, style = MaterialTheme.typography.bodyMedium)
            val date = remember(announcement.createdAt) { formatDate(announcement.createdAt) }
            if (date != null) {
                Text(
                    date,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The badge has room for two characters and a plus. */
internal fun badgeText(unread: Int): String = if (unread > 99) "99+" else unread.toString()

internal fun formatDate(value: String): String? = runCatching {
    OffsetDateTime.parse(value)
        .atZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
}.getOrNull()

package com.imkolganov.datagate.announcements

import com.imkolganov.datagate.configs.ApiConfig
import com.imkolganov.datagate.configs.AuthConfig
import com.imkolganov.datagate.json.formatHttpErrorDetail
import executeSuspending
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException

data class Announcement(
    /** Grows with every new announcement. */
    val id: Int,
    val title: String,
    val message: String,
    /** ISO-8601 with offset, as sent by the server. */
    val createdAt: String,
)

private const val HTTP_NOT_FOUND = 404

/** `null` for an entry without a positive id or without any text. */
private fun JSONObject.toAnnouncement(): Announcement? {
    val id = optInt("id", 0)
    val title = text("title")
    val message = text("message")
    if (id <= 0 || (title.isEmpty() && message.isEmpty())) return null
    return Announcement(id, title, message, text("createdAt"))
}

/** `optString` renders a JSON `null` as the word "null" on Android. */
private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name).trim()

/** `GET api/announcements`: what an administrator published for all users, newest first. */
class AnnouncementsApi(
    private val http: OkHttpClient,
    private val baseUrl: String = AuthConfig.BACKEND_BASE_URL,
) {
    suspend fun getLatest(): List<Announcement> {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/" + ApiConfig.API_ANNOUNCEMENTS_PATH)
            .header("Accept", "application/json")
            .build()

        return withContext(Dispatchers.IO) {
            http.executeSuspending(request).use { response ->
                val body = response.body.string()
                // A backend without announcements yet: nothing to show, not an error.
                if (response.code == HTTP_NOT_FOUND) return@use emptyList()
                if (!response.isSuccessful) {
                    throw IOException(formatHttpErrorDetail("Announcements failed", response.code, body))
                }
                val items = JSONObject(body).getJSONObject("data").getJSONArray("items")
                // One broken entry must not hide the rest; duplicate ids would crash the list.
                (0 until items.length())
                    .mapNotNull { items.optJSONObject(it)?.toAnnouncement() }
                    .distinctBy { it.id }
                    .sortedByDescending { it.id }
            }
        }
    }
}

package com.imkolganov.datagate.announcements

import com.imkolganov.datagate.configs.ApiConfig
import com.imkolganov.datagate.configs.AuthConfig
import com.imkolganov.datagate.json.formatHttpErrorDetail
import executeSuspending
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

data class Announcement(
    /** Grows with every new announcement. */
    val id: Int,
    val title: String,
    val message: String,
    /** ISO-8601 with offset, as sent by the server. */
    val createdAt: String,
    /** The signed-in user's read mark, shared by their devices; `null` from a backend that has none. */
    val isRead: Boolean? = null,
)

/** The most the server accepts in one mark-as-read request. */
internal const val MAX_READ_IDS = 100

private const val HTTP_NOT_FOUND = 404

/** `null` for an entry without a positive id or without any text. */
private fun JSONObject.toAnnouncement(): Announcement? {
    val id = optInt("id", 0)
    val title = text("title")
    val message = text("message")
    if (id <= 0 || (title.isEmpty() && message.isEmpty())) return null
    val isRead = if (isNull("isRead")) null else optBoolean("isRead")
    return Announcement(id, title, message, text("createdAt"), isRead)
}

/** `optString` renders a JSON `null` as the word "null" on Android. */
private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name).trim()

/** `api/announcements`: what an administrator published for all users, and marking it as read. */
class AnnouncementsApi(
    private val http: OkHttpClient,
    private val baseUrl: String = AuthConfig.BACKEND_BASE_URL,
) {
    /** `POST api/announcements/read`: safe to repeat, unknown ids are ignored by the server. */
    suspend fun markRead(ids: List<Int>) {
        val body = JSONObject().put("ids", JSONArray(ids)).toString()
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/" + ApiConfig.API_ANNOUNCEMENTS_PATH + "/read")
            .header("Accept", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        withContext(Dispatchers.IO) {
            http.executeSuspending(request).use { response ->
                if (!response.isSuccessful) {
                    throw IOException(
                        formatHttpErrorDetail("Marking announcements failed", response.code, response.body.string()),
                    )
                }
            }
        }
    }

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

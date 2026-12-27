package com.imkolganov.datagate.apps

import com.imkolganov.datagate.configs.ApiConfig
import com.imkolganov.datagate.configs.AuthConfig
import com.imkolganov.datagate.json.formatHttpErrorDetail
import com.imkolganov.datagate.vpn.InstalledAppInfo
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

private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

/** `PUT api/mobile/installed-apps`: the full list for this device replaces the stored one. */
class InstalledAppsApi(
    private val http: OkHttpClient,
    private val baseUrl: String = AuthConfig.BACKEND_BASE_URL,
) {
    suspend fun putInstalledApps(installationId: String, apps: List<InstalledAppInfo>) {
        val items = JSONArray()
        // Limits mirror the backend validation; one oversized value would reject the whole list.
        apps.take(MAX_APPS).forEach { app ->
            items.put(
                JSONObject()
                    .put("packageName", app.packageName.take(MAX_PACKAGE_NAME))
                    .put("label", app.label.take(MAX_LABEL))
                    .put("isSystemApp", app.isSystemApp),
            )
        }
        val body = JSONObject()
            .put("installationId", installationId)
            .put("apps", items)
            .toString()
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/" + ApiConfig.API_MOBILE_INSTALLED_APPS_PATH)
            .put(body.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()

        withContext(Dispatchers.IO) {
            http.executeSuspending(request).use { response ->
                if (!response.isSuccessful) {
                    throw IOException(
                        formatHttpErrorDetail(
                            "Installed apps upload failed",
                            response.code,
                            response.body.string(),
                        ),
                    )
                }
            }
        }
    }

    private companion object {
        const val MAX_APPS = 2000
        const val MAX_PACKAGE_NAME = 255
        const val MAX_LABEL = 256
    }
}

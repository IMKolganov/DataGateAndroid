package com.imkolganov.datagate.apps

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

/** `GET api/mobile/recommended-bypass-apps`: package names that should connect directly. */
class RecommendedBypassApi(
    private val http: OkHttpClient,
    private val baseUrl: String = AuthConfig.BACKEND_BASE_URL,
) {
    suspend fun getPackageNames(): Set<String> {
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/" + ApiConfig.API_MOBILE_RECOMMENDED_BYPASS_APPS_PATH)
            .header("Accept", "application/json")
            .build()

        return withContext(Dispatchers.IO) {
            http.executeSuspending(request).use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    throw IOException(
                        formatHttpErrorDetail("Recommended apps failed", response.code, body),
                    )
                }
                // A malformed answer must throw, not read as "nothing is recommended any more".
                val names = JSONObject(body).getJSONObject("data").getJSONArray("packageNames")
                (0 until names.length())
                    .mapNotNull { names.opt(it) as? String }
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .toSet()
            }
        }
    }
}

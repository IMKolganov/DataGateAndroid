package com.imkolganov.datagate.servers

import com.imkolganov.datagate.configs.ApiConfig
import com.imkolganov.datagate.configs.AuthConfig
import com.imkolganov.datagate.json.formatHttpErrorDetail
import com.imkolganov.datagate.json.optBooleanOrNull
import com.imkolganov.datagate.json.optDoubleOrNull
import com.imkolganov.datagate.json.optIntOrNull
import com.imkolganov.datagate.json.optLongOrNull
import com.imkolganov.datagate.json.optStringOrNull
import com.imkolganov.datagate.json.optVpnServerType
import com.imkolganov.datagate.model.base.ApiResponse
import com.imkolganov.datagate.model.servers.OpenVpnServerStatusLogResponse
import com.imkolganov.datagate.model.servers.OpenVpnServerV2Dto
import com.imkolganov.datagate.model.servers.OpenVpnServerWithStatusV2Item
import com.imkolganov.datagate.model.servers.OpenVpnServersWithStatusV2Data
import com.imkolganov.datagate.model.servers.QuotaPlanGroupDto
import com.imkolganov.datagate.model.servers.UserQuotaPlanContextDto
import executeSuspending
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class OpenVpnServersApi(
    private val http: OkHttpClient,
    private val baseUrl: String = AuthConfig.BACKEND_BASE_URL
) {
    suspend fun getOpenVpnServersWithStatusV3(): ApiResponse<OpenVpnServersWithStatusV2Data> {
        val url = baseUrl.trimEnd('/') + "/" + ApiConfig.API_OPEN_VPN_SERVERS_V3_GET_ALL_WITH_STATUS_PATH.trimStart('/')

        val req = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
            .build()

        // Body read must stay off Main: executeSuspending resumes on the caller's dispatcher.
        return withContext(Dispatchers.IO) {
            http.executeSuspending(req).use { resp ->
                val code = resp.code
                val body = resp.body.string().orEmpty()

                if (code !in 200..299) {
                    throw IOException(formatHttpErrorDetail("Request failed", code, body))
                }

                parseWithStatusResponse(body)
            }
        }
    }

    internal fun parseWithStatusResponse(body: String): ApiResponse<OpenVpnServersWithStatusV2Data> {
        val root = JSONObject(body)

        val success = root.optBoolean("success", false)
        val message = root.optString("message")

        val dataObj = root.optJSONObject("data")
        val arr = dataObj?.let { o ->
            o.optJSONArray("vpnServerWithStatuses")
                ?: o.optJSONArray("VpnServerWithStatuses")
                ?: o.optJSONArray("openVpnServerWithStatuses")
                ?: o.optJSONArray("OpenVpnServerWithStatuses")
        } ?: JSONArray()

        val list = parseWithStatusItems(arr)
        val userQuotaPlan = dataObj?.let { parseUserQuotaPlan(it) }

        return ApiResponse(
            success = success,
            message = message,
            data = OpenVpnServersWithStatusV2Data(
                openVpnServerWithStatuses = list,
                userQuotaPlan = userQuotaPlan,
            )
        )
    }

    private fun parseUserQuotaPlan(dataObj: JSONObject): UserQuotaPlanContextDto? {
        val o = dataObj.optJSONObject("userQuotaPlan")
            ?: dataObj.optJSONObject("UserQuotaPlan")
            ?: return null

        val allowedArr = o.optJSONArray("allowedVpnServerIds")
            ?: o.optJSONArray("AllowedVpnServerIds")
        val allowedIds = allowedArr?.let { arr ->
            ArrayList<Int>(arr.length()).apply {
                for (i in 0 until arr.length()) {
                    val id = arr.optInt(i, -1)
                    if (id >= 0) add(id)
                }
            }
        }

        return UserQuotaPlanContextDto(
            isPrivileged = o.optBoolean("isPrivileged", o.optBoolean("IsPrivileged", false)),
            userQuotaPlanId = o.optIntOrNull("userQuotaPlanId") ?: o.optIntOrNull("UserQuotaPlanId"),
            quotaPlanId = o.optIntOrNull("quotaPlanId") ?: o.optIntOrNull("QuotaPlanId"),
            quotaPlanName = o.optStringOrNull("quotaPlanName") ?: o.optStringOrNull("QuotaPlanName"),
            allowedVpnServerIds = allowedIds,
        )
    }

    private fun parseWithStatusItems(arr: JSONArray): List<OpenVpnServerWithStatusV2Item> {
        val out = ArrayList<OpenVpnServerWithStatusV2Item>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val item = parseWithStatusItem(o) ?: continue
            out.add(item)
        }
        return out
    }

    private fun parseWithStatusItem(obj: JSONObject): OpenVpnServerWithStatusV2Item? {
        val serverResponsesObj = obj.optJSONObject("openVpnServerResponses")
            ?: obj.optJSONObject("OpenVpnServerResponses")
            ?: obj.optJSONObject("vpnServerResponses")
            ?: obj.optJSONObject("VpnServerResponses")
        val openVpnServerObj = serverResponsesObj?.optJSONObject("openVpnServer")
            ?: serverResponsesObj?.optJSONObject("OpenVpnServer")
            ?: serverResponsesObj?.optJSONObject("vpnServer")
            ?: serverResponsesObj?.optJSONObject("VpnServer")
            ?: obj.optJSONObject("openVpnServer")
            ?: obj.optJSONObject("OpenVpnServer")
            ?: obj.optJSONObject("vpnServer")
            ?: obj.optJSONObject("VpnServer")
        val server = openVpnServerObj?.let { parseServerV2(it) } ?: return null

        val logObj = obj.optJSONObject("openVpnServerStatusLogResponse")
            ?: obj.optJSONObject("OpenVpnServerStatusLogResponse")
            ?: obj.optJSONObject("vpnServerStatusLogResponse")
            ?: obj.optJSONObject("VpnServerStatusLogResponse")
        val log = logObj?.let { parseStatusLog(it) }

        return OpenVpnServerWithStatusV2Item(
            server = server,
            openVpnServerStatusLogResponse = log,
            countConnectedClients = obj.optIntOrNull("countConnectedClients")
                ?: obj.optIntOrNull("CountConnectedClients"),
            countSessions = obj.optIntOrNull("countSessions")
                ?: obj.optIntOrNull("CountSessions"),
            totalBytesIn = obj.optLongOrNull("totalBytesIn")
                ?: obj.optLongOrNull("TotalBytesIn"),
            totalBytesOut = obj.optLongOrNull("totalBytesOut")
                ?: obj.optLongOrNull("TotalBytesOut")
        )
    }

    private fun parseStatusLog(o: JSONObject): OpenVpnServerStatusLogResponse {
        return OpenVpnServerStatusLogResponse(
            vpnServerId = o.optIntOrNull("vpnServerId") ?: o.optIntOrNull("VpnServerId"),
            sessionId = o.optStringOrNull("sessionId") ?: o.optStringOrNull("SessionId"),
            upSince = o.optStringOrNull("upSince") ?: o.optStringOrNull("UpSince"),
            serverLocalIp = o.optStringOrNull("serverLocalIp") ?: o.optStringOrNull("ServerLocalIp"),
            serverRemoteIp = o.optStringOrNull("serverRemoteIp") ?: o.optStringOrNull("ServerRemoteIp"),
            bytesIn = o.optLongOrNull("bytesIn") ?: o.optLongOrNull("BytesIn"),
            bytesOut = o.optLongOrNull("bytesOut") ?: o.optLongOrNull("BytesOut"),
            version = o.optStringOrNull("version") ?: o.optStringOrNull("Version")
        )
    }

    private fun parseServerV2(o: JSONObject): OpenVpnServerV2Dto? {
        val id = o.optIntOrNull("id") ?: o.optIntOrNull("Id") ?: return null
        if (id < 0) return null
        val tagsArr = o.optJSONArray("tags") ?: o.optJSONArray("Tags") ?: JSONArray()
        val tags = ArrayList<String>(tagsArr.length())
        for (i in 0 until tagsArr.length()) {
            tags.add(tagsArr.optString(i))
        }

        val dnsArr = o.optJSONArray("dnsServers") ?: o.optJSONArray("DnsServers")
        val dnsServers = ArrayList<String>()
        if (dnsArr != null) {
            for (i in 0 until dnsArr.length()) {
                val v = dnsArr.optString(i).trim()
                if (v.isNotEmpty()) dnsServers.add(v)
            }
        }

        val qpgArr = o.optJSONArray("quotaPlanGroups")
            ?: o.optJSONArray("QuotaPlanGroups")
            ?: JSONArray()
        val quotaGroups = ArrayList<QuotaPlanGroupDto>(qpgArr.length())
        for (i in 0 until qpgArr.length()) {
            val q = qpgArr.optJSONObject(i) ?: continue
            quotaGroups.add(
                QuotaPlanGroupDto(
                    id = q.optInt("id", q.optInt("Id", 0)),
                    name = q.optString("name", q.optString("Name", ""))
                )
            )
        }

        return OpenVpnServerV2Dto(
            id = id,
            serverType = o.optVpnServerType(),
            serverName = o.optString("serverName", o.optString("ServerName", "")),
            isOnline = o.optBoolean("isOnline", o.optBoolean("IsOnline", false)),
            isDefault = o.optBoolean("isDefault", o.optBoolean("IsDefault", false)),
            apiUrl = o.optString("apiUrl", o.optString("ApiUrl", "")),
            latitude = o.optDoubleOrNull("latitude") ?: o.optDoubleOrNull("Latitude"),
            longitude = o.optDoubleOrNull("longitude") ?: o.optDoubleOrNull("Longitude"),
            isEnableWss = o.optBoolean("isEnableWss", o.optBoolean("IsEnableWss", false)),
            createDate = o.optStringOrNull("createDate") ?: o.optStringOrNull("CreateDate"),
            lastUpdate = o.optStringOrNull("lastUpdate") ?: o.optStringOrNull("LastUpdate"),
            isDisabled = o.optBoolean("isDisabled", o.optBoolean("IsDisabled", false)),
            isDeleted = o.optBoolean("isDeleted", o.optBoolean("IsDeleted", false)),
            dcoIsEnabled = o.optBooleanOrNull("dcoIsEnabled") ?: o.optBooleanOrNull("DcoIsEnabled"),
            tags = tags,
            quotaPlanGroups = quotaGroups,
            // Fail closed: missing flag must not make a Pro/Unlimited-only server look free.
            isAccessibleForUserQuotaPlan = o.optBoolean(
                "isAccessibleForUserQuotaPlan",
                o.optBoolean("IsAccessibleForUserQuotaPlan", false)
            ),
            dnsServers = dnsServers,
        )
    }
}

package com.dictatoreg.teleconnect.telegram

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Exchanges the short-lived owner login token for a scoped, revocable relay-only ticket. */
class OwnerStreamRelayTicketClient {
    suspend fun issue(baseUrl: String, ownerBearerToken: String): String = withContext(Dispatchers.IO) {
        require(baseUrl.startsWith("https://")) { "Cloudflare API URL must use HTTPS" }
        require(ownerBearerToken.isNotBlank()) { "Owner login token is required" }
        val endpoint = baseUrl.trimEnd('/') + "/v1/owner/stream-relay-ticket"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer " + ownerBearerToken)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Cloudflare relay ticket returned HTTP " + status }
            JSONObject(body).optString("token").takeIf { it.isNotBlank() }
                ?: error("Cloudflare did not return a relay ticket")
        } finally {
            connection.disconnect()
        }
    }
}

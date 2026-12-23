package com.lmline.app

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class RemoteMessage(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val clientMessageId: String,
    val body: String,
    val createdAt: String
)

interface MessageSender {
    fun sendMessage(conversationId: String, clientMessageId: String, body: String): RemoteMessage
}

/**
 * Authenticated transport for the Lmline messaging API.
 *
 * Calls are synchronous by design; invoke from Dispatchers.IO. The base URL
 * must be supplied by the deployment configuration and must use HTTPS outside
 * local development. No token or server address is hard-coded in the app.
 */
class LmlineMessagingApi(
    baseUrl: String,
    private val accessToken: () -> String?,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()
) : MessageSender {
    private val baseUrl = baseUrl.trimEnd('/')
    private val uuidPattern = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")

    init {
        val parsed = this.baseUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("A valid API base URL is required")
        require(parsed.isHttps || parsed.host == "10.0.2.2" || parsed.host == "localhost") {
            "The API must use HTTPS outside local development"
        }
    }

    override fun sendMessage(conversationId: String, clientMessageId: String, body: String): RemoteMessage {
        require(uuidPattern.matches(conversationId)) { "conversationId must be a UUID" }
        require(uuidPattern.matches(clientMessageId)) { "clientMessageId must be a UUID" }
        require(body.isNotBlank() && body.length <= 10_000)
        val payload = JSONObject()
            .put("clientMessageId", clientMessageId)
            .put("body", body.trim())
            .toString()
        val request = authorizedRequest("$baseUrl/api/v1/conversations/$conversationId/messages")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return execute(request) { json -> json.toRemoteMessage() }
    }

    fun getMessages(conversationId: String, limit: Int = 50): List<RemoteMessage> {
        require(uuidPattern.matches(conversationId)) { "conversationId must be a UUID" }
        require(limit in 1..100)
        val request = authorizedRequest(
            "$baseUrl/api/v1/conversations/$conversationId/messages?limit=$limit"
        ).get().build()
        return execute(request) { json ->
            val items = json.getJSONArray("items")
            (0 until items.length()).map { items.getJSONObject(it).toRemoteMessage() }
        }
    }

    private fun authorizedRequest(url: String): Request.Builder {
        val token = accessToken()?.takeIf { it.isNotBlank() }
            ?: throw ApiException(401, "AUTH_REQUIRED", "A valid access token is required")
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
    }

    private fun <T> execute(request: Request, parse: (JSONObject) -> T): T {
        try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val json = if (raw.isBlank()) JSONObject() else JSONObject(raw)
                if (!response.isSuccessful) {
                    val error = json.optJSONObject("error")
                    throw ApiException(
                        response.code,
                        error?.optString("code").orEmpty().ifBlank { "HTTP_ERROR" },
                        error?.optString("message").orEmpty().ifBlank { "Request failed" }
                    )
                }
                return parse(json)
            }
        } catch (error: ApiException) {
            throw error
        } catch (error: IOException) {
            throw ApiException(0, "NETWORK_ERROR", error.message ?: "Network request failed")
        } catch (error: org.json.JSONException) {
            throw ApiException(0, "INVALID_RESPONSE", "The server returned an invalid response")
        }
    }

    private fun JSONObject.toRemoteMessage() = RemoteMessage(
        id = getString("id"),
        conversationId = getString("conversationId"),
        senderId = getString("senderId"),
        clientMessageId = getString("clientMessageId"),
        body = getString("body"),
        createdAt = getString("createdAt")
    )

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

class ApiException(
    val statusCode: Int,
    val code: String,
    message: String
) : Exception(message)

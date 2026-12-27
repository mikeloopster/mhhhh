package com.example.data

import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

private val ALLOWED_DARAJA_HOSTS = setOf(
    "sandbox.safaricom.co.ke",
    "api.safaricom.co.ke"
)

data class SafaricomOAuthResult(
    val accessToken: String,
    val expiresIn: String,
    val rawBody: String,
    val statusCode: Int,
    val latencyMs: Int
)

data class SafaricomApiResponse(
    val statusCode: Int,
    val latencyMs: Int,
    val body: String,
    val succeeded: Boolean
)

class SafaricomApiClient {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    /** Returns the current East Africa Time (Africa/Nairobi) timestamp formatted for Daraja. */
    fun currentDarajaTimestamp(): String {
        val sdf = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Africa/Nairobi")
        }
        return sdf.format(Date())
    }

    fun generateStkPassword(
        shortCode: String,
        passkey: String,
        timestamp: String
    ): String {
        val raw = "$shortCode$passkey$timestamp"
        return Base64.encodeToString(raw.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    fun formatJsonPretty(raw: String): String {
        return try {
            val trimmed = raw.trim()
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                else -> raw
            }
        } catch (_: Exception) {
            raw
        }
    }

    private fun validateDarajaUrl(raw: String): String {
        val parsed = raw.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid Daraja endpoint URL.")
        val host = parsed.host.lowercase(Locale.US)
        require(parsed.scheme == "https" && host in ALLOWED_DARAJA_HOSTS) {
            "Daraja requests may only target official Safaricom HTTPS hosts."
        }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "Daraja URL must not embed credentials."
        }
        return parsed.toString()
    }

    suspend fun generateAccessToken(
        consumerKey: String,
        consumerSecret: String,
        environment: DarajaEnvironment = DarajaEnvironment.PRODUCTION
    ): Result<SafaricomOAuthResult> = withContext(Dispatchers.IO) {
        try {
            require(consumerKey.isNotBlank() && consumerSecret.isNotBlank()) {
                "Enter both Consumer Key and Consumer Secret from Daraja Portal."
            }
            val targetUrl = validateDarajaUrl(
                "${environment.baseUrl}/oauth/v1/generate?grant_type=client_credentials"
            )
            val startMs = System.currentTimeMillis()
            val credential = Credentials.basic(consumerKey.trim(), consumerSecret.trim())
            val request = Request.Builder()
                .url(targetUrl)
                .header("Authorization", credential)
                .header("Accept", "application/json")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val latency = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                if (response.isRedirect) {
                    return@withContext Result.failure(
                        IllegalStateException("Unexpected redirect from Safaricom OAuth endpoint.")
                    )
                }
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("HTTP ${response.code}: ${bodyString.ifBlank { response.message }}")
                    )
                }
                val json = JSONObject(bodyString)
                val token = json.optString("access_token", "")
                val expiresIn = json.optString("expires_in", "3599")
                if (token.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("OAuth response did not include an access_token.")
                    )
                }
                Result.success(
                    SafaricomOAuthResult(
                        accessToken = token,
                        expiresIn = expiresIn,
                        rawBody = formatJsonPretty(bodyString),
                        statusCode = response.code,
                        latencyMs = latency
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun executeEndpoint(
        endpoint: SafaricomEndpoint,
        bearerToken: String,
        consumerKey: String,
        consumerSecret: String,
        payloadJson: String,
        environment: DarajaEnvironment = DarajaEnvironment.PRODUCTION,
        iotApiKey: String = "",
        iotMsisdn: String = "0110100606"
    ): Result<SafaricomApiResponse> = withContext(Dispatchers.IO) {
        try {
            val startMs = System.currentTimeMillis()
            val targetUrl = validateDarajaUrl(endpoint.urlFor(environment))
            val builder = Request.Builder().url(targetUrl)

            if (endpoint.method.equals("GET", ignoreCase = true) &&
                endpoint.id == "oauth_token"
            ) {
                require(consumerKey.isNotBlank() && consumerSecret.isNotBlank()) {
                    "Consumer Key and Consumer Secret are required for OAuth token generation."
                }
                builder.header(
                    "Authorization",
                    Credentials.basic(consumerKey.trim(), consumerSecret.trim())
                )
                builder.header("Accept", "application/json")
                builder.get()
            } else {
                require(bearerToken.isNotBlank()) {
                    "Generate or paste a Daraja Bearer Access Token before calling ${endpoint.name}."
                }
                builder.header("Authorization", "Bearer ${bearerToken.trim()}")
                builder.header("Content-Type", "application/json")
                builder.header("Accept", "application/json")

                if (endpoint.requiresIoTHeaders) {
                    val guid = UUID.randomUUID().toString()
                    builder.header("x-correlation-conversationid", guid)
                    builder.header("x-source-system", "web-portal")
                    builder.header("X-App", "web-portal")
                    builder.header("Accept-Language", "EN")
                    if (iotMsisdn.isNotBlank()) {
                        builder.header("X-MSISDN", iotMsisdn.trim())
                    }
                    if (iotApiKey.isNotBlank()) {
                        builder.header("x-api-key", iotApiKey.trim())
                    }
                }

                val mediaType = "application/json; charset=utf-8".toMediaType()
                builder.post(payloadJson.toRequestBody(mediaType))
            }

            client.newCall(builder.build()).execute().use { response ->
                val latency = (System.currentTimeMillis() - startMs).toInt().coerceAtLeast(1)
                if (response.isRedirect) {
                    return@withContext Result.failure(
                        IllegalStateException("Unexpected redirect from Safaricom endpoint.")
                    )
                }
                val bodyString = response.body?.string().orEmpty()
                Result.success(
                    SafaricomApiResponse(
                        statusCode = response.code,
                        latencyMs = latency,
                        body = formatJsonPretty(bodyString.ifBlank { response.message }),
                        succeeded = response.isSuccessful
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

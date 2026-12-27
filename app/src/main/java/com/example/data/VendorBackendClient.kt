package com.example.data

import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class VendorStatus(
    val configured: Boolean = false,
    val stkConfigured: Boolean = false,
    val b2cConfigured: Boolean = false,
    val source: String = "none",
    val environment: String = "production",
    val shortCode: String = "",
    val partyB: String = "",
    val transactionType: String = DEFAULT_TRANSACTION_TYPE
)

data class VendorEnvChecks(
    val consumerKey: Boolean = false,
    val consumerSecret: Boolean = false,
    val passkey: Boolean = false,
    val shortCode: Boolean = false,
    val partyB: Boolean = false,
    val transactionType: Boolean = false,
    val callbackUrl: Boolean = false,
    val callbackSecret: Boolean = false,
    val b2cInitiator: Boolean = false,
    val b2cSecurityCredential: Boolean = false,
    val feeRecipientPhone: Boolean = false
)

data class VendorReadiness(
    val environment: String = "production",
    val shortCode: String = "",
    val partyB: String = "",
    val transactionType: String = DEFAULT_TRANSACTION_TYPE,
    val stkConfigured: Boolean = false,
    val b2cConfigured: Boolean = false,
    val checks: VendorEnvChecks = VendorEnvChecks(),
    val missingCount: Int = 0
)

data class VendorTokenResult(
    val ready: Boolean,
    val environment: String,
    val expiresInSec: Int,
    val tokenPreview: String
)

data class VendorHealthResult(
    val ok: Boolean,
    val environment: String,
    val stkConfigured: Boolean,
    val b2cConfigured: Boolean
)

private val PLACEHOLDER_BACKEND_HOSTS = setOf(
    "your-service.run.app",
    "your-service-url.run.app",
    "your-backend-domain",
    "my-backend-domain",
    "example.com",
    "www.example.com",
    "example.org"
)

fun isPlaceholderBackendUrl(raw: String): Boolean {
    val normalized = normalizeBackendUrl(raw) ?: return false
    val host = normalized.toHttpUrl().host.lowercase()
    return host in PLACEHOLDER_BACKEND_HOSTS
}

/**
 * Client for the managed Vendor Path server.
 * Daraja credentials live strictly in server environment variables; this client never sends or
 * receives raw Consumer Keys, Consumer Secrets, Passkeys, or raw OAuth tokens.
 */
class VendorBackendClient(
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("ngrok-skip-browser-warning", "true")
                .build()
            chain.proceed(request)
        }
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun checkServerHealth(backendUrl: String): Result<VendorHealthResult> {
        if (isPlaceholderBackendUrl(backendUrl)) {
            return Result.failure(
                IllegalArgumentException("Replace the placeholder with your real deployed Cloud Run HTTPS URL.")
            )
        }
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Enter a valid public HTTPS URL (for example, https://my-backend.run.app)."
                )
            )
        return try {
            withContext(Dispatchers.IO) {
                val paths = listOf("healthz", "health", "api/status")
                var lastCode = 0
                var sawNonBackendBody = false
                for (path in paths) {
                    val url = baseUrl.toHttpUrl().newBuilder()
                        .addPathSegments(path)
                        .build()
                    val request = Request.Builder()
                        .url(url)
                        .header("Accept", "application/json")
                        .get()
                        .build()
                    val outcome = client.newCall(request).execute().use { response ->
                        if (response.isRedirect) {
                            return@withContext Result.failure(
                                IllegalStateException("Server redirected the request. Use the direct HTTPS service URL.")
                            )
                        }
                        lastCode = response.code
                        val raw = response.body?.string().orEmpty()
                        if (!response.isSuccessful) {
                            null
                        } else {
                            val json = runCatching { JSONObject(raw) }.getOrNull()
                            val isHealthy = json != null && (
                                json.optBoolean("ok", false) ||
                                    json.optString("status", "").equals("ok", ignoreCase = true)
                                )
                            if (!isHealthy || json == null) {
                                sawNonBackendBody = true
                                null
                            } else {
                                val env = json.optString("environment", "")
                                    .ifBlank { json.optString("env", "production") }
                                    .ifBlank { "production" }
                                VendorHealthResult(
                                    ok = true,
                                    environment = env,
                                    stkConfigured = json.optBoolean("stkConfigured", false),
                                    b2cConfigured = json.optBoolean("b2cConfigured", false)
                                )
                            }
                        }
                    }
                    if (outcome != null) {
                        return@withContext Result.success(outcome)
                    }
                }
                val errMsg = if (sawNonBackendBody) {
                    "Reached the URL, but it does not look like the XMARKETS backend server."
                } else {
                    "This URL did not respond as an XMARKETS backend server (HTTP $lastCode)."
                }
                Result.failure(IllegalStateException(errMsg))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage?.ifBlank { null }
                        ?: "Could not reach that server. Check the URL and internet connection."
                )
            )
        }
    }

    suspend fun fetchVendorStatus(backendUrl: String): Result<VendorStatus> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Vendor backend URL is missing or invalid."
                )
            )
        val parser: (JSONObject) -> VendorStatus = { json ->
            val env = json.optString("environment", "")
                .ifBlank { json.optString("env", "production") }
                .ifBlank { "production" }
            val configured = if (json.has("configured")) {
                json.optBoolean("configured", false)
            } else {
                json.optBoolean("stkConfigured", false) ||
                    json.optString("status", "").equals("ok", ignoreCase = true)
            }
            VendorStatus(
                configured = configured,
                stkConfigured = json.optBoolean("stkConfigured", configured),
                b2cConfigured = json.optBoolean("b2cConfigured", false),
                source = json.optString("source", if (configured) "env" else "none"),
                environment = env,
                shortCode = json.optString("shortCode", ""),
                partyB = json.optString("partyB", ""),
                transactionType = json.optString("transactionType", DEFAULT_TRANSACTION_TYPE)
                    .ifBlank { DEFAULT_TRANSACTION_TYPE }
            )
        }
        return authorizedJsonRequestWithFallback(
            method = "GET",
            baseUrl = baseUrl,
            primaryPath = "api/vendor/status",
            fallbackPath = "api/status",
            parser = parser
        )
    }

    suspend fun generateVendorBearerToken(backendUrl: String): Result<VendorTokenResult> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Managed M-Pesa server is not linked yet."
                )
            )
        return authorizedJsonRequestWithFallback(
            method = "POST",
            baseUrl = baseUrl,
            primaryPath = "api/vendor/token",
            fallbackPath = "api/admin/daraja-token",
            jsonBody = "{}"
        ) { json ->
            VendorTokenResult(
                ready = json.optBoolean("ready", true),
                environment = json.optString("environment", "")
                    .ifBlank { json.optString("env", "production") }
                    .ifBlank { "production" },
                expiresInSec = json.optInt("expiresInSec", json.optInt("expires_in", 3599)),
                tokenPreview = json.optString("tokenPreview", "")
            )
        }
    }

    suspend fun fetchVendorReadiness(backendUrl: String): Result<VendorReadiness> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Enter a valid public HTTPS backend URL first."
                )
            )
        return authorizedJsonRequestWithFallback(
            method = "GET",
            baseUrl = baseUrl,
            primaryPath = "api/vendor/readiness",
            fallbackPath = "api/admin/overview"
        ) { json ->
            val checksObj = json.optJSONObject("checks") ?: JSONObject()
            VendorReadiness(
                environment = json.optString("environment", "")
                    .ifBlank { json.optString("env", "production") }
                    .ifBlank { "production" },
                shortCode = json.optString("shortCode", ""),
                partyB = json.optString("partyB", ""),
                transactionType = json.optString("transactionType", DEFAULT_TRANSACTION_TYPE)
                    .ifBlank { DEFAULT_TRANSACTION_TYPE },
                stkConfigured = json.optBoolean("stkConfigured", false),
                b2cConfigured = json.optBoolean("b2cConfigured", false),
                checks = VendorEnvChecks(
                    consumerKey = checksObj.optBoolean("consumerKey", false),
                    consumerSecret = checksObj.optBoolean("consumerSecret", false),
                    passkey = checksObj.optBoolean("passkey", false),
                    shortCode = checksObj.optBoolean("shortCode", false),
                    partyB = checksObj.optBoolean("partyB", false),
                    transactionType = checksObj.optBoolean("transactionType", false),
                    callbackUrl = checksObj.optBoolean("callbackUrl", false),
                    callbackSecret = checksObj.optBoolean("callbackSecret", false),
                    b2cInitiator = checksObj.optBoolean("b2cInitiator", false),
                    b2cSecurityCredential = checksObj.optBoolean("b2cSecurityCredential", false),
                    feeRecipientPhone = checksObj.optBoolean("feeRecipientPhone", false)
                ),
                missingCount = json.optInt("missingCount", 0)
            )
        }
    }

    private suspend fun <T> authorizedJsonRequestWithFallback(
        method: String,
        baseUrl: String,
        primaryPath: String,
        fallbackPath: String,
        jsonBody: String? = null,
        parser: (JSONObject) -> T
    ): Result<T> {
        val primary = authorizedJsonRequest(method, baseUrl, primaryPath, jsonBody, parser)
        if (primary.isSuccess) return primary
        val httpErr = primary.exceptionOrNull() as? BackendHttpException
        if (httpErr?.statusCode != 404) return primary
        return authorizedJsonRequest(method, baseUrl, fallbackPath, jsonBody, parser)
    }

    private suspend fun <T> authorizedJsonRequest(
        method: String,
        baseUrl: String,
        pathSegments: String,
        jsonBody: String? = null,
        parser: (JSONObject) -> T,
        forceRefresh: Boolean = false
    ): Result<T> {
        return try {
            val user = auth.currentUser
                ?: return Result.failure(IllegalStateException("Sign in with Google first."))
            val token = user.getIdToken(forceRefresh).await().token
            if (token.isNullOrBlank()) {
                return Result.failure(IllegalStateException("Could not read sign-in token."))
            }
            val url = stripCallbackPathSuffix(baseUrl).toHttpUrl().newBuilder()
                .addPathSegments(pathSegments)
                .build()
            val host = url.host
            val path = url.encodedPath
            val builder = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
            if (method == "POST") {
                builder.post((jsonBody ?: "{}").toRequestBody(jsonMediaType))
            } else {
                builder.get()
            }
            val result = withContext(Dispatchers.IO) {
                client.newCall(builder.build()).execute().use { response ->
                    if (response.isRedirect) {
                        return@withContext Result.failure(
                            BackendHttpException(
                                response.code,
                                "Backend ($host) redirected the request. Use the direct HTTPS URL."
                            )
                        )
                    }
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val serverMsg = runCatching {
                            JSONObject(raw).optString("error", "")
                                .ifBlank { JSONObject(raw).optString("message", "") }
                        }.getOrDefault("").take(240)
                        val msg = when (response.code) {
                            401 -> serverMsg.ifBlank {
                                "Sign-in token rejected by backend ($host). Check FIREBASE_PROJECT_ID and GOOGLE_APPLICATION_CREDENTIALS on your server."
                            }
                            403 -> serverMsg.ifBlank { "Only the XMARKETS admin account can view server readiness." }
                            404 -> serverMsg.ifBlank {
                                "API endpoint not found on $host ($path, HTTP 404). Make sure ngrok forwards to the latest XMARKETS mpesa-backend server."
                            }
                            429 -> serverMsg.ifBlank { "Too many requests. Please wait a moment." }
                            else -> serverMsg.ifBlank { "Backend request failed on $host (HTTP ${response.code})." }
                        }
                        return@withContext Result.failure(BackendHttpException(response.code, msg))
                    }
                    val json = runCatching { JSONObject(raw) }.getOrNull()
                        ?: return@withContext Result.failure(
                            IllegalStateException("Backend ($host) returned an unexpected response.")
                        )
                    Result.success(parser(json))
                }
            }
            val httpErr = result.exceptionOrNull() as? BackendHttpException
            if (!forceRefresh && httpErr?.statusCode == 401) {
                return authorizedJsonRequest(
                    method = method,
                    baseUrl = baseUrl,
                    pathSegments = pathSegments,
                    jsonBody = jsonBody,
                    parser = parser,
                    forceRefresh = true
                )
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

package com.example.data

import com.example.data.model.FEE_RECIPIENT_LABEL
import com.example.data.model.MAX_TRANSFER_SEND_KES
import com.example.data.model.PayoutLegStatus
import com.example.data.model.SettlementStkStatus
import com.example.data.model.TransferMode
import com.example.data.model.TransferRecord
import com.example.data.model.TransferStage
import com.example.data.model.formatFeePercent
import com.example.data.model.resolveFeeLabelForAmounts
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

const val MAX_BACKEND_URL_LENGTH = 300
const val MIN_STK_AMOUNT_KES = 1
const val MAX_STK_AMOUNT_KES = 250_000

private val SAFE_BACKEND_URL_REGEX =
    Regex("^https://[a-zA-Z0-9.-]+(:[0-9]{1,5})?(/[a-zA-Z0-9._~/-]*)?$")
private val CHECKOUT_REQUEST_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{6,120}$")
private val MSISDN_REGEX = Regex("^254[17]\\d{8}$")
private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

private fun isUpstreamDarajaHost(host: String): Boolean {
    return host == "safaricom.co.ke" ||
        host.endsWith(".safaricom.co.ke") ||
        host == "safaricom.com" ||
        host.endsWith(".safaricom.com")
}

private fun isTypoTunnelHost(host: String): Boolean {
    return host.contains("trycloudglare")
}

/**
 * Returns a specific user-facing explanation when [raw] is not a valid XMARKETS backend URL,
 * or null when [raw] is blank or valid.
 */
fun describeBackendUrlProblem(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.length > MAX_BACKEND_URL_LENGTH) {
        return "Backend URL is too long (max $MAX_BACKEND_URL_LENGTH characters)."
    }
    val parsed = trimmed.toHttpUrlOrNull()
        ?: return "Enter a valid public https:// backend URL (no spaces or malformed characters)."
    if (parsed.scheme != "https") {
        return "Backend URL must start with https:// (not http://)."
    }
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
        return "Remove any username or password from the backend URL."
    }
    if (parsed.query != null || parsed.fragment != null) {
        return "Remove query parameters (?...) or #fragments from the backend URL."
    }
    val host = parsed.host.lowercase(Locale.US)
    if (isUpstreamDarajaHost(host)) {
        return "Do not enter Safaricom's API host ($host). Enter your own deployed XMARKETS backend HTTPS URL (for example, your ngrok-free.dev or Cloud Run URL)."
    }
    if (isTypoTunnelHost(host)) {
        return "Check the tunnel URL spelling ($host) — Cloudflare quick tunnels end in .trycloudflare.com and ngrok tunnels end in .ngrok-free.dev."
    }
    if (isDisallowedBackendHost(host)) {
        return "Enter a valid public https:// domain (private, local, or loopback addresses are not allowed)."
    }
    val normalized = parsed.toString().trimEnd('/')
    if (!SAFE_BACKEND_URL_REGEX.matches(normalized)) {
        return "Enter a valid public https:// URL without special characters."
    }
    return null
}

/**
 * Validates and normalizes a public HTTPS payment backend base URL without performing DNS lookups.
 * Returns null if blank, not HTTPS, targets Safaricom's upstream Daraja API directly,
 * contains obvious tunnel typos, credentials/query/fragment, exceeds length limits,
 * or targets loopback, private, link-local, or local-network addresses.
 */
/**
 * Strips any trailing callback webhook path so API requests never accidentally hit
 * `.../api/mpesa/callback/api/...` or `.../api/payments/callback/api/...`.
 */
fun stripCallbackPathSuffix(normalizedUrl: String): String {
    var result = normalizedUrl.trimEnd('/')
    val suffixes = listOf(
        "/api/mpesa/callback",
        "/api/payments/callback"
    )
    for (suffix in suffixes) {
        if (result.endsWith(suffix, ignoreCase = true)) {
            result = result.dropLast(suffix.length).trimEnd('/')
        }
    }
    return result
}

fun normalizeBackendUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_BACKEND_URL_LENGTH) return null
    val parsed = trimmed.toHttpUrlOrNull() ?: return null
    if (parsed.scheme != "https") return null
    if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
    if (parsed.query != null || parsed.fragment != null) return null

    val host = parsed.host.lowercase(Locale.US)
    if (isUpstreamDarajaHost(host) || isTypoTunnelHost(host) || isDisallowedBackendHost(host)) {
        return null
    }

    val normalized = stripCallbackPathSuffix(parsed.toString().trimEnd('/'))
    if (normalized.isEmpty() || normalized.length > MAX_BACKEND_URL_LENGTH) return null
    if (!SAFE_BACKEND_URL_REGEX.matches(normalized)) return null
    return normalized
}

private fun isDisallowedBackendHost(host: String): Boolean {
    if (host.isEmpty() || host.contains(':') || host.endsWith('.') || host.contains("..")) return true
    if (host == "localhost" ||
        host.endsWith(".localhost") ||
        host.endsWith(".local") ||
        host.endsWith(".internal")
    ) {
        return true
    }
    val ipv4Match = IPV4_REGEX.matchEntire(host)
    if (ipv4Match != null) {
        val octets = ipv4Match.groupValues.drop(1).map { it.toIntOrNull() ?: return true }
        if (octets.any { it !in 0..255 }) return true
        val (a, b) = octets[0] to octets[1]
        val isPrivateOrSpecial = when {
            a == 0 -> true // 0.0.0.0/8
            a == 10 -> true // 10.0.0.0/8
            a == 127 -> true // 127.0.0.0/8 loopback
            a == 169 && b == 254 -> true // 169.254.0.0/16 link-local / metadata
            a == 172 && b in 16..31 -> true // 172.16.0.0/12 private
            a == 192 && b == 168 -> true // 192.168.0.0/16 private
            a == 100 && b in 64..127 -> true // 100.64.0.0/10 carrier-grade NAT
            a >= 224 -> true // multicast / reserved
            else -> false
        }
        if (isPrivateOrSpecial) return true
    } else if (!host.contains('.')) {
        return true
    }
    return false
}

class BackendHttpException(
    val statusCode: Int,
    override val message: String
) : IllegalStateException(message)

enum class LivePaymentState {
    PENDING,
    COMPLETED,
    FAILED;

    companion object {
        fun fromWire(raw: String): LivePaymentState {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: PENDING
        }
    }
}

data class LivePaymentStatus(
    val checkoutRequestId: String,
    val phoneNumber: String,
    val amountKes: Int,
    val status: LivePaymentState,
    val customerMessage: String,
    val mpesaReceiptNumber: String = "",
    val resultDesc: String = "",
    val environment: String = "",
    val updatedAtIso: String = ""
)

class MpesaBackendClient(
    private val auth: FirebaseAuth = Firebase.auth
) {
    // Redirects are disabled so Firebase ID tokens are never forwarded to another host or downgraded.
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
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun initiateStkPush(
        backendUrl: String,
        phoneNumber: String,
        amountKes: Int,
        usdAmount: Double,
        rateKes: Double,
        accountReference: String = "XMARKETS-PAY"
    ): Result<LivePaymentStatus> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Enter a valid public HTTPS payment backend URL in the XMARKETS tab."
                )
            )
        val trimmedPhone = phoneNumber.trim()
        if (!MSISDN_REGEX.matches(trimmedPhone)) {
            return Result.failure(
                IllegalArgumentException("Enter a valid Kenyan M-Pesa number (2547XXXXXXXX or 2541XXXXXXXX).")
            )
        }
        if (amountKes !in MIN_STK_AMOUNT_KES..MAX_STK_AMOUNT_KES) {
            return Result.failure(
                IllegalArgumentException("M-Pesa STK Push amount must be between KES $MIN_STK_AMOUNT_KES and KES 250,000.")
            )
        }
        if (!usdAmount.isFinite() || usdAmount < 0.10 || !rateKes.isFinite() || rateKes <= 0.0) {
            return Result.failure(IllegalArgumentException("Enter a valid USD amount and exchange rate."))
        }

        return try {
            val safeRef = accountReference.replace(Regex("[^a-zA-Z0-9 ]"), "")
                .trim()
                .take(12)
                .ifBlank { "XMARKETS" }
            val parser: (JSONObject) -> LivePaymentStatus = { json ->
                val checkoutId = json.optString("checkoutRequestId", "").trim()
                if (!CHECKOUT_REQUEST_ID_REGEX.matches(checkoutId)) {
                    throw IllegalStateException("Backend response did not include a valid CheckoutRequestID.")
                }
                // Initial STK Push acceptance only means the prompt was queued, never completed.
                val rawStatus = json.optString("status", "PENDING")
                val safeStatus = if (rawStatus.equals("FAILED", ignoreCase = true)) {
                    LivePaymentState.FAILED
                } else {
                    LivePaymentState.PENDING
                }
                LivePaymentStatus(
                    checkoutRequestId = checkoutId,
                    phoneNumber = json.optString("phoneNumber", trimmedPhone).ifBlank { trimmedPhone },
                    amountKes = json.optInt("amountKes", amountKes).takeIf { it > 0 } ?: amountKes,
                    status = safeStatus,
                    customerMessage = json.optString(
                        "customerMessage",
                        "Check your phone and enter your M-Pesa PIN to approve."
                    ),
                    mpesaReceiptNumber = "",
                    resultDesc = json.optString("resultDesc", ""),
                    environment = json.optString("environment", ""),
                    updatedAtIso = json.optString("updatedAt", "")
                )
            }

            val paymentsBodyJson = JSONObject().apply {
                put("phone", trimmedPhone)
                put("amount", amountKes)
                put("accountReference", safeRef)
                put("transactionDesc", "XMARKETS Pay")
            }.toString()
            val legacyBodyJson = JSONObject().apply {
                put("phoneNumber", trimmedPhone)
                put("amount", amountKes)
                put("usdAmount", usdAmount)
                put("rateKes", rateKes)
                put("accountReference", safeRef)
            }.toString()

            val primaryResult = executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(baseUrl.toHttpUrl().newBuilder().addPathSegments("api/payments/stk-push").build())
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .post(paymentsBodyJson.toRequestBody(jsonMediaType))
                        .build()
                },
                parser = parser
            )
            if (primaryResult.isSuccess || (primaryResult.exceptionOrNull() as? BackendHttpException)?.statusCode != 404) {
                return primaryResult
            }

            executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(baseUrl.toHttpUrl().newBuilder().addPathSegments("api/mpesa/stkpush").build())
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .post(legacyBodyJson.toRequestBody(jsonMediaType))
                        .build()
                },
                parser = parser
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchPaymentStatus(
        backendUrl: String,
        checkoutRequestId: String
    ): Result<LivePaymentStatus> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Live payment backend URL is missing or invalid."
                )
            )
        val trimmedId = checkoutRequestId.trim()
        if (!CHECKOUT_REQUEST_ID_REGEX.matches(trimmedId)) {
            return Result.failure(IllegalArgumentException("Invalid CheckoutRequestID."))
        }

        return try {
            val parser: (JSONObject) -> LivePaymentStatus = { json ->
                LivePaymentStatus(
                    checkoutRequestId = json.optString("checkoutRequestId", trimmedId).ifBlank { trimmedId },
                    phoneNumber = json.optString("phoneNumber", ""),
                    amountKes = json.optInt("amountKes", 0),
                    status = LivePaymentState.fromWire(json.optString("status", "PENDING")),
                    customerMessage = json.optString("customerMessage", ""),
                    mpesaReceiptNumber = json.optString("mpesaReceiptNumber", ""),
                    resultDesc = json.optString("resultDesc", ""),
                    environment = json.optString("environment", ""),
                    updatedAtIso = json.optString("updatedAt", "")
                )
            }
            val primaryResult = executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(
                            baseUrl.toHttpUrl().newBuilder()
                                .addPathSegments("api/payments/status")
                                .addPathSegment(trimmedId)
                                .build()
                        )
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .get()
                        .build()
                },
                parser = parser
            )
            if (primaryResult.isSuccess || (primaryResult.exceptionOrNull() as? BackendHttpException)?.statusCode != 404) {
                return primaryResult
            }
            executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(
                            baseUrl.toHttpUrl().newBuilder()
                                .addPathSegments("api/mpesa/status")
                                .addPathSegment(trimmedId)
                                .build()
                        )
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .get()
                        .build()
                },
                parser = parser
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun initiateTransfer(
        backendUrl: String,
        fromPhone: String,
        toPhone: String,
        sendAmountKes: Int,
        note: String = ""
    ): Result<TransferRecord> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Enter a valid public HTTPS payment backend URL in the XMARKETS tab."
                )
            )
        val safeFrom = fromPhone.trim()
        val safeTo = toPhone.trim()
        if (!MSISDN_REGEX.matches(safeFrom) || !MSISDN_REGEX.matches(safeTo)) {
            return Result.failure(
                IllegalArgumentException("Enter valid Kenyan M-Pesa phone numbers (2547XXXXXXXX).")
            )
        }
        if (sendAmountKes !in MIN_STK_AMOUNT_KES..MAX_TRANSFER_SEND_KES) {
            return Result.failure(
                IllegalArgumentException("Transfer amount must be between KES $MIN_STK_AMOUNT_KES and KES 238,095 (max KES 250,000 including fee).")
            )
        }
        val safeNote = note.replace(Regex("[^\\x20-\\x7E]"), "")
            .replace(Regex("[<>&\"'`]"), "")
            .trim()
            .take(64)

        return try {
            val bodyJson = JSONObject().apply {
                put("from_phone", safeFrom)
                put("to_phone", safeTo)
                put("amount", sendAmountKes)
                if (safeNote.isNotEmpty()) {
                    put("note", safeNote)
                    put("transactionDesc", safeNote)
                }
            }.toString()
            val targetUrl = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("api/transfer")
                .build()

            val primaryResult = executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(targetUrl)
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .post(bodyJson.toRequestBody(jsonMediaType))
                        .build()
                }
            ) { json ->
                val parsed = parseTransferRecord(json)
                val safeStage = if (parsed.stage == TransferStage.FAILED) {
                    TransferStage.FAILED
                } else {
                    TransferStage.STK_PROMPT_SENT
                }
                parsed.copy(
                    stage = safeStage,
                    note = parsed.note.ifBlank { safeNote }
                )
            }
            if (primaryResult.isSuccess || (primaryResult.exceptionOrNull() as? BackendHttpException)?.statusCode != 404) {
                return primaryResult
            }

            // Fallback for backends that expose only POST /api/payments/stk-push.
            val fallbackRef = safeNote.replace(Regex("[^a-zA-Z0-9 ]"), "")
                .trim()
                .take(12)
                .ifBlank { "XMARKETS" }
            val fallbackDesc = safeNote.take(13).ifBlank { "XMARKETS Pay" }
            val paymentsBody = JSONObject().apply {
                put("phone", safeFrom)
                put("amount", sendAmountKes)
                put("accountReference", fallbackRef)
                put("transactionDesc", fallbackDesc)
                if (safeNote.isNotEmpty()) put("note", safeNote)
            }.toString()
            executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(baseUrl.toHttpUrl().newBuilder().addPathSegments("api/payments/stk-push").build())
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .post(paymentsBody.toRequestBody(jsonMediaType))
                        .build()
                }
            ) { json ->
                parsePaymentAsTransferRecord(json, safeFrom, safeTo, sendAmountKes, safeNote)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchTransferStatus(
        backendUrl: String,
        checkoutRequestId: String
    ): Result<TransferRecord> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(
                IllegalArgumentException(
                    describeBackendUrlProblem(backendUrl)
                        ?: "Live payment backend URL is missing or invalid."
                )
            )
        val trimmedId = checkoutRequestId.trim()
        if (!CHECKOUT_REQUEST_ID_REGEX.matches(trimmedId)) {
            return Result.failure(IllegalArgumentException("Invalid CheckoutRequestID."))
        }
        return try {
            val targetUrl = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("api/transfer")
                .addPathSegment(trimmedId)
                .build()
            val primaryResult = executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(targetUrl)
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .get()
                        .build()
                }
            ) { json -> parseTransferRecord(json) }
            if (primaryResult.isSuccess || (primaryResult.exceptionOrNull() as? BackendHttpException)?.statusCode != 404) {
                return primaryResult
            }
            executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(
                            baseUrl.toHttpUrl().newBuilder()
                                .addPathSegments("api/payments/status")
                                .addPathSegment(trimmedId)
                                .build()
                        )
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .get()
                        .build()
                }
            ) { json ->
                parsePaymentAsTransferRecord(json, "", "", json.optInt("sendAmountKes", 0))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun queryStkPushStatus(
        backendUrl: String,
        checkoutRequestId: String
    ): Result<TransferRecord?> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(IllegalArgumentException("Live payment backend URL is missing or invalid."))
        val trimmedId = checkoutRequestId.trim()
        if (!CHECKOUT_REQUEST_ID_REGEX.matches(trimmedId)) {
            return Result.failure(IllegalArgumentException("Invalid CheckoutRequestID."))
        }
        return try {
            val bodyJson = JSONObject().put("checkoutRequestId", trimmedId).toString()
            val targetUrl = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("api/mpesa/stkpush/query")
                .build()
            executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(targetUrl)
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .post(bodyJson.toRequestBody(jsonMediaType))
                        .build()
                }
            ) { json ->
                json.optJSONObject("transfer")?.let { parseTransferRecord(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchTransfers(backendUrl: String): Result<List<TransferRecord>> {
        val baseUrl = normalizeBackendUrl(backendUrl)
            ?: return Result.failure(IllegalArgumentException("Live payment backend URL is missing or invalid."))
        return try {
            val targetUrl = baseUrl.toHttpUrl().newBuilder()
                .addPathSegments("api/transfers")
                .build()
            executeAuthorizedJsonRequest(
                buildRequest = { idToken ->
                    Request.Builder()
                        .url(targetUrl)
                        .header("Authorization", "Bearer $idToken")
                        .header("Accept", "application/json")
                        .get()
                        .build()
                }
            ) { json ->
                val array = json.optJSONArray("transfers") ?: JSONArray()
                buildList {
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        runCatching { parseTransferRecord(item) }.getOrNull()?.let(::add)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseTransferRecord(json: JSONObject): TransferRecord {
        val checkoutId = json.optString("checkoutRequestId", "").trim()
        if (!CHECKOUT_REQUEST_ID_REGEX.matches(checkoutId)) {
            throw IllegalStateException("Backend response did not include a valid CheckoutRequestID.")
        }
        val settlementObj = json.optJSONObject("settlementStk")
        val feeObj = json.optJSONObject("feePayout")
        val recipientObj = json.optJSONObject("recipientPayout")
        val createdMillis = parseIsoUtcMillis(json.optString("createdAt", ""))
            ?: System.currentTimeMillis()
        val env = json.optString("environment", "production")
        val mode = TransferMode.fromEnvironment(env)
        val gross = json.optInt("grossAmountKes", 0)
        val fee = json.optInt("feeAmountKes", 0)
        val net = json.optInt("netAmountKes", (gross - fee).coerceAtLeast(0))
        val feeLabel = FEE_RECIPIENT_LABEL
        val rawPercentLabel = json.optString("feePercentLabel", "").trim()
        val rawPercentNum = json.optDouble("feePercent", Double.NaN)
        val feePercentLabel = when {
            rawPercentLabel.isNotBlank() -> rawPercentLabel
            rawPercentNum.isFinite() && rawPercentNum > 0.0 -> formatFeePercent(rawPercentNum)
            else -> resolveFeeLabelForAmounts(net, fee)
        }
        val toPhone = json.optString("toPhone", "")
        val rawFeeStatus = feeObj?.optString("status", "PENDING").orEmpty().ifBlank { "PENDING" }
        val safeFeeDesc = when (rawFeeStatus.uppercase(Locale.US)) {
            "COMPLETED" -> "Fee sent to $feeLabel ($feePercentLabel)."
            "SKIPPED" -> "No fee applied."
            "QUEUED" -> "Fee queued for $feeLabel ($feePercentLabel)."
            "FAILED" -> "Fee settlement to $feeLabel ($feePercentLabel) failed."
            else -> ""
        }

        return TransferRecord(
            id = "live_$checkoutId",
            checkoutRequestId = checkoutId,
            fromPhone = json.optString("fromPhone", ""),
            toPhone = toPhone,
            grossAmountKes = gross,
            feeAmountKes = fee,
            feePercentLabel = feePercentLabel,
            feeRecipientLabel = feeLabel,
            netAmountKes = net,
            stage = TransferStage.fromWire(json.optString("status", "STK_PROMPT_SENT")),
            mode = if (mode == TransferMode.SIMULATED) TransferMode.SANDBOX else mode,
            mpesaReceiptNumber = json.optString("mpesaReceiptNumber", ""),
            resultDesc = json.optString("resultDesc", ""),
            customerMessage = json.optString("customerMessage", ""),
            note = json.optString("note", json.optString("transactionDesc", "")),
            fromConfirmationMessage = json.optString("fromConfirmationMessage", ""),
            settlementStk = SettlementStkStatus(
                status = settlementObj?.optString("status", "WAITING_STEP_1").orEmpty().ifBlank { "WAITING_STEP_1" },
                amountKes = settlementObj?.optInt("amountKes", net) ?: net,
                label = feeLabel,
                toPhone = settlementObj?.optString("toPhone", toPhone).orEmpty().ifBlank { toPhone },
                checkoutRequestId = settlementObj?.optString("checkoutRequestId", "").orEmpty(),
                receiptNumber = settlementObj?.optString("receiptNumber", "").orEmpty(),
                resultDesc = settlementObj?.optString("resultDesc", "").orEmpty()
            ),
            feePayout = PayoutLegStatus(
                status = rawFeeStatus,
                amountKes = feeObj?.optInt("amountKes", fee) ?: fee,
                phone = feeLabel,
                conversationId = "",
                receiptNumber = "",
                resultDesc = safeFeeDesc
            ),
            recipientPayout = PayoutLegStatus(
                status = recipientObj?.optString("status", "PENDING").orEmpty().ifBlank { "PENDING" },
                amountKes = recipientObj?.optInt("amountKes", net) ?: net,
                phone = recipientObj?.optString("phone", toPhone).orEmpty().ifBlank { toPhone },
                conversationId = recipientObj?.optString("conversationId", "").orEmpty(),
                receiptNumber = recipientObj?.optString("receiptNumber", "").orEmpty(),
                resultDesc = recipientObj?.optString("resultDesc", "").orEmpty()
            ),
            createdAtMillis = createdMillis
        )
    }

    private fun parseIsoUtcMillis(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.length < 19) return null
        return runCatching {
            val base = trimmed.substring(0, 19)
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            sdf.parse(base)?.time
        }.getOrNull()
    }

    private suspend fun requireFirebaseIdToken(forceRefresh: Boolean = false): String {
        val user = auth.currentUser
            ?: throw IllegalStateException("Sign in with Google before sending a payment request.")
        val token = user.getIdToken(forceRefresh).await().token
        if (token.isNullOrBlank()) {
            throw IllegalStateException("Could not obtain a valid sign-in token. Please sign in again.")
        }
        return token
    }

    private suspend fun <T> executeAuthorizedJsonRequest(
        buildRequest: (idToken: String) -> Request,
        parser: (JSONObject) -> T
    ): Result<T> {
        val firstToken = requireFirebaseIdToken(forceRefresh = false)
        val firstResult = executeJsonRequest(buildRequest(firstToken), parser)
        val firstHttpErr = firstResult.exceptionOrNull() as? BackendHttpException
        if (firstHttpErr?.statusCode != 401) return firstResult
        val refreshedToken = runCatching { requireFirebaseIdToken(forceRefresh = true) }.getOrNull()
            ?: return firstResult
        return executeJsonRequest(buildRequest(refreshedToken), parser)
    }

    private fun parsePaymentAsTransferRecord(
        json: JSONObject,
        fallbackFrom: String,
        fallbackTo: String,
        fallbackSendKes: Int,
        fallbackNote: String = ""
    ): TransferRecord {
        val checkoutId = json.optString("checkoutRequestId", "").trim()
        if (!CHECKOUT_REQUEST_ID_REGEX.matches(checkoutId)) {
            throw IllegalStateException("Backend response did not include a valid CheckoutRequestID.")
        }
        val gross = json.optInt("amountKes", json.optInt("grossAmountKes", fallbackSendKes))
        val fee = json.optInt("feeAmountKes", 0)
        val net = json.optInt("sendAmountKes", (gross - fee).coerceAtLeast(0))
            .takeIf { it > 0 } ?: fallbackSendKes.coerceAtLeast(0)
        val rawStatus = json.optString("status", "PENDING").uppercase(Locale.US)
        val stage = when (rawStatus) {
            "COMPLETED", "SUCCESS" -> TransferStage.COMPLETED
            "FAILED", "CANCELLED" -> TransferStage.FAILED
            else -> TransferStage.STK_PROMPT_SENT
        }
        val mode = TransferMode.fromEnvironment(json.optString("environment", "production"))
        val feeLabel = FEE_RECIPIENT_LABEL
        val feePercentLabel = json.optString("feePercentLabel", "").trim()
            .ifBlank { resolveFeeLabelForAmounts(net, fee) }
        val fromPhone = json.optString("phoneNumber", fallbackFrom).ifBlank { fallbackFrom }
        val createdMillis = parseIsoUtcMillis(json.optString("updatedAt", ""))
            ?: System.currentTimeMillis()
        val legStatus = when (stage) {
            TransferStage.COMPLETED -> "COMPLETED"
            TransferStage.FAILED -> "FAILED"
            else -> "PENDING"
        }
        return TransferRecord(
            id = "live_$checkoutId",
            checkoutRequestId = checkoutId,
            fromPhone = fromPhone,
            toPhone = fallbackTo,
            grossAmountKes = gross.coerceAtLeast(net + fee),
            feeAmountKes = fee,
            feePercentLabel = feePercentLabel,
            feeRecipientLabel = feeLabel,
            netAmountKes = net,
            stage = stage,
            mode = if (mode == TransferMode.SIMULATED) TransferMode.SANDBOX else mode,
            mpesaReceiptNumber = json.optString("mpesaReceiptNumber", ""),
            resultDesc = json.optString("resultDesc", ""),
            customerMessage = json.optString("customerMessage", ""),
            note = json.optString("note", json.optString("transactionDesc", fallbackNote)).ifBlank { fallbackNote },
            feePayout = PayoutLegStatus(
                status = if (fee <= 0) "SKIPPED" else legStatus,
                amountKes = fee,
                phone = feeLabel
            ),
            recipientPayout = PayoutLegStatus(
                status = legStatus,
                amountKes = net,
                phone = fallbackTo
            ),
            createdAtMillis = createdMillis
        )
    }

    private suspend fun <T> executeJsonRequest(
        request: Request,
        parser: (JSONObject) -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        val host = request.url.host
        val path = request.url.encodedPath
        client.newCall(request).execute().use { response ->
            if (response.isRedirect) {
                return@withContext Result.failure(
                    BackendHttpException(
                        response.code,
                        "Backend ($host) redirected the request. Enter the final direct HTTPS URL."
                    )
                )
            }
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val serverMessage = extractErrorMessage(bodyString)
                val friendly = when (response.code) {
                    401 -> serverMessage.ifBlank {
                        "Backend ($host) rejected your sign-in token. Ensure your server uses FIREBASE_PROJECT_ID=gen-lang-client-0216177962 and has GOOGLE_APPLICATION_CREDENTIALS configured."
                    }
                    403 -> serverMessage.ifBlank { "Access denied by backend ($host)." }
                    404 -> serverMessage.ifBlank {
                        "API endpoint not found on $host ($path, HTTP 404). Make sure ngrok forwards to the latest XMARKETS mpesa-backend server."
                    }
                    429 -> serverMessage.ifBlank { "Too many payment requests. Please wait a moment and try again." }
                    else -> serverMessage.ifBlank { "Payment backend error on $host (HTTP ${response.code})." }
                }
                return@withContext Result.failure(BackendHttpException(response.code, friendly))
            }
            val json = try {
                JSONObject(bodyString)
            } catch (_: Exception) {
                return@withContext Result.failure(
                    IllegalStateException("Backend ($host) returned an unexpected non-JSON response.")
                )
            }
            Result.success(parser(json))
        }
    }

    private fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return ""
        return try {
            val json = JSONObject(body)
            json.optString("error", "").ifBlank { json.optString("message", "") }.take(240)
        } catch (_: Exception) {
            ""
        }
    }
}

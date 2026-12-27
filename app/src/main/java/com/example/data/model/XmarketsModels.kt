package com.example.data.model

import androidx.annotation.Keep
import com.example.data.DEFAULT_BACKEND_BASE_URL
import com.example.data.DEFAULT_CALLBACK_URL
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class ConversionRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val usdAmount: Double = 0.0,
    val feePercent: Double = 2.0,
    val feeUsd: Double = 0.0,
    val netUsd: Double = 0.0,
    val rateKes: Double = 129.50,
    val kesAmount: Double = 0.0,
    val sourceLabel: String = "Atherax Pay",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ApiRunRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val endpointName: String = "",
    val category: String = "",
    val httpMethod: String = "POST",
    val url: String = "",
    val requestPayload: String = "",
    val responsePayload: String = "",
    val statusCode: Int = 0,
    val latencyMs: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MarketNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val query: String = "",
    val summary: String = "",
    val sources: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DarajaProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val shortCode: String = "6080569",
    val testMsisdn: String = "254708374149",
    val callbackUrl: String = DEFAULT_CALLBACK_URL,
    val vpnGroup: String = "1-555162310488_VPN",
    val defaultRateKes: Double = 129.50,
    val backendUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class AppPath(val wireName: String) {
    UNSET("UNSET"),
    DEVELOPER("DEVELOPER"),
    VENDOR("VENDOR");

    companion object {
        fun fromWire(raw: String): AppPath {
            return when (raw.trim().uppercase()) {
                "DEVELOPER" -> DEVELOPER
                "VENDOR" -> VENDOR
                else -> UNSET
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class UserSecuritySettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val pinHash: String = "",
    val pinSalt: String = "",
    val pinIterations: Int = 100_000,
    val appPath: String = AppPath.UNSET.wireName,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val hasPin: Boolean get() = pinHash.isNotBlank() && pinSalt.isNotBlank()
    val resolvedPath: AppPath get() = AppPath.fromWire(appPath)
}

@Keep
@IgnoreExtraProperties
data class VendorPublicConfig(
    @DocumentId val id: String = "",
    val vendorBackendUrl: String = DEFAULT_BACKEND_BASE_URL,
    val defaultCallbackUrl: String = DEFAULT_CALLBACK_URL,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

enum class CallbackRequestStatus(val wireName: String) {
    PENDING("PENDING"),
    APPROVED("APPROVED"),
    REJECTED("REJECTED");

    companion object {
        fun fromWire(raw: String): CallbackRequestStatus {
            return when (raw.trim().uppercase()) {
                "APPROVED" -> APPROVED
                "REJECTED" -> REJECTED
                else -> PENDING
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class CallbackUrlRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val requesterEmail: String = "",
    val requesterName: String = "",
    val shortCode: String = "",
    val note: String = "",
    val appPath: String = AppPath.DEVELOPER.wireName,
    val pinVerifiedLocally: Boolean = false,
    val screenTimeMinutes: Int = 0,
    val transferCount: Int = 0,
    val totalVolumeKes: Int = 0,
    val transactionSummary: String = "",
    val adminReplyNote: String = "",
    val status: String = CallbackRequestStatus.PENDING.wireName,
    val assignedCallbackUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedStatus: CallbackRequestStatus get() = CallbackRequestStatus.fromWire(status)
    val resolvedPath: AppPath get() = AppPath.fromWire(appPath)
}

@Keep
@IgnoreExtraProperties
data class AppNotification(
    @DocumentId val id: String = "",
    val userId: String = "",
    val recipientEmail: String = "",
    val title: String = "",
    val body: String = "",
    val type: String = "SYSTEM",
    val callbackUrl: String = "",
    val requestId: String = "",
    val read: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserAccountSummary(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val appPath: String = AppPath.UNSET.wireName,
    val totalTransfers: Int = 0,
    val totalVolumeKes: Int = 0,
    val screenTimeMinutes: Int = 0,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedPath: AppPath get() = AppPath.fromWire(appPath)
}

@Keep
@IgnoreExtraProperties
data class TransactionLedgerEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val accountEmail: String = "",
    val accountName: String = "",
    val appPath: String = AppPath.UNSET.wireName,
    val entryType: String = "TRANSFER",
    val mode: String = "SIMULATED",
    val fromPhone: String = "",
    val toPhone: String = "",
    val grossAmountKes: Int = 0,
    val feeAmountKes: Int = 0,
    val netAmountKes: Int = 0,
    val status: String = "",
    val reference: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AdminConsoleAuth(
    @DocumentId val id: String = "",
    val passHash: String = "",
    val passSalt: String = "",
    val iterations: Int = 100_000,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val isConfigured: Boolean get() = passHash.isNotBlank() && passSalt.isNotBlank()
}


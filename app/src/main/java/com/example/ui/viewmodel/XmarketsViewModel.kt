package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DEFAULT_BACKEND_BASE_URL
import com.example.data.DEFAULT_CALLBACK_URL
import com.example.data.DEFAULT_PRODUCTION_PARTY_B
import com.example.data.DEFAULT_PRODUCTION_SHORTCODE
import com.example.data.DEFAULT_TRANSACTION_TYPE
import com.example.data.DarajaEnvironment
import com.example.data.GeminiSearchRepository
import com.example.data.GroundedAiResult
import com.example.data.GroundedStreamEvent
import com.example.data.GroundingWebSource
import com.example.data.LivePaymentState
import com.example.data.LivePaymentStatus
import com.example.data.MAX_STK_AMOUNT_KES
import com.example.data.MIN_STK_AMOUNT_KES
import com.example.data.MpesaBackendClient
import com.example.data.SafaricomApiClient
import com.example.data.describeBackendUrlProblem
import com.example.data.SafaricomApiResponse
import com.example.data.SafaricomCatalog
import com.example.data.SafaricomCategory
import com.example.data.SafaricomEndpoint
import com.example.data.XmarketsRepository
import com.example.data.normalizeBackendUrl
import com.example.data.urlFor
import com.example.data.model.ApiRunRecord
import com.example.data.model.ConversionRecord
import com.example.data.model.DarajaProfile
import com.example.data.model.MarketNote
import com.example.data.model.UiState
import com.example.firebase.formatAppCheckError
import com.example.security.DeveloperCredentials
import com.example.security.DeveloperKeyVault
import com.example.ui.screens.normalizeMsisdn
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

private const val VM_TAG = "XmarketsVM"
private const val STOP_TIMEOUT_MS = 5000L

sealed interface AiDeskUiState {
    data object Idle : AiDeskUiState
    data object Loading : AiDeskUiState
    data class Streaming(val text: String) : AiDeskUiState
    data class Success(val query: String, val result: GroundedAiResult) : AiDeskUiState
    data class Error(val message: String) : AiDeskUiState
}

data class PayCalculatorState(
    val usdInput: String = "10.00",
    val rateKesInput: String = "129.50",
    val feePercent: Double = 2.0,
    val rateSourceLabel: String = "Atherax Pay Ref",
    val isFetchingLiveRate: Boolean = false,
    val liveRateNotes: String? = null,
    val liveRateSources: List<GroundingWebSource> = emptyList(),
    val liveRateSearchHtml: String? = null,
    val isSaving: Boolean = false,
    val isSubmittingLiveStk: Boolean = false,
    val isCheckingPaymentStatus: Boolean = false,
    val activeLivePayment: LivePaymentStatus? = null,
    val livePaymentError: String? = null
) {
    val usdValue: Double get() = usdInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val rateValue: Double get() = rateKesInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val isValidOrder: Boolean get() = usdValue >= 0.10 && rateValue > 0.0
    val feeUsd: Double get() = usdValue * (feePercent / 100.0)
    val netUsd: Double get() = (usdValue - feeUsd).coerceAtLeast(0.0)
    val kesPayout: Double get() = netUsd * rateValue
    val roundedKesForStk: Int?
        get() = if (!kesPayout.isFinite() || kesPayout > MAX_STK_AMOUNT_KES + 0.49) {
            null
        } else {
            kesPayout.roundToInt().coerceAtLeast(MIN_STK_AMOUNT_KES)
        }
}

data class DarajaStudioState(
    val environment: DarajaEnvironment = DarajaEnvironment.PRODUCTION,
    val selectedCategory: SafaricomCategory = SafaricomCategory.ALL,
    val searchQuery: String = "",
    val selectedEndpoint: SafaricomEndpoint = SafaricomCatalog.endpoints[1],
    val consumerKey: String = "",
    val consumerSecret: String = "",
    val passkey: String = "",
    val bearerToken: String = "",
    val iotApiKey: String = "",
    val iotMsisdn: String = "",
    val editablePayload: String = SafaricomCatalog.endpoints[1].defaultPayload,
    val isGeneratingToken: Boolean = false,
    val isExecutingEndpoint: Boolean = false,
    val lastResponse: SafaricomApiResponse? = null,
    val lastError: String? = null,
    val isSavingRun: Boolean = false
) {
    val hasSavedCredentials: Boolean
        get() = consumerKey.isNotEmpty() ||
            consumerSecret.isNotEmpty() ||
            passkey.isNotEmpty() ||
            bearerToken.isNotEmpty() ||
            iotApiKey.isNotEmpty() ||
            iotMsisdn.isNotEmpty()
}

class XmarketsViewModel(
    private val repository: XmarketsRepository,
    private val geminiRepository: GeminiSearchRepository,
    private val safaricomClient: SafaricomApiClient,
    private val currentUserId: String,
    private val keyVault: DeveloperKeyVault? = null,
    private val mpesaBackendClient: MpesaBackendClient = MpesaBackendClient()
) : ViewModel() {

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val conversionsState: StateFlow<UiState<List<ConversionRecord>>> =
        repository.observeConversions(currentUserId)
            .map<List<ConversionRecord>, UiState<List<ConversionRecord>>> { UiState.Success(it) }
            .catch { error -> emit(handleStreamError("conversions", error)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val apiRunsState: StateFlow<UiState<List<ApiRunRecord>>> =
        repository.observeApiRuns(currentUserId)
            .map<List<ApiRunRecord>, UiState<List<ApiRunRecord>>> { UiState.Success(it) }
            .catch { error -> emit(handleStreamError("API runs", error)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val marketNotesState: StateFlow<UiState<List<MarketNote>>> =
        repository.observeMarketNotes(currentUserId)
            .map<List<MarketNote>, UiState<List<MarketNote>>> { UiState.Success(it) }
            .catch { error -> emit(handleStreamError("market briefings", error)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val profileState: StateFlow<DarajaProfile> =
        repository.observeDarajaProfile(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(VM_TAG, "Error observing DarajaProfile", firestoreError ?: error)
            }
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                DarajaProfile(userId = currentUserId)
            )

    private val _payState = MutableStateFlow(PayCalculatorState())
    val payState: StateFlow<PayCalculatorState> = _payState.asStateFlow()

    private val _darajaState = MutableStateFlow(DarajaStudioState())
    val darajaState: StateFlow<DarajaStudioState> = _darajaState.asStateFlow()

    private val _aiPrompt = MutableStateFlow("Live USD to KES exchange rate today and Kenya CBK market outlook")
    val aiPrompt: StateFlow<String> = _aiPrompt.asStateFlow()

    private val _aiState = MutableStateFlow<AiDeskUiState>(AiDeskUiState.Idle)
    val aiState: StateFlow<AiDeskUiState> = _aiState.asStateFlow()

    private var activeAiJob: Job? = null

    private fun <T> handleStreamError(label: String, error: Throwable): UiState<T> {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(VM_TAG, "Error observing $label", rootError)
        return UiState.Error(rootError.localizedMessage ?: "Failed to load $label.")
    }

    // --- Atherax Pay Actions ---

    fun updateUsdInput(value: String) {
        _payState.update { it.copy(usdInput = value) }
    }

    fun updateRateInput(value: String) {
        _payState.update { it.copy(rateKesInput = value, rateSourceLabel = "Custom Rate") }
    }

    fun fetchLiveUsdKesRate() {
        viewModelScope.launch {
            _payState.update { it.copy(isFetchingLiveRate = true) }
            geminiRepository.fetchLiveUsdKesRate()
                .onSuccess { (rate, groundedResult) ->
                    val formattedRate = String.format(java.util.Locale.US, "%.2f", rate)
                    _payState.update {
                        it.copy(
                            rateKesInput = formattedRate,
                            rateSourceLabel = "Google Search Live",
                            isFetchingLiveRate = false,
                            liveRateNotes = groundedResult.text,
                            liveRateSources = groundedResult.sources,
                            liveRateSearchHtml = groundedResult.searchEntryPointHtml
                        )
                    }
                    _snackbarEvents.tryEmit("Updated live USD/KES rate: $formattedRate KES")
                }
                .onFailure { error ->
                    _payState.update { it.copy(isFetchingLiveRate = false) }
                    val rawMessage = error.localizedMessage ?: "Failed to fetch live rate."
                    _snackbarEvents.tryEmit(formatAppCheckError(rawMessage))
                }
        }
    }

    fun logCurrentConversion() {
        val snapshot = _payState.value
        if (!snapshot.isValidOrder) {
            _snackbarEvents.tryEmit("Minimum Atherax Pay conversion is $0.10 USD.")
            return
        }
        viewModelScope.launch {
            _payState.update { it.copy(isSaving = true) }
            repository.addConversion(
                usdAmount = snapshot.usdValue,
                feePercent = snapshot.feePercent,
                feeUsd = snapshot.feeUsd,
                netUsd = snapshot.netUsd,
                rateKes = snapshot.rateValue,
                kesAmount = snapshot.kesPayout,
                sourceLabel = snapshot.rateSourceLabel
            ).onSuccess {
                _payState.update { it.copy(isSaving = false) }
                _snackbarEvents.tryEmit("Conversion saved to cloud ledger.")
            }.onFailure { error ->
                _payState.update { it.copy(isSaving = false) }
                _snackbarEvents.tryEmit(error.localizedMessage ?: "Failed to save conversion.")
            }
        }
    }

    fun deleteConversion(id: String) {
        viewModelScope.launch {
            repository.deleteConversion(id)
                .onSuccess { _snackbarEvents.tryEmit("Conversion entry removed.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Delete failed.") }
        }
    }

    fun sendConversionToStkPush(phoneNumber: String): Boolean {
        val snapshot = _payState.value
        if (!snapshot.isValidOrder) {
            _snackbarEvents.tryEmit("Enter at least $0.10 USD to prepare an M-Pesa STK Push.")
            return false
        }
        val normalizedPhone = normalizeMsisdn(phoneNumber)
        if (normalizedPhone == null) {
            _snackbarEvents.tryEmit("Enter a valid Kenyan M-Pesa phone number (2547XXXXXXXX).")
            return false
        }
        val msisdnLong = normalizedPhone.toLong()
        val stkEndpoint = SafaricomCatalog.endpoints.first { it.id == "stk_push" }
        val kesRounded = snapshot.kesPayout.roundToInt().coerceAtLeast(1)
        val profile = profileState.value
        val timestamp = safaricomClient.currentDarajaTimestamp()
        val password = if (_darajaState.value.passkey.isNotBlank()) {
            safaricomClient.generateStkPassword(profile.shortCode, _darajaState.value.passkey, timestamp)
        } else {
            "{{STK_PASSWORD}}"
        }
        val partyB = resolvePartyB(profile.shortCode)
        val payload = JSONObject().apply {
            put("BusinessShortCode", profile.shortCode)
            put("Password", password)
            put("Timestamp", timestamp)
            put("TransactionType", DEFAULT_TRANSACTION_TYPE)
            put("Amount", kesRounded)
            put("PartyA", msisdnLong)
            put("PartyB", partyB)
            put("PhoneNumber", msisdnLong)
            put("CallBackURL", profile.callbackUrl)
            put("AccountReference", "XMARKETS-PAY")
            put("TransactionDesc", "Atherax Pay USD ${snapshot.usdInput}")
        }.toString(2)

        _darajaState.update {
            it.copy(
                selectedCategory = SafaricomCategory.MPESA_CORE,
                selectedEndpoint = stkEndpoint,
                editablePayload = payload,
                lastResponse = null,
                lastError = null
            )
        }
        return true
    }

    fun prepareCustomStkPush(phoneNumber: String, amountKes: Int, description: String): Boolean {
        val normalizedPhone = normalizeMsisdn(phoneNumber) ?: return false
        if (amountKes !in MIN_STK_AMOUNT_KES..MAX_STK_AMOUNT_KES) return false
        val msisdnLong = normalizedPhone.toLong()
        val stkEndpoint = SafaricomCatalog.endpoints.first { it.id == "stk_push" }
        val profile = profileState.value
        val timestamp = safaricomClient.currentDarajaTimestamp()
        val password = if (_darajaState.value.passkey.isNotBlank()) {
            safaricomClient.generateStkPassword(profile.shortCode, _darajaState.value.passkey, timestamp)
        } else {
            "{{STK_PASSWORD}}"
        }
        val partyB = resolvePartyB(profile.shortCode)
        val payload = JSONObject().apply {
            put("BusinessShortCode", profile.shortCode)
            put("Password", password)
            put("Timestamp", timestamp)
            put("TransactionType", DEFAULT_TRANSACTION_TYPE)
            put("Amount", amountKes)
            put("PartyA", msisdnLong)
            put("PartyB", partyB)
            put("PhoneNumber", msisdnLong)
            put("CallBackURL", profile.callbackUrl)
            put("AccountReference", "XMARKETSPAY")
            put("TransactionDesc", description.take(40).ifBlank { "Atherax Pay" })
        }.toString(2)

        _darajaState.update {
            it.copy(
                selectedCategory = SafaricomCategory.MPESA_CORE,
                selectedEndpoint = stkEndpoint,
                editablePayload = payload,
                lastResponse = null,
                lastError = null
            )
        }
        _snackbarEvents.tryEmit("Prepared STK Push in Daraja Studio (or enable Test Mode to preview the tiered fee).")
        return true
    }

    fun initiateLiveStkPush(phoneNumber: String, overrideBackendUrl: String? = null) {
        val snapshot = _payState.value
        if (snapshot.isSubmittingLiveStk) return
        if (!snapshot.isValidOrder) {
            _snackbarEvents.tryEmit("Enter at least $0.10 USD before sending an M-Pesa STK Push.")
            return
        }
        val normalizedPhone = normalizeMsisdn(phoneNumber)
        if (normalizedPhone == null) {
            _snackbarEvents.tryEmit("Enter a valid Kenyan M-Pesa phone number (2547XXXXXXXX).")
            return
        }
        val kesRounded = snapshot.roundedKesForStk
        if (kesRounded == null) {
            _snackbarEvents.tryEmit("M-Pesa STK Push supports up to KES 250,000 per transaction.")
            return
        }
        val backendUrl = normalizeBackendUrl(overrideBackendUrl ?: profileState.value.backendUrl)
        if (backendUrl == null) {
            _snackbarEvents.tryEmit("Configure a valid HTTPS Live Payment Backend URL in the XMARKETS tab.")
            return
        }

        viewModelScope.launch {
            _payState.update { it.copy(isSubmittingLiveStk = true, livePaymentError = null) }
            try {
                mpesaBackendClient.initiateStkPush(
                    backendUrl = backendUrl,
                    phoneNumber = normalizedPhone,
                    amountKes = kesRounded,
                    usdAmount = snapshot.usdValue,
                    rateKes = snapshot.rateValue
                ).onSuccess { status ->
                    _payState.update {
                        it.copy(
                            isSubmittingLiveStk = false,
                            activeLivePayment = status,
                            livePaymentError = null
                        )
                    }
                    _snackbarEvents.tryEmit("M-Pesa prompt sent to $normalizedPhone for KES $kesRounded.")
                }.onFailure { error ->
                    val message = error.localizedMessage ?: "Failed to initiate M-Pesa STK Push."
                    _payState.update {
                        it.copy(isSubmittingLiveStk = false, livePaymentError = message)
                    }
                    _snackbarEvents.tryEmit(message)
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun refreshLivePaymentStatus(overrideBackendUrl: String? = null) {
        val snapshot = _payState.value
        val active = snapshot.activeLivePayment ?: return
        if (snapshot.isCheckingPaymentStatus) return
        val backendUrl = normalizeBackendUrl(overrideBackendUrl ?: profileState.value.backendUrl)
        if (backendUrl == null) {
            _snackbarEvents.tryEmit("Live payment backend URL is missing or invalid.")
            return
        }

        viewModelScope.launch {
            _payState.update { it.copy(isCheckingPaymentStatus = true, livePaymentError = null) }
            try {
                mpesaBackendClient.fetchPaymentStatus(backendUrl, active.checkoutRequestId)
                    .onSuccess { updated ->
                        val merged = updated.copy(
                            phoneNumber = updated.phoneNumber.ifBlank { active.phoneNumber },
                            amountKes = if (updated.amountKes > 0) updated.amountKes else active.amountKes,
                            customerMessage = updated.customerMessage.ifBlank { active.customerMessage },
                            environment = updated.environment.ifBlank { active.environment }
                        )
                        _payState.update {
                            it.copy(isCheckingPaymentStatus = false, activeLivePayment = merged)
                        }
                        val toast = when (merged.status) {
                            LivePaymentState.COMPLETED -> if (merged.mpesaReceiptNumber.isNotBlank()) {
                                "Payment confirmed (${merged.mpesaReceiptNumber})."
                            } else {
                                "Payment confirmed by Safaricom."
                            }
                            LivePaymentState.FAILED -> merged.resultDesc.ifBlank { "Payment was not completed." }
                            LivePaymentState.PENDING -> "Still waiting for Safaricom callback confirmation."
                        }
                        _snackbarEvents.tryEmit(toast)
                    }
                    .onFailure { error ->
                        val message = error.localizedMessage ?: "Failed to check payment status."
                        _payState.update {
                            it.copy(isCheckingPaymentStatus = false, livePaymentError = message)
                        }
                        _snackbarEvents.tryEmit(message)
                    }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun dismissLivePaymentStatus() {
        _payState.update { it.copy(activeLivePayment = null, livePaymentError = null) }
    }

    // --- Safaricom Daraja Studio Actions ---

    fun selectDarajaEnvironment(environment: DarajaEnvironment) {
        _darajaState.update { it.copy(environment = environment, lastError = null) }
    }

    fun selectCategory(category: SafaricomCategory) {
        _darajaState.update { it.copy(selectedCategory = category) }
    }

    fun updateSearchQuery(query: String) {
        _darajaState.update { it.copy(searchQuery = query) }
    }

    fun selectEndpoint(endpoint: SafaricomEndpoint) {
        val profile = profileState.value
        val timestamp = safaricomClient.currentDarajaTimestamp()
        var prefilled = endpoint.defaultPayload.replace("{{TIMESTAMP}}", timestamp)
        if (endpoint.supportsStkHelper && _darajaState.value.passkey.isNotBlank()) {
            val pw = safaricomClient.generateStkPassword(profile.shortCode, _darajaState.value.passkey, timestamp)
            prefilled = prefilled.replace("{{STK_PASSWORD}}", pw)
        }
        _darajaState.update {
            it.copy(
                selectedEndpoint = endpoint,
                editablePayload = prefilled,
                lastResponse = null,
                lastError = null
            )
        }
    }

    fun loadDeveloperCredentials() {
        val saved = keyVault?.loadCredentials(currentUserId) ?: return
        _darajaState.update {
            it.copy(
                consumerKey = saved.consumerKey,
                consumerSecret = saved.consumerSecret,
                passkey = saved.passkey,
                bearerToken = saved.bearerToken,
                iotApiKey = saved.iotApiKey,
                iotMsisdn = saved.iotMsisdn
            )
        }
    }

    /** Clears decrypted keys from RAM only (e.g. when locked) without removing encrypted disk vault. */
    fun wipeInMemorySecrets() {
        _darajaState.update {
            it.copy(
                consumerKey = "",
                consumerSecret = "",
                passkey = "",
                bearerToken = "",
                iotApiKey = "",
                iotMsisdn = "",
                lastResponse = null,
                lastError = null
            )
        }
    }

    /** Explicitly wipes saved developer Daraja keys from both RAM and encrypted device storage. */
    fun clearDarajaDetails() {
        keyVault?.clearCredentials(currentUserId)
        wipeInMemorySecrets()
        _snackbarEvents.tryEmit("Saved Daraja details cleared from this device.")
    }

    private fun updateAndPersistCredentials(transform: (DarajaStudioState) -> DarajaStudioState) {
        var updatedState: DarajaStudioState? = null
        _darajaState.update { current ->
            val next = transform(current)
            updatedState = next
            next
        }
        val snapshot = updatedState ?: return
        keyVault?.saveCredentials(
            currentUserId,
            DeveloperCredentials(
                consumerKey = snapshot.consumerKey,
                consumerSecret = snapshot.consumerSecret,
                passkey = snapshot.passkey,
                bearerToken = snapshot.bearerToken,
                iotApiKey = snapshot.iotApiKey,
                iotMsisdn = snapshot.iotMsisdn
            )
        )
    }

    fun updateConsumerKey(value: String) = updateAndPersistCredentials { it.copy(consumerKey = value) }
    fun updateConsumerSecret(value: String) = updateAndPersistCredentials { it.copy(consumerSecret = value) }
    fun updatePasskey(value: String) = updateAndPersistCredentials { it.copy(passkey = value) }
    fun updateBearerToken(value: String) = updateAndPersistCredentials { it.copy(bearerToken = value) }
    fun updateIotApiKey(value: String) = updateAndPersistCredentials { it.copy(iotApiKey = value) }
    fun updateIotMsisdn(value: String) = updateAndPersistCredentials { it.copy(iotMsisdn = value) }
    fun updateEditablePayload(value: String) = _darajaState.update { it.copy(editablePayload = value) }

    fun applyStkPasswordToPayload() {
        val current = _darajaState.value
        val profile = profileState.value
        if (current.passkey.isBlank()) {
            _snackbarEvents.tryEmit("Enter your Daraja Lipa na M-Pesa Passkey first.")
            return
        }
        val timestamp = safaricomClient.currentDarajaTimestamp()
        val password = safaricomClient.generateStkPassword(profile.shortCode, current.passkey, timestamp)
        val updated = try {
            val json = JSONObject(current.editablePayload)
            json.put("BusinessShortCode", profile.shortCode)
            json.put("Timestamp", timestamp)
            json.put("Password", password)
            json.toString(2)
        } catch (_: Exception) {
            current.editablePayload
                .replace("{{TIMESTAMP}}", timestamp)
                .replace("{{STK_PASSWORD}}", password)
        }
        _darajaState.update { it.copy(editablePayload = updated) }
        _snackbarEvents.tryEmit("Generated Timestamp & Base64 STK Password.")
    }

    fun generateOAuthToken() {
        val state = _darajaState.value
        viewModelScope.launch {
            _darajaState.update { it.copy(isGeneratingToken = true, lastError = null) }
            safaricomClient.generateAccessToken(
                consumerKey = state.consumerKey,
                consumerSecret = state.consumerSecret,
                environment = state.environment
            )
                .onSuccess { result ->
                    updateAndPersistCredentials {
                        it.copy(
                            isGeneratingToken = false,
                            bearerToken = result.accessToken,
                            lastResponse = SafaricomApiResponse(
                                statusCode = result.statusCode,
                                latencyMs = result.latencyMs,
                                body = result.rawBody,
                                succeeded = true
                            )
                        )
                    }
                    _snackbarEvents.tryEmit("Bearer token generated (${result.latencyMs}ms).")
                }
                .onFailure { error ->
                    _darajaState.update {
                        it.copy(
                            isGeneratingToken = false,
                            lastError = error.localizedMessage ?: "OAuth token generation failed."
                        )
                    }
                }
        }
    }

    fun executeSelectedEndpoint() {
        val state = _darajaState.value
        val endpoint = state.selectedEndpoint
        viewModelScope.launch {
            _darajaState.update { it.copy(isExecutingEndpoint = true, lastError = null) }
            safaricomClient.executeEndpoint(
                endpoint = endpoint,
                bearerToken = state.bearerToken,
                consumerKey = state.consumerKey,
                consumerSecret = state.consumerSecret,
                payloadJson = state.editablePayload,
                environment = state.environment,
                iotApiKey = state.iotApiKey,
                iotMsisdn = state.iotMsisdn
            ).onSuccess { response ->
                _darajaState.update {
                    it.copy(
                        isExecutingEndpoint = false,
                        lastResponse = response
                    )
                }
                if (endpoint.id == "oauth_token" && response.succeeded) {
                    try {
                        val token = JSONObject(response.body).optString("access_token", "")
                        if (token.isNotBlank()) {
                            updateAndPersistCredentials { it.copy(bearerToken = token) }
                        }
                    } catch (_: Exception) {
                    }
                }
            }.onFailure { error ->
                _darajaState.update {
                    it.copy(
                        isExecutingEndpoint = false,
                        lastError = error.localizedMessage ?: "Request execution failed."
                    )
                }
            }
        }
    }

    fun saveLastApiRun() {
        val state = _darajaState.value
        val response = state.lastResponse ?: return
        viewModelScope.launch {
            _darajaState.update { it.copy(isSavingRun = true) }
            repository.addApiRun(
                endpointName = state.selectedEndpoint.name,
                category = state.selectedEndpoint.category.label,
                httpMethod = state.selectedEndpoint.method,
                url = state.selectedEndpoint.urlFor(state.environment),
                requestPayload = redactDarajaPayload(state.editablePayload),
                responsePayload = redactDarajaPayload(response.body),
                statusCode = response.statusCode,
                latencyMs = response.latencyMs
            ).onSuccess {
                _darajaState.update { it.copy(isSavingRun = false) }
                _snackbarEvents.tryEmit("API run saved to cloud history.")
            }.onFailure { error ->
                _darajaState.update { it.copy(isSavingRun = false) }
                _snackbarEvents.tryEmit(error.localizedMessage ?: "Failed to save run.")
            }
        }
    }

    fun deleteApiRun(runId: String) {
        viewModelScope.launch {
            repository.deleteApiRun(runId)
                .onSuccess { _snackbarEvents.tryEmit("API run deleted.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Delete failed.") }
        }
    }

    // --- Google Search Grounded AI Desk Actions ---

    fun updateAiPrompt(prompt: String) {
        _aiPrompt.value = prompt
    }

    fun runGroundedSearchQuery(overridePrompt: String? = null) {
        val promptToRun = (overridePrompt ?: _aiPrompt.value).trim()
        if (promptToRun.isBlank()) {
            _snackbarEvents.tryEmit("Enter a question for the AI Desk.")
            return
        }
        if (overridePrompt != null) {
            _aiPrompt.value = promptToRun
        }

        activeAiJob?.cancel()
        activeAiJob = viewModelScope.launch {
            _aiState.value = AiDeskUiState.Loading
            try {
                geminiRepository.streamGroundedQuery(promptToRun).collect { event ->
                    when (event) {
                        is GroundedStreamEvent.Chunk -> {
                            _aiState.value = AiDeskUiState.Streaming(event.accumulatedText)
                        }
                        is GroundedStreamEvent.Completed -> {
                            if (event.result.text.isNotBlank()) {
                                _aiState.value = AiDeskUiState.Success(promptToRun, event.result)
                            } else {
                                _aiState.value = AiDeskUiState.Error("Model returned an empty response.")
                            }
                        }
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(VM_TAG, "Grounded search query timed out", e)
                _aiState.value = AiDeskUiState.Error("Request timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(VM_TAG, "Grounded search query failed", e)
                val rawMessage = e.localizedMessage ?: "AI request failed."
                _aiState.value = AiDeskUiState.Error(formatAppCheckError(rawMessage))
            }
        }
    }

    fun saveCurrentMarketNote() {
        val current = _aiState.value as? AiDeskUiState.Success ?: return
        viewModelScope.launch {
            val formattedSources = current.result.sources.map { "${it.title} | ${it.uri}" }
            repository.addMarketNote(
                query = current.query,
                summary = current.result.text,
                sources = formattedSources
            ).onSuccess {
                _snackbarEvents.tryEmit("Grounded briefing saved to cloud.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save briefing.")
            }
        }
    }

    fun deleteMarketNote(noteId: String) {
        viewModelScope.launch {
            repository.deleteMarketNote(noteId)
                .onSuccess { _snackbarEvents.tryEmit("Briefing removed.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Delete failed.") }
        }
    }

    // --- Profile Settings ---

    fun saveDarajaProfile(
        shortCode: String,
        testMsisdn: String,
        @Suppress("UNUSED_PARAMETER") callbackUrl: String,
        vpnGroup: String,
        defaultRateKes: Double,
        @Suppress("UNUSED_PARAMETER") backendUrl: String = ""
    ) {
        viewModelScope.launch {
            repository.saveDarajaProfile(
                shortCode = shortCode,
                testMsisdn = testMsisdn,
                callbackUrl = DEFAULT_CALLBACK_URL,
                vpnGroup = vpnGroup,
                defaultRateKes = defaultRateKes,
                backendUrl = DEFAULT_BACKEND_BASE_URL
            ).onSuccess {
                _payState.update {
                    it.copy(
                        rateKesInput = String.format(java.util.Locale.US, "%.2f", defaultRateKes),
                        rateSourceLabel = "Saved Profile Ref"
                    )
                }
                _snackbarEvents.tryEmit("Settings saved. Endpoint locked to official XMARKETS server.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save settings.")
            }
        }
    }
}

private val REDACTED_JSON_KEYS = setOf(
    "password",
    "securitycredential",
    "access_token",
    "consumersecret",
    "consumerkey",
    "passkey",
    "x-api-key"
)

private val REDACTED_JSON_REGEX = Regex(
    "(?i)\"(password|securitycredential|access_token|consumersecret|consumerkey|passkey|x-api-key)\"\\s*:\\s*\"[^\"]*\""
)

private fun resolvePartyB(shortCode: String): Long {
    val trimmed = shortCode.trim()
    return if (trimmed == DEFAULT_PRODUCTION_SHORTCODE || trimmed.isEmpty()) {
        DEFAULT_PRODUCTION_PARTY_B.toLong()
    } else {
        trimmed.toLongOrNull() ?: DEFAULT_PRODUCTION_PARTY_B.toLong()
    }
}

private fun redactJsonObject(obj: JSONObject): JSONObject {
    val copy = JSONObject()
    val keys = obj.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val value = obj.opt(key)
        copy.put(
            key,
            when {
                key.lowercase(Locale.US) in REDACTED_JSON_KEYS -> "[redacted]"
                value is JSONObject -> redactJsonObject(value)
                value is JSONArray -> redactJsonArray(value)
                else -> value
            }
        )
    }
    return copy
}

private fun redactJsonArray(array: JSONArray): JSONArray {
    val copy = JSONArray()
    for (i in 0 until array.length()) {
        val value = array.opt(i)
        copy.put(
            when (value) {
                is JSONObject -> redactJsonObject(value)
                is JSONArray -> redactJsonArray(value)
                else -> value
            }
        )
    }
    return copy
}

private fun redactDarajaPayload(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return raw
    return runCatching {
        when {
            trimmed.startsWith("{") -> redactJsonObject(JSONObject(trimmed)).toString(2)
            trimmed.startsWith("[") -> redactJsonArray(JSONArray(trimmed)).toString(2)
            else -> REDACTED_JSON_REGEX.replace(raw) { "\"${it.groupValues[1]}\": \"[redacted]\"" }
        }
    }.getOrElse {
        REDACTED_JSON_REGEX.replace(raw) { "\"${it.groupValues[1]}\": \"[redacted]\"" }
    }
}

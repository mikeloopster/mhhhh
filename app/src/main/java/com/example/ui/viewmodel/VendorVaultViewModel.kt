package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.VendorBackendClient
import com.example.data.VendorReadiness
import com.example.data.VendorStatus
import com.example.data.VendorTokenResult
import com.example.data.XmarketsRepository
import com.example.data.model.VendorPublicConfig
import com.example.data.describeBackendUrlProblem
import com.example.data.isPlaceholderBackendUrl
import com.example.data.normalizeBackendUrl
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VendorVaultUiState(
    val status: VendorStatus? = null,
    val isLoadingStatus: Boolean = false,
    val isGeneratingToken: Boolean = false,
    val lastToken: VendorTokenResult? = null,
    val statusError: String? = null,
    val readiness: VendorReadiness? = null,
    val isLoadingReadiness: Boolean = false,
    val isSavingPublicUrl: Boolean = false,
    val isTestingHealth: Boolean = false,
    val healthMessage: String? = null,
    val healthOk: Boolean = false,
    val adminError: String? = null
)

class VendorVaultViewModel(
    private val repository: XmarketsRepository,
    private val vendorClient: VendorBackendClient = VendorBackendClient()
) : ViewModel() {

    val publicConfig: StateFlow<VendorPublicConfig> =
        repository.observeVendorPublicConfig()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), VendorPublicConfig())

    private val _uiState = MutableStateFlow(VendorVaultUiState())
    val uiState: StateFlow<VendorVaultUiState> = _uiState.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    fun refreshStatus(backendUrl: String) {
        val safe = com.example.data.DEFAULT_BACKEND_BASE_URL
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingStatus = true, statusError = null) }
            vendorClient.fetchVendorStatus(safe)
                .onSuccess { status ->
                    _uiState.update { it.copy(isLoadingStatus = false, status = status, statusError = null) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingStatus = false,
                            statusError = err.localizedMessage ?: "Could not check connection."
                        )
                    }
                }
        }
    }

    fun generateBearerToken(backendUrl: String) {
        val safe = com.example.data.DEFAULT_BACKEND_BASE_URL
        viewModelScope.launch {
            _uiState.update { it.copy(isGeneratingToken = true, statusError = null) }
            vendorClient.generateVendorBearerToken(safe)
                .onSuccess { token ->
                    _uiState.update {
                        it.copy(isGeneratingToken = false, lastToken = token, statusError = null)
                    }
                    val mins = (token.expiresInSec / 60).coerceAtLeast(1)
                    _snackbarEvents.tryEmit("Bearer key generated and active (~$mins min).")
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Could not generate bearer key."
                    _uiState.update { it.copy(isGeneratingToken = false, statusError = msg) }
                    _snackbarEvents.tryEmit(msg)
                }
        }
    }

    fun testConnection(url: String) {
        val lockedUrl = com.example.data.DEFAULT_BACKEND_BASE_URL
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingHealth = true, adminError = null, healthMessage = null, healthOk = false) }
            vendorClient.checkServerHealth(lockedUrl)
                .onSuccess { health ->
                    val summary = buildString {
                        append("Server reachable (${health.environment.uppercase()}). ")
                        append(if (health.stkConfigured) "STK ready." else "Some server env keys still missing.")
                    }
                    _uiState.update {
                        it.copy(isTestingHealth = false, healthMessage = summary, healthOk = true, adminError = null)
                    }
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Could not reach that server."
                    _uiState.update {
                        it.copy(isTestingHealth = false, healthMessage = null, healthOk = false, adminError = msg)
                    }
                }
        }
    }

    fun savePublicBackendUrl(url: String) = saveGlobalDefaultCallbackUrl(url)

    fun saveGlobalDefaultCallbackUrl(url: String) {
        val lockedUrl = com.example.data.DEFAULT_CALLBACK_URL
        val lockedBase = com.example.data.DEFAULT_BACKEND_BASE_URL
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPublicUrl = true, adminError = null) }
            repository.saveGlobalDefaultCallbackConfig(lockedUrl)
                .onSuccess {
                    _uiState.update { it.copy(isSavingPublicUrl = false, adminError = null) }
                    _snackbarEvents.tryEmit("Endpoint locked to $lockedBase.")
                    refreshStatus(lockedBase)
                    refreshReadiness(lockedBase)
                }
                .onFailure { err ->
                    val msg = err.localizedMessage ?: "Could not sync locked endpoint."
                    _uiState.update { it.copy(isSavingPublicUrl = false, adminError = msg) }
                    _snackbarEvents.tryEmit(msg)
                }
        }
    }

    fun refreshReadiness(backendUrl: String) {
        val safe = com.example.data.DEFAULT_BACKEND_BASE_URL
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingReadiness = true, adminError = null) }
            vendorClient.fetchVendorReadiness(safe)
                .onSuccess { readiness ->
                    _uiState.update { it.copy(isLoadingReadiness = false, readiness = readiness) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingReadiness = false,
                            adminError = err.localizedMessage ?: "Could not check server readiness."
                        )
                    }
                }
        }
    }
}

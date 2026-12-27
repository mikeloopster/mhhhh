package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.XmarketsRepository
import com.example.data.model.AdminConsoleAuth
import com.example.data.model.TransactionLedgerEntry
import com.example.data.model.UserAccountSummary
import com.example.security.PinHasher
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface AdminConsoleGateState {
    data object Forbidden : AdminConsoleGateState
    data object Loading : AdminConsoleGateState
    data class SetupPassword(val isSaving: Boolean = false, val error: String? = null) : AdminConsoleGateState
    data class Locked(val isVerifying: Boolean = false, val error: String? = null) : AdminConsoleGateState
    data object Unlocked : AdminConsoleGateState
}

data class AdminConsoleDataState(
    val accounts: List<UserAccountSummary> = emptyList(),
    val ledger: List<TransactionLedgerEntry> = emptyList(),
    val isLoadingData: Boolean = false,
    val dataError: String? = null
)

class AdminConsoleViewModel(
    private val repository: XmarketsRepository,
    private val isAdmin: Boolean
) : ViewModel() {

    private val _gateState = MutableStateFlow<AdminConsoleGateState>(
        if (isAdmin) AdminConsoleGateState.Loading else AdminConsoleGateState.Forbidden
    )
    val gateState: StateFlow<AdminConsoleGateState> = _gateState.asStateFlow()

    private val _dataState = MutableStateFlow(AdminConsoleDataState())
    val dataState: StateFlow<AdminConsoleDataState> = _dataState.asStateFlow()

    private var cachedAuth: AdminConsoleAuth? = null
    private var accountsJob: Job? = null
    private var ledgerJob: Job? = null

    fun prepareGate() {
        if (!isAdmin) {
            _gateState.value = AdminConsoleGateState.Forbidden
            return
        }
        if (_gateState.value == AdminConsoleGateState.Unlocked) {
            return
        }
        viewModelScope.launch {
            _gateState.value = AdminConsoleGateState.Loading
            repository.getAdminConsoleAuth()
                .onSuccess { auth ->
                    cachedAuth = auth
                    _gateState.value = if (auth != null && auth.isConfigured) {
                        AdminConsoleGateState.Locked()
                    } else {
                        AdminConsoleGateState.SetupPassword()
                    }
                }
                .onFailure { err ->
                    _gateState.value = AdminConsoleGateState.Locked(
                        error = err.localizedMessage ?: "Could not verify admin password settings."
                    )
                }
        }
    }

    fun setInitialPassword(password: String, confirm: String) {
        if (!isAdmin) return
        when {
            !PinHasher.isValidPassphraseFormat(password) -> {
                _gateState.value = AdminConsoleGateState.SetupPassword(
                    error = "Password must be at least 8 characters."
                )
            }
            password != confirm -> {
                _gateState.value = AdminConsoleGateState.SetupPassword(
                    error = "Passwords do not match."
                )
            }
            else -> {
                viewModelScope.launch {
                    _gateState.value = AdminConsoleGateState.SetupPassword(isSaving = true)
                    val hashed = withContext(Dispatchers.Default) {
                        PinHasher.hashPassphrase(password)
                    }
                    repository.saveAdminConsoleAuth(
                        passHash = hashed.hashBase64,
                        passSalt = hashed.saltBase64,
                        iterations = hashed.iterations
                    ).onSuccess {
                        cachedAuth = AdminConsoleAuth(
                            passHash = hashed.hashBase64,
                            passSalt = hashed.saltBase64,
                            iterations = hashed.iterations
                        )
                        _gateState.value = AdminConsoleGateState.Unlocked
                        startObservingAdminData()
                    }.onFailure { err ->
                        _gateState.value = AdminConsoleGateState.SetupPassword(
                            isSaving = false,
                            error = err.localizedMessage ?: "Could not save admin password."
                        )
                    }
                }
            }
        }
    }

    fun unlockWithPassword(password: String) {
        if (!isAdmin) return
        val auth = cachedAuth
        if (auth == null || !auth.isConfigured) {
            prepareGate()
            return
        }
        viewModelScope.launch {
            _gateState.value = AdminConsoleGateState.Locked(isVerifying = true)
            val matches = withContext(Dispatchers.Default) {
                PinHasher.verifyPassphrase(
                    candidatePassphrase = password,
                    expectedHashBase64 = auth.passHash,
                    saltBase64 = auth.passSalt,
                    iterations = auth.iterations
                )
            }
            if (matches) {
                _gateState.value = AdminConsoleGateState.Unlocked
                startObservingAdminData()
            } else {
                _gateState.value = AdminConsoleGateState.Locked(
                    isVerifying = false,
                    error = "Incorrect admin password."
                )
            }
        }
    }

    fun lock() {
        accountsJob?.cancel()
        ledgerJob?.cancel()
        accountsJob = null
        ledgerJob = null
        _dataState.value = AdminConsoleDataState()
        _gateState.value = when {
            !isAdmin -> AdminConsoleGateState.Forbidden
            cachedAuth?.isConfigured == true -> AdminConsoleGateState.Locked()
            else -> AdminConsoleGateState.SetupPassword()
        }
    }

    private fun startObservingAdminData() {
        if (!isAdmin) return
        accountsJob?.cancel()
        ledgerJob?.cancel()
        _dataState.update { it.copy(isLoadingData = true, dataError = null) }

        accountsJob = viewModelScope.launch {
            repository.observeAllUserAccounts()
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    _dataState.update {
                        it.copy(
                            isLoadingData = false,
                            dataError = (fe ?: error).localizedMessage ?: "Failed to load accounts."
                        )
                    }
                }
                .collect { list ->
                    _dataState.update { it.copy(accounts = list, isLoadingData = false) }
                }
        }

        ledgerJob = viewModelScope.launch {
            repository.observeAllTransactionLedger()
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    _dataState.update {
                        it.copy(
                            isLoadingData = false,
                            dataError = (fe ?: error).localizedMessage ?: "Failed to load transactions."
                        )
                    }
                }
                .collect { list ->
                    _dataState.update { it.copy(ledger = list, isLoadingData = false) }
                }
        }
    }
}

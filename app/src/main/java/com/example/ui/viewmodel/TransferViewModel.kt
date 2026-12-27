package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.MpesaBackendClient
import com.example.data.XmarketsRepository
import com.example.data.model.FEE_RECIPIENT_LABEL
import com.example.data.model.PayoutLegStatus
import com.example.data.model.SettlementStkStatus
import com.example.data.model.TransferMode
import com.example.data.model.TransferRecord
import com.example.data.model.TransferSplit
import com.example.data.model.TransferStage
import com.example.data.model.computeTransferSplit
import com.example.data.describeBackendUrlProblem
import com.example.data.normalizeBackendUrl
import com.example.ui.screens.normalizeMsisdn
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private const val TRANSFER_VM_TAG = "TransferVM"
private const val POLL_INTERVAL_MS = 4_000L
private const val MAX_POLL_ATTEMPTS = 45

data class TransferUiState(
    val fromPhone: String = "",
    val toPhone: String = "",
    val amountInput: String = "",
    val note: String = "",
    val simulateCallback: Boolean = false,
    val simulateShouldSucceed: Boolean = true,
    val stage: TransferStage = TransferStage.IDLE,
    val activeTransfer: TransferRecord? = null,
    val isSubmitting: Boolean = false,
    val isRefreshingStatus: Boolean = false,
    val isRefreshingHistory: Boolean = false,
    val errorMessage: String? = null
) {
    val normalizedFromPhone: String? get() = normalizeMsisdn(fromPhone)
    val normalizedToPhone: String? get() = normalizeMsisdn(toPhone)
    val split: TransferSplit? get() = computeTransferSplit(amountInput)
    val isFormValid: Boolean
        get() = normalizedFromPhone != null && normalizedToPhone != null && split != null
}

class TransferViewModel(
    private val repository: XmarketsRepository,
    private val backendClient: MpesaBackendClient,
    private val currentUserId: String,
    private val onTransferRecorded: (TransferRecord) -> Unit = {}
) : ViewModel() {

    private val _uiState = MutableStateFlow(TransferUiState())
    val uiState: StateFlow<TransferUiState> = _uiState.asStateFlow()

    private val _liveTransfers = MutableStateFlow<List<TransferRecord>>(emptyList())

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val simulatedTransfers: StateFlow<List<TransferRecord>> =
        repository.observeSimulatedTransfers(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TRANSFER_VM_TAG, "Error observing simulated transfers", firestoreError ?: error)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val combinedReceipts: StateFlow<List<TransferRecord>> =
        combine(_liveTransfers, simulatedTransfers) { live, simulated ->
            (live + simulated).sortedByDescending { it.createdAtMillis }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private var activeFlowJob: Job? = null

    fun updateFromPhone(value: String) = _uiState.update { it.copy(fromPhone = value, errorMessage = null) }
    fun updateToPhone(value: String) = _uiState.update { it.copy(toPhone = value, errorMessage = null) }
    fun updateAmountInput(value: String) = _uiState.update { it.copy(amountInput = value, errorMessage = null) }
    fun updateNote(value: String) = _uiState.update {
        it.copy(note = value.replace(Regex("[^\\x20-\\x7E]"), "").take(64), errorMessage = null)
    }
    fun toggleSimulateCallback(enabled: Boolean) = _uiState.update { it.copy(simulateCallback = enabled, errorMessage = null) }
    fun setSimulateOutcome(shouldSucceed: Boolean) = _uiState.update { it.copy(simulateShouldSucceed = shouldSucceed) }

    fun resetTransfer() {
        activeFlowJob?.cancel()
        _uiState.update {
            it.copy(
                stage = TransferStage.IDLE,
                activeTransfer = null,
                isSubmitting = false,
                isRefreshingStatus = false,
                errorMessage = null
            )
        }
    }

    fun startSimulatedTransfer() {
        val state = _uiState.value
        val from = state.normalizedFromPhone
        val to = state.normalizedToPhone
        val split = state.split
        if (from == null || to == null || split == null) {
            _snackbarEvents.tryEmit("Enter valid sender/recipient numbers and an amount in KES.")
            return
        }
        val shouldSucceed = state.simulateShouldSucceed
        val shortToken = UUID.randomUUID().toString().replace("-", "").take(10).uppercase(Locale.US)
        val checkoutId = "SIM_CO_$shortToken"
        val receiptCode = "SIM${shortToken.take(7)}"
        val now = System.currentTimeMillis()
        val feeSkipped = split.feeKes <= 0

        activeFlowJob?.cancel()
        activeFlowJob = viewModelScope.launch {
            val initial = TransferRecord(
                id = checkoutId,
                checkoutRequestId = checkoutId,
                fromPhone = from,
                toPhone = to,
                grossAmountKes = split.totalChargeKes,
                feeAmountKes = split.feeKes,
                feePercentLabel = split.feePercentLabel,
                feeRecipientLabel = FEE_RECIPIENT_LABEL,
                netAmountKes = split.sendKes,
                stage = TransferStage.STK_PROMPT_SENT,
                mode = TransferMode.SIMULATED,
                note = state.note.trim(),
                customerMessage = "TEST MODE · Step 1: STK Push sent to $from for KES ${split.totalChargeKes} (KES ${split.sendKes} + KES ${split.feeKes} fee).",
                settlementStk = SettlementStkStatus(
                    status = "WAITING_STEP_1",
                    amountKes = split.sendKes,
                    label = FEE_RECIPIENT_LABEL,
                    toPhone = to
                ),
                feePayout = PayoutLegStatus(
                    status = if (feeSkipped) "SKIPPED" else "PENDING",
                    amountKes = split.feeKes,
                    phone = FEE_RECIPIENT_LABEL
                ),
                recipientPayout = PayoutLegStatus(
                    status = "PENDING",
                    amountKes = split.sendKes,
                    phone = to
                ),
                createdAtMillis = now
            )
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    stage = TransferStage.STK_PROMPT_SENT,
                    activeTransfer = initial,
                    errorMessage = null
                )
            }
            delay(850)

            _uiState.update {
                it.copy(
                    stage = TransferStage.VERIFYING_PAYMENT,
                    activeTransfer = initial.copy(
                        stage = TransferStage.VERIFYING_PAYMENT,
                        customerMessage = "TEST MODE: Confirming Step 1 payment of KES ${split.totalChargeKes} from $from..."
                    )
                )
            }
            delay(950)

            if (!shouldSucceed) {
                val failed = initial.copy(
                    stage = TransferStage.FAILED,
                    resultDesc = "TEST MODE: Step 1 cancelled (ResultCode 1032). Step 2 settlement STK Push was NOT sent.",
                    settlementStk = initial.settlementStk.copy(status = "CANCELLED"),
                    feePayout = initial.feePayout.copy(status = "FAILED"),
                    recipientPayout = initial.recipientPayout.copy(status = "FAILED")
                )
                _uiState.update {
                    it.copy(isSubmitting = false, stage = TransferStage.FAILED, activeTransfer = failed)
                }
                repository.addSimulatedTransfer(failed)
                onTransferRecorded(failed)
                _snackbarEvents.tryEmit("Test Mode: Step 1 cancelled — no settlement prompt fired.")
                return@launch
            }

            _uiState.update {
                it.copy(
                    stage = TransferStage.ROUTING_FEE_AND_PAYOUT,
                    activeTransfer = initial.copy(
                        stage = TransferStage.ROUTING_FEE_AND_PAYOUT,
                        mpesaReceiptNumber = receiptCode,
                        customerMessage = "TEST MODE · Step 2: Payment confirmed! Firing settlement STK Push to locked $FEE_RECIPIENT_LABEL desk for KES ${split.sendKes} (fee KES ${split.feeKes} excluded) → $to.",
                        settlementStk = initial.settlementStk.copy(
                            status = "STK_PROMPT_SENT",
                            checkoutRequestId = "SIM_SETTLE_${shortToken.take(6)}",
                            resultDesc = "Awaiting settlement approval for KES ${split.sendKes} → $to."
                        ),
                        feePayout = initial.feePayout.copy(status = if (feeSkipped) "SKIPPED" else "COMPLETED"),
                        recipientPayout = initial.recipientPayout.copy(status = "QUEUED")
                    )
                )
            }
            delay(1_050)

            val confirmMsg = "Transfer successful: KES ${split.sendKes} confirmed for $to from $from."
            val completedDesc = if (feeSkipped) {
                "TEST MODE: $confirmMsg (${split.feePercentLabel} fee rounded to KES 0). Step 2 settlement STK approved for KES ${split.sendKes}."
            } else {
                "TEST MODE: $confirmMsg Step 2 settlement STK approved for KES ${split.sendKes} (fee KES ${split.feeKes} retained by $FEE_RECIPIENT_LABEL)."
            }
            val completed = initial.copy(
                stage = TransferStage.COMPLETED,
                mpesaReceiptNumber = receiptCode,
                resultDesc = completedDesc,
                fromConfirmationMessage = confirmMsg,
                settlementStk = initial.settlementStk.copy(
                    status = "COMPLETED",
                    receiptNumber = "SIMSET${shortToken.take(4)}",
                    resultDesc = "Settlement STK approved for KES ${split.sendKes} → $to."
                ),
                feePayout = initial.feePayout.copy(
                    status = if (feeSkipped) "SKIPPED" else "COMPLETED",
                    receiptNumber = ""
                ),
                recipientPayout = initial.recipientPayout.copy(
                    status = "COMPLETED",
                    receiptNumber = "SIMPAY${shortToken.take(4)}"
                )
            )
            _uiState.update {
                it.copy(isSubmitting = false, stage = TransferStage.COMPLETED, activeTransfer = completed)
            }
            repository.addSimulatedTransfer(completed)
            onTransferRecorded(completed)
            _snackbarEvents.tryEmit("Test Mode: $confirmMsg · $receiptCode.")
        }
    }

    fun startLiveTransfer(backendUrlRaw: String) {
        val state = _uiState.value
        if (state.isSubmitting) return
        val from = state.normalizedFromPhone
        val to = state.normalizedToPhone
        val split = state.split
        if (from == null || to == null || split == null) {
            _snackbarEvents.tryEmit("Enter valid sender/recipient numbers and an amount in KES.")
            return
        }
        val backendUrl = normalizeBackendUrl(backendUrlRaw)
        if (backendUrl == null) {
            val msg = describeBackendUrlProblem(backendUrlRaw)
                ?: "Payment server is not linked yet. Turn on Demo Mode to preview."
            _uiState.update { it.copy(errorMessage = msg) }
            _snackbarEvents.tryEmit(msg)
            return
        }

        activeFlowJob?.cancel()
        activeFlowJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    stage = TransferStage.IDLE,
                    activeTransfer = null,
                    errorMessage = null
                )
            }
            try {
                backendClient.initiateTransfer(
                    backendUrl = backendUrl,
                    fromPhone = from,
                    toPhone = to,
                    sendAmountKes = split.sendKes,
                    note = state.note
                ).onSuccess { record ->
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            stage = record.stage,
                            activeTransfer = record,
                            errorMessage = null
                        )
                    }
                    upsertLiveTransfer(record)
                    val charged = record.grossAmountKes.takeIf { it > 0 } ?: split.totalChargeKes
                    _snackbarEvents.tryEmit("M-Pesa STK Push sent to $from for KES $charged.")
                    if (record.stage.isInProgress) {
                        pollTransferUntilTerminal(backendUrl, record.checkoutRequestId)
                    }
                }.onFailure { error ->
                    val message = error.localizedMessage ?: "Failed to initiate transfer."
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            stage = TransferStage.FAILED,
                            errorMessage = message
                        )
                    }
                    _snackbarEvents.tryEmit(message)
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    private suspend fun pollTransferUntilTerminal(backendUrl: String, checkoutRequestId: String) {
        repeat(MAX_POLL_ATTEMPTS) { attempt ->
            delay(POLL_INTERVAL_MS)
            if (attempt == 1 && _uiState.value.stage == TransferStage.STK_PROMPT_SENT) {
                _uiState.update { it.copy(stage = TransferStage.VERIFYING_PAYMENT) }
            }
            val result = backendClient.fetchTransferStatus(backendUrl, checkoutRequestId)
            val updated = result.getOrNull() ?: return@repeat
            val displayStage = if (
                attempt >= 1 &&
                updated.stage == TransferStage.STK_PROMPT_SENT
            ) {
                TransferStage.VERIFYING_PAYMENT
            } else {
                updated.stage
            }
            _uiState.update { it.copy(stage = displayStage, activeTransfer = updated) }
            upsertLiveTransfer(updated)
            if (!updated.stage.isInProgress) {
                onTransferRecorded(updated)
                emitTerminalSnackbar(updated)
                return
            }
        }
    }

    fun refreshActiveTransferStatus(backendUrlRaw: String) {
        val active = _uiState.value.activeTransfer ?: return
        if (active.mode == TransferMode.SIMULATED || _uiState.value.isRefreshingStatus) return
        val backendUrl = normalizeBackendUrl(backendUrlRaw) ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingStatus = true, errorMessage = null) }
            val shouldQueryStk = active.stage == TransferStage.STK_PROMPT_SENT ||
                active.stage == TransferStage.VERIFYING_PAYMENT
            val statusResult = if (shouldQueryStk) {
                val queried = backendClient.queryStkPushStatus(backendUrl, active.checkoutRequestId)
                val record = queried.getOrNull()
                if (record != null) {
                    Result.success(record)
                } else {
                    backendClient.fetchTransferStatus(backendUrl, active.checkoutRequestId)
                }
            } else {
                backendClient.fetchTransferStatus(backendUrl, active.checkoutRequestId)
            }
            statusResult
                .onSuccess { updated ->
                    _uiState.update {
                        it.copy(
                            isRefreshingStatus = false,
                            stage = updated.stage,
                            activeTransfer = updated
                        )
                    }
                    upsertLiveTransfer(updated)
                    if (!updated.stage.isInProgress) {
                        emitTerminalSnackbar(updated)
                    } else {
                        _snackbarEvents.tryEmit("Still waiting for Safaricom callback confirmation.")
                    }
                }
                .onFailure { error ->
                    val msg = error.localizedMessage ?: "Failed to refresh transfer status."
                    _uiState.update { it.copy(isRefreshingStatus = false, errorMessage = msg) }
                    _snackbarEvents.tryEmit(msg)
                }
        }
    }

    fun loadLiveTransfers(backendUrlRaw: String) {
        val backendUrl = normalizeBackendUrl(backendUrlRaw)
        if (backendUrl == null) {
            _liveTransfers.value = emptyList()
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingHistory = true) }
            backendClient.fetchTransfers(backendUrl)
                .onSuccess { list ->
                    _liveTransfers.value = list
                    _uiState.update { it.copy(isRefreshingHistory = false) }
                }
                .onFailure {
                    _uiState.update { it.copy(isRefreshingHistory = false) }
                }
        }
    }

    fun deleteSimulatedTransfer(transferId: String) {
        viewModelScope.launch {
            repository.deleteSimulatedTransfer(transferId)
                .onSuccess { _snackbarEvents.tryEmit("Test receipt removed.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Delete failed.") }
        }
    }

    private fun upsertLiveTransfer(record: TransferRecord) {
        _liveTransfers.update { current ->
            listOf(record) + current.filterNot { it.checkoutRequestId == record.checkoutRequestId }
        }
    }

    private fun emitTerminalSnackbar(record: TransferRecord) {
        val msg = when (record.stage) {
            TransferStage.COMPLETED -> if (record.mpesaReceiptNumber.isNotBlank()) {
                "Transfer completed (${record.mpesaReceiptNumber})."
            } else {
                "Transfer completed and payouts confirmed."
            }
            TransferStage.FAILED -> record.resultDesc.ifBlank { "Transfer failed." }
            else -> return
        }
        _snackbarEvents.tryEmit(msg)
    }
}

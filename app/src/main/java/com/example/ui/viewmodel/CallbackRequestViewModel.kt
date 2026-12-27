package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.XmarketsRepository
import com.example.data.model.AppNotification
import com.example.data.model.AppPath
import com.example.data.model.CallbackRequestStatus
import com.example.data.model.CallbackUrlRequest
import com.example.data.model.TransferRecord
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val CALLBACK_ADMIN_EMAIL = "evansonmarechu@gmail.com"
private const val CALLBACK_STOP_TIMEOUT_MS = 5000L

data class CallbackRequestUiState(
    val isSubmitting: Boolean = false,
    val updatingRequestId: String? = null,
    val error: String? = null,
    val adminError: String? = null,
    val lastSubmittedId: String? = null
)

class CallbackRequestViewModel(
    private val repository: XmarketsRepository,
    private val currentUserId: String,
    private val isAdmin: Boolean
) : ViewModel() {

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    val myRequests: StateFlow<List<CallbackUrlRequest>> =
        repository.observeMyCallbackUrlRequests(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                _uiState.update {
                    it.copy(error = (firestoreError ?: error).localizedMessage ?: "Failed to load your requests.")
                }
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(CALLBACK_STOP_TIMEOUT_MS), emptyList())

    val allRequests: StateFlow<List<CallbackUrlRequest>> =
        if (isAdmin) {
            repository.observeAllCallbackUrlRequests()
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _uiState.update {
                        it.copy(
                            adminError = (firestoreError ?: error).localizedMessage
                                ?: "Failed to load callback URL inbox."
                        )
                    }
                    emit(emptyList())
                }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(CALLBACK_STOP_TIMEOUT_MS), emptyList())
        } else {
            flowOf(emptyList<CallbackUrlRequest>())
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(CALLBACK_STOP_TIMEOUT_MS), emptyList())
        }

    val notifications: StateFlow<List<AppNotification>> =
        repository.observeMyNotifications(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(CALLBACK_STOP_TIMEOUT_MS), emptyList())

    val unreadCount: StateFlow<Int> = notifications
        .map { list -> list.count { !it.read } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(CALLBACK_STOP_TIMEOUT_MS), 0)

    private val _uiState = MutableStateFlow(CallbackRequestUiState())
    val uiState: StateFlow<CallbackRequestUiState> = _uiState.asStateFlow()

    fun submitRequest(
        requesterEmail: String,
        requesterName: String,
        shortCode: String,
        note: String,
        appPath: AppPath,
        screenTimeMinutes: Int,
        transferReceipts: List<TransferRecord>
    ) {
        val transferCount = transferReceipts.size
        val totalVolumeKes = transferReceipts.sumOf { it.grossAmountKes.toLong() }
            .coerceIn(0L, 1_000_000_000L)
            .toInt()
        val summary = buildTransactionSummary(transferReceipts)

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmitting = true, error = null) }
            val result = repository.submitCallbackUrlRequest(
                requesterEmail = requesterEmail,
                requesterName = requesterName,
                shortCode = shortCode,
                note = note,
                appPath = appPath,
                pinVerifiedLocally = true,
                screenTimeMinutes = screenTimeMinutes,
                transferCount = transferCount,
                totalVolumeKes = totalVolumeKes,
                transactionSummary = summary
            )
            result.onSuccess { created ->
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        error = null,
                        lastSubmittedId = created.id
                    )
                }
                _snackbarEvents.tryEmit(
                    "Request sent to $CALLBACK_ADMIN_EMAIL. Reply will appear in your Notifications inbox."
                )
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        error = err.localizedMessage ?: "Could not save callback URL request."
                    )
                }
            }
        }
    }

    fun approveRequest(
        request: CallbackUrlRequest,
        callbackUrl: String,
        adminReplyNote: String = ""
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(updatingRequestId = request.id, adminError = null) }
            repository.resolveCallbackUrlRequest(
                requestId = request.id,
                targetUserId = request.userId,
                targetEmail = request.requesterEmail,
                status = CallbackRequestStatus.APPROVED,
                assignedCallbackUrl = callbackUrl,
                adminReplyNote = adminReplyNote
            ).onSuccess {
                _uiState.update { it.copy(updatingRequestId = null, adminError = null) }
                _snackbarEvents.tryEmit("Approved & delivered to user's in-app Notifications inbox.")
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        updatingRequestId = null,
                        adminError = err.localizedMessage ?: "Could not approve request."
                    )
                }
            }
        }
    }

    fun rejectRequest(
        request: CallbackUrlRequest,
        adminReplyNote: String = ""
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(updatingRequestId = request.id, adminError = null) }
            repository.resolveCallbackUrlRequest(
                requestId = request.id,
                targetUserId = request.userId,
                targetEmail = request.requesterEmail,
                status = CallbackRequestStatus.REJECTED,
                assignedCallbackUrl = "",
                adminReplyNote = adminReplyNote
            ).onSuccess {
                _uiState.update { it.copy(updatingRequestId = null, adminError = null) }
                _snackbarEvents.tryEmit("Reply sent to user's in-app Notifications inbox.")
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        updatingRequestId = null,
                        adminError = err.localizedMessage ?: "Could not update request."
                    )
                }
            }
        }
    }

    fun deleteRequest(requestId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(updatingRequestId = requestId, error = null, adminError = null) }
            repository.deleteCallbackUrlRequest(requestId)
                .onSuccess {
                    _uiState.update { it.copy(updatingRequestId = null) }
                    _snackbarEvents.tryEmit("Callback request removed.")
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            updatingRequestId = null,
                            error = err.localizedMessage ?: "Could not remove request."
                        )
                    }
                }
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch {
            repository.markNotificationRead(notificationId, true)
        }
    }

    fun markAllNotificationsRead() {
        val unread = notifications.value.filter { !it.read }
        if (unread.isEmpty()) return
        viewModelScope.launch {
            unread.forEach { repository.markNotificationRead(it.id, true) }
        }
    }

    fun deleteNotification(notificationId: String) {
        viewModelScope.launch {
            repository.deleteNotification(notificationId)
                .onFailure { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Could not delete notification.")
                }
        }
    }

    private fun buildTransactionSummary(receipts: List<TransferRecord>): String {
        if (receipts.isEmpty()) return "No transfers recorded yet."
        return receipts
            .take(10)
            .joinToString("\n") { rec ->
                val ref = rec.mpesaReceiptNumber.ifBlank { rec.checkoutRequestId.take(10) }
                "• ${rec.mode.name} · KES ${rec.grossAmountKes} (fee KES ${rec.feeAmountKes}) · ${rec.stage.wireName} · $ref"
            }
            .take(4_000)
    }
}

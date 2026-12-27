package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.XmarketsSuiteRepository
import com.example.data.model.BillSplitRecord
import com.example.data.model.PaymentReminder
import com.example.data.model.QuickPayFavorite
import com.example.data.model.ReminderCadence
import com.example.data.model.SplitParticipant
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
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val SUITE_VM_TAG = "SuiteVM"

class SuiteViewModel(
    private val repository: XmarketsSuiteRepository,
    currentUserId: String
) : ViewModel() {

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _syncErrorMessage = MutableStateFlow<String?>(null)
    val syncErrorMessage: StateFlow<String?> = _syncErrorMessage.asStateFlow()

    val favorites: StateFlow<List<QuickPayFavorite>> =
        repository.observeFavorites(currentUserId)
            .onEach { if (_syncErrorMessage.value?.startsWith("favorites:") == true) _syncErrorMessage.value = null }
            .catch { error -> logFlowError("favorites", error) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val billSplits: StateFlow<List<BillSplitRecord>> =
        repository.observeBillSplits(currentUserId)
            .onEach { if (_syncErrorMessage.value?.startsWith("bill_splits:") == true) _syncErrorMessage.value = null }
            .catch { error -> logFlowError("bill_splits", error) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    val reminders: StateFlow<List<PaymentReminder>> =
        repository.observeReminders(currentUserId)
            .onEach { if (_syncErrorMessage.value?.startsWith("reminders:") == true) _syncErrorMessage.value = null }
            .catch { error -> logFlowError("reminders", error) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    private fun logFlowError(tag: String, error: Throwable) {
        val fsError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (fsError == null && error is CancellationException) throw error
        val cause = fsError ?: error
        Log.w(SUITE_VM_TAG, "Error observing $tag", cause)
        val detail = when (fsError?.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "Cloud sync denied for $tag. Sign out and sign in with Google again."
            FirebaseFirestoreException.Code.UNAVAILABLE ->
                "Offline — showing cached data until connection returns."
            else -> cause.localizedMessage ?: "Could not sync $tag from cloud."
        }
        val stamped = "$tag: $detail"
        if (_syncErrorMessage.value != stamped) {
            _syncErrorMessage.value = stamped
            _snackbarEvents.tryEmit(detail)
        }
    }

    fun saveFavorite(label: String, phone: String, defaultAmountKes: Int, note: String) {
        viewModelScope.launch {
            repository.saveFavorite(label, phone, defaultAmountKes, note)
                .onSuccess { _snackbarEvents.tryEmit("Saved \"$label\" to Quick-Pay favorites.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save favorite.") }
        }
    }

    fun deleteFavorite(favoriteId: String) {
        viewModelScope.launch {
            repository.deleteFavorite(favoriteId)
                .onSuccess { _snackbarEvents.tryEmit("Favorite removed.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not delete favorite.") }
        }
    }

    fun createBillSplit(
        title: String,
        totalAmountKes: Int,
        note: String,
        participants: List<SplitParticipant>
    ) {
        viewModelScope.launch {
            repository.createBillSplit(title, totalAmountKes, note, participants)
                .onSuccess { _snackbarEvents.tryEmit("Bill split \"$title\" created.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not create bill split.") }
        }
    }

    fun toggleParticipantPaid(split: BillSplitRecord, index: Int) {
        viewModelScope.launch {
            repository.toggleParticipantPaid(split, index)
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not update split.") }
        }
    }

    fun deleteBillSplit(splitId: String) {
        viewModelScope.launch {
            repository.deleteBillSplit(splitId)
                .onSuccess { _snackbarEvents.tryEmit("Bill split deleted.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not delete split.") }
        }
    }

    fun createReminder(
        title: String,
        toPhone: String,
        amountKes: Int,
        note: String,
        cadence: ReminderCadence,
        nextDueMillis: Long
    ) {
        viewModelScope.launch {
            repository.createReminder(title, toPhone, amountKes, note, cadence, nextDueMillis)
                .onSuccess { _snackbarEvents.tryEmit("Reminder \"$title\" saved.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not save reminder.") }
        }
    }

    fun toggleReminderActive(reminder: PaymentReminder) {
        viewModelScope.launch {
            repository.toggleReminderActive(reminder)
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not update reminder.") }
        }
    }

    fun markReminderPaidAndAdvance(reminder: PaymentReminder) {
        viewModelScope.launch {
            repository.markReminderPaidAndAdvance(reminder)
                .onSuccess {
                    val msg = if (reminder.resolvedCadence == ReminderCadence.ONCE) {
                        "\"${reminder.title}\" marked completed."
                    } else {
                        "\"${reminder.title}\" marked paid & scheduled for next cycle."
                    }
                    _snackbarEvents.tryEmit(msg)
                }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not update reminder.") }
        }
    }

    fun deleteReminder(reminderId: String) {
        viewModelScope.launch {
            repository.deleteReminder(reminderId)
                .onSuccess { _snackbarEvents.tryEmit("Reminder deleted.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not delete reminder.") }
        }
    }
}

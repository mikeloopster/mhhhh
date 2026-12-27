package com.example.data

import com.example.data.model.BillSplitRecord
import com.example.data.model.PaymentReminder
import com.example.data.model.QuickPayFavorite
import com.example.data.model.ReminderCadence
import com.example.data.model.SplitParticipant
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Calendar

class XmarketsSuiteRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Sign in with Google to sync your saved items.")
    }

    private inline fun <T> safeCollectionFlow(
        userId: String,
        path: String,
        crossinline queryProvider: (String) -> Query,
        crossinline mapper: (List<DocumentSnapshot>) -> T
    ): Flow<T> = flow {
        require(userId.isNotBlank()) { "Authenticated userId cannot be blank." }
        emitAll(
            queryProvider(userId)
                .snapshots()
                .map { snapshot -> mapper(snapshot.documents) }
                .catch { error ->
                    val fsError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsError == null && error is CancellationException) throw error
                    val toLog = fsError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- Quick-Pay Favorites ---

    fun observeFavorites(userId: String): Flow<List<QuickPayFavorite>> =
        safeCollectionFlow(
            userId = userId,
            path = "users/$userId/favorites",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("favorites")
                    .limit(40)
            },
            mapper = { docs ->
                docs.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(
                            QuickPayFavorite::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }.getOrNull()
                }.sortedByDescending { it.updatedAt?.toDate()?.time ?: it.createdAt?.toDate()?.time ?: 0L }
            }
        )

    suspend fun saveFavorite(
        label: String,
        phone: String,
        defaultAmountKes: Int,
        note: String
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/favorites"
        return try {
            val uid = requireUserId()
            val safeLabel = label.trim().take(40)
            require(safeLabel.isNotEmpty()) { "Enter a short name for this favorite." }
            require(phone.matches(Regex("^254[17][0-9]{8}$"))) { "Enter a valid Kenyan M-Pesa number." }
            val safeAmount = defaultAmountKes.coerceIn(0, 238_095)
            val safeNote = note.replace(Regex("[^\\x20-\\x7E]"), "").trim().take(64)

            val docRef = db.collection("users").document(uid).collection("favorites").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "label" to safeLabel,
                    "phone" to phone,
                    "defaultAmountKes" to safeAmount,
                    "note" to safeNote,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteFavorite(favoriteId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/favorites/$favoriteId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("favorites").document(favoriteId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Bill Splits ---

    fun observeBillSplits(userId: String): Flow<List<BillSplitRecord>> =
        safeCollectionFlow(
            userId = userId,
            path = "users/$userId/bill_splits",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("bill_splits")
                    .limit(50)
            },
            mapper = { docs ->
                docs.mapNotNull { doc -> mapBillSplitSnapshot(doc) }
                    .sortedByDescending { it.createdAt?.toDate()?.time ?: it.updatedAt?.toDate()?.time ?: 0L }
            }
        )

    private fun mapBillSplitSnapshot(doc: DocumentSnapshot): BillSplitRecord? {
        runCatching {
            doc.toObject(
                BillSplitRecord::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        }.getOrNull()?.let { if (it.title.isNotBlank() || it.participants.isNotEmpty()) return it }

        return runCatching {
            val rawPeople = doc.get("participants") as? List<*> ?: emptyList<Any>()
            val parsedPeople = rawPeople.mapNotNull { item ->
                val map = item as? Map<*, *> ?: return@mapNotNull null
                val amount = when (val rawAmt = map["amountKes"]) {
                    is Number -> rawAmt.toInt()
                    is String -> rawAmt.toIntOrNull() ?: 0
                    else -> 0
                }
                SplitParticipant(
                    name = (map["name"] as? String).orEmpty(),
                    phone = (map["phone"] as? String).orEmpty(),
                    amountKes = amount.coerceAtLeast(0),
                    paid = (map["paid"] as? Boolean) == true
                )
            }
            val total = when (val rawTotal = doc.get("totalAmountKes")) {
                is Number -> rawTotal.toInt()
                is String -> rawTotal.toIntOrNull() ?: parsedPeople.sumOf { it.amountKes }
                else -> parsedPeople.sumOf { it.amountKes }
            }
            BillSplitRecord(
                id = doc.id,
                userId = doc.getString("userId").orEmpty(),
                title = doc.getString("title").orEmpty(),
                totalAmountKes = total,
                note = doc.getString("note").orEmpty(),
                participants = parsedPeople,
                createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            )
        }.getOrNull()
    }

    suspend fun createBillSplit(
        title: String,
        totalAmountKes: Int,
        note: String,
        participants: List<SplitParticipant>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bill_splits"
        return try {
            val uid = requireUserId()
            val safeTitle = title.trim().take(80)
            require(safeTitle.isNotEmpty()) { "Enter a bill title." }
            require(totalAmountKes in 1..238_095) { "Total amount must be between KES 1 and KES 238,095." }
            require(participants.isNotEmpty() && participants.size <= 20) { "Add between 1 and 20 people." }
            val safeNote = note.replace(Regex("[^\\x20-\\x7E]"), "").trim().take(64)
            val safeParticipants = participants.map { p ->
                mapOf(
                    "name" to p.name.trim().take(40).ifBlank { p.phone },
                    "phone" to p.phone.trim().take(20),
                    "amountKes" to p.amountKes.coerceIn(1, 238_095),
                    "paid" to p.paid
                )
            }
            val docRef = db.collection("users").document(uid).collection("bill_splits").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "title" to safeTitle,
                    "totalAmountKes" to totalAmountKes,
                    "note" to safeNote,
                    "participants" to safeParticipants,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleParticipantPaid(split: BillSplitRecord, index: Int): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bill_splits/${split.id}"
        return try {
            val uid = requireUserId()
            if (index !in split.participants.indices) return Result.success(Unit)
            val updatedList = split.participants.mapIndexed { i, p ->
                val paidVal = if (i == index) !p.paid else p.paid
                mapOf(
                    "name" to p.name.trim().take(40),
                    "phone" to p.phone.trim().take(20),
                    "amountKes" to p.amountKes.coerceIn(1, 238_095),
                    "paid" to paidVal
                )
            }
            val docRef = db.collection("users").document(uid)
                .collection("bill_splits").document(split.id)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "participants" to updatedList,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteBillSplit(splitId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bill_splits/$splitId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("bill_splits").document(splitId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // --- Scheduled Payment Reminders ---

    fun observeReminders(userId: String): Flow<List<PaymentReminder>> =
        safeCollectionFlow(
            userId = userId,
            path = "users/$userId/reminders",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("reminders")
                    .limit(50)
            },
            mapper = { docs ->
                docs.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(
                            PaymentReminder::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }.getOrNull()
                }.sortedBy { it.nextDueMillis }
            }
        )

    suspend fun createReminder(
        title: String,
        toPhone: String,
        amountKes: Int,
        note: String,
        cadence: ReminderCadence,
        nextDueMillis: Long
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders"
        return try {
            val uid = requireUserId()
            val safeTitle = title.trim().take(60)
            require(safeTitle.isNotEmpty()) { "Enter a reminder title." }
            require(toPhone.matches(Regex("^254[17][0-9]{8}$"))) { "Enter a valid recipient M-Pesa number." }
            require(amountKes in 1..238_095) { "Amount must be between KES 1 and KES 238,095." }
            val safeNote = note.replace(Regex("[^\\x20-\\x7E]"), "").trim().take(64)

            val docRef = db.collection("users").document(uid).collection("reminders").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "title" to safeTitle,
                    "toPhone" to toPhone,
                    "amountKes" to amountKes,
                    "note" to safeNote,
                    "cadence" to cadence.wireName,
                    "nextDueMillis" to nextDueMillis.coerceAtLeast(0L),
                    "active" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleReminderActive(reminder: PaymentReminder): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders/${reminder.id}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("reminders").document(reminder.id)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "active" to !reminder.active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markReminderPaidAndAdvance(reminder: PaymentReminder): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders/${reminder.id}"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("reminders").document(reminder.id)
            docPath = docRef.path
            val baseMillis = maxOf(reminder.nextDueMillis, System.currentTimeMillis())
            val cal = Calendar.getInstance().apply { timeInMillis = baseMillis }
            when (reminder.resolvedCadence) {
                ReminderCadence.WEEKLY -> cal.add(Calendar.DAY_OF_YEAR, 7)
                ReminderCadence.MONTHLY -> cal.add(Calendar.MONTH, 1)
                ReminderCadence.ONCE -> Unit
            }
            val nextActive = reminder.resolvedCadence != ReminderCadence.ONCE
            docRef.update(
                mapOf(
                    "nextDueMillis" to if (nextActive) cal.timeInMillis else reminder.nextDueMillis,
                    "active" to nextActive,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteReminder(reminderId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/reminders/$reminderId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("reminders").document(reminderId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}

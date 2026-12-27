package com.example.data

import android.content.Context
import com.example.R
import com.example.data.model.AdminConsoleAuth
import com.example.data.model.ApiRunRecord
import com.example.data.model.AppNotification
import com.example.data.model.AppPath
import com.example.data.model.CallbackRequestStatus
import com.example.data.model.CallbackUrlRequest
import com.example.data.model.ConversionRecord
import com.example.data.model.DarajaProfile
import com.example.data.model.FEE_RECIPIENT_LABEL
import com.example.data.model.MarketNote
import com.example.data.model.SimulatedTransferDoc
import com.example.data.model.TransactionLedgerEntry
import com.example.data.model.TransferRecord
import com.example.data.model.UserAccountSummary
import com.example.data.model.UserSecuritySettings
import com.example.data.model.VendorPublicConfig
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

class XmarketsRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private inline fun <T> safeUserCollectionFlow(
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
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeConversions(userId: String): Flow<List<ConversionRecord>> =
        safeUserCollectionFlow(
            userId = userId,
            path = "users/$userId/conversions",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("conversions")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(30)
            },
            mapper = { docs ->
                docs.mapNotNull { doc ->
                    doc.toObject(
                        ConversionRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
        )

    suspend fun addConversion(
        usdAmount: Double,
        feePercent: Double,
        feeUsd: Double,
        netUsd: Double,
        rateKes: Double,
        kesAmount: Double,
        sourceLabel: String
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversions"
        return try {
            val uid = requireUserId()
            require(usdAmount in 0.10..10_000_000.0) { "Minimum conversion is $0.10 USD." }
            require(rateKes > 0.0 && rateKes <= 10_000.0) { "USD/KES rate must be between 0 and 10,000." }
            val safeLabel = sourceLabel.trim().take(100).ifBlank { "Atherax Pay" }

            val docRef = db.collection("users").document(uid).collection("conversions").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "usdAmount" to usdAmount,
                "feePercent" to feePercent,
                "feeUsd" to feeUsd,
                "netUsd" to netUsd,
                "rateKes" to rateKes,
                "kesAmount" to kesAmount,
                "sourceLabel" to safeLabel,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteConversion(conversionId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/conversions/$conversionId"
        return try {
            val uid = requireUserId()
            require(conversionId.isNotBlank()) { "Conversion ID cannot be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("conversions").document(conversionId)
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

    fun observeApiRuns(userId: String): Flow<List<ApiRunRecord>> =
        safeUserCollectionFlow(
            userId = userId,
            path = "users/$userId/api_runs",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("api_runs")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(30)
            },
            mapper = { docs ->
                docs.mapNotNull { doc ->
                    doc.toObject(
                        ApiRunRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
        )

    suspend fun addApiRun(
        endpointName: String,
        category: String,
        httpMethod: String,
        url: String,
        requestPayload: String,
        responsePayload: String,
        statusCode: Int,
        latencyMs: Int
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/api_runs"
        return try {
            val uid = requireUserId()
            val safeMethod = if (httpMethod.uppercase() == "GET") "GET" else "POST"
            val docRef = db.collection("users").document(uid).collection("api_runs").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "endpointName" to endpointName.trim().take(120).ifBlank { "Safaricom Endpoint" },
                "category" to category.trim().take(60).ifBlank { "M-Pesa Core" },
                "httpMethod" to safeMethod,
                "url" to url.trim().take(300).ifBlank { DarajaEnvironment.PRODUCTION.baseUrl },
                "requestPayload" to requestPayload.take(8000),
                "responsePayload" to responsePayload.take(16000),
                "statusCode" to statusCode.coerceIn(0, 999),
                "latencyMs" to latencyMs.coerceIn(0, 600_000),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteApiRun(runId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/api_runs/$runId"
        return try {
            val uid = requireUserId()
            require(runId.isNotBlank()) { "Run ID cannot be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("api_runs").document(runId)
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

    fun observeMarketNotes(userId: String): Flow<List<MarketNote>> =
        safeUserCollectionFlow(
            userId = userId,
            path = "users/$userId/market_notes",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("market_notes")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(20)
            },
            mapper = { docs ->
                docs.mapNotNull { doc ->
                    doc.toObject(
                        MarketNote::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
        )

    suspend fun addMarketNote(
        query: String,
        summary: String,
        sources: List<String>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/market_notes"
        return try {
            val uid = requireUserId()
            val safeQuery = query.trim().take(300)
            val safeSummary = summary.trim().take(16000)
            require(safeQuery.isNotBlank() && safeSummary.isNotBlank()) {
                "Query and summary cannot be empty."
            }
            val safeSources = sources.map { it.trim().take(300) }.filter { it.isNotEmpty() }.take(15)
            val docRef = db.collection("users").document(uid).collection("market_notes").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "query" to safeQuery,
                "summary" to safeSummary,
                "sources" to safeSources,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMarketNote(noteId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/market_notes/$noteId"
        return try {
            val uid = requireUserId()
            require(noteId.isNotBlank()) { "Note ID cannot be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("market_notes").document(noteId)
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

    fun observeDarajaProfile(userId: String): Flow<DarajaProfile> = flow {
        require(userId.isNotBlank()) { "Authenticated userId cannot be blank." }
        val path = "users/$userId/daraja_profiles/default"
        emitAll(
            db.collection("users").document(userId)
                .collection("daraja_profiles").document("default")
                .snapshots()
                .map { doc ->
                    if (doc.exists()) {
                        doc.toObject(
                            DarajaProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: DarajaProfile(userId = userId)
                    } else {
                        DarajaProfile(userId = userId)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveDarajaProfile(
        shortCode: String,
        testMsisdn: String,
        callbackUrl: String,
        vpnGroup: String,
        defaultRateKes: Double,
        backendUrl: String = ""
    ): Result<Unit> {
        val safeBackendUrl = DEFAULT_BACKEND_BASE_URL
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/daraja_profiles/default"
        return try {
            val uid = requireUserId()
            val safeShortCode = shortCode.trim().take(20).ifBlank { DEFAULT_PRODUCTION_SHORTCODE }
            val safeMsisdn = testMsisdn.trim().take(20).ifBlank { "254708374149" }
            val safeCallback = DEFAULT_CALLBACK_URL
            val safeVpn = vpnGroup.trim().take(80)
            val safeRate = defaultRateKes.coerceIn(1.0, 10_000.0)

            val docRef = db.collection("users").document(uid)
                .collection("daraja_profiles").document("default")
            docPath = docRef.path
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "shortCode" to safeShortCode,
                        "testMsisdn" to safeMsisdn,
                        "callbackUrl" to safeCallback,
                        "vpnGroup" to safeVpn,
                        "defaultRateKes" to safeRate,
                        "backendUrl" to safeBackendUrl,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "shortCode" to safeShortCode,
                        "testMsisdn" to safeMsisdn,
                        "callbackUrl" to safeCallback,
                        "vpnGroup" to safeVpn,
                        "defaultRateKes" to safeRate,
                        "backendUrl" to safeBackendUrl,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeSimulatedTransfers(userId: String): Flow<List<TransferRecord>> =
        safeUserCollectionFlow(
            userId = userId,
            path = "users/$userId/transfers",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("transfers")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(30)
            },
            mapper = { docs ->
                docs.mapNotNull { doc ->
                    doc.toObject(
                        SimulatedTransferDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )?.toTransferRecord()
                }
            }
        )

    suspend fun addSimulatedTransfer(record: TransferRecord): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/transfers"
        return try {
            val uid = requireUserId()
            val safeStatus = if (record.stage.wireName == "COMPLETED") "COMPLETED" else "FAILED"
            val feeLegStatus = when {
                record.feeAmountKes <= 0 && safeStatus == "COMPLETED" -> "SKIPPED"
                safeStatus == "COMPLETED" -> "COMPLETED"
                else -> "FAILED"
            }
            val recipientLegStatus = if (safeStatus == "COMPLETED") "COMPLETED" else "FAILED"
            require(record.feeAmountKes + record.netAmountKes == record.grossAmountKes) {
                "Transfer split totals must match gross amount."
            }

            val docRef = db.collection("users").document(uid).collection("transfers").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "mode" to "SIMULATED",
                "checkoutRequestId" to record.checkoutRequestId.take(120),
                "fromPhone" to record.fromPhone,
                "toPhone" to record.toPhone,
                "feeRecipient" to FEE_RECIPIENT_LABEL,
                "grossAmountKes" to record.grossAmountKes,
                "feeAmountKes" to record.feeAmountKes,
                "netAmountKes" to record.netAmountKes,
                "status" to safeStatus,
                "mpesaReceiptNumber" to record.mpesaReceiptNumber.take(40),
                "resultDesc" to record.resultDesc.take(240),
                "note" to record.note.replace(Regex("[^\\x20-\\x7E]"), "").trim().take(64),
                "feePayoutStatus" to feeLegStatus,
                "recipientPayoutStatus" to recipientLegStatus,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSimulatedTransfer(transferId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/transfers/$transferId"
        return try {
            val uid = requireUserId()
            require(transferId.isNotBlank()) { "Transfer ID cannot be blank." }
            val docRef = db.collection("users").document(uid)
                .collection("transfers").document(transferId)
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

    // --- User Security Settings (PIN hash + Setup Path) ---

    suspend fun getSecuritySettings(userId: String): Result<UserSecuritySettings?> {
        require(userId.isNotBlank()) { "Authenticated userId cannot be blank." }
        val docPath = "users/$userId/security/settings"
        return try {
            val snap = db.collection("users").document(userId)
                .collection("security").document("settings")
                .get()
                .await()
            val settings = if (snap.exists()) {
                snap.toObject(
                    UserSecuritySettings::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
            Result.success(settings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun savePinSettings(
        pinHash: String,
        pinSalt: String,
        pinIterations: Int,
        initialPath: AppPath = AppPath.UNSET
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/security/settings"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("security").document("settings")
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "pinHash" to pinHash,
                        "pinSalt" to pinSalt,
                        "pinIterations" to pinIterations,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "pinHash" to pinHash,
                        "pinSalt" to pinSalt,
                        "pinIterations" to pinIterations,
                        "appPath" to initialPath.wireName,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateAppPath(appPath: AppPath): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/security/settings"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("security").document("settings")
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "appPath" to appPath.wireName,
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

    // --- Shared Non-Secret Vendor Public Config (Admin-writable only) ---

    fun observeVendorPublicConfig(): Flow<VendorPublicConfig> = flow {
        val path = "app_config/vendor_public"
        emitAll(
            db.collection("app_config").document("vendor_public")
                .snapshots()
                .map { doc ->
                    val parsed = if (doc.exists()) {
                        doc.toObject(
                            VendorPublicConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: VendorPublicConfig()
                    } else {
                        VendorPublicConfig()
                    }
                    parsed.copy(
                        vendorBackendUrl = DEFAULT_BACKEND_BASE_URL,
                        defaultCallbackUrl = DEFAULT_CALLBACK_URL
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    emit(
                        VendorPublicConfig(
                            vendorBackendUrl = DEFAULT_BACKEND_BASE_URL,
                            defaultCallbackUrl = DEFAULT_CALLBACK_URL
                        )
                    )
                }
        )
    }

    suspend fun saveVendorPublicBackendUrl(backendUrl: String): Result<Unit> =
        saveGlobalDefaultCallbackConfig(backendUrl)

    suspend fun saveGlobalDefaultCallbackConfig(inputUrl: String): Result<Unit> {
        val docPath = "app_config/vendor_public"
        return try {
            requireUserId()
            db.collection("app_config").document("vendor_public")
                .set(
                    mapOf(
                        "vendorBackendUrl" to DEFAULT_BACKEND_BASE_URL,
                        "defaultCallbackUrl" to DEFAULT_CALLBACK_URL,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- Callback URL Requests (Admin Inbox: evansonmarechu@gmail.com) ---

    fun observeMyCallbackUrlRequests(userId: String): Flow<List<CallbackUrlRequest>> = flow {
        require(userId.isNotBlank()) { "Authenticated userId cannot be blank." }
        val path = "callback_url_requests"
        emitAll(
            db.collection("callback_url_requests")
                .whereEqualTo("userId", userId)
                .limit(25)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            CallbackUrlRequest::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllCallbackUrlRequests(): Flow<List<CallbackUrlRequest>> = flow {
        val path = "callback_url_requests"
        emitAll(
            db.collection("callback_url_requests")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(40)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            CallbackUrlRequest::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun submitCallbackUrlRequest(
        requesterEmail: String,
        requesterName: String,
        shortCode: String,
        note: String,
        appPath: AppPath,
        pinVerifiedLocally: Boolean = true,
        screenTimeMinutes: Int = 0,
        transferCount: Int = 0,
        totalVolumeKes: Int = 0,
        transactionSummary: String = ""
    ): Result<CallbackUrlRequest> {
        var docPath = "callback_url_requests"
        return try {
            val uid = requireUserId()
            val authEmail = auth.currentUser?.email?.trim().orEmpty()
            val safeEmail = if (authEmail.isNotBlank()) authEmail.take(160) else requesterEmail.trim().take(160)
            val safeName = requesterName.trim().take(120)
            val safeShortCode = shortCode.trim().take(20)
            val safeNote = note.trim().take(300)
            val safePath = if (appPath == AppPath.VENDOR) AppPath.VENDOR else AppPath.DEVELOPER
            val safeScreenMinutes = screenTimeMinutes.coerceIn(0, 10_000_000)
            val safeTransferCount = transferCount.coerceIn(0, 1_000_000)
            val safeVolume = totalVolumeKes.coerceIn(0, 1_000_000_000)
            val safeSummary = transactionSummary.trim().take(4_000)

            val docRef = db.collection("callback_url_requests").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "requesterEmail" to safeEmail,
                "requesterName" to safeName,
                "shortCode" to safeShortCode,
                "note" to safeNote,
                "appPath" to safePath.wireName,
                "pinVerifiedLocally" to pinVerifiedLocally,
                "screenTimeMinutes" to safeScreenMinutes,
                "transferCount" to safeTransferCount,
                "totalVolumeKes" to safeVolume,
                "transactionSummary" to safeSummary,
                "adminReplyNote" to "",
                "status" to CallbackRequestStatus.PENDING.wireName,
                "assignedCallbackUrl" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(
                CallbackUrlRequest(
                    id = docRef.id,
                    userId = uid,
                    requesterEmail = safeEmail,
                    requesterName = safeName,
                    shortCode = safeShortCode,
                    note = safeNote,
                    appPath = safePath.wireName,
                    pinVerifiedLocally = pinVerifiedLocally,
                    screenTimeMinutes = safeScreenMinutes,
                    transferCount = safeTransferCount,
                    totalVolumeKes = safeVolume,
                    transactionSummary = safeSummary,
                    status = CallbackRequestStatus.PENDING.wireName,
                    assignedCallbackUrl = ""
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun resolveCallbackUrlRequest(
        requestId: String,
        targetUserId: String,
        targetEmail: String,
        status: CallbackRequestStatus,
        assignedCallbackUrl: String,
        adminReplyNote: String = ""
    ): Result<Unit> {
        val trimmedUrl = assignedCallbackUrl.trim()
        val safeUrl = if (status == CallbackRequestStatus.APPROVED) {
            normalizeBackendUrl(trimmedUrl)
                ?: return Result.failure(
                    IllegalArgumentException("Enter a valid public https:// callback URL without query parameters.")
                )
        } else {
            if (trimmedUrl.isEmpty()) {
                ""
            } else {
                normalizeBackendUrl(trimmedUrl)
                    ?: return Result.failure(
                        IllegalArgumentException("Callback URL must be a public https:// address or blank.")
                    )
            }
        }
        val safeReply = adminReplyNote.trim().take(600)
        var docPath = "callback_url_requests/$requestId"
        return try {
            requireUserId()
            require(requestId.isNotBlank()) { "Request ID cannot be blank." }
            require(targetUserId.isNotBlank()) { "Requester userId cannot be blank." }
            val reqRef = db.collection("callback_url_requests").document(requestId)
            val notifRef = db.collection("users").document(targetUserId)
                .collection("notifications").document()
            val isApproved = status == CallbackRequestStatus.APPROVED
            val title = if (isApproved) {
                "Callback URL Approved"
            } else {
                "Callback URL Request Update"
            }
            val body = buildString {
                if (isApproved) {
                    append("Your XMARKETS callback URL request has been approved and is ready to use.")
                } else {
                    append("Your XMARKETS callback URL request was not approved at this time.")
                }
                if (safeReply.isNotBlank()) {
                    append("\n\nAdmin note: ")
                    append(safeReply)
                }
            }.take(2000)

            val batch = db.batch()
            batch.update(
                reqRef,
                mapOf(
                    "status" to status.wireName,
                    "assignedCallbackUrl" to safeUrl,
                    "adminReplyNote" to safeReply,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                notifRef,
                mapOf(
                    "userId" to targetUserId,
                    "recipientEmail" to targetEmail.trim().take(160),
                    "title" to title,
                    "body" to body,
                    "type" to if (isApproved) "CALLBACK_APPROVED" else "CALLBACK_REJECTED",
                    "callbackUrl" to safeUrl,
                    "requestId" to requestId.take(128),
                    "read" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            docPath = reqRef.path
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCallbackUrlRequest(requestId: String): Result<Unit> {
        var docPath = "callback_url_requests/$requestId"
        return try {
            requireUserId()
            require(requestId.isNotBlank()) { "Request ID cannot be blank." }
            val docRef = db.collection("callback_url_requests").document(requestId)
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

    // --- In-App Notifications Inbox (connected to user's sign-up Gmail) ---

    fun observeMyNotifications(userId: String): Flow<List<AppNotification>> =
        safeUserCollectionFlow(
            userId = userId,
            path = "users/$userId/notifications",
            queryProvider = { uid ->
                db.collection("users").document(uid)
                    .collection("notifications")
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(50)
            },
            mapper = { docs ->
                docs.mapNotNull { doc ->
                    doc.toObject(
                        AppNotification::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
        )

    suspend fun markNotificationRead(notificationId: String, read: Boolean = true): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notifications/$notificationId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("notifications").document(notificationId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "read" to read,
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

    suspend fun deleteNotification(notificationId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/notifications/$notificationId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("notifications").document(notificationId)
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

    // --- User Account Directory & Global Transaction Ledger (Admin Console) ---

    suspend fun upsertMyAccountSummary(
        email: String,
        displayName: String,
        appPath: AppPath,
        totalTransfers: Int,
        totalVolumeKes: Int,
        screenTimeMinutes: Int
    ): Result<Unit> {
        var docPath = "user_accounts/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val authEmail = auth.currentUser?.email?.trim().orEmpty()
            val safeEmail = if (authEmail.isNotBlank()) authEmail.take(160) else email.trim().take(160)
            val docRef = db.collection("user_accounts").document(uid)
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "email" to safeEmail,
                    "displayName" to displayName.trim().take(120),
                    "appPath" to appPath.wireName,
                    "totalTransfers" to totalTransfers.coerceIn(0, 1_000_000),
                    "totalVolumeKes" to totalVolumeKes.coerceIn(0, 1_000_000_000),
                    "screenTimeMinutes" to screenTimeMinutes.coerceIn(0, 10_000_000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordTransactionLedgerEntry(
        accountEmail: String,
        accountName: String,
        appPath: AppPath,
        entryType: String,
        mode: String,
        fromPhone: String,
        toPhone: String,
        grossAmountKes: Int,
        feeAmountKes: Int,
        netAmountKes: Int,
        status: String,
        reference: String
    ): Result<Unit> {
        var docPath = "transaction_ledger"
        return try {
            val uid = requireUserId()
            val authEmail = auth.currentUser?.email?.trim().orEmpty()
            val safeEmail = if (authEmail.isNotBlank()) authEmail.take(160) else accountEmail.trim().take(160)
            val safeType = if (entryType.uppercase() == "CONVERSION") "CONVERSION" else "TRANSFER"
            val safeMode = when (mode.uppercase()) {
                "LIVE" -> "LIVE"
                "SANDBOX" -> "SANDBOX"
                else -> "SIMULATED"
            }
            val docRef = db.collection("transaction_ledger").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "accountEmail" to safeEmail,
                    "accountName" to accountName.trim().take(120),
                    "appPath" to appPath.wireName,
                    "entryType" to safeType,
                    "mode" to safeMode,
                    "fromPhone" to fromPhone.trim().take(24),
                    "toPhone" to toPhone.trim().take(24),
                    "grossAmountKes" to grossAmountKes.coerceIn(0, 50_000_000),
                    "feeAmountKes" to feeAmountKes.coerceIn(0, 50_000_000),
                    "netAmountKes" to netAmountKes.coerceIn(0, 50_000_000),
                    "status" to status.trim().take(40),
                    "reference" to reference.trim().take(120),
                    "createdAt" to FieldValue.serverTimestamp()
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

    fun observeAllUserAccounts(): Flow<List<UserAccountSummary>> = flow {
        val path = "user_accounts"
        emitAll(
            db.collection("user_accounts")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            UserAccountSummary::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAllTransactionLedger(): Flow<List<TransactionLedgerEntry>> = flow {
        val path = "transaction_ledger"
        emitAll(
            db.collection("transaction_ledger")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(120)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            TransactionLedgerEntry::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    // --- Admin Console Step-Up Password Vault (Verified Admin Only) ---

    suspend fun getAdminConsoleAuth(): Result<AdminConsoleAuth?> {
        val docPath = "admin_vault/console_auth"
        return try {
            requireUserId()
            val snap = db.collection("admin_vault").document("console_auth").get().await()
            val authDoc = if (snap.exists()) {
                snap.toObject(
                    AdminConsoleAuth::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
            Result.success(authDoc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveAdminConsoleAuth(
        passHash: String,
        passSalt: String,
        iterations: Int
    ): Result<Unit> {
        val docPath = "admin_vault/console_auth"
        return try {
            requireUserId()
            db.collection("admin_vault").document("console_auth")
                .set(
                    mapOf(
                        "passHash" to passHash,
                        "passSalt" to passSalt,
                        "iterations" to iterations,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}


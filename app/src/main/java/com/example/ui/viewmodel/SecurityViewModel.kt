package com.example.ui.viewmodel

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.XmarketsRepository
import com.example.data.model.AppPath
import com.example.security.DEFAULT_PIN_ITERATIONS
import com.example.security.DeveloperKeyVault
import com.example.security.LocalSecurityState
import com.example.security.PinHasher
import com.example.security.SecurityGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CAPTCHA_TRIGGER_PIN_FAILS = 3
private const val LOCKOUT_TRIGGER_PIN_FAILS = 6
private const val LOCKOUT_TRIGGER_CAPTCHA_FAILS = 3
private const val LOCKOUT_DURATION_MS = 15 * 60_000L
private const val BURST_WINDOW_MS = 60_000L
private const val BURST_MAX_TRANSFERS = 5
private const val AUTO_LOCK_GRACE_MS = 10_000L

sealed interface SecurityGateState {
    data object Loading : SecurityGateState
    data class LoadError(val message: String) : SecurityGateState
    data class TamperLocked(val reasons: List<String>) : SecurityGateState
    data class BruteForceLocked(val unlockAtMillis: Long, val reason: String) : SecurityGateState
    data class CaptchaRequired(
        val code: String,
        val attemptsLeft: Int,
        val reason: String,
        val error: String? = null
    ) : SecurityGateState
    data class CreatePin(val isSaving: Boolean = false, val error: String? = null) : SecurityGateState
    data class EnterPin(
        val attemptsLeft: Int,
        val isVerifying: Boolean = false,
        val error: String? = null
    ) : SecurityGateState
    data class ChoosePath(
        val isDevOptionsEnabled: Boolean,
        val isSaving: Boolean = false,
        val error: String? = null
    ) : SecurityGateState
    data object DevOptionsBlocked : SecurityGateState
    data class Unlocked(val appPath: AppPath) : SecurityGateState
}

class SecurityViewModel(
    private val repository: XmarketsRepository,
    private val keyVault: DeveloperKeyVault,
    private val currentUserId: String,
    private val appContext: Context
) : ViewModel() {

    private val _gateState = MutableStateFlow<SecurityGateState>(SecurityGateState.Loading)
    val gateState: StateFlow<SecurityGateState> = _gateState.asStateFlow()

    private var localState: LocalSecurityState = keyVault.loadSecurityState(currentUserId)
    private var activePinHash: String = ""
    private var activePinSalt: String = ""
    private var activePinIterations: Int = DEFAULT_PIN_ITERATIONS
    private var activeAppPath: AppPath = AppPath.UNSET
    private var settingsLoaded: Boolean = false
    private var isPinUnlocked: Boolean = false
    private var currentCaptchaCode: String = SecurityGuard.generateCaptchaCode()
    private var lastBackgroundedElapsedMs: Long = 0L

    init {
        initialize()
    }

    fun initialize() {
        val tamper = SecurityGuard.detectTamperReasons()
        if (tamper.isNotEmpty()) {
            isPinUnlocked = false
            _gateState.value = SecurityGateState.TamperLocked(tamper)
            return
        }
        viewModelScope.launch {
            _gateState.value = SecurityGateState.Loading
            localState = keyVault.loadSecurityState(currentUserId)
            try {
                val remoteResult = repository.getSecuritySettings(currentUserId)
                remoteResult.onSuccess { remote ->
                    settingsLoaded = true
                    if (remote != null && remote.hasPin) {
                        activePinHash = remote.pinHash
                        activePinSalt = remote.pinSalt
                        activePinIterations = remote.pinIterations
                        activeAppPath = remote.resolvedPath
                        localState = localState.copy(
                            cachedPinHash = remote.pinHash,
                            cachedPinSalt = remote.pinSalt,
                            cachedPinIterations = remote.pinIterations,
                            cachedAppPath = remote.resolvedPath.wireName
                        )
                        persistLocal()
                    } else if (localState.hasCachedPin) {
                        // Offline-created or previously cached PIN exists; keep fail-closed.
                        activePinHash = localState.cachedPinHash
                        activePinSalt = localState.cachedPinSalt
                        activePinIterations = localState.cachedPinIterations
                        activeAppPath = AppPath.fromWire(localState.cachedAppPath)
                    } else {
                        activePinHash = ""
                        activePinSalt = ""
                        activePinIterations = DEFAULT_PIN_ITERATIONS
                        activeAppPath = AppPath.UNSET
                    }
                    evaluateGate()
                }.onFailure { err ->
                    if (localState.hasCachedPin) {
                        settingsLoaded = true
                        activePinHash = localState.cachedPinHash
                        activePinSalt = localState.cachedPinSalt
                        activePinIterations = localState.cachedPinIterations
                        activeAppPath = AppPath.fromWire(localState.cachedAppPath)
                        evaluateGate()
                    } else {
                        settingsLoaded = false
                        _gateState.value = SecurityGateState.LoadError(
                            err.localizedMessage ?: "Could not verify your account security settings."
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun onAppBackgrounded() {
        lastBackgroundedElapsedMs = SystemClock.elapsedRealtime()
    }

    fun onAppForegrounded() {
        val nowElapsed = SystemClock.elapsedRealtime()
        if (isPinUnlocked && lastBackgroundedElapsedMs > 0L && (nowElapsed - lastBackgroundedElapsedMs) > AUTO_LOCK_GRACE_MS) {
            isPinUnlocked = false
        }
        lastBackgroundedElapsedMs = 0L
        recheckEnvironment()
    }

    fun recheckEnvironment() {
        val tamper = SecurityGuard.detectTamperReasons()
        if (tamper.isNotEmpty()) {
            isPinUnlocked = false
            _gateState.value = SecurityGateState.TamperLocked(tamper)
            return
        }
        if (settingsLoaded) {
            evaluateGate()
        }
    }

    fun onCooldownElapsed() {
        if (System.currentTimeMillis() >= localState.lockoutUntilMillis && localState.lockoutUntilMillis > 0L) {
            localState = localState.copy(
                lockoutUntilMillis = 0L,
                lockoutReason = "",
                failedPinAttempts = 0,
                failedCaptchaAttempts = 0,
                captchaRequired = true,
                captchaReason = "Verify the security code before signing back in."
            )
            currentCaptchaCode = SecurityGuard.generateCaptchaCode()
            persistLocal()
            evaluateGate()
        }
    }

    fun submitCreatePin(pin: String) {
        if (!PinHasher.isValidPinFormat(pin)) {
            _gateState.value = SecurityGateState.CreatePin(error = "Enter a 4-digit PIN using numbers only.")
            return
        }
        viewModelScope.launch {
            _gateState.value = SecurityGateState.CreatePin(isSaving = true)
            try {
                val hashed = withContext(Dispatchers.Default) { PinHasher.hashPin(pin) }
                val saveRes = repository.savePinSettings(
                    pinHash = hashed.hashBase64,
                    pinSalt = hashed.saltBase64,
                    pinIterations = hashed.iterations,
                    initialPath = activeAppPath
                )
                saveRes.onSuccess {
                    activePinHash = hashed.hashBase64
                    activePinSalt = hashed.saltBase64
                    activePinIterations = hashed.iterations
                    localState = localState.copy(
                        cachedPinHash = hashed.hashBase64,
                        cachedPinSalt = hashed.saltBase64,
                        cachedPinIterations = hashed.iterations,
                        failedPinAttempts = 0
                    )
                    persistLocal()
                    isPinUnlocked = true
                    evaluateGate()
                }.onFailure { err ->
                    _gateState.value = SecurityGateState.CreatePin(
                        isSaving = false,
                        error = err.localizedMessage ?: "Could not save your PIN. Check your connection."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun submitEnterPin(pin: String) {
        if (!PinHasher.isValidPinFormat(pin)) return
        val now = System.currentTimeMillis()
        if (localState.lockoutUntilMillis > now) {
            evaluateGate()
            return
        }
        viewModelScope.launch {
            _gateState.value = SecurityGateState.EnterPin(
                attemptsLeft = remainingPinAttemptsBeforeNextGate(),
                isVerifying = true
            )
            val matches = withContext(Dispatchers.Default) {
                PinHasher.verifyPin(pin, activePinHash, activePinSalt, activePinIterations)
            }
            if (matches) {
                localState = localState.copy(failedPinAttempts = 0)
                persistLocal()
                isPinUnlocked = true
                evaluateGate()
            } else {
                val nextFails = localState.failedPinAttempts + 1
                if (nextFails >= LOCKOUT_TRIGGER_PIN_FAILS) {
                    isPinUnlocked = false
                    localState = localState.copy(
                        failedPinAttempts = nextFails,
                        captchaRequired = false,
                        lockoutUntilMillis = System.currentTimeMillis() + LOCKOUT_DURATION_MS,
                        lockoutReason = "Too many wrong PIN attempts. The app is temporarily locked to protect your account."
                    )
                    persistLocal()
                    evaluateGate()
                } else if (nextFails == CAPTCHA_TRIGGER_PIN_FAILS) {
                    localState = localState.copy(
                        failedPinAttempts = nextFails,
                        captchaRequired = true,
                        captchaReason = "Multiple wrong PIN attempts detected. Complete the security check to continue."
                    )
                    currentCaptchaCode = SecurityGuard.generateCaptchaCode()
                    persistLocal()
                    evaluateGate()
                } else {
                    localState = localState.copy(failedPinAttempts = nextFails)
                    persistLocal()
                    _gateState.value = SecurityGateState.EnterPin(
                        attemptsLeft = remainingPinAttemptsBeforeNextGate(),
                        isVerifying = false,
                        error = "Incorrect PIN. Try again."
                    )
                }
            }
        }
    }

    fun refreshCaptcha() {
        currentCaptchaCode = SecurityGuard.generateCaptchaCode()
        val current = _gateState.value as? SecurityGateState.CaptchaRequired ?: return
        _gateState.value = current.copy(code = currentCaptchaCode, error = null)
    }

    fun submitCaptcha(answer: String) {
        val cleaned = answer.trim().uppercase()
        if (cleaned.isEmpty()) return
        if (cleaned == currentCaptchaCode) {
            localState = localState.copy(
                captchaRequired = false,
                captchaReason = "",
                failedCaptchaAttempts = 0
            )
            persistLocal()
            evaluateGate()
        } else {
            val nextFails = localState.failedCaptchaAttempts + 1
            if (nextFails >= LOCKOUT_TRIGGER_CAPTCHA_FAILS) {
                isPinUnlocked = false
                localState = localState.copy(
                    failedCaptchaAttempts = nextFails,
                    captchaRequired = false,
                    lockoutUntilMillis = System.currentTimeMillis() + LOCKOUT_DURATION_MS,
                    lockoutReason = "Too many failed security checks. The app is temporarily locked."
                )
                persistLocal()
                evaluateGate()
            } else {
                currentCaptchaCode = SecurityGuard.generateCaptchaCode()
                localState = localState.copy(failedCaptchaAttempts = nextFails)
                persistLocal()
                _gateState.value = SecurityGateState.CaptchaRequired(
                    code = currentCaptchaCode,
                    attemptsLeft = (LOCKOUT_TRIGGER_CAPTCHA_FAILS - nextFails).coerceAtLeast(1),
                    reason = localState.captchaReason.ifBlank { "Complete the security check to continue." },
                    error = "Code did not match. Try the new code."
                )
            }
        }
    }

    /**
     * Records a transfer attempt and checks for rapid burst activity.
     * Returns true if allowed to proceed; false if a CAPTCHA challenge was triggered.
     */
    fun recordTransferAttempt(): Boolean {
        val tamper = SecurityGuard.detectTamperReasons()
        if (tamper.isNotEmpty()) {
            isPinUnlocked = false
            _gateState.value = SecurityGateState.TamperLocked(tamper)
            return false
        }
        val now = System.currentTimeMillis()
        val cutoff = now - BURST_WINDOW_MS
        val recent = localState.recentTransferTimestamps.filter { it > cutoff } + now
        return if (recent.size >= BURST_MAX_TRANSFERS) {
            localState = localState.copy(
                recentTransferTimestamps = emptyList(),
                captchaRequired = true,
                captchaReason = "Unusual transfer frequency detected. Verify the code to continue."
            )
            currentCaptchaCode = SecurityGuard.generateCaptchaCode()
            persistLocal()
            evaluateGate()
            false
        } else {
            localState = localState.copy(recentTransferTimestamps = recent)
            persistLocal()
            true
        }
    }

    fun selectPath(path: AppPath) {
        if (path == AppPath.UNSET) return
        val devEnabled = SecurityGuard.isDeveloperOptionsEnabled(appContext)
        if (path == AppPath.VENDOR && devEnabled) {
            _gateState.value = SecurityGateState.ChoosePath(
                isDevOptionsEnabled = true,
                isSaving = false,
                error = "Turn off Developer Options in your phone settings to use Vendor Path, or pick Developer Path."
            )
            return
        }
        viewModelScope.launch {
            if (_gateState.value is SecurityGateState.ChoosePath) {
                _gateState.value = SecurityGateState.ChoosePath(
                    isDevOptionsEnabled = devEnabled,
                    isSaving = true
                )
            }
            val result = repository.updateAppPath(path)
            result.onSuccess {
                activeAppPath = path
                localState = localState.copy(cachedAppPath = path.wireName)
                persistLocal()
                evaluateGate()
            }.onFailure { err ->
                // Update locally when offline? Keep explicit feedback if Firestore failed on ChoosePath.
                if (_gateState.value is SecurityGateState.ChoosePath) {
                    _gateState.value = SecurityGateState.ChoosePath(
                        isDevOptionsEnabled = devEnabled,
                        isSaving = false,
                        error = err.localizedMessage ?: "Could not save your setup choice."
                    )
                } else if (path == AppPath.DEVELOPER) {
                    // Allow switching to Developer Path even offline from DevOptionsBlocked.
                    activeAppPath = AppPath.DEVELOPER
                    localState = localState.copy(cachedAppPath = AppPath.DEVELOPER.wireName)
                    persistLocal()
                    evaluateGate()
                }
            }
        }
    }

    fun openPathPicker() {
        if (!isPinUnlocked) return
        _gateState.value = SecurityGateState.ChoosePath(
            isDevOptionsEnabled = SecurityGuard.isDeveloperOptionsEnabled(appContext)
        )
    }

    fun changePin(
        currentPin: String,
        newPin: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (!PinHasher.isValidPinFormat(currentPin) || !PinHasher.isValidPinFormat(newPin)) {
            onResult(Result.failure(IllegalArgumentException("PIN must be exactly 4 digits.")))
            return
        }
        viewModelScope.launch {
            val verified = withContext(Dispatchers.Default) {
                PinHasher.verifyPin(currentPin, activePinHash, activePinSalt, activePinIterations)
            }
            if (!verified) {
                onResult(Result.failure(IllegalArgumentException("Current PIN is incorrect.")))
                return@launch
            }
            val hashed = withContext(Dispatchers.Default) { PinHasher.hashPin(newPin) }
            val saved = repository.savePinSettings(
                pinHash = hashed.hashBase64,
                pinSalt = hashed.saltBase64,
                pinIterations = hashed.iterations,
                initialPath = activeAppPath
            )
            saved.onSuccess {
                activePinHash = hashed.hashBase64
                activePinSalt = hashed.saltBase64
                activePinIterations = hashed.iterations
                localState = localState.copy(
                    cachedPinHash = hashed.hashBase64,
                    cachedPinSalt = hashed.saltBase64,
                    cachedPinIterations = hashed.iterations
                )
                persistLocal()
            }
            onResult(saved)
        }
    }

    /**
     * Verifies the user's 4-digit App PIN strictly locally on-device against their PBKDF2 hash.
     * Never persists, logs, or transmits the raw PIN.
     */
    fun verifyCurrentPin(pin: String, onResult: (Boolean) -> Unit) {
        if (!PinHasher.isValidPinFormat(pin) || activePinHash.isBlank() || activePinSalt.isBlank()) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val matches = withContext(Dispatchers.Default) {
                PinHasher.verifyPin(pin, activePinHash, activePinSalt, activePinIterations)
            }
            onResult(matches)
        }
    }

    fun lockSession() {
        isPinUnlocked = false
        if (settingsLoaded) {
            evaluateGate()
        }
    }

    fun wipeLocalCredentials() {
        keyVault.clearCredentials(currentUserId)
    }

    private fun remainingPinAttemptsBeforeNextGate(): Int {
        val fails = localState.failedPinAttempts
        return if (fails < CAPTCHA_TRIGGER_PIN_FAILS) {
            (CAPTCHA_TRIGGER_PIN_FAILS - fails).coerceAtLeast(1)
        } else {
            (LOCKOUT_TRIGGER_PIN_FAILS - fails).coerceAtLeast(1)
        }
    }

    private fun evaluateGate() {
        val now = System.currentTimeMillis()
        if (localState.lockoutUntilMillis > now) {
            isPinUnlocked = false
            _gateState.value = SecurityGateState.BruteForceLocked(
                unlockAtMillis = localState.lockoutUntilMillis,
                reason = localState.lockoutReason.ifBlank { "The app is temporarily locked." }
            )
            return
        }
        if (localState.lockoutUntilMillis in 1..now) {
            localState = localState.copy(
                lockoutUntilMillis = 0L,
                lockoutReason = "",
                failedPinAttempts = 0,
                failedCaptchaAttempts = 0,
                captchaRequired = true,
                captchaReason = "Verify the security code before reopening."
            )
            currentCaptchaCode = SecurityGuard.generateCaptchaCode()
            persistLocal()
        }
        if (localState.captchaRequired) {
            _gateState.value = SecurityGateState.CaptchaRequired(
                code = currentCaptchaCode,
                attemptsLeft = (LOCKOUT_TRIGGER_CAPTCHA_FAILS - localState.failedCaptchaAttempts).coerceAtLeast(1),
                reason = localState.captchaReason.ifBlank { "Complete the security check to continue." }
            )
            return
        }
        if (activePinHash.isBlank() || activePinSalt.isBlank()) {
            _gateState.value = SecurityGateState.CreatePin()
            return
        }
        if (!isPinUnlocked) {
            _gateState.value = SecurityGateState.EnterPin(
                attemptsLeft = remainingPinAttemptsBeforeNextGate()
            )
            return
        }
        val devEnabled = SecurityGuard.isDeveloperOptionsEnabled(appContext)
        if (activeAppPath == AppPath.UNSET) {
            _gateState.value = SecurityGateState.ChoosePath(isDevOptionsEnabled = devEnabled)
            return
        }
        if (activeAppPath == AppPath.VENDOR && devEnabled) {
            _gateState.value = SecurityGateState.DevOptionsBlocked
            return
        }
        _gateState.value = SecurityGateState.Unlocked(activeAppPath)
    }

    private fun persistLocal() {
        keyVault.saveSecurityState(currentUserId, localState)
    }
}

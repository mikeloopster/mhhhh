package com.example.data.model

import androidx.annotation.Keep
import com.example.data.MAX_STK_AMOUNT_KES
import com.example.data.MIN_STK_AMOUNT_KES
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlin.math.abs
import kotlin.math.roundToInt

const val FEE_RECIPIENT_LABEL = "XMARKETS"

/**
 * Max whole-KES send amount whose total with the rounded 5% top-tier fee stays within
 * Safaricom M-Pesa's KES 250,000 STK Push ceiling (238,095 + 11,905 = 250,000).
 */
const val MAX_TRANSFER_SEND_KES = 238_095

data class FeeTier(
    val minInclusiveKes: Int,
    val maxInclusiveKes: Int?,
    val rate: Double,
    val percent: Double,
    val label: String,
    val rangeLabel: String
)

val TRANSFER_FEE_TIERS: List<FeeTier> = listOf(
    FeeTier(1, 99, 0.001, 0.1, "0.1%", "Under KES 100"),
    FeeTier(100, 1_000, 0.01, 1.0, "1%", "KES 100 – 1,000"),
    FeeTier(1_001, 10_000, 0.02, 2.0, "2%", "KES 1,001 – 10,000"),
    FeeTier(10_001, null, 0.05, 5.0, "5%", "Above KES 10,000")
)

fun feeTierForSendAmount(sendKes: Int): FeeTier {
    return when {
        sendKes < 100 -> TRANSFER_FEE_TIERS[0]
        sendKes <= 1_000 -> TRANSFER_FEE_TIERS[1]
        sendKes <= 10_000 -> TRANSFER_FEE_TIERS[2]
        else -> TRANSFER_FEE_TIERS[3]
    }
}

fun formatFeePercent(percent: Double): String {
    if (!percent.isFinite() || percent <= 0.0) return "Platform"
    return if (abs(percent - percent.roundToInt()) < 0.001) {
        "${percent.roundToInt()}%"
    } else {
        "${percent}%"
    }
}

fun resolveFeeLabelForAmounts(netAmountKes: Int, feeAmountKes: Int, explicitLabel: String = ""): String {
    if (explicitLabel.isNotBlank()) return explicitLabel
    if (netAmountKes <= 0) return "Platform"
    val tier = feeTierForSendAmount(netAmountKes)
    val expectedFee = (netAmountKes * tier.rate).roundToInt().coerceAtLeast(0)
    return if (feeAmountKes == expectedFee) tier.label else "Platform"
}

enum class TransferStage(val wireName: String) {
    IDLE("IDLE"),
    STK_PROMPT_SENT("STK_PROMPT_SENT"),
    VERIFYING_PAYMENT("VERIFYING_PAYMENT"),
    ROUTING_FEE_AND_PAYOUT("ROUTING_FEE_AND_PAYOUT"),
    COMPLETED("COMPLETED"),
    FAILED("FAILED");

    val isInProgress: Boolean
        get() = this == STK_PROMPT_SENT ||
            this == VERIFYING_PAYMENT ||
            this == ROUTING_FEE_AND_PAYOUT

    companion object {
        fun fromWire(raw: String): TransferStage {
            return when (raw.trim().uppercase()) {
                "IDLE" -> IDLE
                "STK_PROMPT_SENT", "PENDING" -> STK_PROMPT_SENT
                "VERIFYING_PAYMENT" -> VERIFYING_PAYMENT
                "ROUTING_FEE_AND_PAYOUT", "ROUTING" -> ROUTING_FEE_AND_PAYOUT
                "COMPLETED" -> COMPLETED
                "FAILED" -> FAILED
                else -> STK_PROMPT_SENT
            }
        }
    }
}

enum class TransferMode {
    SIMULATED,
    LIVE,
    SANDBOX;

    companion object {
        fun fromEnvironment(raw: String): TransferMode {
            return when (raw.trim().lowercase()) {
                "production", "live" -> LIVE
                "sandbox" -> SANDBOX
                else -> SIMULATED
            }
        }
    }
}

data class PayoutLegStatus(
    val status: String = "PENDING",
    val amountKes: Int = 0,
    val phone: String = "",
    val conversationId: String = "",
    val receiptNumber: String = "",
    val resultDesc: String = ""
)

data class TransferSplit(
    val sendKes: Int,
    val exactFeeKes: Double,
    val feeKes: Int,
    val totalChargeKes: Int,
    val feeRate: Double,
    val feePercentLabel: String,
    val feeRecipientLabel: String = FEE_RECIPIENT_LABEL
) {
    val wasFeeRounded: Boolean
        get() = abs(exactFeeKes - feeKes.toDouble()) >= 0.005
}

/**
 * Computes an additive tiered fee split on Safaricom Daraja's whole-shilling KES rail:
 * - Under KES 100: 0.1%
 * - KES 100 to 1,000: 1%
 * - KES 1,001 to 10,000: 2%
 * - Above KES 10,000: 5%
 * Recipient receives the full entered [TransferSplit.sendKes], and M-Pesa STK Push charges
 * [TransferSplit.totalChargeKes] = sendKes + feeKes.
 * Returns null if blank, non-numeric, or outside KES 1..238,095.
 */
fun computeTransferSplit(rawAmountInput: String): TransferSplit? {
    val cleaned = rawAmountInput.trim().replace(",", "")
    if (cleaned.isEmpty()) return null
    val parsed = cleaned.toDoubleOrNull() ?: return null
    if (!parsed.isFinite() || parsed < 0.5 || parsed > MAX_TRANSFER_SEND_KES + 0.49) return null
    val sendKes = parsed.roundToInt().coerceIn(MIN_STK_AMOUNT_KES, MAX_TRANSFER_SEND_KES)
    val tier = feeTierForSendAmount(sendKes)
    val exactFeeKes = sendKes * tier.rate
    val feeKes = exactFeeKes.roundToInt().coerceAtLeast(0)
    val totalChargeKes = sendKes + feeKes
    if (totalChargeKes > MAX_STK_AMOUNT_KES) return null
    return TransferSplit(
        sendKes = sendKes,
        exactFeeKes = exactFeeKes,
        feeKes = feeKes,
        totalChargeKes = totalChargeKes,
        feeRate = tier.rate,
        feePercentLabel = tier.label,
        feeRecipientLabel = FEE_RECIPIENT_LABEL
    )
}

data class SettlementStkStatus(
    val status: String = "WAITING_STEP_1",
    val amountKes: Int = 0,
    val label: String = FEE_RECIPIENT_LABEL,
    val toPhone: String = "",
    val checkoutRequestId: String = "",
    val receiptNumber: String = "",
    val resultDesc: String = ""
)

data class TransferRecord(
    val id: String,
    val checkoutRequestId: String,
    val fromPhone: String,
    val toPhone: String,
    /** Total KES charged to the sender on M-Pesa STK Push (netAmountKes + feeAmountKes). */
    val grossAmountKes: Int,
    val feeAmountKes: Int,
    val feePercentLabel: String = "",
    val feeRecipientLabel: String = FEE_RECIPIENT_LABEL,
    /** Full KES amount delivered to the recipient (toPhone). */
    val netAmountKes: Int,
    val stage: TransferStage,
    val mode: TransferMode,
    val mpesaReceiptNumber: String = "",
    val resultDesc: String = "",
    val customerMessage: String = "",
    val note: String = "",
    val fromConfirmationMessage: String = "",
    val settlementStk: SettlementStkStatus = SettlementStkStatus(),
    val feePayout: PayoutLegStatus = PayoutLegStatus(),
    val recipientPayout: PayoutLegStatus = PayoutLegStatus(),
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val displayFeeLabel: String
        get() = resolveFeeLabelForAmounts(netAmountKes, feeAmountKes, feePercentLabel)
}

@Keep
@IgnoreExtraProperties
data class SimulatedTransferDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val mode: String = "SIMULATED",
    val checkoutRequestId: String = "",
    val fromPhone: String = "",
    val toPhone: String = "",
    val feeRecipient: String = FEE_RECIPIENT_LABEL,
    val grossAmountKes: Int = 0,
    val feeAmountKes: Int = 0,
    val netAmountKes: Int = 0,
    val status: String = "COMPLETED",
    val mpesaReceiptNumber: String = "",
    val resultDesc: String = "",
    val note: String = "",
    val feePayoutStatus: String = "COMPLETED",
    val recipientPayoutStatus: String = "COMPLETED",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toTransferRecord(): TransferRecord {
        val resolvedStage = TransferStage.fromWire(status)
        val feeLabel = resolveFeeLabelForAmounts(netAmountKes, feeAmountKes)
        val safeResultDesc = when (resolvedStage) {
            TransferStage.COMPLETED -> if (feeAmountKes > 0) {
                "TEST MODE: Confirmed. Sent KES $netAmountKes to $toPhone and $feeLabel fee (KES $feeAmountKes) sent to $FEE_RECIPIENT_LABEL."
            } else {
                "TEST MODE: Confirmed. Sent KES $netAmountKes to $toPhone ($feeLabel fee rounded to KES 0)."
            }
            TransferStage.FAILED -> "TEST MODE: Simulated cancelled transfer. No payout routed."
            else -> resultDesc
        }
        return TransferRecord(
            id = id,
            checkoutRequestId = checkoutRequestId,
            fromPhone = fromPhone,
            toPhone = toPhone,
            grossAmountKes = grossAmountKes,
            feeAmountKes = feeAmountKes,
            feePercentLabel = feeLabel,
            feeRecipientLabel = FEE_RECIPIENT_LABEL,
            netAmountKes = netAmountKes,
            stage = resolvedStage,
            mode = TransferMode.SIMULATED,
            mpesaReceiptNumber = mpesaReceiptNumber,
            resultDesc = safeResultDesc,
            note = note,
            feePayout = PayoutLegStatus(
                status = feePayoutStatus,
                amountKes = feeAmountKes,
                phone = FEE_RECIPIENT_LABEL
            ),
            recipientPayout = PayoutLegStatus(
                status = recipientPayoutStatus,
                amountKes = netAmountKes,
                phone = toPhone
            ),
            createdAtMillis = createdAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }
}

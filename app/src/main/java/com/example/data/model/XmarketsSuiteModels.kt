package com.example.data.model

import android.net.Uri
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class QuickPayFavorite(
    @DocumentId val id: String = "",
    val userId: String = "",
    val label: String = "",
    val phone: String = "",
    val defaultAmountKes: Int = 0,
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SplitParticipant(
    val name: String = "",
    val phone: String = "",
    val amountKes: Int = 0,
    val paid: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class BillSplitRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val totalAmountKes: Int = 0,
    val note: String = "",
    val participants: List<SplitParticipant> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val paidCount: Int get() = participants.count { it.paid }
    val paidTotalKes: Int get() = participants.filter { it.paid }.sumOf { it.amountKes }
    val allPaid: Boolean get() = participants.isNotEmpty() && participants.all { it.paid }
}

enum class ReminderCadence(val wireName: String, val label: String) {
    ONCE("ONCE", "Once"),
    WEEKLY("WEEKLY", "Weekly"),
    MONTHLY("MONTHLY", "Monthly");

    companion object {
        fun fromWire(raw: String): ReminderCadence {
            return entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) } ?: MONTHLY
        }
    }
}

@Keep
@IgnoreExtraProperties
data class PaymentReminder(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val toPhone: String = "",
    val amountKes: Int = 0,
    val note: String = "",
    val cadence: String = ReminderCadence.MONTHLY.wireName,
    val nextDueMillis: Long = 0L,
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedCadence: ReminderCadence get() = ReminderCadence.fromWire(cadence)
}

data class PayQrPayload(
    val toPhone: String,
    val amountKes: Int? = null,
    val note: String = ""
)

object XmarketsQrCodec {
    private const val SCHEME = "xmarkets"
    private const val HOST = "pay"

    fun encodePayTag(toPhone: String, amountKes: Int? = null, note: String = ""): String {
        val builder = Uri.Builder()
            .scheme(SCHEME)
            .authority(HOST)
            .appendQueryParameter("to", toPhone.trim())
        if (amountKes != null && amountKes > 0) {
            builder.appendQueryParameter("amount", amountKes.toString())
        }
        val cleanNote = note.replace(Regex("[^\\x20-\\x7E]"), "").trim().take(64)
        if (cleanNote.isNotEmpty()) {
            builder.appendQueryParameter("note", cleanNote)
        }
        return builder.build().toString()
    }

    fun decodePayTag(raw: String, normalizePhone: (String) -> String?): PayQrPayload? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // Support xmarkets://pay?to=2547...&amount=500&note=...
        if (trimmed.startsWith("$SCHEME://", ignoreCase = true)) {
            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
            if (!uri.host.equals(HOST, ignoreCase = true)) return null
            val rawTo = uri.getQueryParameter("to").orEmpty()
            val normalizedTo = normalizePhone(rawTo) ?: return null
            val amount = uri.getQueryParameter("amount")?.toIntOrNull()?.takeIf { it in 1..238_095 }
            val note = uri.getQueryParameter("note")
                .orEmpty()
                .replace(Regex("[^\\x20-\\x7E]"), "")
                .trim()
                .take(64)
            return PayQrPayload(toPhone = normalizedTo, amountKes = amount, note = note)
        }

        // Also gracefully accept raw phone numbers (07..., 2547..., +2547...)
        val directPhone = normalizePhone(trimmed)
        if (directPhone != null) {
            return PayQrPayload(toPhone = directPhone)
        }
        return null
    }
}

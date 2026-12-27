package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.model.TransferMode
import com.example.data.model.TransferRecord
import com.example.data.model.TransferStage
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object QrAndReceiptUtils {

    fun generateQrBitmap(
        content: String,
        sizePx: Int = 512,
        foregroundColor: Int = Color.parseColor("#0F172A"),
        backgroundColor: Int = Color.WHITE
    ): Bitmap? {
        if (content.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val rowOffset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[rowOffset + x] = if (matrix.get(x, y)) foregroundColor else backgroundColor
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        }.getOrNull()
    }

    fun launchQrScanner(
        context: Context,
        onScanned: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        runCatching {
            val options = GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .enableAutoZoom()
                .build()
            val scanner = GmsBarcodeScanning.getClient(context, options)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue?.trim().orEmpty()
                    if (raw.isNotEmpty()) {
                        onScanned(raw)
                    } else {
                        onError("Empty QR code scanned.")
                    }
                }
                .addOnFailureListener { e ->
                    onError(e.localizedMessage ?: "QR scanner unavailable on this device.")
                }
        }.onFailure { e ->
            onError(e.localizedMessage ?: "QR scanner requires Google Play Services.")
        }
    }

    suspend fun shareReceiptImage(context: Context, record: TransferRecord): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = renderBrandedReceiptBitmap(context, record)
                val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
                val safeRef = record.mpesaReceiptNumber.ifBlank { record.checkoutRequestId }
                    .replace(Regex("[^a-zA-Z0-9_-]"), "")
                    .take(28)
                    .ifBlank { "receipt" }
                val outFile = File(dir, "XMARKETS_${safeRef}.png")
                FileOutputStream(outFile).use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
                bitmap.recycle()

                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    outFile
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(
                        Intent.EXTRA_TEXT,
                        "XMARKETS Transfer Receipt · KES ${String.format(Locale.US, "%,d", record.netAmountKes)} (${record.mpesaReceiptNumber.ifBlank { record.checkoutRequestId }})"
                    )
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(
                        Intent.createChooser(shareIntent, "Share XMARKETS Receipt")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                Unit
            }
        }

    suspend fun shareQrPayTagImage(
        context: Context,
        phone: String,
        amountKes: Int?,
        note: String,
        qrPayload: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = renderBrandedQrCardBitmap(context, phone, amountKes, note, qrPayload)
            val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
            val outFile = File(dir, "XMARKETS_QR_${phone.takeLast(6)}.png")
            FileOutputStream(outFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            bitmap.recycle()

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "Scan to pay $phone on XMARKETS")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(
                    Intent.createChooser(shareIntent, "Share Pay QR")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            Unit
        }
    }

    fun sharePlainText(context: Context, subject: String, body: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(intent, subject)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun renderBrandedReceiptBitmap(context: Context, record: TransferRecord): Bitmap {
        val w = 1080
        val h = 1540
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Crisp porcelain base
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        bgPaint.color = Color.parseColor("#F6F7F9")
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        // Subtle airy sapphire top wash
        val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.5f, 120f, 680f,
                intArrayOf(
                    Color.argb(38, 29, 78, 216),
                    Color.argb(18, 15, 118, 110),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), 840f, auraPaint)

        // Clean pure white card with hairline slate border
        val cardRect = RectF(56f, 64f, (w - 56).toFloat(), (h - 64).toFloat())
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFFFF")
        }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.parseColor("#DCE3EC")
        }
        canvas.drawRoundRect(cardRect, 48f, 48f, cardFill)
        canvas.drawRoundRect(cardRect, 48f, 48f, cardStroke)

        // Brand emblem logo
        val logoBitmap = runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_xmarkets_logo)
        }.getOrNull()
        if (logoBitmap != null) {
            val dest = RectF(110f, 120f, 224f, 234f)
            val clipPath = android.graphics.Path().apply {
                addRoundRect(dest, 28f, 28f, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(logoBitmap, null, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            logoBitmap.recycle()
        }

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.1f
        }
        canvas.drawText("XMARKETS", 252f, 174f, titlePaint)
        canvas.drawText("OFFICIAL TRANSFER RECEIPT", 252f, 212f, subPaint)

        // Status pill
        val isSuccess = record.stage == TransferStage.COMPLETED
        val isSim = record.mode == TransferMode.SIMULATED
        val pillText = when {
            isSim && isSuccess -> "TEST MODE · COMPLETED"
            isSim -> "TEST MODE · FAILED"
            isSuccess -> "COMPLETED"
            record.stage == TransferStage.FAILED -> "FAILED"
            else -> record.stage.wireName
        }
        val pillColor = if (isSuccess) Color.parseColor("#CCFBF1") else Color.parseColor("#FEE2E2")
        val pillTextColor = if (isSuccess) Color.parseColor("#0F766E") else Color.parseColor("#DC2626")
        val pillRect = RectF(110f, 284f, 490f, 344f)
        canvas.drawRoundRect(pillRect, 30f, 30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pillColor })
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = pillTextColor
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(pillText, 144f, 323f, pillPaint)

        // Hero Net Amount
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 26f
        }
        canvas.drawText("NET TRANSFER AMOUNT", 110f, 412f, labelPaint)

        val amountPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 88f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = Color.parseColor("#0F172A")
        }
        canvas.drawText(
            String.format(Locale.US, "KES %,d", record.netAmountKes),
            110f, 504f, amountPaint
        )

        // Details box
        val boxRect = RectF(102f, 558f, (w - 102).toFloat(), 1058f)
        canvas.drawRoundRect(
            boxRect, 32f, 32f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F7F9") }
        )
        canvas.drawRoundRect(
            boxRect, 32f, 32f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = Color.parseColor("#DCE3EC")
            }
        )

        val dateText = SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.US).format(Date(record.createdAtMillis))
        val rows = mutableListOf(
            "From" to record.fromPhone,
            "To" to record.toPhone,
            "Gross Charged (Step 1)" to String.format(Locale.US, "KES %,d", record.grossAmountKes),
            "Fee (${record.displayFeeLabel} · XMARKETS)" to String.format(Locale.US, "KES %,d", record.feeAmountKes),
            "Settlement (Step 2)" to String.format(Locale.US, "KES %,d", record.netAmountKes),
            "M-Pesa Code" to record.mpesaReceiptNumber.ifBlank { "Pending" },
            "Date & Time" to dateText
        )
        if (record.note.isNotBlank()) {
            rows.add("Payment Note" to record.note.take(36))
        }

        val rowKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 27f
        }
        val rowValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 27f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCE3EC")
            strokeWidth = 1.5f
        }

        var y = 616f
        val rowStep = if (rows.size > 7) 56f else 62f
        rows.forEachIndexed { idx, (k, v) ->
            canvas.drawText(k, 140f, y, rowKeyPaint)
            canvas.drawText(v, (w - 140).toFloat(), y, rowValPaint)
            if (idx < rows.lastIndex) {
                canvas.drawLine(140f, y + 20f, (w - 140).toFloat(), y + 20f, dividerPaint)
            }
            y += rowStep
        }

        // Verification QR Stamp
        val qrContent = "XMARKETS|${record.mpesaReceiptNumber.ifBlank { record.checkoutRequestId }}|NET=${record.netAmountKes}|GROSS=${record.grossAmountKes}|TO=${record.toPhone}"
        val qrBmp = generateQrBitmap(qrContent, 240, Color.parseColor("#0F172A"), Color.WHITE)
        if (qrBmp != null) {
            val qrBg = RectF(110f, 1106f, 374f, 1370f)
            canvas.drawRoundRect(
                qrBg, 28f, 28f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                }
            )
            canvas.drawRoundRect(
                qrBg, 28f, 28f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = Color.parseColor("#DCE3EC")
                }
            )
            canvas.drawBitmap(qrBmp, null, RectF(122f, 1118f, 362f, 1358f), Paint(Paint.FILTER_BITMAP_FLAG))
            qrBmp.recycle()
        }

        val verifyTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val verifyBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 24f
        }
        canvas.drawText("Verified Stamp", 412f, 1188f, verifyTitle)
        canvas.drawText("Scan QR to inspect receipt ID,", 412f, 1232f, verifyBody)
        canvas.drawText("gross total, net payout, and", 412f, 1266f, verifyBody)
        canvas.drawText("recipient phone reference.", 412f, 1300f, verifyBody)
        canvas.drawText("Ref: ${record.checkoutRequestId.take(26)}", 412f, 1346f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            textSize = 21f
        })

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("XMARKETS · Atherax Pay · www.x-markets.co.ke", w / 2f, 1434f, footerPaint)

        return bitmap
    }

    private fun renderBrandedQrCardBitmap(
        context: Context,
        phone: String,
        amountKes: Int?,
        note: String,
        qrPayload: String
    ): Bitmap {
        val w = 960
        val h = 1180
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        canvas.drawColor(Color.parseColor("#F6F7F9"))
        val cardRect = RectF(52f, 52f, (w - 52).toFloat(), (h - 52).toFloat())
        canvas.drawRoundRect(cardRect, 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFFFFF") })
        canvas.drawRoundRect(
            cardRect, 48f, 48f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.parseColor("#DCE3EC")
            }
        )

        val logo = runCatching { BitmapFactory.decodeResource(context.resources, R.drawable.ic_xmarkets_logo) }.getOrNull()
        if (logo != null) {
            val dest = RectF(w / 2f - 54f, 108f, w / 2f + 54f, 216f)
            val path = android.graphics.Path().apply { addRoundRect(dest, 24f, 24f, android.graphics.Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(logo, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            logo.recycle()
        }

        val centerTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 44f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("SCAN TO PAY · XMARKETS", w / 2f, 286f, centerTitle)

        val qrBg = RectF(200f, 340f, 760f, 900f)
        canvas.drawRoundRect(qrBg, 38f, 38f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F6F7F9") })
        val qrBmp = generateQrBitmap(qrPayload, 500, Color.parseColor("#0F172A"), Color.parseColor("#F6F7F9"))
        if (qrBmp != null) {
            canvas.drawBitmap(qrBmp, null, RectF(230f, 370f, 730f, 870f), Paint(Paint.FILTER_BITMAP_FLAG))
            qrBmp.recycle()
        }

        val phonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(phone, w / 2f, 976f, phonePaint)

        val detailLine = buildString {
            if (amountKes != null && amountKes > 0) {
                append(String.format(Locale.US, "KES %,d", amountKes))
            }
            if (note.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(note.take(28))
            }
        }
        if (detailLine.isNotEmpty()) {
            canvas.drawText(detailLine, w / 2f, 1028f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 28f
                textAlign = Paint.Align.CENTER
            })
        }
        canvas.drawText("www.x-markets.co.ke", w / 2f, 1086f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        })
        return bitmap
    }
}

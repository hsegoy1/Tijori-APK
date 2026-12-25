package com.tijori.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.tijori.app.data.fmtRs
import java.io.File
import java.io.FileOutputStream

/**
 * Generates minimal, high-contrast AMOLED PNG cards offline:
 *  - Minimal eSewa QR card: ONLY the bold person's name on top + exact scannable eSewa QR code.
 *  - BS-month Rent Settlement summary card ready for 1-tap share via WhatsApp/Viber.
 */
object QrCardHelper {

    fun buildEsewaPayload(phone: String, accountName: String): String {
        val cleanPhone = phone.filter { it.isDigit() }.takeLast(10).ifBlank { "9848032374" }
        val cleanName = accountName.replace("\"", "").trim().ifBlank { "Yogesh Paudel" }
        return """{"eSewa_id":"$cleanPhone","name":"$cleanName"}"""
    }

    fun generateMinimalEsewaQrCard(
        personName: String,
        esewaPhone: String,
        esewaName: String,
        qrSizePx: Int = 640
    ): Bitmap {
        val payload = buildEsewaPayload(esewaPhone, esewaName)
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, qrSizePx, qrSizePx, hints)
        val pixels = IntArray(qrSizePx * qrSizePx)
        for (y in 0 until qrSizePx) {
            val offset = y * qrSizePx
            for (x in 0 until qrSizePx) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        val qrBitmap = Bitmap.createBitmap(qrSizePx, qrSizePx, Bitmap.Config.ARGB_8888)
        qrBitmap.setPixels(pixels, 0, qrSizePx, 0, 0, qrSizePx, qrSizePx)

        val padX = 56
        val padTop = 64
        val padBottom = 56
        val headerH = 88
        val innerPad = 24
        val cardW = qrSizePx + innerPad * 2 + padX * 2
        val cardH = padTop + headerH + qrSizePx + innerPad * 2 + padBottom

        val out = Bitmap.createBitmap(cardW, cardH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F3EE")
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val title = personName.trim().ifBlank { esewaName }
        val textY = padTop + headerH * 0.56f
        canvas.drawText(title, cardW / 2f, textY, titlePaint)

        val rectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        val rectTop = (padTop + headerH).toFloat()
        val rect = RectF(
            padX.toFloat(),
            rectTop,
            (cardW - padX).toFloat(),
            rectTop + qrSizePx + innerPad * 2
        )
        canvas.drawRoundRect(rect, 36f, 36f, rectPaint)
        canvas.drawBitmap(qrBitmap, (padX + innerPad).toFloat(), rectTop + innerPad, null)
        return out
    }

    fun generateRentSummaryCard(
        bsYear: Int,
        monthlyRent: Double,
        paidTillLabel: String,
        remainingMonths: Int,
        remainingTotal: Double,
        advanceRs: Double,
        yearPaidTotal: Double
    ): Bitmap {
        val w = 900
        val h = 620
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#161A1E") }
        canvas.drawRoundRect(RectF(40f, 40f, (w - 40).toFloat(), (h - 40).toFloat()), 40f, 40f, cardPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#252C35")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(RectF(40f, 40f, (w - 40).toFloat(), (h - 40).toFloat()), 40f, 40f, borderPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#52B788")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F3EE")
            textSize = 48f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9399A3")
            textSize = 30f
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F3EE")
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }

        canvas.drawText("TIJORI · RENT LEDGER", 88f, 118f, accentPaint)
        canvas.drawText("BS $bsYear Summary", 88f, 178f, titlePaint)

        val rows = buildList {
            add("Monthly rent" to fmtRs(monthlyRent))
            add("Paid till" to paidTillLabel)
            add(
                (if (remainingMonths > 0) "Remaining ($remainingMonths mo)" else "Status") to
                    (if (remainingMonths > 0) fmtRs(remainingTotal) else "Up to date")
            )
            if (advanceRs > 0.5) add("Advance paid" to fmtRs(advanceRs))
            add("Total paid in BS $bsYear" to fmtRs(yearPaidTotal))
        }

        var y = 268f
        rows.forEach { (lbl, v) ->
            canvas.drawText(lbl, 88f, y, labelPaint)
            valPaint.color = when {
                lbl.startsWith("Remaining") -> Color.parseColor("#E07A55")
                lbl == "Status" || lbl.startsWith("Advance") -> Color.parseColor("#52B788")
                else -> Color.parseColor("#F5F3EE")
            }
            canvas.drawText(v, (w - 88).toFloat(), y, valPaint)
            y += 66f
        }
        return out
    }

    fun shareBitmap(context: Context, bitmap: Bitmap, fileName: String, shareTitle: String) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, shareTitle))
    }
}

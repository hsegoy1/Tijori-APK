package com.tijori.app.data

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

object PdfTextExtractor {
    @Volatile private var initialized = false

    fun ensureInit(context: Context) {
        if (!initialized) {
            try {
                PDFBoxResourceLoader.init(context.applicationContext)
                initialized = true
            } catch (ignored: Exception) {}
        }
    }

    fun extractTextFromUri(context: Context, uri: Uri, password: String = ""): String {
        ensureInit(context)
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val doc = if (password.isNotBlank()) PDDocument.load(stream, password) else PDDocument.load(stream)
            doc.use { pd ->
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                }
                return stripper.getText(pd).orEmpty()
            }
        }
        throw IllegalStateException("Could not open PDF file")
    }
}

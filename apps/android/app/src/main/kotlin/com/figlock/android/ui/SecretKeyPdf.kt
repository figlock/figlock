package com.figlock.android.ui

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.FileOutputStream
import java.io.IOException

/**
 * Writes the Secret Key [pdf] to [uri], the file the person picked, and wipes the bytes. False when the file could
 * not be written. The PDF holds the Secret Key, so it goes nowhere else: not the clipboard, not a log.
 */
fun writeSecretKeyPdf(
    context: Context,
    uri: Uri,
    pdf: ByteArray,
): Boolean =
    try {
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(pdf) } != null
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    } finally {
        pdf.fill(0)
    }

/** Hands the Secret Key [pdf] to Android's print dialog, which keeps it only until printing ends. */
fun printSecretKeyPdf(
    context: Context,
    jobName: String,
    pdf: ByteArray,
) {
    val manager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
    if (manager == null) {
        pdf.fill(0)
        return
    }
    manager.print(jobName, PdfPrintAdapter(jobName, pdf), null)
}

/** Prints one ready made PDF: reports one page, then copies the bytes to the print service. */
private class PdfPrintAdapter(
    private val name: String,
    private val pdf: ByteArray,
) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes?,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        val info =
            PrintDocumentInfo
                .Builder("$name.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(1)
                .build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback,
    ) {
        try {
            FileOutputStream(destination.fileDescriptor).use { it.write(pdf) }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (_: IOException) {
            callback.onWriteFailed(null)
        }
    }

    override fun onFinish() {
        pdf.fill(0)
    }
}

package com.figlock.android.ui

import android.content.Context
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/**
 * Scan the QR code a trusted device shows (Settings, Devices, Add device). Google's code scanner runs in its own
 * screen from Google Play services, so FigLock needs no camera permission and never sees the camera.
 * [onCode] gets the text of the QR code; [onFailed] is called when the scanner cannot start (no Play services).
 * Cancelling the scan does nothing.
 */
internal fun scanPairingCode(
    context: Context,
    onCode: (String) -> Unit,
    onFailed: () -> Unit,
) {
    val options =
        GmsBarcodeScannerOptions
            .Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
    GmsBarcodeScanning
        .getClient(context, options)
        .startScan()
        .addOnSuccessListener { barcode -> barcode.rawValue?.let(onCode) ?: onFailed() }
        .addOnFailureListener { error -> if (!isCancelled(error)) onFailed() }
}

private fun isCancelled(error: Exception): Boolean =
    (error as? MlKitException)?.errorCode == MlKitException.CODE_SCANNER_CANCELLED

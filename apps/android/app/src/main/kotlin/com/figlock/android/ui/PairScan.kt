package com.figlock.android.ui

import android.content.Context
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/**
 * Scan the QR code a trusted device shows (Settings, Devices, Add device). Google's code scanner runs in its own
 * screen from Google Play services, so FigLock needs no camera permission and never sees the camera.
 * The scanner is an optional Play services module. A phone that does not have it yet gets it fetched here before
 * the scan starts (the manifest also asks for it at install), instead of the scan closing at once.
 * [onCode] gets the text of the QR code; [onFailed] is called when the scanner cannot start (no Play services, or
 * the module could not be fetched). Cancelling the scan does nothing.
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
    val scanner = GmsBarcodeScanning.getClient(context, options)
    val installer = ModuleInstall.getClient(context)
    installer
        .areModulesAvailable(scanner)
        .addOnSuccessListener { available ->
            if (available.areModulesAvailable()) {
                startScan(scanner, onCode, onFailed)
            } else {
                fetchThenScan(installer, scanner, onCode, onFailed)
            }
        }.addOnFailureListener { onFailed() }
}

private fun fetchThenScan(
    installer: com.google.android.gms.common.moduleinstall.ModuleInstallClient,
    scanner: GmsBarcodeScanner,
    onCode: (String) -> Unit,
    onFailed: () -> Unit,
) {
    lateinit var listener: InstallStatusListener
    listener =
        InstallStatusListener { update ->
            when (update.installState) {
                InstallState.STATE_COMPLETED -> {
                    installer.unregisterListener(listener)
                    startScan(scanner, onCode, onFailed)
                }

                InstallState.STATE_FAILED, InstallState.STATE_CANCELED -> {
                    installer.unregisterListener(listener)
                    onFailed()
                }

                else -> {
                    Unit
                }
            }
        }
    val request =
        ModuleInstallRequest
            .newBuilder()
            .addApi(scanner)
            .setListener(listener)
            .build()
    installer
        .installModules(request)
        .addOnSuccessListener { response ->
            if (response.areModulesAlreadyInstalled()) {
                installer.unregisterListener(listener)
                startScan(scanner, onCode, onFailed)
            }
        }.addOnFailureListener {
            installer.unregisterListener(listener)
            onFailed()
        }
}

private fun startScan(
    scanner: GmsBarcodeScanner,
    onCode: (String) -> Unit,
    onFailed: () -> Unit,
) {
    scanner
        .startScan()
        .addOnSuccessListener { barcode -> barcode.rawValue?.let(onCode) ?: onFailed() }
        .addOnFailureListener { error -> if (!isCancelled(error)) onFailed() }
}

private fun isCancelled(error: Exception): Boolean =
    (error as? MlKitException)?.errorCode == MlKitException.CODE_SCANNER_CANCELLED

package com.figlock.android

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ML Kit (Google's code scanner behind "Scan QR code") finds its shared components at app start by listing component
 * registrars in the manifest and creating each one by reflection with its no-argument constructor. A release build
 * that strips those constructors makes ML Kit skip them silently, and the first tap on the button then crashed with a
 * NullPointerException inside the scanner (FIG-188). This creates every registrar the manifest lists the way ML Kit
 * does, so a missing keep rule fails CI instead of the scanner on a phone. The test names no library class, because
 * the test APK is shrunk separately from the app and R8 renames them.
 */
@RunWith(AndroidJUnit4::class)
class ComponentRegistrarSmokeTest {
    private val prefix = "com.google.firebase.components:"

    @Test
    fun everyComponentRegistrarInTheManifestCanBeCreated() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service =
            ComponentName(
                context.packageName,
                "com.google.mlkit.common.internal.MlKitComponentDiscoveryService",
            )
        val metaData =
            context.packageManager
                .getServiceInfo(service, PackageManager.GET_META_DATA)
                .metaData
        val registrars = metaData.keySet().filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }
        assertTrue("the manifest lists no ML Kit component registrars", registrars.isNotEmpty())
        val created = registrars.map { Class.forName(it).getDeclaredConstructor().newInstance() }
        assertEquals(registrars.size, created.size)
    }
}

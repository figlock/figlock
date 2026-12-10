package com.figlock.android.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VaultLogParseTest {
    private val device = "0123456789abcdef0123456789abcdef"

    @Test
    fun readsTheDeviceAndSequenceFromAnOpPath() {
        assertEquals(device to 7L, VaultLog.parse("log/$device/00000007.op"))
        assertEquals(device to 123456789L, VaultLog.parse("log/$device/123456789.op"))
    }

    @Test
    fun ignoresPathsThatAreNotOpFiles() {
        assertNull(VaultLog.parse("log/$device/00000007.tmp"))
        assertNull(VaultLog.parse("log/short/00000007.op"))
        assertNull(VaultLog.parse("devices/$device.json"))
        assertNull(VaultLog.parse("log/${device.uppercase()}/00000007.op"))
        assertNull(VaultLog.parse("log/$device/extra/00000007.op"))
        assertNull(VaultLog.parse("log/$device/99999999999999999999.op"))
    }
}

package com.dataspace.syncds.monitor

import android.content.SharedPreferences
import com.dataspace.syncds.monitor.core.security.VaultStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class VaultStorageTest {

    @Test
    fun `broken KeyStore or SharedPreferences does not crash VaultStorage`() {
        val brokenPrefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, _, _ ->
            throw SecurityException("Simulated KeyStore corruption")
        } as SharedPreferences

        val vault = VaultStorage.createWithBrokenKeyStoreForTest(brokenPrefs)
        vault.saveApiKey("srv1", "secret-key-1")
        assertEquals("secret-key-1", vault.getApiKey("srv1"))

        vault.deleteServerSecrets("srv1")
        assertNull(vault.getApiKey("srv1"))
    }
}

package com.dataspace.syncds.monitor

import com.dataspace.syncds.monitor.core.network.InviteCodec
import com.dataspace.syncds.monitor.core.security.SyncDsCrypto
import com.dataspace.syncds.monitor.core.security.VaultStorage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class EvolutionCryptoAndVaultTest {

    @Test
    fun `recovery key encrypts and decrypts vault backup and rejects wrong key`() {
        val key = SyncDsCrypto.generateRecoveryKey()
        val payload = """[{"id":"srv1","lanUrl":"http://192.168.1.10:8384"}]"""
        val sealed = SyncDsCrypto.encryptAesGcmWithRecoveryKey(key, payload)
        assertTrue(sealed.startsWith("AESV2:"))

        val decrypted = SyncDsCrypto.decryptAesGcmWithRecoveryKey(key, sealed)
        assertEquals(payload, decrypted)

        val wrongKey = SyncDsCrypto.generateRecoveryKey()
        assertNotEquals(key, wrongKey)
        assertNull(SyncDsCrypto.decryptAesGcmWithRecoveryKey(wrongKey, sealed))
    }

    @Test
    fun `xchacha20-poly1305 seals and opens clipboard payloads`() {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val plain = "https://secret.example/token?a=1".toByteArray(Charsets.UTF_8)
        val sealed = SyncDsCrypto.sealWithKey(key, plain)
        val opened = SyncDsCrypto.openWithKey(key, sealed)
        assertArrayEquals(plain, opened)
    }

    @Test
    fun `vault silent migration preserves existing servers backup across key rotation`() {
        val vault = VaultStorage.inMemoryForTest()
        val sampleJson = """[{"id":"pc-1","name":"MyPC"}]"""
        vault.saveServersBackup(sampleJson)
        vault.migrateLegacyVaultIfNeeded()

        val rk1 = vault.getOrCreateRecoveryKey()
        val bundle = vault.exportRecoveryBundle()
        assertEquals(sampleJson, SyncDsCrypto.decryptAesGcmWithRecoveryKey(rk1, bundle!!))

        val rk2 = vault.rotateRecoveryKey()
        assertNotEquals(rk1, rk2)
        val freshVault = VaultStorage.inMemoryForTest()
        assertEquals(sampleJson, freshVault.importRecoveryBundle(rk1, bundle))
    }

    @Test
    fun `isLanUrl accurately classifies RFC1918 ranges`() {
        assertTrue(InviteCodec.isLanUrl("http://10.0.0.5:8384"))
        assertTrue(InviteCodec.isLanUrl("https://172.16.0.1:8384"))
        assertTrue(InviteCodec.isLanUrl("http://172.31.255.1:8384"))
        assertFalse(InviteCodec.isLanUrl("https://172.32.0.1:8384"))
        assertTrue(InviteCodec.isLanUrl("http://192.168.8.101:8384"))
        assertTrue(InviteCodec.isLanUrl("http://desktop.local:8384"))
        assertFalse(InviteCodec.isLanUrl("https://demo.trycloudflare.com"))
    }
}

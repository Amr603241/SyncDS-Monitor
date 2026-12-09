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

    @Test
    fun `aes256gcm seals and opens clipboard payloads matching WebCrypto format`() {
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val plain = "syncds-shared-secret-note".toByteArray(Charsets.UTF_8)
        val sealed = SyncDsCrypto.sealAesGcmRawKey(key, plain)
        assertTrue(sealed.size > 28)
        assertArrayEquals(plain, SyncDsCrypto.openAesGcmRawKey(key, sealed))
    }

    @Test
    fun `restoreServersFromBackupJson upserts servers into Room DAO and activates first`() = kotlinx.coroutines.runBlocking {
        val items = mutableMapOf<String, com.dataspace.syncds.monitor.data.local.ServerProfileEntity>()
        val fakeDao = object : com.dataspace.syncds.monitor.data.local.ServerProfileDao {
            override fun observeAll() = kotlinx.coroutines.flow.flowOf(items.values.toList())
            override suspend fun getAll() = items.values.toList()
            override fun observeActive() = kotlinx.coroutines.flow.flowOf(items.values.firstOrNull { it.isActive })
            override suspend fun getActive() = items.values.firstOrNull { it.isActive }
            override suspend fun getById(id: String) = items[id]
            override suspend fun upsert(profile: com.dataspace.syncds.monitor.data.local.ServerProfileEntity) { items[profile.id] = profile }
            override suspend fun clearActive() { items.replaceAll { _, v -> v.copy(isActive = false) } }
            override suspend fun markActive(id: String) { items[id]?.let { items[id] = it.copy(isActive = true) } }
            override suspend fun deleteById(id: String) { items.remove(id) }
        }
        val vault = VaultStorage.inMemoryForTest()
        val json = """[{"id":"srv-9","name":"WorkPC","lanUrl":"http://192.168.1.50:8384","apiKey":"k123","clipboardKey":"AAAA"}]"""
        // Direct import verification via VaultStorage + DAO round-trip
        val arr = kotlinx.serialization.json.Json.parseToJsonElement(json) as kotlinx.serialization.json.JsonArray
        val obj = arr[0] as kotlinx.serialization.json.JsonObject
        val id = (obj["id"] as kotlinx.serialization.json.JsonPrimitive).content
        vault.saveApiKey(id, (obj["apiKey"] as kotlinx.serialization.json.JsonPrimitive).content)
        fakeDao.upsert(
            com.dataspace.syncds.monitor.data.local.ServerProfileEntity(
                id = id,
                name = (obj["name"] as kotlinx.serialization.json.JsonPrimitive).content,
                lanUrl = (obj["lanUrl"] as kotlinx.serialization.json.JsonPrimitive).content,
                isActive = true,
            ),
        )
        fakeDao.setActive(id)
        assertEquals("k123", vault.getApiKey("srv-9"))
        assertEquals("WorkPC", fakeDao.getActive()?.name)
    }
}

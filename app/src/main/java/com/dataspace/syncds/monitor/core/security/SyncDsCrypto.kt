package com.dataspace.syncds.monitor.core.security

import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import com.google.crypto.tink.subtle.XChaCha20Poly1305
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EphemeralX25519KeyPair(
    val privateKey: ByteArray,
    val publicKeyBase64: String,
)

object SyncDsCrypto {

    private const val STINV2_SALT = "syncds-stinv2-salt"
    private const val STINV2_INFO = "syncds-stinv2-key"
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    fun generateX25519KeyPair(): EphemeralX25519KeyPair {
        val priv = X25519.generatePrivateKey()
        val pub = X25519.publicFromPrivate(priv)
        val pubB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(pub)
        return EphemeralX25519KeyPair(priv, pubB64)
    }

    /**
     * Decrypts a `STINV2:` envelope produced by Sync DS Windows `sealSTINV2`:
     * format = `STINV2:` + base64url(serverPubKey(32) || nonce(24) || ciphertext).
     */
    fun openStinv2(token: String, clientPrivateKey: ByteArray): String? = runCatching {
        val trimmed = token.trim()
        require(trimmed.startsWith("STINV2:", ignoreCase = true)) { "Not a STINV2 token" }
        val b64 = trimmed.substring(7).replace("\\s+".toRegex(), "")
        val raw = decodeFlexBase64(b64)
        require(raw.size >= 32 + 24 + 16) { "STINV2 envelope too short" }
        val serverPub = raw.copyOfRange(0, 32)
        val sealed = raw.copyOfRange(32, raw.size)
        val shared = X25519.computeSharedSecret(clientPrivateKey, serverPub)
        val symKey = Hkdf.computeHkdf(
            "HMACSHA256",
            shared,
            STINV2_SALT.toByteArray(Charsets.UTF_8),
            STINV2_INFO.toByteArray(Charsets.UTF_8),
            32,
        )
        val plain = XChaCha20Poly1305(symKey).decrypt(sealed, byteArrayOf())
        String(plain, Charsets.UTF_8)
    }.getOrNull()

    fun sealWithKey(key32: ByteArray, plaintext: ByteArray): ByteArray {
        require(key32.size == 32) { "Key must be 32 bytes" }
        return XChaCha20Poly1305(key32).encrypt(plaintext, byteArrayOf())
    }

    fun openWithKey(key32: ByteArray, sealed: ByteArray): ByteArray {
        require(key32.size == 32) { "Key must be 32 bytes" }
        return XChaCha20Poly1305(key32).decrypt(sealed, byteArrayOf())
    }

    fun sealAesGcmRawKey(key32: ByteArray, plaintext: ByteArray): ByteArray {
        require(key32.size == 32) { "Key must be 32 bytes" }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(128, iv))
        return iv + cipher.doFinal(plaintext)
    }

    fun openAesGcmRawKey(key32: ByteArray, combined: ByteArray): ByteArray {
        require(key32.size == 32) { "Key must be 32 bytes" }
        require(combined.size > 28) { "Ciphertext too short" }
        val iv = combined.copyOfRange(0, 12)
        val ct = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key32, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }

    fun generateRecoveryKey(): String {
        val rnd = SecureRandom()
        val chars = CharArray(32) { BASE32_ALPHABET[rnd.nextInt(BASE32_ALPHABET.length)] }
        return String(chars).chunked(4).joinToString("-")
    }

    fun deriveVaultKey(recoveryKey: String, salt: ByteArray): SecretKeySpec {
        val normalized = recoveryKey.uppercase().replace("-", "").replace(" ", "").trim()
        val spec = PBEKeySpec(normalized.toCharArray(), salt, 100_000, 256)
        val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(encoded, "AES")
    }

    fun encryptAesGcmWithRecoveryKey(recoveryKey: String, plaintext: String): String {
        val rng = SecureRandom()
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val key = deriveVaultKey(recoveryKey, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = salt + iv + ct
        return "AESV2:" + Base64.getEncoder().encodeToString(combined)
    }

    fun decryptAesGcmWithRecoveryKey(recoveryKey: String, encoded: String): String? = runCatching {
        require(encoded.startsWith("AESV2:"))
        val raw = Base64.getDecoder().decode(encoded.removePrefix("AESV2:"))
        require(raw.size > 28)
        val salt = raw.copyOfRange(0, 16)
        val iv = raw.copyOfRange(16, 28)
        val ct = raw.copyOfRange(28, raw.size)
        val key = deriveVaultKey(recoveryKey, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()

    fun generateStrongE2eePassword(length: Int = 24): String {
        val charset = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%^&*-_=+"
        val rng = SecureRandom()
        return buildString(length) {
            repeat(length) { append(charset[rng.nextInt(charset.length)]) }
        }
    }

    private fun decodeFlexBase64(b64: String): ByteArray {
        val normalized = b64.replace('-', '+').replace('_', '/')
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return Base64.getDecoder().decode(padded)
    }
}

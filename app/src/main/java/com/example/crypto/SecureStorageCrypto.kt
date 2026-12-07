package com.example.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed AES-256-GCM storage crypto helper using AndroidKeyStore.
 * Uses ENCv1:<iv_b64>:<ciphertext_b64> framing, supports seamless legacy plaintext
 * read passthrough during migration, and fails closed on tampered/corrupt ciphertexts.
 */
class SecureStorageCrypto private constructor(
  private val keyProvider: () -> SecretKey,
) {
  internal constructor(testSecretKey: SecretKey) : this({ testSecretKey })

  private val random = SecureRandom()

  fun isEncrypted(stored: String?): Boolean =
    !stored.isNullOrBlank() && stored.startsWith(ENVELOPE_PREFIX)

  fun encrypt(plaintext: String): String {
    if (plaintext.isBlank()) return ""
    return runCatching {
      val key = keyProvider()
      val iv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
      val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
      "$ENVELOPE_PREFIX${encodeBase64(iv)}:${encodeBase64(encrypted)}"
    }.getOrDefault("")
  }

  fun decrypt(stored: String): String {
    if (stored.isBlank()) return ""
    if (!stored.startsWith(ENVELOPE_PREFIX)) {
      // Backwards-compatible passthrough for legacy unencrypted entries prior to migration.
      return stored
    }
    return runCatching {
      val body = stored.removePrefix(ENVELOPE_PREFIX)
      val sep = body.indexOf(':')
      if (sep <= 0 || sep >= body.lastIndex) return ""
      val iv = decodeBase64(body.substring(0, sep)) ?: return ""
      val ciphertext = decodeBase64(body.substring(sep + 1)) ?: return ""
      if (iv.size != GCM_IV_BYTES || ciphertext.isEmpty()) return ""
      val key = keyProvider()
      val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      val plainBytes = cipher.doFinal(ciphertext)
      plainBytes.toString(Charsets.UTF_8)
    }.getOrDefault("")
  }

  companion object {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "kaibacell_datastore_master_v1"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENVELOPE_PREFIX = "ENCv1:"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    @Volatile
    private var defaultInstance: SecureStorageCrypto? = null

    fun default(): SecureStorageCrypto {
      return defaultInstance ?: synchronized(this) {
        defaultInstance ?: SecureStorageCrypto { getOrCreateAndroidKeyStoreKey() }.also {
          defaultInstance = it
        }
      }
    }

    @Synchronized
    private fun getOrCreateAndroidKeyStoreKey(): SecretKey {
      val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
      if (existing != null) return existing

      val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
      val spec = KeyGenParameterSpec.Builder(
        KEY_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build()
      keyGenerator.init(spec)
      return keyGenerator.generateKey()
    }

    private const val B64_ALPHABET =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private val B64_INV = IntArray(128) { -1 }.apply {
      for (i in B64_ALPHABET.indices) {
        this[B64_ALPHABET[i].code] = i
      }
    }

    internal fun encodeBase64(input: ByteArray): String {
      if (input.isEmpty()) return ""
      val sb = StringBuilder(((input.size + 2) / 3) * 4)
      var i = 0
      while (i < input.size) {
        val b0 = input[i++].toInt() and 0xFF
        val hasB1 = i < input.size
        val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
        val hasB2 = i < input.size
        val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0

        sb.append(B64_ALPHABET[(b0 ushr 2) and 0x3F])
        sb.append(B64_ALPHABET[((b0 and 0x03) shl 4) or ((b1 ushr 4) and 0x0F)])
        sb.append(if (hasB1) B64_ALPHABET[((b1 and 0x0F) shl 2) or ((b2 ushr 6) and 0x03)] else '=')
        sb.append(if (hasB2) B64_ALPHABET[b2 and 0x3F] else '=')
      }
      return sb.toString()
    }

    internal fun decodeBase64(input: String): ByteArray? {
      if (input.isEmpty() || input.length % 4 != 0) return null
      val out = ByteArrayOutputStream((input.length / 4) * 3)
      var i = 0
      while (i < input.length) {
        val c0 = input[i++]
        val c1 = input[i++]
        val c2 = input[i++]
        val c3 = input[i++]
        if (c0.code >= 128 || c1.code >= 128 || c2.code >= 128 || c3.code >= 128) return null
        val v0 = B64_INV[c0.code]
        val v1 = B64_INV[c1.code]
        if (v0 < 0 || v1 < 0) return null
        val pad2 = c2 == '='
        val pad3 = c3 == '='
        if (pad2 && !pad3) return null
        val v2 = if (pad2) 0 else B64_INV[c2.code].also { if (it < 0) return null }
        val v3 = if (pad3) 0 else B64_INV[c3.code].also { if (it < 0) return null }

        out.write((v0 shl 2) or (v1 ushr 4))
        if (!pad2) out.write(((v1 and 0x0F) shl 4) or (v2 ushr 2))
        if (!pad3) out.write(((v2 and 0x03) shl 6) or v3)
      }
      return out.toByteArray()
    }
  }
}

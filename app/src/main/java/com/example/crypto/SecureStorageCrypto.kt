package com.example.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed AES-256-GCM storage crypto helper using AndroidKeyStore.
 * Uses ENCv1:<iv_b64>:<ciphertext_b64> framing, supports seamless legacy plaintext
 * read passthrough during migration, bounds Keystore binder calls with a timeout,
 * automatically recovers via a private no-backup AES-256 key when Keystore fails or hangs,
 * and fails closed on tampered/corrupt ciphertexts or broken injected test keys.
 */
class SecureStorageCrypto private constructor(
  private val keyProvider: () -> SecretKey,
  private val isDefaultAndroidKeyStore: Boolean = false,
) {
  internal constructor(testSecretKey: SecretKey) : this({ testSecretKey }, isDefaultAndroidKeyStore = false)

  private val random = SecureRandom()

  internal fun isDefaultKeystoreBackend(): Boolean = isDefaultAndroidKeyStore

  internal fun switchToPrivateFallbackKey(): Boolean {
    if (!isDefaultAndroidKeyStore) return false
    val dir = appNoBackupDir ?: return false
    forcePrivateFallbackKey = true
    return runCatching { getOrCreatePrivateFallbackKey(dir) }.isSuccess
  }

  fun isEncrypted(stored: String?): Boolean =
    !stored.isNullOrBlank() && stored.startsWith(ENVELOPE_PREFIX)

  fun encrypt(plaintext: String): String {
    if (plaintext.isBlank()) return ""
    val firstAttempt = if (isDefaultAndroidKeyStore && !forcePrivateFallbackKey) {
      runWithKeystoreTimeout { encryptWithKey(plaintext, keyProvider()) }
    } else {
      runCatching { encryptWithKey(plaintext, keyProvider()) }
    }
    if (firstAttempt.isSuccess) return firstAttempt.getOrThrow()

    if (isDefaultAndroidKeyStore) {
      Log.w(TAG, "Primary Keystore encrypt failed: ${firstAttempt.exceptionOrNull()?.message}")
      resetAndroidKeyStoreKey()
      val retry = if (!forcePrivateFallbackKey) {
        runWithKeystoreTimeout { encryptWithKey(plaintext, keyProvider()) }
      } else {
        runCatching { encryptWithKey(plaintext, keyProvider()) }
      }
      if (retry.isSuccess) return retry.getOrThrow()

      val dir = appNoBackupDir
      if (dir != null) {
        Log.w(TAG, "Switching to private AES-256 fallback key after Keystore cipher failure")
        forcePrivateFallbackKey = true
        val fallbackAttempt = runCatching {
          encryptWithKey(plaintext, getOrCreatePrivateFallbackKey(dir))
        }
        if (fallbackAttempt.isSuccess) return fallbackAttempt.getOrThrow()
      }
    }
    return ""
  }

  private fun encryptWithKey(plaintext: String, key: SecretKey): String {
    val iv = ByteArray(GCM_IV_BYTES).also { random.nextBytes(it) }
    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    return "$ENVELOPE_PREFIX${encodeBase64(iv)}:${encodeBase64(encrypted)}"
  }

  fun decrypt(stored: String): String {
    if (stored.isBlank()) return ""
    if (!stored.startsWith(ENVELOPE_PREFIX)) {
      // Backwards-compatible passthrough for legacy unencrypted entries prior to migration.
      return stored
    }
    val parsed = parseEnvelope(stored) ?: return ""
    val (iv, ciphertext) = parsed

    val primary = if (isDefaultAndroidKeyStore && !forcePrivateFallbackKey) {
      runWithKeystoreTimeout { decryptWithKey(iv, ciphertext, keyProvider()) }
    } else {
      runCatching { decryptWithKey(iv, ciphertext, keyProvider()) }
    }
    if (primary.isSuccess) return primary.getOrThrow()

    if (isDefaultAndroidKeyStore) {
      val dir = appNoBackupDir
      if (dir != null) {
        val fallback = runCatching {
          decryptWithKey(iv, ciphertext, getOrCreatePrivateFallbackKey(dir))
        }
        if (fallback.isSuccess) return fallback.getOrThrow()
      }
    }
    return ""
  }

  private fun parseEnvelope(stored: String): Pair<ByteArray, ByteArray>? {
    val body = stored.removePrefix(ENVELOPE_PREFIX)
    val sep = body.indexOf(':')
    if (sep <= 0 || sep >= body.lastIndex) return null
    val iv = decodeBase64(body.substring(0, sep)) ?: return null
    val ciphertext = decodeBase64(body.substring(sep + 1)) ?: return null
    if (iv.size != GCM_IV_BYTES || ciphertext.isEmpty()) return null
    return iv to ciphertext
  }

  private fun decryptWithKey(iv: ByteArray, ciphertext: ByteArray, key: SecretKey): String {
    val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    val plainBytes = cipher.doFinal(ciphertext)
    return plainBytes.toString(Charsets.UTF_8)
  }

  companion object {
    private const val TAG = "SecureStorageCrypto"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "kaibacell_datastore_master_v1"
    private const val FALLBACK_KEY_FILE = ".kaiba_storage_master.key"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val ENVELOPE_PREFIX = "ENCv1:"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val KEYSTORE_TIMEOUT_MS = 5_000L

    private val keystoreExecutor = Executors.newCachedThreadPool { runnable ->
      Thread(runnable, "kaiba-keystore-io").apply { isDaemon = true }
    }

    @Volatile
    private var defaultInstance: SecureStorageCrypto? = null

    @Volatile
    private var appNoBackupDir: File? = null

    @Volatile
    private var cachedFallbackKey: SecretKey? = null

    @Volatile
    private var forcePrivateFallbackKey: Boolean = false

    fun initAppContext(context: Context) {
      if (appNoBackupDir == null) {
        appNoBackupDir = runCatching { context.applicationContext.noBackupFilesDir }.getOrNull()
          ?: runCatching { context.applicationContext.filesDir }.getOrNull()
      }
    }

    fun forContext(context: Context): SecureStorageCrypto {
      initAppContext(context)
      return default()
    }

    fun default(): SecureStorageCrypto {
      return defaultInstance ?: synchronized(this) {
        defaultInstance ?: SecureStorageCrypto(
          keyProvider = { getOrCreateAndroidKeyStoreKey() },
          isDefaultAndroidKeyStore = true,
        ).also {
          defaultInstance = it
        }
      }
    }

    private fun <T> runWithKeystoreTimeout(block: () -> T): Result<T> {
      val future = keystoreExecutor.submit(Callable { block() })
      return try {
        Result.success(future.get(KEYSTORE_TIMEOUT_MS, TimeUnit.MILLISECONDS))
      } catch (t: Throwable) {
        future.cancel(true)
        Result.failure(t)
      }
    }

    private fun resetAndroidKeyStoreKey() {
      runWithKeystoreTimeout {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
          keyStore.deleteEntry(KEY_ALIAS)
        }
      }
    }

    private fun getOrCreateAndroidKeyStoreKey(): SecretKey {
      val dir = appNoBackupDir
      if (forcePrivateFallbackKey && dir != null) {
        return getOrCreatePrivateFallbackKey(dir)
      }

      val keyStoreResult = runWithKeystoreTimeout {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = runCatching { keyStore.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
        if (existing != null) return@runWithKeystoreTimeout existing

        if (runCatching { keyStore.containsAlias(KEY_ALIAS) }.getOrDefault(false)) {
          runCatching { keyStore.deleteEntry(KEY_ALIAS) }
        }
        generateAndroidKeyStoreKey(keyBits = 256).getOrElse {
          generateAndroidKeyStoreKey(keyBits = 128).getOrThrow()
        }
      }
      if (keyStoreResult.isSuccess) return keyStoreResult.getOrThrow()

      Log.w(TAG, "AndroidKeyStore key provider failed/timed out: ${keyStoreResult.exceptionOrNull()?.message}")
      if (dir != null) {
        forcePrivateFallbackKey = true
        return getOrCreatePrivateFallbackKey(dir)
      }
      throw keyStoreResult.exceptionOrNull() ?: IllegalStateException("AndroidKeyStore unavailable")
    }

    private fun generateAndroidKeyStoreKey(keyBits: Int): Result<SecretKey> = runCatching {
      val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
      val spec = KeyGenParameterSpec.Builder(
        KEY_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
      )
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(keyBits)
        .build()
      keyGenerator.init(spec)
      keyGenerator.generateKey()
    }

    @Synchronized
    private fun getOrCreatePrivateFallbackKey(dir: File): SecretKey {
      cachedFallbackKey?.let { return it }
      if (!dir.exists()) dir.mkdirs()
      val file = File(dir, FALLBACK_KEY_FILE)
      if (file.exists()) {
        val decoded = runCatching {
          decodeBase64(file.readText(Charsets.UTF_8).trim())
        }.getOrNull()
        if (decoded != null && (decoded.size == 32 || decoded.size == 16)) {
          return SecretKeySpec(decoded, "AES").also { cachedFallbackKey = it }
        }
      }
      val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
      val generated = keyGen.generateKey()
      runCatching {
        file.writeText(encodeBase64(generated.encoded), Charsets.UTF_8)
        file.setReadable(false, false)
        file.setReadable(true, true)
        file.setWritable(false, false)
        file.setWritable(true, true)
      }
      return SecretKeySpec(generated.encoded, "AES").also { cachedFallbackKey = it }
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

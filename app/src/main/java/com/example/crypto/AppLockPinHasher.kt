package com.example.crypto

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Salted SHA-256 PIN hashing helper for App Lock.
 * Stored format: "PINv1:<hex_salt>:<hex_sha256>"
 */
object AppLockPinHasher {
  private const val PREFIX = "PINv1:"
  private const val SALT_BYTES = 16
  private val secureRandom = SecureRandom()

  fun isValidPinFormat(pin: String): Boolean {
    val trimmed = pin.trim()
    return trimmed.length in 4..12 && trimmed.all { it.isDigit() }
  }

  fun hashPin(pin: String, saltBytes: ByteArray? = null): String {
    val cleanPin = pin.trim()
    require(cleanPin.isNotEmpty()) { "PIN cannot be blank" }
    val salt = saltBytes ?: ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
    val saltHex = toHex(salt)
    val digestHex = sha256Hex("$saltHex:$cleanPin")
    return "$PREFIX$saltHex:$digestHex"
  }

  fun verifyPin(pin: String, storedHash: String): Boolean {
    val cleanPin = pin.trim()
    if (cleanPin.isEmpty() || !storedHash.startsWith(PREFIX)) return false
    val body = storedHash.removePrefix(PREFIX)
    val sep = body.indexOf(':')
    if (sep <= 0 || sep >= body.lastIndex) return false
    val saltHex = body.substring(0, sep)
    val expectedHex = body.substring(sep + 1)
    val actualHex = sha256Hex("$saltHex:$cleanPin")
    return constantTimeEquals(expectedHex, actualHex)
  }

  private fun sha256Hex(input: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    return toHex(digest)
  }

  private fun toHex(bytes: ByteArray): String {
    val hexChars = "0123456789abcdef"
    val sb = StringBuilder(bytes.size * 2)
    for (b in bytes) {
      val v = b.toInt() and 0xFF
      sb.append(hexChars[v ushr 4])
      sb.append(hexChars[v and 0x0F])
    }
    return sb.toString()
  }

  private fun constantTimeEquals(a: String, b: String): Boolean {
    if (a.length != b.length) return false
    var diff = 0
    for (i in a.indices) {
      diff = diff or (a[i].code xor b[i].code)
    }
    return diff == 0
  }
}

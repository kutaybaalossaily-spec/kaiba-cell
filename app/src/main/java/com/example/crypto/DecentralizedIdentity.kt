package com.example.crypto

import android.util.Base64
import com.example.signaling.safeString
import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class LocalCryptoIdentity(
  val peerId: String,
  val publicKeyBase64: String,
  val privateKeyBase64: String,
)

data class DecodedPeerCard(
  val peerId: String,
  val displayName: String,
  val alias: String = "",
  val publicKeyBase64: String = "",
)

data class DecodedSwarmInvite(
  val groupId: String,
  val title: String = "",
  val cellKey: String = "",
  val adminPeerId: String = "",
  val adminName: String = "",
  val adminPublicKey: String = "",
)

data class EncryptedEnvelope(
  val ivBase64: String,
  val cipherBase64: String,
)

object DecentralizedIdentityCrypto {
  private const val CARD_PREFIX = "MRSL-PEER:"
  private const val GCM_TAG_BITS = 128
  private val HEX_40_REGEX = Regex("^[0-9a-fA-F]{40}$")

  fun generateIdentity(): LocalCryptoIdentity {
    val generator = KeyPairGenerator.getInstance("EC")
    generator.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
    val keyPair: KeyPair = generator.generateKeyPair()
    val pubB64 = Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP)
    val privB64 = Base64.encodeToString(keyPair.private.encoded, Base64.NO_WRAP)
    val peerId = derivePeerId(keyPair.public.encoded)
    return LocalCryptoIdentity(
      peerId = peerId,
      publicKeyBase64 = pubB64,
      privateKeyBase64 = privB64,
    )
  }

  fun derivePeerId(publicKeyEncoded: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyEncoded)
    return digest.take(20).joinToString("") { "%02x".format(it) }
  }

  fun shortPeerId(peerId: String): String {
    return if (peerId.length > 14) {
      "${peerId.take(8)}…${peerId.takeLast(6)}"
    } else peerId
  }

  fun isValid40HexPeerId(input: String): Boolean = HEX_40_REGEX.matches(input.trim())

  fun sign(privateKeyBase64: String, data: ByteArray): String {
    val privKey = decodePrivateKey(privateKeyBase64)
    val sig = Signature.getInstance("SHA256withECDSA")
    sig.initSign(privKey)
    sig.update(data)
    return Base64.encodeToString(sig.sign(), Base64.NO_WRAP)
  }

  fun verify(publicKeyBase64: String, data: ByteArray, signatureBase64: String): Boolean {
    return runCatching {
      val pubKey = decodePublicKey(publicKeyBase64)
      val sig = Signature.getInstance("SHA256withECDSA")
      sig.initVerify(pubKey)
      sig.update(data)
      sig.verify(Base64.decode(signatureBase64, Base64.NO_WRAP))
    }.getOrDefault(false)
  }

  fun encryptForPeer(
    myPrivateKeyBase64: String,
    peerPublicKeyBase64: String,
    plaintext: ByteArray,
  ): EncryptedEnvelope? {
    return runCatching {
      val sharedKey = deriveSharedAesKey(myPrivateKeyBase64, peerPublicKeyBase64)
      val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.ENCRYPT_MODE, sharedKey, GCMParameterSpec(GCM_TAG_BITS, iv))
      val encrypted = cipher.doFinal(plaintext)
      EncryptedEnvelope(
        ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
        cipherBase64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
      )
    }.getOrNull()
  }

  fun decryptFromPeer(
    myPrivateKeyBase64: String,
    peerPublicKeyBase64: String,
    ivBase64: String,
    cipherBase64: String,
  ): ByteArray? {
    return runCatching {
      val sharedKey = deriveSharedAesKey(myPrivateKeyBase64, peerPublicKeyBase64)
      val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
      val ciphertext = Base64.decode(cipherBase64, Base64.NO_WRAP)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, sharedKey, GCMParameterSpec(GCM_TAG_BITS, iv))
      cipher.doFinal(ciphertext)
    }.getOrNull()
  }

  fun encodePeerCard(
    peerId: String,
    displayName: String,
    alias: String = "",
    publicKeyBase64: String,
  ): String {
    val json = JSONObject().apply {
      put("peerId", peerId)
      put("name", displayName)
      if (alias.isNotBlank()) put("alias", alias)
      put("pubKey", publicKeyBase64)
    }.toString()
    val b64 = Base64.encodeToString(
      json.toByteArray(Charsets.UTF_8),
      Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
    )
    return "$CARD_PREFIX$b64"
  }

  fun buildInviteLink(
    peerId: String,
    displayName: String = "",
    alias: String = "",
  ): String {
    val cleanId = peerId.trim().lowercase()
    val params = mutableListOf("id=${java.net.URLEncoder.encode(cleanId, "UTF-8")}")
    if (displayName.isNotBlank()) {
      params += "name=${java.net.URLEncoder.encode(displayName.trim(), "UTF-8")}"
    }
    if (alias.isNotBlank()) {
      params += "alias=${java.net.URLEncoder.encode(alias.trim(), "UTF-8")}"
    }
    return "https://kaibacell.app/add?${params.joinToString("&")}"
  }

  fun buildSwarmInviteLink(
    groupId: String,
    title: String = "",
    cellKey: String = "",
    adminPeerId: String = "",
    adminName: String = "",
  ): String {
    val cleanId = groupId.trim()
    val params = mutableListOf("id=${java.net.URLEncoder.encode(cleanId, "UTF-8")}")
    if (title.isNotBlank()) {
      params += "title=${java.net.URLEncoder.encode(title.trim(), "UTF-8")}"
    }
    if (cellKey.isNotBlank()) {
      params += "cell=${java.net.URLEncoder.encode(cellKey.trim(), "UTF-8")}"
    }
    if (adminPeerId.isNotBlank()) {
      params += "admin=${java.net.URLEncoder.encode(adminPeerId.trim().lowercase(), "UTF-8")}"
    }
    if (adminName.isNotBlank()) {
      params += "adminName=${java.net.URLEncoder.encode(adminName.trim(), "UTF-8")}"
    }
    return "kaibacell://join?${params.joinToString("&")}"
  }

  fun isSwarmJoinUri(rawInput: String): Boolean {
    val trimmed = rawInput.trim().lowercase()
    return trimmed.startsWith("kaibacell://join") ||
      trimmed.startsWith("https://kaibacell.app/join") ||
      trimmed.startsWith("http://kaibacell.app/join")
  }

  fun decodeSwarmInviteLink(rawInput: String): Result<DecodedSwarmInvite> = runCatching {
    val trimmed = rawInput.trim()
    require(isSwarmJoinUri(trimmed)) { "رابط الانضمام للمجموعة غير صالح" }
    val uri = java.net.URI(trimmed)
    val queryPairs = (uri.rawQuery ?: "")
      .split("&")
      .mapNotNull { part ->
        val idx = part.indexOf('=')
        if (idx <= 0) null
        else {
          val k = java.net.URLDecoder.decode(part.substring(0, idx), "UTF-8")
          val v = java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
          k to v
        }
      }
      .toMap()
    val groupId = queryPairs["id"].orEmpty().trim()
    require(groupId.isNotEmpty()) { "رابط المجموعة لا يحتوي على معرّف صالح" }
    DecodedSwarmInvite(
      groupId = groupId,
      title = queryPairs["title"].orEmpty().trim(),
      cellKey = queryPairs["cell"].orEmpty().trim(),
      adminPeerId = queryPairs["admin"].orEmpty().trim().lowercase(),
      adminName = queryPairs["adminName"].orEmpty().trim(),
      adminPublicKey = queryPairs["pubKey"].orEmpty().trim(),
    )
  }

  fun decodePeerCard(rawInput: String): Result<DecodedPeerCard> = runCatching {
    val trimmed = rawInput.trim()
    require(trimmed.isNotEmpty()) { "يرجى إدخال معرّف النظير (40 خانة) أو بطاقته" }
    when {
      trimmed.startsWith("https://kaibacell.app/", ignoreCase = true) ||
        trimmed.startsWith("http://kaibacell.app/", ignoreCase = true) ||
        trimmed.startsWith("kaibacell://", ignoreCase = true) -> {
        decodeInviteUri(trimmed)
      }
      trimmed.startsWith(CARD_PREFIX) -> {
        val b64 = trimmed.removePrefix(CARD_PREFIX).trim()
        val json = Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
          .toString(Charsets.UTF_8)
        val obj = JSONObject(json)
        val peerId = obj.safeString("peerId").trim().lowercase()
        require(peerId.isNotEmpty()) { "معرّف النظير مفقود في البطاقة" }
        DecodedPeerCard(
          peerId = peerId,
          displayName = obj.safeString("name", "نظير Kaiba Cell"),
          alias = obj.safeString("alias", ""),
          publicKeyBase64 = obj.safeString("pubKey", ""),
        )
      }
      trimmed.startsWith("{") -> {
        val obj = JSONObject(trimmed)
        val peerId = obj.safeString("peerId").trim().lowercase()
        require(peerId.isNotEmpty()) { "معرّف النظير مفقود" }
        DecodedPeerCard(
          peerId = peerId,
          displayName = obj.safeString("name", "نظير Kaiba Cell"),
          alias = obj.safeString("alias", ""),
          publicKeyBase64 = obj.safeString("pubKey", ""),
        )
      }
      isValid40HexPeerId(trimmed) -> {
        DecodedPeerCard(
          peerId = trimmed.lowercase(),
          displayName = "نظير ${trimmed.take(6).lowercase()}",
          alias = "",
          publicKeyBase64 = "",
        )
      }
      trimmed.startsWith("@") && trimmed.length >= 3 -> {
        val cleanAlias = trimmed.removePrefix("@").trim()
        val derived = MessageDigest.getInstance("SHA-256")
          .digest(cleanAlias.lowercase().toByteArray(Charsets.UTF_8))
          .take(20)
          .joinToString("") { "%02x".format(it) }
        DecodedPeerCard(
          peerId = derived,
          displayName = cleanAlias,
          alias = cleanAlias,
          publicKeyBase64 = "",
        )
      }
      else -> error("أدخل معرّفاً من 40 خانة سداسية عشرية أو @اسم_مستعار أو رابط دعوة أو بطاقة MRSL-PEER")
    }
  }

  private fun decodeInviteUri(uriString: String): DecodedPeerCard {
    val uri = java.net.URI(uriString.trim())
    val queryPairs = (uri.rawQuery ?: "")
      .split("&")
      .mapNotNull { part ->
        val idx = part.indexOf('=')
        if (idx <= 0) null
        else {
          val k = java.net.URLDecoder.decode(part.substring(0, idx), "UTF-8")
          val v = java.net.URLDecoder.decode(part.substring(idx + 1), "UTF-8")
          k to v
        }
      }
      .toMap()

    val cardParam = queryPairs["card"].orEmpty().trim()
    if (cardParam.isNotEmpty()) {
      return decodePeerCard(cardParam).getOrThrow()
    }

    val rawId = queryPairs["id"].orEmpty().trim()
    require(rawId.isNotEmpty()) { "رابط الدعوة لا يحتوي على معرّف صالح" }

    val baseDecoded = decodePeerCard(rawId).getOrThrow()
    val queryName = queryPairs["name"].orEmpty().trim()
    val queryAlias = queryPairs["alias"].orEmpty().trim()
    val queryPubKey = queryPairs["pubKey"].orEmpty().trim()
    return baseDecoded.copy(
      displayName = queryName.ifBlank { baseDecoded.displayName },
      alias = queryAlias.ifBlank { baseDecoded.alias },
      publicKeyBase64 = queryPubKey.ifBlank { baseDecoded.publicKeyBase64 },
    )
  }

  private fun deriveSharedAesKey(
    myPrivateKeyBase64: String,
    peerPublicKeyBase64: String,
  ): SecretKeySpec {
    val priv = decodePrivateKey(myPrivateKeyBase64)
    val pub = decodePublicKey(peerPublicKeyBase64)
    val agreement = KeyAgreement.getInstance("ECDH")
    agreement.init(priv)
    agreement.doPhase(pub, true)
    val secret = agreement.generateSecret()
    val aesBytes = MessageDigest.getInstance("SHA-256").digest(secret)
    return SecretKeySpec(aesBytes, "AES")
  }

  private fun decodePublicKey(b64: String): PublicKey {
    val bytes = Base64.decode(b64, Base64.NO_WRAP)
    return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
  }

  private fun decodePrivateKey(b64: String): PrivateKey {
    val bytes = Base64.decode(b64, Base64.NO_WRAP)
    return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))
  }
}

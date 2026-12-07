package com.example.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.crypto.AppLockPinHasher
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.crypto.LocalCryptoIdentity
import com.example.crypto.SecureStorageCrypto
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.BlockedPeer
import com.example.model.DecentralizedPeer
import com.example.model.DecentralizedRelayNode
import com.example.model.IceServerSettings
import com.example.model.NotificationSettingsState
import com.example.model.PresenceStatus
import com.example.signaling.safeBoolean
import com.example.signaling.safeInt
import com.example.signaling.safeLong
import com.example.signaling.safeString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

private val Context.decentralizedDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "mirsal_decentralized"
)

class DecentralizedRepository(
  private val context: Context,
  private val crypto: SecureStorageCrypto = SecureStorageCrypto.default(),
) {
  init {
    if (crypto.isDefaultKeystoreBackend()) {
      SecureStorageCrypto.initAppContext(context)
    }
  }

  private object Keys {
    val PEER_ID = stringPreferencesKey("peer_id")
    val PUBLIC_KEY = stringPreferencesKey("public_key")
    val PRIVATE_KEY = stringPreferencesKey("private_key")
    val ALIAS = stringPreferencesKey("alias")
    val PROFILE_IMAGE_URI = stringPreferencesKey("profile_image_uri")
    val PRESENCE = stringPreferencesKey("presence")
    val STRICT_AUTHORIZED_ONLY = booleanPreferencesKey("strict_authorized_only")
    val CONTACTS_JSON = stringPreferencesKey("contacts_json")
    val BLOCKED_JSON = stringPreferencesKey("blocked_json")
    val RELAYS_JSON = stringPreferencesKey("relays_json")
    val ENABLE_PUBLIC_STUN = booleanPreferencesKey("enable_public_stun")
    val CUSTOM_STUN_URL = stringPreferencesKey("custom_stun_url")
    val CUSTOM_TURN_URL = stringPreferencesKey("custom_turn_url")
    val CUSTOM_TURN_USER = stringPreferencesKey("custom_turn_user")
    val CUSTOM_TURN_PASS = stringPreferencesKey("custom_turn_pass")
    val MSG_ALERTS_ENABLED = booleanPreferencesKey("msg_alerts_enabled")
    val CALL_ALERTS_ENABLED = booleanPreferencesKey("call_alerts_enabled")
    val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
    val APP_LANGUAGE = stringPreferencesKey("app_language")
    val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
    val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
    val APP_LOCK_PIN_HASH = stringPreferencesKey("app_lock_pin_hash")
  }

  val defaultRelays: List<DecentralizedRelayNode> = listOf(
    DecentralizedRelayNode(
      url = "wss://broker.emqx.io:8084/mqtt",
      label = "عقدة EMQX المجتمعية",
      isEnabled = true,
    ),
    DecentralizedRelayNode(
      url = "wss://broker.hivemq.com:8884/mqtt",
      label = "عقدة HiveMQ العامة",
      isEnabled = true,
    ),
    DecentralizedRelayNode(
      url = "wss://test.mosquitto.org:8081/mqtt",
      label = "عقدة Mosquitto المفتوحة",
      isEnabled = false,
    ),
  )

  val aliasFlow: Flow<String> =
    context.decentralizedDataStore.data.map { prefs -> prefs[Keys.ALIAS].orEmpty() }.flowOn(Dispatchers.IO)

  val profileImageUriFlow: Flow<String> =
    context.decentralizedDataStore.data.map { prefs -> prefs[Keys.PROFILE_IMAGE_URI].orEmpty() }.flowOn(Dispatchers.IO)

  val presenceFlow: Flow<PresenceStatus> =
    context.decentralizedDataStore.data.map { prefs ->
      runCatching {
        PresenceStatus.valueOf(prefs[Keys.PRESENCE] ?: PresenceStatus.ONLINE.name)
      }.getOrDefault(PresenceStatus.ONLINE)
    }.flowOn(Dispatchers.IO)

  val strictAuthorizedOnlyFlow: Flow<Boolean> =
    context.decentralizedDataStore.data.map { prefs -> prefs[Keys.STRICT_AUTHORIZED_ONLY] ?: false }.flowOn(Dispatchers.IO)

  val contactsFlow: Flow<List<DecentralizedPeer>> =
    context.decentralizedDataStore.data.map { prefs ->
      decodeContacts(decryptOnIo(prefs[Keys.CONTACTS_JSON].orEmpty()))
    }.flowOn(Dispatchers.IO)

  val blockedPeersFlow: Flow<List<BlockedPeer>> =
    context.decentralizedDataStore.data.map { prefs ->
      decodeBlocked(decryptOnIo(prefs[Keys.BLOCKED_JSON].orEmpty()))
    }.flowOn(Dispatchers.IO)

  val relaysFlow: Flow<List<DecentralizedRelayNode>> =
    context.decentralizedDataStore.data.map { prefs ->
      val raw = prefs[Keys.RELAYS_JSON]
      if (raw.isNullOrBlank()) defaultRelays else decodeRelays(raw).ifEmpty { defaultRelays }
    }.flowOn(Dispatchers.IO)

  val iceSettingsFlow: Flow<IceServerSettings> =
    context.decentralizedDataStore.data.map { prefs ->
      IceServerSettings(
        enablePublicStun = prefs[Keys.ENABLE_PUBLIC_STUN] ?: true,
        customStunUrl = prefs[Keys.CUSTOM_STUN_URL].orEmpty(),
        customTurnUrl = prefs[Keys.CUSTOM_TURN_URL].orEmpty(),
        customTurnUsername = prefs[Keys.CUSTOM_TURN_USER].orEmpty(),
        customTurnCredential = decryptOnIo(prefs[Keys.CUSTOM_TURN_PASS].orEmpty()),
      )
    }.flowOn(Dispatchers.IO)

  val notificationSettingsFlow: Flow<NotificationSettingsState> =
    context.decentralizedDataStore.data.map { prefs ->
      NotificationSettingsState(
        messageAlertsEnabled = prefs[Keys.MSG_ALERTS_ENABLED] ?: true,
        callAlertsEnabled = prefs[Keys.CALL_ALERTS_ENABLED] ?: true,
        vibrationEnabled = prefs[Keys.VIBRATION_ENABLED] ?: true,
      )
    }.flowOn(Dispatchers.IO)

  val appLanguageFlow: Flow<AppLanguage> =
    context.decentralizedDataStore.data.map { prefs ->
      runCatching {
        AppLanguage.valueOf(prefs[Keys.APP_LANGUAGE] ?: AppLanguage.ARABIC.name)
      }.getOrDefault(AppLanguage.ARABIC)
    }.flowOn(Dispatchers.IO)

  val themeModeFlow: Flow<AppThemeMode> =
    context.decentralizedDataStore.data.map { prefs ->
      runCatching {
        AppThemeMode.valueOf(prefs[Keys.APP_THEME_MODE] ?: AppThemeMode.DARK.name)
      }.getOrDefault(AppThemeMode.DARK)
    }.flowOn(Dispatchers.IO)

  val appLockEnabledFlow: Flow<Boolean> =
    context.decentralizedDataStore.data.map { prefs ->
      prefs[Keys.APP_LOCK_ENABLED] ?: false
    }.flowOn(Dispatchers.IO)

  val hasAppLockPinFlow: Flow<Boolean> =
    context.decentralizedDataStore.data.map { prefs ->
      decryptOnIo(prefs[Keys.APP_LOCK_PIN_HASH].orEmpty()).isNotBlank()
    }.flowOn(Dispatchers.IO)

  suspend fun getOrCreateIdentity(): LocalCryptoIdentity = withContext(Dispatchers.IO) {
    try {
      withTimeout(KEYSTORE_OPERATION_TIMEOUT_MS) {
        val prefs = context.decentralizedDataStore.data.first()
        val peerId = prefs[Keys.PEER_ID]
        val pub = prefs[Keys.PUBLIC_KEY]
        val rawPriv = prefs[Keys.PRIVATE_KEY]
        val priv = rawPriv?.let { crypto.decrypt(it) }
        if (!peerId.isNullOrBlank() && !pub.isNullOrBlank() && !priv.isNullOrBlank() &&
          DecentralizedIdentityCrypto.isValid40HexPeerId(peerId)
        ) {
          if (!crypto.isEncrypted(rawPriv)) {
            val encPriv = requireEncryptedOnIo(priv)
            context.decentralizedDataStore.edit { mutable ->
              mutable[Keys.PRIVATE_KEY] = encPriv
            }
          }
          return@withTimeout LocalCryptoIdentity(peerId, pub, priv)
        }
        val generated = DecentralizedIdentityCrypto.generateIdentity()
        val encPriv = requireEncryptedOnIo(generated.privateKeyBase64)
        context.decentralizedDataStore.edit { mutable ->
          mutable[Keys.PEER_ID] = generated.peerId
          mutable[Keys.PUBLIC_KEY] = generated.publicKeyBase64
          mutable[Keys.PRIVATE_KEY] = encPriv
        }
        generated
      }
    } catch (e: TimeoutCancellationException) {
      Log.w(TAG, "Keystore timed out while loading/creating identity; using fallback identity", e)
      createAndPersistFallbackIdentity()
    } catch (e: Exception) {
      if (!crypto.isDefaultKeystoreBackend()) throw e
      Log.w(TAG, "Keystore failed while loading/creating identity; using fallback identity", e)
      createAndPersistFallbackIdentity()
    }
  }

  private suspend fun createAndPersistFallbackIdentity(): LocalCryptoIdentity {
    val fallback = DecentralizedIdentityCrypto.generateIdentity()
    if (crypto.switchToPrivateFallbackKey()) {
      runCatching {
        withTimeout(KEYSTORE_OPERATION_TIMEOUT_MS) {
          val encPriv = requireEncryptedOnIo(fallback.privateKeyBase64)
          context.decentralizedDataStore.edit { mutable ->
            mutable[Keys.PEER_ID] = fallback.peerId
            mutable[Keys.PUBLIC_KEY] = fallback.publicKeyBase64
            mutable[Keys.PRIVATE_KEY] = encPriv
          }
        }
      }.onFailure { err ->
        Log.w(TAG, "Fallback identity persistence skipped: ${err.message}")
      }
    }
    return fallback
  }

  suspend fun regenerateIdentity(): LocalCryptoIdentity = withContext(Dispatchers.IO) {
    val generated = DecentralizedIdentityCrypto.generateIdentity()
    val encPriv = requireEncrypted(generated.privateKeyBase64)
    context.decentralizedDataStore.edit { mutable ->
      mutable[Keys.PEER_ID] = generated.peerId
      mutable[Keys.PUBLIC_KEY] = generated.publicKeyBase64
      mutable[Keys.PRIVATE_KEY] = encPriv
    }
    generated
  }

  suspend fun saveProfileMeta(
    alias: String? = null,
    presence: PresenceStatus? = null,
    profileImageUri: String? = null,
  ) = withContext(Dispatchers.IO) {
    context.decentralizedDataStore.edit { prefs ->
      if (alias != null) prefs[Keys.ALIAS] = alias.trim()
      if (presence != null) prefs[Keys.PRESENCE] = presence.name
      if (profileImageUri != null) prefs[Keys.PROFILE_IMAGE_URI] = profileImageUri.trim()
    }
  }

  suspend fun setStrictAuthorizedOnly(enabled: Boolean) = withContext(Dispatchers.IO) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.STRICT_AUTHORIZED_ONLY] = enabled
    }
  }

  suspend fun upsertContact(peer: DecentralizedPeer) = withContext(Dispatchers.IO) {
    val normalizedId = peer.peerId.trim().lowercase()
    if (normalizedId.isEmpty()) return@withContext
    context.decentralizedDataStore.edit { prefs ->
      val existing = decodeContacts(crypto.decrypt(prefs[Keys.CONTACTS_JSON].orEmpty())).toMutableList()
      val idx = existing.indexOfFirst { it.peerId.equals(normalizedId, ignoreCase = true) }
      val merged = if (idx >= 0) {
        val old = existing[idx]
        old.copy(
          displayName = peer.displayName.ifBlank { old.displayName },
          alias = peer.alias.ifBlank { old.alias },
          publicKeyBase64 = peer.publicKeyBase64.ifBlank { old.publicKeyBase64 },
          isTrusted = peer.isTrusted,
          presence = if (peer.presence != PresenceStatus.OFFLINE) peer.presence else old.presence,
          lastKnownLanIp = peer.lastKnownLanIp ?: old.lastKnownLanIp,
          lanWsPort = peer.lanWsPort,
          avatarBase64 = peer.avatarBase64?.takeIf { it.isNotBlank() } ?: old.avatarBase64,
        )
      } else {
        peer.copy(peerId = normalizedId)
      }
      if (idx >= 0) existing[idx] = merged else existing.add(0, merged)
      prefs[Keys.CONTACTS_JSON] = requireEncrypted(encodeContacts(existing))
    }
  }

  suspend fun removeContact(peerId: String) = withContext(Dispatchers.IO) {
    val normalizedId = peerId.trim().lowercase()
    context.decentralizedDataStore.edit { prefs ->
      val existing = decodeContacts(crypto.decrypt(prefs[Keys.CONTACTS_JSON].orEmpty()))
      prefs[Keys.CONTACTS_JSON] = requireEncrypted(
        encodeContacts(existing.filterNot { it.peerId.equals(normalizedId, ignoreCase = true) })
      )
    }
  }

  suspend fun blockPeer(peerId: String, displayName: String) = withContext(Dispatchers.IO) {
    val normalized = peerId.trim().lowercase()
    if (normalized.isEmpty()) return@withContext
    context.decentralizedDataStore.edit { prefs ->
      val currentBlocked = decodeBlocked(crypto.decrypt(prefs[Keys.BLOCKED_JSON].orEmpty())).toMutableList()
      if (currentBlocked.none { it.peerId == normalized }) {
        currentBlocked.add(BlockedPeer(normalized, displayName))
        prefs[Keys.BLOCKED_JSON] = requireEncrypted(encodeBlocked(currentBlocked))
      }
      val existingContacts = decodeContacts(crypto.decrypt(prefs[Keys.CONTACTS_JSON].orEmpty()))
      prefs[Keys.CONTACTS_JSON] = requireEncrypted(
        encodeContacts(existingContacts.filterNot { it.peerId.equals(normalized, ignoreCase = true) })
      )
    }
  }

  suspend fun unblockPeer(peerId: String) = withContext(Dispatchers.IO) {
    val normalized = peerId.trim().lowercase()
    context.decentralizedDataStore.edit { prefs ->
      val currentBlocked = decodeBlocked(crypto.decrypt(prefs[Keys.BLOCKED_JSON].orEmpty()))
      prefs[Keys.BLOCKED_JSON] = requireEncrypted(encodeBlocked(currentBlocked.filterNot { it.peerId == normalized }))
    }
  }

  suspend fun addRelayNode(url: String, label: String): Boolean = withContext(Dispatchers.IO) {
    val normalized = url.trim()
    if (!normalized.startsWith("ws://") && !normalized.startsWith("wss://")) return@withContext false
    var added = false
    context.decentralizedDataStore.edit { prefs ->
      val current = prefs[Keys.RELAYS_JSON]?.let(::decodeRelays)?.ifEmpty { defaultRelays }
        ?: defaultRelays
      if (current.none { it.url.equals(normalized, ignoreCase = true) }) {
        val updated = current + DecentralizedRelayNode(
          url = normalized,
          label = label.trim().ifEmpty { "عقدة مخصصة" },
          isEnabled = true,
        )
        prefs[Keys.RELAYS_JSON] = encodeRelays(updated)
        added = true
      }
    }
    added
  }

  suspend fun toggleRelayNode(url: String) = withContext(Dispatchers.IO) {
    context.decentralizedDataStore.edit { prefs ->
      val current = prefs[Keys.RELAYS_JSON]?.let(::decodeRelays)?.ifEmpty { defaultRelays }
        ?: defaultRelays
      val updated = current.map { node ->
        if (node.url.equals(url, ignoreCase = true)) node.copy(isEnabled = !node.isEnabled) else node
      }
      prefs[Keys.RELAYS_JSON] = encodeRelays(updated)
    }
  }

  suspend fun removeRelayNode(url: String) = withContext(Dispatchers.IO) {
    context.decentralizedDataStore.edit { prefs ->
      val current = prefs[Keys.RELAYS_JSON]?.let(::decodeRelays)?.ifEmpty { defaultRelays }
        ?: defaultRelays
      if (current.size > 1) {
        prefs[Keys.RELAYS_JSON] = encodeRelays(current.filterNot { it.url == url })
      }
    }
  }

  suspend fun saveIceSettings(settings: IceServerSettings) = withContext(Dispatchers.IO) {
    val encryptedCred = requireEncrypted(settings.customTurnCredential.trim())
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.ENABLE_PUBLIC_STUN] = settings.enablePublicStun
      prefs[Keys.CUSTOM_STUN_URL] = settings.customStunUrl.trim()
      prefs[Keys.CUSTOM_TURN_URL] = settings.customTurnUrl.trim()
      prefs[Keys.CUSTOM_TURN_USER] = settings.customTurnUsername.trim()
      prefs[Keys.CUSTOM_TURN_PASS] = encryptedCred
    }
  }

  suspend fun saveNotificationSettings(
    messageAlerts: Boolean,
    callAlerts: Boolean,
    vibration: Boolean,
  ) = withContext(Dispatchers.IO) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.MSG_ALERTS_ENABLED] = messageAlerts
      prefs[Keys.CALL_ALERTS_ENABLED] = callAlerts
      prefs[Keys.VIBRATION_ENABLED] = vibration
    }
  }

  suspend fun saveAppLanguage(language: AppLanguage) = withContext(Dispatchers.IO) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.APP_LANGUAGE] = language.name
    }
  }

  suspend fun saveThemeMode(mode: AppThemeMode) = withContext(Dispatchers.IO) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.APP_THEME_MODE] = mode.name
    }
  }

  suspend fun saveAppLockSettings(enabled: Boolean, newPin: String? = null) = withContext(Dispatchers.IO) {
    val encryptedHash = newPin?.trim()?.takeIf { it.isNotEmpty() }?.let { clean ->
      requireEncrypted(AppLockPinHasher.hashPin(clean))
    }
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.APP_LOCK_ENABLED] = enabled
      if (newPin != null) {
        if (encryptedHash == null) {
          prefs.remove(Keys.APP_LOCK_PIN_HASH)
        } else {
          prefs[Keys.APP_LOCK_PIN_HASH] = encryptedHash
        }
      }
    }
  }

  suspend fun verifyAppLockPin(pin: String): Boolean = withContext(Dispatchers.IO) {
    val prefs = context.decentralizedDataStore.data.first()
    val stored = crypto.decrypt(prefs[Keys.APP_LOCK_PIN_HASH].orEmpty())
    if (stored.isBlank()) return@withContext false
    AppLockPinHasher.verifyPin(pin, stored)
  }

  suspend fun exportProfileSnapshotJson(displayName: String): JSONObject = withContext(Dispatchers.IO) {
    val prefs = context.decentralizedDataStore.data.first()
    val contactsRaw = crypto.decrypt(prefs[Keys.CONTACTS_JSON].orEmpty()).ifBlank { "[]" }
    val blockedRaw = crypto.decrypt(prefs[Keys.BLOCKED_JSON].orEmpty()).ifBlank { "[]" }
    JSONObject().apply {
      put("peerId", prefs[Keys.PEER_ID].orEmpty())
      put("publicKey", prefs[Keys.PUBLIC_KEY].orEmpty())
      put("privateKey", crypto.decrypt(prefs[Keys.PRIVATE_KEY].orEmpty()))
      put("displayName", displayName)
      put("alias", prefs[Keys.ALIAS].orEmpty())
      put("profileImageUri", prefs[Keys.PROFILE_IMAGE_URI].orEmpty())
      put("presence", prefs[Keys.PRESENCE] ?: PresenceStatus.ONLINE.name)
      put("strictAuthorizedOnly", prefs[Keys.STRICT_AUTHORIZED_ONLY] ?: false)
      put("contacts", runCatching { JSONArray(contactsRaw) }.getOrDefault(JSONArray()))
      put("blocked", runCatching { JSONArray(blockedRaw) }.getOrDefault(JSONArray()))
      put("relays", runCatching { JSONArray(prefs[Keys.RELAYS_JSON] ?: encodeRelays(defaultRelays)) }.getOrDefault(JSONArray()))
      put("iceSettings", JSONObject().apply {
        put("enablePublicStun", prefs[Keys.ENABLE_PUBLIC_STUN] ?: true)
        put("customStunUrl", prefs[Keys.CUSTOM_STUN_URL].orEmpty())
        put("customTurnUrl", prefs[Keys.CUSTOM_TURN_URL].orEmpty())
        put("customTurnUsername", prefs[Keys.CUSTOM_TURN_USER].orEmpty())
        put("customTurnCredential", crypto.decrypt(prefs[Keys.CUSTOM_TURN_PASS].orEmpty()))
      })
    }
  }

  suspend fun importProfileSnapshotJson(obj: JSONObject): LocalCryptoIdentity? = withContext(Dispatchers.IO) {
    val peerId = obj.safeString("peerId").trim().lowercase()
    val pub = obj.safeString("publicKey").trim()
    val priv = obj.safeString("privateKey").trim()
    if (!DecentralizedIdentityCrypto.isValid40HexPeerId(peerId) || pub.isBlank() || priv.isBlank()) {
      return@withContext null
    }

    val encPriv = requireEncrypted(priv)
    val encContacts = obj.optJSONArray("contacts")?.let {
      requireEncrypted(encodeContacts(decodeContacts(it.toString())))
    }
    val encBlocked = obj.optJSONArray("blocked")?.let {
      requireEncrypted(encodeBlocked(decodeBlocked(it.toString())))
    }
    val iceObj = obj.optJSONObject("iceSettings")
    val encTurnPass = iceObj?.let {
      requireEncrypted(it.safeString("customTurnCredential", "").trim())
    }

    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.PEER_ID] = peerId
      prefs[Keys.PUBLIC_KEY] = pub
      prefs[Keys.PRIVATE_KEY] = encPriv
      prefs[Keys.ALIAS] = obj.safeString("alias", "")
      val restoredAvatar = obj.safeString("profileImageUri", "")
      if (restoredAvatar.isNotBlank()) {
        prefs[Keys.PROFILE_IMAGE_URI] = restoredAvatar
      }
      prefs[Keys.PRESENCE] = obj.safeString("presence", PresenceStatus.ONLINE.name)
      prefs[Keys.STRICT_AUTHORIZED_ONLY] = obj.safeBoolean("strictAuthorizedOnly", false)
      if (encContacts != null) {
        prefs[Keys.CONTACTS_JSON] = encContacts
      }
      if (encBlocked != null) {
        prefs[Keys.BLOCKED_JSON] = encBlocked
      }
      obj.optJSONArray("relays")?.let {
        val validatedRelays = decodeRelays(it.toString())
        if (validatedRelays.isNotEmpty()) {
          prefs[Keys.RELAYS_JSON] = encodeRelays(validatedRelays)
        }
      }
      if (iceObj != null) {
        prefs[Keys.ENABLE_PUBLIC_STUN] = iceObj.safeBoolean("enablePublicStun", true)
        prefs[Keys.CUSTOM_STUN_URL] = iceObj.safeString("customStunUrl", "")
        prefs[Keys.CUSTOM_TURN_URL] = iceObj.safeString("customTurnUrl", "")
        prefs[Keys.CUSTOM_TURN_USER] = iceObj.safeString("customTurnUsername", "")
        prefs[Keys.CUSTOM_TURN_PASS] = encTurnPass.orEmpty()
      }
    }
    LocalCryptoIdentity(peerId, pub, priv)
  }

  private suspend fun decryptOnIo(stored: String): String = withContext(Dispatchers.IO) {
    if (stored.isBlank()) return@withContext ""
    withTimeoutOrNull(KEYSTORE_OPERATION_TIMEOUT_MS) {
      crypto.decrypt(stored)
    }.orEmpty()
  }

  private suspend fun requireEncryptedOnIo(plaintext: String): String = withContext(Dispatchers.IO) {
    withTimeout(KEYSTORE_OPERATION_TIMEOUT_MS) {
      requireEncrypted(plaintext)
    }
  }

  private fun requireEncrypted(plaintext: String): String {
    if (plaintext.isBlank()) return ""
    val encrypted = crypto.encrypt(plaintext)
    check(encrypted.isNotBlank() && crypto.isEncrypted(encrypted)) {
      "SecureStorageCrypto failed to encrypt sensitive repository data"
    }
    return encrypted
  }

  companion object {
    private const val TAG = "DecentralizedRepo"
    private const val KEYSTORE_OPERATION_TIMEOUT_MS = 5_000L
  }

  private fun encodeContacts(list: List<DecentralizedPeer>): String {
    val arr = JSONArray()
    list.forEach { p ->
      arr.put(
        JSONObject().apply {
          put("peerId", p.peerId)
          put("displayName", p.displayName)
          put("alias", p.alias)
          put("publicKeyBase64", p.publicKeyBase64)
          put("isTrusted", p.isTrusted)
          put("presence", p.presence.name)
          put("lastKnownLanIp", p.lastKnownLanIp.orEmpty())
          put("lanWsPort", p.lanWsPort)
          if (!p.avatarBase64.isNullOrBlank()) put("avatarBase64", p.avatarBase64)
        }
      )
    }
    return arr.toString()
  }

  private fun decodeContacts(raw: String): List<DecentralizedPeer> {
    if (raw.isBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          val peerId = o.safeString("peerId").trim().lowercase().ifBlank { continue }
          val pres = runCatching {
            PresenceStatus.valueOf(o.safeString("presence", PresenceStatus.OFFLINE.name))
          }.getOrDefault(PresenceStatus.OFFLINE)
          add(
            DecentralizedPeer(
              peerId = peerId,
              displayName = o.safeString("displayName", "نظير Kaiba Cell"),
              alias = o.safeString("alias", ""),
              publicKeyBase64 = o.safeString("publicKeyBase64", ""),
              isTrusted = o.safeBoolean("isTrusted", true),
              presence = pres,
              lastKnownLanIp = o.safeString("lastKnownLanIp").ifBlank { null },
              lanWsPort = o.safeInt("lanWsPort", 8765).coerceIn(1, 65535),
              avatarBase64 = o.safeString("avatarBase64").ifBlank { null },
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun encodeBlocked(list: List<BlockedPeer>): String {
    val arr = JSONArray()
    list.forEach { b ->
      arr.put(
        JSONObject().apply {
          put("peerId", b.peerId)
          put("displayName", b.displayName)
          put("blockedAtMillis", b.blockedAtMillis)
        }
      )
    }
    return arr.toString()
  }

  private fun decodeBlocked(raw: String): List<BlockedPeer> {
    if (raw.isBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          val peerId = o.safeString("peerId").trim().lowercase().ifBlank { continue }
          add(
            BlockedPeer(
              peerId = peerId,
              displayName = o.safeString("displayName", "مستخدم محظور"),
              blockedAtMillis = o.safeLong("blockedAtMillis", 0L).coerceAtLeast(0L),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun encodeRelays(list: List<DecentralizedRelayNode>): String {
    val arr = JSONArray()
    list.forEach { r ->
      arr.put(
        JSONObject().apply {
          put("url", r.url)
          put("label", r.label)
          put("isEnabled", r.isEnabled)
        }
      )
    }
    return arr.toString()
  }

  private fun decodeRelays(raw: String): List<DecentralizedRelayNode> {
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          val url = o.safeString("url").trim()
          if (!url.startsWith("ws://") && !url.startsWith("wss://")) continue
          add(
            DecentralizedRelayNode(
              url = url,
              label = o.safeString("label", "عقدة ترحيل"),
              isEnabled = o.safeBoolean("isEnabled", true),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}

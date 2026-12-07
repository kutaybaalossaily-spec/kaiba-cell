package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.crypto.LocalCryptoIdentity
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.BlockedPeer
import com.example.model.DecentralizedPeer
import com.example.model.DecentralizedRelayNode
import com.example.model.IceServerSettings
import com.example.model.NotificationSettingsState
import com.example.model.PresenceStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.decentralizedDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "mirsal_decentralized"
)

class DecentralizedRepository(private val context: Context) {

  private object Keys {
    val PEER_ID = stringPreferencesKey("peer_id")
    val PUBLIC_KEY = stringPreferencesKey("public_key")
    val PRIVATE_KEY = stringPreferencesKey("private_key")
    val ALIAS = stringPreferencesKey("alias")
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
    context.decentralizedDataStore.data.map { prefs -> prefs[Keys.ALIAS].orEmpty() }

  val presenceFlow: Flow<PresenceStatus> =
    context.decentralizedDataStore.data.map { prefs ->
      runCatching {
        PresenceStatus.valueOf(prefs[Keys.PRESENCE] ?: PresenceStatus.ONLINE.name)
      }.getOrDefault(PresenceStatus.ONLINE)
    }

  val strictAuthorizedOnlyFlow: Flow<Boolean> =
    context.decentralizedDataStore.data.map { prefs -> prefs[Keys.STRICT_AUTHORIZED_ONLY] ?: false }

  val contactsFlow: Flow<List<DecentralizedPeer>> =
    context.decentralizedDataStore.data.map { prefs ->
      decodeContacts(prefs[Keys.CONTACTS_JSON].orEmpty())
    }

  val blockedPeersFlow: Flow<List<BlockedPeer>> =
    context.decentralizedDataStore.data.map { prefs ->
      decodeBlocked(prefs[Keys.BLOCKED_JSON].orEmpty())
    }

  val relaysFlow: Flow<List<DecentralizedRelayNode>> =
    context.decentralizedDataStore.data.map { prefs ->
      val raw = prefs[Keys.RELAYS_JSON]
      if (raw.isNullOrBlank()) defaultRelays else decodeRelays(raw).ifEmpty { defaultRelays }
    }

  val iceSettingsFlow: Flow<IceServerSettings> =
    context.decentralizedDataStore.data.map { prefs ->
      IceServerSettings(
        enablePublicStun = prefs[Keys.ENABLE_PUBLIC_STUN] ?: true,
        customStunUrl = prefs[Keys.CUSTOM_STUN_URL].orEmpty(),
        customTurnUrl = prefs[Keys.CUSTOM_TURN_URL].orEmpty(),
        customTurnUsername = prefs[Keys.CUSTOM_TURN_USER].orEmpty(),
        customTurnCredential = prefs[Keys.CUSTOM_TURN_PASS].orEmpty(),
      )
    }

  val notificationSettingsFlow: Flow<NotificationSettingsState> =
    context.decentralizedDataStore.data.map { prefs ->
      NotificationSettingsState(
        messageAlertsEnabled = prefs[Keys.MSG_ALERTS_ENABLED] ?: true,
        callAlertsEnabled = prefs[Keys.CALL_ALERTS_ENABLED] ?: true,
        vibrationEnabled = prefs[Keys.VIBRATION_ENABLED] ?: true,
      )
    }

  val appLanguageFlow: Flow<AppLanguage> =
    context.decentralizedDataStore.data.map { prefs ->
      runCatching {
        AppLanguage.valueOf(prefs[Keys.APP_LANGUAGE] ?: AppLanguage.ARABIC.name)
      }.getOrDefault(AppLanguage.ARABIC)
    }

  val themeModeFlow: Flow<AppThemeMode> =
    context.decentralizedDataStore.data.map { prefs ->
      runCatching {
        AppThemeMode.valueOf(prefs[Keys.APP_THEME_MODE] ?: AppThemeMode.DARK.name)
      }.getOrDefault(AppThemeMode.DARK)
    }

  suspend fun getOrCreateIdentity(): LocalCryptoIdentity {
    val prefs = context.decentralizedDataStore.data.first()
    val peerId = prefs[Keys.PEER_ID]
    val pub = prefs[Keys.PUBLIC_KEY]
    val priv = prefs[Keys.PRIVATE_KEY]
    if (!peerId.isNullOrBlank() && !pub.isNullOrBlank() && !priv.isNullOrBlank() &&
      DecentralizedIdentityCrypto.isValid40HexPeerId(peerId)
    ) {
      return LocalCryptoIdentity(peerId, pub, priv)
    }
    val generated = DecentralizedIdentityCrypto.generateIdentity()
    context.decentralizedDataStore.edit { mutable ->
      mutable[Keys.PEER_ID] = generated.peerId
      mutable[Keys.PUBLIC_KEY] = generated.publicKeyBase64
      mutable[Keys.PRIVATE_KEY] = generated.privateKeyBase64
    }
    return generated
  }

  suspend fun regenerateIdentity(): LocalCryptoIdentity {
    val generated = DecentralizedIdentityCrypto.generateIdentity()
    context.decentralizedDataStore.edit { mutable ->
      mutable[Keys.PEER_ID] = generated.peerId
      mutable[Keys.PUBLIC_KEY] = generated.publicKeyBase64
      mutable[Keys.PRIVATE_KEY] = generated.privateKeyBase64
    }
    return generated
  }

  suspend fun saveProfileMeta(alias: String? = null, presence: PresenceStatus? = null) {
    context.decentralizedDataStore.edit { prefs ->
      if (alias != null) prefs[Keys.ALIAS] = alias.trim()
      if (presence != null) prefs[Keys.PRESENCE] = presence.name
    }
  }

  suspend fun setStrictAuthorizedOnly(enabled: Boolean) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.STRICT_AUTHORIZED_ONLY] = enabled
    }
  }

  suspend fun upsertContact(peer: DecentralizedPeer) {
    val normalizedId = peer.peerId.trim().lowercase()
    if (normalizedId.isEmpty()) return
    context.decentralizedDataStore.edit { prefs ->
      val existing = decodeContacts(prefs[Keys.CONTACTS_JSON].orEmpty()).toMutableList()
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
        )
      } else {
        peer.copy(peerId = normalizedId)
      }
      if (idx >= 0) existing[idx] = merged else existing.add(0, merged)
      prefs[Keys.CONTACTS_JSON] = encodeContacts(existing)
    }
  }

  suspend fun removeContact(peerId: String) {
    val normalizedId = peerId.trim().lowercase()
    context.decentralizedDataStore.edit { prefs ->
      val existing = decodeContacts(prefs[Keys.CONTACTS_JSON].orEmpty())
      prefs[Keys.CONTACTS_JSON] = encodeContacts(
        existing.filterNot { it.peerId.equals(normalizedId, ignoreCase = true) }
      )
    }
  }

  suspend fun blockPeer(peerId: String, displayName: String) {
    val normalized = peerId.trim().lowercase()
    if (normalized.isEmpty()) return
    context.decentralizedDataStore.edit { prefs ->
      val currentBlocked = decodeBlocked(prefs[Keys.BLOCKED_JSON].orEmpty()).toMutableList()
      if (currentBlocked.none { it.peerId == normalized }) {
        currentBlocked.add(BlockedPeer(normalized, displayName))
        prefs[Keys.BLOCKED_JSON] = encodeBlocked(currentBlocked)
      }
      val existingContacts = decodeContacts(prefs[Keys.CONTACTS_JSON].orEmpty())
      prefs[Keys.CONTACTS_JSON] = encodeContacts(
        existingContacts.filterNot { it.peerId.equals(normalized, ignoreCase = true) }
      )
    }
  }

  suspend fun unblockPeer(peerId: String) {
    val normalized = peerId.trim().lowercase()
    context.decentralizedDataStore.edit { prefs ->
      val currentBlocked = decodeBlocked(prefs[Keys.BLOCKED_JSON].orEmpty())
      prefs[Keys.BLOCKED_JSON] = encodeBlocked(currentBlocked.filterNot { it.peerId == normalized })
    }
  }

  suspend fun addRelayNode(url: String, label: String): Boolean {
    val normalized = url.trim()
    if (!normalized.startsWith("ws://") && !normalized.startsWith("wss://")) return false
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
    return added
  }

  suspend fun toggleRelayNode(url: String) {
    context.decentralizedDataStore.edit { prefs ->
      val current = prefs[Keys.RELAYS_JSON]?.let(::decodeRelays)?.ifEmpty { defaultRelays }
        ?: defaultRelays
      val updated = current.map { node ->
        if (node.url.equals(url, ignoreCase = true)) node.copy(isEnabled = !node.isEnabled) else node
      }
      prefs[Keys.RELAYS_JSON] = encodeRelays(updated)
    }
  }

  suspend fun removeRelayNode(url: String) {
    context.decentralizedDataStore.edit { prefs ->
      val current = prefs[Keys.RELAYS_JSON]?.let(::decodeRelays)?.ifEmpty { defaultRelays }
        ?: defaultRelays
      if (current.size > 1) {
        prefs[Keys.RELAYS_JSON] = encodeRelays(current.filterNot { it.url == url })
      }
    }
  }

  suspend fun saveIceSettings(settings: IceServerSettings) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.ENABLE_PUBLIC_STUN] = settings.enablePublicStun
      prefs[Keys.CUSTOM_STUN_URL] = settings.customStunUrl.trim()
      prefs[Keys.CUSTOM_TURN_URL] = settings.customTurnUrl.trim()
      prefs[Keys.CUSTOM_TURN_USER] = settings.customTurnUsername.trim()
      prefs[Keys.CUSTOM_TURN_PASS] = settings.customTurnCredential.trim()
    }
  }

  suspend fun saveNotificationSettings(
    messageAlerts: Boolean,
    callAlerts: Boolean,
    vibration: Boolean,
  ) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.MSG_ALERTS_ENABLED] = messageAlerts
      prefs[Keys.CALL_ALERTS_ENABLED] = callAlerts
      prefs[Keys.VIBRATION_ENABLED] = vibration
    }
  }

  suspend fun saveAppLanguage(language: AppLanguage) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.APP_LANGUAGE] = language.name
    }
  }

  suspend fun saveThemeMode(mode: AppThemeMode) {
    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.APP_THEME_MODE] = mode.name
    }
  }

  suspend fun exportProfileSnapshotJson(displayName: String): JSONObject {
    val prefs = context.decentralizedDataStore.data.first()
    return JSONObject().apply {
      put("peerId", prefs[Keys.PEER_ID].orEmpty())
      put("publicKey", prefs[Keys.PUBLIC_KEY].orEmpty())
      put("privateKey", prefs[Keys.PRIVATE_KEY].orEmpty())
      put("displayName", displayName)
      put("alias", prefs[Keys.ALIAS].orEmpty())
      put("presence", prefs[Keys.PRESENCE] ?: PresenceStatus.ONLINE.name)
      put("strictAuthorizedOnly", prefs[Keys.STRICT_AUTHORIZED_ONLY] ?: false)
      put("contacts", JSONArray(prefs[Keys.CONTACTS_JSON] ?: "[]"))
      put("blocked", JSONArray(prefs[Keys.BLOCKED_JSON] ?: "[]"))
      put("relays", JSONArray(prefs[Keys.RELAYS_JSON] ?: encodeRelays(defaultRelays)))
      put("iceSettings", JSONObject().apply {
        put("enablePublicStun", prefs[Keys.ENABLE_PUBLIC_STUN] ?: true)
        put("customStunUrl", prefs[Keys.CUSTOM_STUN_URL].orEmpty())
        put("customTurnUrl", prefs[Keys.CUSTOM_TURN_URL].orEmpty())
        put("customTurnUsername", prefs[Keys.CUSTOM_TURN_USER].orEmpty())
        put("customTurnCredential", prefs[Keys.CUSTOM_TURN_PASS].orEmpty())
      })
    }
  }

  suspend fun importProfileSnapshotJson(obj: JSONObject): LocalCryptoIdentity? {
    val peerId = obj.optString("peerId")
    val pub = obj.optString("publicKey")
    val priv = obj.optString("privateKey")
    if (peerId.isBlank() || pub.isBlank() || priv.isBlank()) return null

    context.decentralizedDataStore.edit { prefs ->
      prefs[Keys.PEER_ID] = peerId
      prefs[Keys.PUBLIC_KEY] = pub
      prefs[Keys.PRIVATE_KEY] = priv
      prefs[Keys.ALIAS] = obj.optString("alias", "")
      prefs[Keys.PRESENCE] = obj.optString("presence", PresenceStatus.ONLINE.name)
      prefs[Keys.STRICT_AUTHORIZED_ONLY] = obj.optBoolean("strictAuthorizedOnly", false)
      obj.optJSONArray("contacts")?.let { prefs[Keys.CONTACTS_JSON] = it.toString() }
      obj.optJSONArray("blocked")?.let { prefs[Keys.BLOCKED_JSON] = it.toString() }
      obj.optJSONArray("relays")?.let { prefs[Keys.RELAYS_JSON] = it.toString() }
      obj.optJSONObject("iceSettings")?.let { ice ->
        prefs[Keys.ENABLE_PUBLIC_STUN] = ice.optBoolean("enablePublicStun", true)
        prefs[Keys.CUSTOM_STUN_URL] = ice.optString("customStunUrl", "")
        prefs[Keys.CUSTOM_TURN_URL] = ice.optString("customTurnUrl", "")
        prefs[Keys.CUSTOM_TURN_USER] = ice.optString("customTurnUsername", "")
        prefs[Keys.CUSTOM_TURN_PASS] = ice.optString("customTurnCredential", "")
      }
    }
    return LocalCryptoIdentity(peerId, pub, priv)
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
          val o = arr.getJSONObject(i)
          val pres = runCatching {
            PresenceStatus.valueOf(o.optString("presence", PresenceStatus.OFFLINE.name))
          }.getOrDefault(PresenceStatus.OFFLINE)
          add(
            DecentralizedPeer(
              peerId = o.getString("peerId"),
              displayName = o.optString("displayName", "نظير Kaiba Cell"),
              alias = o.optString("alias", ""),
              publicKeyBase64 = o.optString("publicKeyBase64", ""),
              isTrusted = o.optBoolean("isTrusted", true),
              presence = pres,
              lastKnownLanIp = o.optString("lastKnownLanIp").ifBlank { null },
              lanWsPort = o.optInt("lanWsPort", 8765),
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
          val o = arr.getJSONObject(i)
          add(
            BlockedPeer(
              peerId = o.getString("peerId"),
              displayName = o.optString("displayName", "مستخدم محظور"),
              blockedAtMillis = o.optLong("blockedAtMillis", 0L),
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
          val o = arr.getJSONObject(i)
          add(
            DecentralizedRelayNode(
              url = o.getString("url"),
              label = o.optString("label", "عقدة ترحيل"),
              isEnabled = o.optBoolean("isEnabled", true),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}

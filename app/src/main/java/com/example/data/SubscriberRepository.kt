package com.example.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.crypto.SecureStorageCrypto
import com.example.model.SubscriberCode
import com.example.signaling.safeBoolean
import com.example.signaling.safeString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

private val Context.subscriberDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "mirsal_subscribers"
)

class SubscriberRepository(
  private val context: Context,
  private val crypto: SecureStorageCrypto = SecureStorageCrypto.default(),
) {
  init {
    if (crypto.isDefaultKeystoreBackend()) {
      SecureStorageCrypto.initAppContext(context)
    }
  }

  private object Keys {
    val SUBSCRIBERS_JSON = stringPreferencesKey("subscribers_json")
    val LAST_DISPLAY_NAME = stringPreferencesKey("last_display_name")
    val LAST_SUBSCRIBER_CODE = stringPreferencesKey("last_subscriber_code")
    val LAST_CELL_KEY = stringPreferencesKey("last_cell_key")
    val AUTO_LOGIN_ENABLED = booleanPreferencesKey("auto_login_enabled")
  }

  val defaultSubscribers: List<SubscriberCode> = listOf(
    SubscriberCode(code = "SUB-101", label = "مشترك الغرفة ١", isVip = false, isEnabled = true),
    SubscriberCode(code = "SUB-202", label = "مشترك الغرفة ٢", isVip = false, isEnabled = true),
    SubscriberCode(code = "VIP-777", label = "مشرف الشبكة VIP", isVip = true, isEnabled = true),
  )

  val subscribersFlow: Flow<List<SubscriberCode>> =
    context.subscriberDataStore.data.map { prefs ->
      val raw = prefs[Keys.SUBSCRIBERS_JSON]
      if (raw.isNullOrBlank()) {
        defaultSubscribers
      } else {
        decodeSubscribers(decryptOnIo(raw)).ifEmpty { defaultSubscribers }
      }
    }.flowOn(Dispatchers.IO)

  val lastDisplayNameFlow: Flow<String> =
    context.subscriberDataStore.data.map { prefs -> prefs[Keys.LAST_DISPLAY_NAME].orEmpty() }.flowOn(Dispatchers.IO)

  val lastSubscriberCodeFlow: Flow<String> =
    context.subscriberDataStore.data.map { prefs ->
      decryptOnIo(prefs[Keys.LAST_SUBSCRIBER_CODE].orEmpty())
    }.flowOn(Dispatchers.IO)

  val lastCellKeyFlow: Flow<String> =
    context.subscriberDataStore.data.map { prefs ->
      decryptOnIo(prefs[Keys.LAST_CELL_KEY].orEmpty())
    }.flowOn(Dispatchers.IO)

  val autoLoginEnabledFlow: Flow<Boolean> =
    context.subscriberDataStore.data.map { prefs -> prefs[Keys.AUTO_LOGIN_ENABLED] ?: false }.flowOn(Dispatchers.IO)

  suspend fun ensureSeeded() = withContext(Dispatchers.IO) {
    withTimeout(KEYSTORE_OPERATION_TIMEOUT_MS) {
      val prefs = context.subscriberDataStore.data.first()
      val rawSubs = prefs[Keys.SUBSCRIBERS_JSON]
      val rawCode = prefs[Keys.LAST_SUBSCRIBER_CODE]
      val rawCell = prefs[Keys.LAST_CELL_KEY]
      val needsMigrate = rawSubs.isNullOrBlank() ||
        !crypto.isEncrypted(rawSubs) ||
        (!rawCode.isNullOrBlank() && !crypto.isEncrypted(rawCode)) ||
        (!rawCell.isNullOrBlank() && !crypto.isEncrypted(rawCell))
      if (needsMigrate) {
        context.subscriberDataStore.edit { mutablePrefs ->
          val decryptedSubs = rawSubs?.let { decryptOnIo(it) }.orEmpty()
          val list = if (decryptedSubs.isBlank()) defaultSubscribers else decodeSubscribers(decryptedSubs).ifEmpty { defaultSubscribers }
          mutablePrefs[Keys.SUBSCRIBERS_JSON] = requireEncryptedOnIo(encodeSubscribers(list))
          if (!rawCode.isNullOrBlank() && !crypto.isEncrypted(rawCode)) {
            mutablePrefs[Keys.LAST_SUBSCRIBER_CODE] = requireEncryptedOnIo(rawCode)
          }
          if (!rawCell.isNullOrBlank() && !crypto.isEncrypted(rawCell)) {
            mutablePrefs[Keys.LAST_CELL_KEY] = requireEncryptedOnIo(rawCell)
          }
        }
      }
    }
  }

  suspend fun registerOrUnlockPasscode(
    codeInput: String,
    displayName: String,
    cellKeyInput: String = "",
  ): SubscriberCode? = withContext(Dispatchers.IO) {
    val normalized = normalizeCode(codeInput)
    if (normalized.isEmpty()) return@withContext null
    val normalizedCell = cellKeyInput.trim()

    withTimeout(KEYSTORE_OPERATION_TIMEOUT_MS) {
      var result: SubscriberCode? = null
      context.subscriberDataStore.edit { prefs ->
        val current = prefs[Keys.SUBSCRIBERS_JSON]
          ?.let { decryptOnIo(it) }
          ?.let(::decodeSubscribers)
          ?.ifEmpty { defaultSubscribers }
          ?: defaultSubscribers

        val existingIdx = current.indexOfFirst { normalizeCode(it.code) == normalized }
        val updatedList = if (existingIdx >= 0) {
          val existing = current[existingIdx]
          val updatedEntry = existing.copy(
            isEnabled = true,
            cellKey = normalizedCell.ifBlank { existing.cellKey },
          )
          result = updatedEntry
          current.toMutableList().apply { set(existingIdx, updatedEntry) }
        } else {
          val label = if (normalizedCell.isNotBlank()) {
            "مشترك • خلية $normalizedCell"
          } else {
            "مستخدم مفتوح (${displayName.trim().ifBlank { "عضو" }})"
          }
          val newEntry = SubscriberCode(
            code = normalized,
            label = label,
            isVip = normalized.startsWith("VIP"),
            isEnabled = true,
            cellKey = normalizedCell,
          )
          result = newEntry
          current + newEntry
        }

        prefs[Keys.SUBSCRIBERS_JSON] = requireEncryptedOnIo(encodeSubscribers(updatedList))
        prefs[Keys.LAST_DISPLAY_NAME] = displayName.trim()
        prefs[Keys.LAST_SUBSCRIBER_CODE] = requireEncryptedOnIo(normalized)
        prefs[Keys.LAST_CELL_KEY] = requireEncryptedOnIo(normalizedCell)
        prefs[Keys.AUTO_LOGIN_ENABLED] = true
      }
      result
    }
  }

  suspend fun setAutoLoginEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
    context.subscriberDataStore.edit { prefs ->
      prefs[Keys.AUTO_LOGIN_ENABLED] = enabled
    }
  }

  suspend fun verifyAndSaveSession(codeInput: String, displayName: String): SubscriberCode? = withContext(Dispatchers.IO) {
    val normalized = normalizeCode(codeInput)
    val list = subscribersFlow.first()
    val match = list.firstOrNull { it.isEnabled && normalizeCode(it.code) == normalized }
    if (match != null) {
      context.subscriberDataStore.edit { prefs ->
        prefs[Keys.LAST_DISPLAY_NAME] = displayName.trim()
        prefs[Keys.LAST_SUBSCRIBER_CODE] = requireEncrypted(match.code)
      }
    }
    match
  }

  suspend fun addSubscriber(
    codeInput: String,
    labelInput: String,
    isVip: Boolean,
    cellKeyInput: String = "",
  ): Boolean = withContext(Dispatchers.IO) {
    val normalized = normalizeCode(codeInput)
    if (normalized.isEmpty()) return@withContext false
    var added = false
    context.subscriberDataStore.edit { prefs ->
      val current = prefs[Keys.SUBSCRIBERS_JSON]
        ?.let(crypto::decrypt)
        ?.let(::decodeSubscribers)
        ?.ifEmpty { defaultSubscribers }
        ?: defaultSubscribers
      if (current.none { normalizeCode(it.code) == normalized }) {
        val label = labelInput.trim().ifEmpty {
          if (isVip) "مشترك VIP" else "مشترك مصرح"
        }
        val updated = current + SubscriberCode(
          code = normalized,
          label = label,
          isVip = isVip || normalized.startsWith("VIP"),
          isEnabled = true,
          cellKey = cellKeyInput.trim(),
        )
        prefs[Keys.SUBSCRIBERS_JSON] = requireEncrypted(encodeSubscribers(updated))
        added = true
      }
    }
    added
  }

  suspend fun toggleSubscriberEnabled(code: String) = withContext(Dispatchers.IO) {
    val normalized = normalizeCode(code)
    context.subscriberDataStore.edit { prefs ->
      val current = prefs[Keys.SUBSCRIBERS_JSON]
        ?.let(crypto::decrypt)
        ?.let(::decodeSubscribers)
        ?.ifEmpty { defaultSubscribers }
        ?: defaultSubscribers
      val updated = current.map { item ->
        if (normalizeCode(item.code) == normalized) item.copy(isEnabled = !item.isEnabled) else item
      }
      prefs[Keys.SUBSCRIBERS_JSON] = requireEncrypted(encodeSubscribers(updated))
    }
  }

  suspend fun removeSubscriber(code: String): Boolean = withContext(Dispatchers.IO) {
    val normalized = normalizeCode(code)
    var removed = false
    context.subscriberDataStore.edit { prefs ->
      val current = prefs[Keys.SUBSCRIBERS_JSON]
        ?.let(crypto::decrypt)
        ?.let(::decodeSubscribers)
        ?.ifEmpty { defaultSubscribers }
        ?: defaultSubscribers
      if (current.size > 1) {
        val updated = current.filterNot { normalizeCode(it.code) == normalized }
        if (updated.size != current.size) {
          prefs[Keys.SUBSCRIBERS_JSON] = requireEncrypted(encodeSubscribers(updated))
          removed = true
        }
      }
    }
    removed
  }

  suspend fun resetDefaults() = withContext(Dispatchers.IO) {
    context.subscriberDataStore.edit { prefs ->
      prefs[Keys.SUBSCRIBERS_JSON] = requireEncrypted(encodeSubscribers(defaultSubscribers))
    }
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
      "SecureStorageCrypto failed to encrypt sensitive subscriber data"
    }
    return encrypted
  }

  companion object {
    private const val KEYSTORE_OPERATION_TIMEOUT_MS = 5_000L
  }

  private fun normalizeCode(code: String): String =
    code.trim().uppercase()

  private fun encodeSubscribers(list: List<SubscriberCode>): String {
    val arr = JSONArray()
    list.forEach { item ->
      arr.put(
        JSONObject().apply {
          put("code", item.code)
          put("label", item.label)
          put("isVip", item.isVip)
          put("isEnabled", item.isEnabled)
          if (item.cellKey.isNotBlank()) put("cellKey", item.cellKey)
        }
      )
    }
    return arr.toString()
  }

  private fun decodeSubscribers(raw: String): List<SubscriberCode> {
    if (raw.isBlank()) return emptyList()
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val code = obj.safeString("code").trim().ifBlank { continue }
          add(
            SubscriberCode(
              code = code,
              label = obj.safeString("label", "مشترك"),
              isVip = obj.safeBoolean("isVip", false),
              isEnabled = obj.safeBoolean("isEnabled", true),
              cellKey = obj.safeString("cellKey", ""),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}

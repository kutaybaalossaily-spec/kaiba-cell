package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.SubscriberCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.subscriberDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "mirsal_subscribers"
)

class SubscriberRepository(private val context: Context) {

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
        decodeSubscribers(raw).ifEmpty { defaultSubscribers }
      }
    }

  val lastDisplayNameFlow: Flow<String> =
    context.subscriberDataStore.data.map { prefs -> prefs[Keys.LAST_DISPLAY_NAME].orEmpty() }

  val lastSubscriberCodeFlow: Flow<String> =
    context.subscriberDataStore.data.map { prefs -> prefs[Keys.LAST_SUBSCRIBER_CODE].orEmpty() }

  val lastCellKeyFlow: Flow<String> =
    context.subscriberDataStore.data.map { prefs -> prefs[Keys.LAST_CELL_KEY].orEmpty() }

  val autoLoginEnabledFlow: Flow<Boolean> =
    context.subscriberDataStore.data.map { prefs -> prefs[Keys.AUTO_LOGIN_ENABLED] ?: false }

  suspend fun ensureSeeded() {
    val prefs = context.subscriberDataStore.data.first()
    if (prefs[Keys.SUBSCRIBERS_JSON].isNullOrBlank()) {
      context.subscriberDataStore.edit { mutablePrefs ->
        mutablePrefs[Keys.SUBSCRIBERS_JSON] = encodeSubscribers(defaultSubscribers)
      }
    }
  }

  suspend fun registerOrUnlockPasscode(
    codeInput: String,
    displayName: String,
    cellKeyInput: String = "",
  ): SubscriberCode? {
    val normalized = normalizeCode(codeInput)
    if (normalized.isEmpty()) return null
    val normalizedCell = cellKeyInput.trim()

    var result: SubscriberCode? = null
    context.subscriberDataStore.edit { prefs ->
      val current = prefs[Keys.SUBSCRIBERS_JSON]?.let(::decodeSubscribers)?.ifEmpty {
        defaultSubscribers
      } ?: defaultSubscribers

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

      prefs[Keys.SUBSCRIBERS_JSON] = encodeSubscribers(updatedList)
      prefs[Keys.LAST_DISPLAY_NAME] = displayName.trim()
      prefs[Keys.LAST_SUBSCRIBER_CODE] = normalized
      prefs[Keys.LAST_CELL_KEY] = normalizedCell
      prefs[Keys.AUTO_LOGIN_ENABLED] = true
    }
    return result
  }

  suspend fun setAutoLoginEnabled(enabled: Boolean) {
    context.subscriberDataStore.edit { prefs ->
      prefs[Keys.AUTO_LOGIN_ENABLED] = enabled
    }
  }

  suspend fun verifyAndSaveSession(codeInput: String, displayName: String): SubscriberCode? {
    val normalized = normalizeCode(codeInput)
    val list = subscribersFlow.first()
    val match = list.firstOrNull { it.isEnabled && normalizeCode(it.code) == normalized }
    if (match != null) {
      context.subscriberDataStore.edit { prefs ->
        prefs[Keys.LAST_DISPLAY_NAME] = displayName.trim()
        prefs[Keys.LAST_SUBSCRIBER_CODE] = match.code
      }
    }
    return match
  }

  suspend fun addSubscriber(
    codeInput: String,
    labelInput: String,
    isVip: Boolean,
    cellKeyInput: String = "",
  ): Boolean {
    val normalized = normalizeCode(codeInput)
    if (normalized.isEmpty()) return false
    var added = false
    context.subscriberDataStore.edit { prefs ->
      val current = prefs[Keys.SUBSCRIBERS_JSON]?.let(::decodeSubscribers)?.ifEmpty {
        defaultSubscribers
      } ?: defaultSubscribers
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
        prefs[Keys.SUBSCRIBERS_JSON] = encodeSubscribers(updated)
        added = true
      }
    }
    return added
  }

  suspend fun toggleSubscriberEnabled(code: String) {
    val normalized = normalizeCode(code)
    context.subscriberDataStore.edit { prefs ->
      val current = prefs[Keys.SUBSCRIBERS_JSON]?.let(::decodeSubscribers)?.ifEmpty {
        defaultSubscribers
      } ?: defaultSubscribers
      val updated = current.map { item ->
        if (normalizeCode(item.code) == normalized) item.copy(isEnabled = !item.isEnabled) else item
      }
      prefs[Keys.SUBSCRIBERS_JSON] = encodeSubscribers(updated)
    }
  }

  suspend fun removeSubscriber(code: String): Boolean {
    val normalized = normalizeCode(code)
    var removed = false
    context.subscriberDataStore.edit { prefs ->
      val current = prefs[Keys.SUBSCRIBERS_JSON]?.let(::decodeSubscribers)?.ifEmpty {
        defaultSubscribers
      } ?: defaultSubscribers
      if (current.size > 1) {
        val updated = current.filterNot { normalizeCode(it.code) == normalized }
        if (updated.size != current.size) {
          prefs[Keys.SUBSCRIBERS_JSON] = encodeSubscribers(updated)
          removed = true
        }
      }
    }
    return removed
  }

  suspend fun resetDefaults() {
    context.subscriberDataStore.edit { prefs ->
      prefs[Keys.SUBSCRIBERS_JSON] = encodeSubscribers(defaultSubscribers)
    }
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
    return runCatching {
      val arr = JSONArray(raw)
      buildList {
        for (i in 0 until arr.length()) {
          val obj = arr.getJSONObject(i)
          add(
            SubscriberCode(
              code = obj.getString("code"),
              label = obj.optString("label", "مشترك"),
              isVip = obj.optBoolean("isVip", false),
              isEnabled = obj.optBoolean("isEnabled", true),
              cellKey = obj.optString("cellKey", ""),
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}

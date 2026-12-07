package com.example.signaling

import org.json.JSONArray
import org.json.JSONObject

/**
 * Null-safe JSONObject accessors that avoid Android's org.json quirk where
 * optString("key", "fallback") returns the literal string "null" for {"key": null}.
 */
fun JSONObject.safeString(key: String, fallback: String = ""): String {
  if (!has(key) || isNull(key)) return fallback
  val raw = opt(key) ?: return fallback
  if (raw === JSONObject.NULL) return fallback
  return when (raw) {
    is String -> raw
    is Number, is Boolean -> raw.toString()
    else -> fallback
  }
}

fun JSONObject.safeInt(key: String, fallback: Int = 0): Int {
  if (!has(key) || isNull(key)) return fallback
  val raw = opt(key) ?: return fallback
  if (raw === JSONObject.NULL) return fallback
  return when (raw) {
    is Number -> raw.toInt()
    is String -> raw.trim().toIntOrNull() ?: fallback
    else -> fallback
  }
}

fun JSONObject.safeLong(key: String, fallback: Long = 0L): Long {
  if (!has(key) || isNull(key)) return fallback
  val raw = opt(key) ?: return fallback
  if (raw === JSONObject.NULL) return fallback
  return when (raw) {
    is Number -> raw.toLong()
    is String -> raw.trim().toLongOrNull() ?: fallback
    else -> fallback
  }
}

fun JSONObject.safeBoolean(key: String, fallback: Boolean = false): Boolean {
  if (!has(key) || isNull(key)) return fallback
  val raw = opt(key) ?: return fallback
  if (raw === JSONObject.NULL) return fallback
  return when (raw) {
    is Boolean -> raw
    is String -> when (raw.trim().lowercase()) {
      "true" -> true
      "false" -> false
      else -> fallback
    }
    is Number -> raw.toInt() != 0
    else -> fallback
  }
}

fun JSONArray.safeStringAt(index: Int, fallback: String = ""): String {
  if (index !in 0 until length() || isNull(index)) return fallback
  val raw = opt(index) ?: return fallback
  if (raw === JSONObject.NULL) return fallback
  return raw as? String ?: fallback
}

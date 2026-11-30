package com.example.signaling

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class DecodedSignalBundle(
  val type: SessionDescription.Type,
  val sdp: String,
  val candidates: List<IceCandidate>,
  val peerName: String = "",
)

object SignalingCodec {
  private const val COMPACT_PREFIX = "MIRSAL1:"
  private const val ICE_PREFIX = "MIRSAL_ICE:"

  fun encodeBundle(
    description: SessionDescription,
    candidates: List<IceCandidate>,
    peerName: String,
    compact: Boolean,
  ): String {
    val root = JSONObject().apply {
      put("type", description.type.canonicalForm())
      put("sdp", description.description)
      if (peerName.isNotBlank()) put("peerName", peerName)
      val iceArr = JSONArray()
      candidates.forEach { ice ->
        iceArr.put(
          JSONObject().apply {
            put("candidate", ice.sdp)
            put("sdpMid", ice.sdpMid ?: "0")
            put("sdpMLineIndex", ice.sdpMLineIndex)
          }
        )
      }
      put("candidates", iceArr)
    }
    val json = root.toString()
    if (!compact) return root.toString(2)

    val compressed = ByteArrayOutputStream().use { bos ->
      GZIPOutputStream(bos).use { gzip ->
        gzip.write(json.toByteArray(Charsets.UTF_8))
      }
      bos.toByteArray()
    }
    val encoded = Base64.encodeToString(
      compressed,
      Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    )
    return "$COMPACT_PREFIX$encoded"
  }

  fun decodeBundle(rawInput: String): Result<DecodedSignalBundle> = runCatching {
    val trimmed = rawInput.trim()
    require(trimmed.isNotEmpty()) { "النص فارغ" }

    val jsonString = if (trimmed.startsWith(COMPACT_PREFIX)) {
      val payload = trimmed.removePrefix(COMPACT_PREFIX).trim()
      val bytes = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
      GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
        gzip.readBytes().toString(Charsets.UTF_8)
      }
    } else {
      trimmed
    }

    val obj = JSONObject(jsonString)
    val typeStr = obj.optString("type").lowercase()
    val sdpType = when (typeStr) {
      "offer" -> SessionDescription.Type.OFFER
      "answer" -> SessionDescription.Type.ANSWER
      "pranswer" -> SessionDescription.Type.PRANSWER
      else -> error("نوع الإشارة غير صالح: $typeStr")
    }
    val sdp = obj.getString("sdp")
    val peerName = obj.optString("peerName", "")
    val candidates = mutableListOf<IceCandidate>()
    val arr = obj.optJSONArray("candidates")
    if (arr != null) {
      for (i in 0 until arr.length()) {
        val c = arr.getJSONObject(i)
        candidates += IceCandidate(
          c.optString("sdpMid", "0"),
          c.optInt("sdpMLineIndex", 0),
          c.getString("candidate"),
        )
      }
    }
    DecodedSignalBundle(
      type = sdpType,
      sdp = sdp,
      candidates = candidates,
      peerName = peerName,
    )
  }

  fun encodeIceCandidate(candidate: IceCandidate, compact: Boolean): String {
    val json = JSONObject().apply {
      put("candidate", candidate.sdp)
      put("sdpMid", candidate.sdpMid ?: "0")
      put("sdpMLineIndex", candidate.sdpMLineIndex)
    }.toString()
    if (!compact) return json
    val encoded = Base64.encodeToString(
      json.toByteArray(Charsets.UTF_8),
      Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    )
    return "$ICE_PREFIX$encoded"
  }

  fun decodeIceCandidates(rawInput: String): Result<List<IceCandidate>> = runCatching {
    val trimmed = rawInput.trim()
    require(trimmed.isNotEmpty()) { "حقل مرشح ICE فارغ" }
    val results = mutableListOf<IceCandidate>()

    // Support line-by-line compact codes or JSON array or single JSON object
    if (trimmed.startsWith("[")) {
      val arr = JSONArray(trimmed)
      for (i in 0 until arr.length()) {
        results += parseIceObject(arr.getJSONObject(i))
      }
    } else if (trimmed.startsWith("{")) {
      results += parseIceObject(JSONObject(trimmed))
    } else {
      val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
      for (line in lines) {
        val json = if (line.startsWith(ICE_PREFIX)) {
          val b64 = line.removePrefix(ICE_PREFIX)
          Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            .toString(Charsets.UTF_8)
        } else {
          line
        }
        results += parseIceObject(JSONObject(json))
      }
    }
    require(results.isNotEmpty()) { "لم يتم العثور على مرشحات ICE صالحة" }
    results
  }

  private fun parseIceObject(obj: JSONObject): IceCandidate {
    return IceCandidate(
      obj.optString("sdpMid", "0"),
      obj.optInt("sdpMLineIndex", 0),
      obj.getString("candidate"),
    )
  }

  fun getLocalWifiIpAddress(): String {
    return runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
      val addresses = interfaces
        .filter { it.isUp && !it.isLoopback }
        .sortedByDescending { iface ->
          when {
            iface.name.startsWith("wlan", ignoreCase = true) -> 3
            iface.name.startsWith("ap", ignoreCase = true) -> 2
            else -> 1
          }
        }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
      addresses.firstOrNull()?.hostAddress ?: "127.0.0.1"
    }.getOrDefault("127.0.0.1")
  }
}

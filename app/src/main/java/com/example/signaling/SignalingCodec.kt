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
  private const val MAX_BUNDLE_INPUT_CHARS = 512 * 1024
  private const val MAX_DECOMPRESSED_BYTES = 2 * 1024 * 1024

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
    require(trimmed.length <= MAX_BUNDLE_INPUT_CHARS) { "حجم حزمة الإشارة يتجاوز الحد المسموح" }

    val jsonString = if (trimmed.startsWith(COMPACT_PREFIX)) {
      val payload = trimmed.removePrefix(COMPACT_PREFIX).trim()
      val bytes = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
      GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
          val read = gzip.read(buf)
          if (read <= 0) break
          total += read
          require(total <= MAX_DECOMPRESSED_BYTES) { "حجم البيانات المفكوكة يتجاوز الحد المسموح" }
          out.write(buf, 0, read)
        }
        out.toByteArray().toString(Charsets.UTF_8)
      }
    } else {
      trimmed
    }

    val obj = JSONObject(jsonString)
    val typeStr = obj.safeString("type").lowercase()
    val sdpType = when (typeStr) {
      "offer" -> SessionDescription.Type.OFFER
      "answer" -> SessionDescription.Type.ANSWER
      "pranswer" -> SessionDescription.Type.PRANSWER
      else -> error("نوع الإشارة غير صالح: $typeStr")
    }
    val sdp = obj.safeString("sdp")
    require(sdp.isNotBlank()) { "حقل SDP مفقود أو فارغ" }
    val peerName = obj.safeString("peerName", "")
    val candidates = mutableListOf<IceCandidate>()
    val arr = obj.optJSONArray("candidates")
    if (arr != null) {
      for (i in 0 until arr.length()) {
        val c = arr.optJSONObject(i) ?: continue
        val cand = c.safeString("candidate")
        val mLine = c.safeInt("sdpMLineIndex", 0)
        if (cand.isNotBlank() && mLine >= 0) {
          candidates += IceCandidate(
            c.safeString("sdpMid", "0"),
            mLine,
            cand,
          )
        }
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
    require(trimmed.length <= MAX_BUNDLE_INPUT_CHARS) { "حجم مرشحات ICE يتجاوز الحد المسموح" }
    val results = mutableListOf<IceCandidate>()

    // Support line-by-line compact codes or JSON array or single JSON object
    if (trimmed.startsWith("[")) {
      val arr = JSONArray(trimmed)
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        parseIceObjectOrNull(obj)?.let { results += it }
      }
    } else if (trimmed.startsWith("{")) {
      parseIceObjectOrNull(JSONObject(trimmed))?.let { results += it }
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
        parseIceObjectOrNull(JSONObject(json))?.let { results += it }
      }
    }
    require(results.isNotEmpty()) { "لم يتم العثور على مرشحات ICE صالحة" }
    results
  }

  private fun parseIceObjectOrNull(obj: JSONObject): IceCandidate? {
    val cand = obj.safeString("candidate")
    val mLine = obj.safeInt("sdpMLineIndex", 0)
    if (cand.isBlank() || mLine < 0) return null
    return IceCandidate(
      obj.safeString("sdpMid", "0"),
      mLine,
      cand,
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

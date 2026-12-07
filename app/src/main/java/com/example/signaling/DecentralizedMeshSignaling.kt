package com.example.signaling

import android.util.Log
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.crypto.LocalCryptoIdentity
import com.example.model.CallRosterMember
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import org.webrtc.IceCandidate
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

sealed interface MeshSignalEvent {
  data class OfferReceived(
    val fromPeerId: String,
    val fromName: String,
    val fromPublicKey: String,
    val sdp: String,
    val wasEncrypted: Boolean,
    val conversationId: String = "",
  ) : MeshSignalEvent

  data class AnswerReceived(
    val fromPeerId: String,
    val fromName: String,
    val fromPublicKey: String,
    val sdp: String,
    val conversationId: String = "",
  ) : MeshSignalEvent

  data class IceReceived(
    val fromPeerId: String,
    val candidate: IceCandidate,
  ) : MeshSignalEvent

  data class CallInviteReceived(
    val fromPeerId: String,
    val fromName: String,
    val fromPublicKey: String,
    val callId: String,
    val isVideoCall: Boolean,
    val conversationId: String = "",
    val groupTitle: String = "",
    val wasEncrypted: Boolean = false,
    val targetPeerId: String = "",
    val participants: List<CallRosterMember> = emptyList(),
  ) : MeshSignalEvent

  data class CallRosterReceived(
    val fromPeerId: String,
    val fromName: String,
    val fromPublicKey: String,
    val callId: String,
    val isVideoCall: Boolean,
    val conversationId: String = "",
    val groupTitle: String = "",
    val participants: List<CallRosterMember> = emptyList(),
    val targetPeerId: String = "",
  ) : MeshSignalEvent

  data class CallAcceptReceived(
    val fromPeerId: String,
    val fromName: String,
    val fromPublicKey: String,
    val callId: String,
    val isVideoCall: Boolean,
    val conversationId: String = "",
  ) : MeshSignalEvent

  data class CallDeclined(
    val fromPeerId: String,
    val fromName: String,
    val callId: String = "",
    val reason: String = "declined",
    val conversationId: String = "",
  ) : MeshSignalEvent

  data class CallCancelled(
    val fromPeerId: String,
    val fromName: String,
    val callId: String = "",
    val reason: String = "cancelled",
    val conversationId: String = "",
  ) : MeshSignalEvent

  data class ChatMessageReceived(
    val id: String,
    val fromPeerId: String,
    val fromName: String,
    val fromPublicKey: String,
    val conversationId: String,
    val groupTitle: String = "",
    val subscriberId: String = "",
    val text: String,
    val timestampMillis: Long,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToPreview: String? = null,
    val wasEncrypted: Boolean = false,
  ) : MeshSignalEvent

  data class MessageAckReceived(
    val fromPeerId: String,
    val conversationId: String,
    val messageId: String,
    val isRead: Boolean,
  ) : MeshSignalEvent

  data class ReactionReceived(
    val fromPeerId: String,
    val conversationId: String,
    val messageId: String,
    val emoji: String,
    val reactorId: String,
    val action: String = "",
    val eventId: String = "",
  ) : MeshSignalEvent

  data class SwarmJoinReceived(
    val fromPeerId: String,
    val fromName: String,
    val fromPublicKey: String,
    val conversationId: String,
    val groupTitle: String = "",
  ) : MeshSignalEvent

  data class RelayStateChanged(
    val connectedCount: Int,
    val totalCount: Int,
    val isReconnecting: Boolean,
  ) : MeshSignalEvent

  data class RelayNotice(val message: String) : MeshSignalEvent
}

/**
 * Decentralized multi-relay rendezvous transport using MQTT 3.1.1 over WebSockets (`wss://.../mqtt`).
 * Connects to multiple independent community/public relays simultaneously without any central server.
 * All signaling envelopes are ECDSA-signed and ECDH+AES-256-GCM encrypted when the peer's public key is known.
 */
class DecentralizedMeshSignaling {
  private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.w("DecentralizedMesh", "Mesh signaling coroutine error: ${throwable.message}", throwable)
  }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
  private val client = OkHttpClient.Builder()
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .connectTimeout(12, TimeUnit.SECONDS)
    .build()

  private val relays = ConcurrentHashMap<String, RelayConnection>()
  private val seenMessageIds = LinkedHashSet<String>()
  private val packetIdSeq = AtomicInteger(1)

  private var myIdentity: LocalCryptoIdentity? = null
  private var myDisplayName: String = ""

  private val _relayStatusMap = MutableStateFlow<Map<String, Boolean>>(emptyMap())
  val relayStatusMap: StateFlow<Map<String, Boolean>> = _relayStatusMap.asStateFlow()

  private val _events = MutableSharedFlow<MeshSignalEvent>(extraBufferCapacity = 64)
  val events: SharedFlow<MeshSignalEvent> = _events.asSharedFlow()

  fun start(
    identity: LocalCryptoIdentity,
    displayName: String,
    relayUrls: List<String>,
  ) {
    myIdentity = identity
    myDisplayName = displayName

    val targetUrls = relayUrls.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    // Disconnect removed/disabled relays
    relays.keys.filterNot { it in targetUrls }.forEach { url ->
      relays.remove(url)?.close()
    }
    // Connect new enabled relays
    targetUrls.forEach { url ->
      if (!relays.containsKey(url)) {
        val conn = RelayConnection(url, identity.peerId)
        relays[url] = conn
        conn.connect()
      }
    }
    publishStatusSnapshot()
  }

  fun updateDisplayName(name: String) {
    myDisplayName = name
  }

  fun sendOffer(
    targetPeerId: String,
    targetPublicKey: String,
    sdp: String,
    conversationId: String = "",
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "offer",
      body = JSONObject().apply {
        put("sdp", sdp)
        if (conversationId.isNotBlank()) put("conversationId", conversationId)
      },
    )
  }

  fun sendAnswer(
    targetPeerId: String,
    targetPublicKey: String,
    sdp: String,
    conversationId: String = "",
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "answer",
      body = JSONObject().apply {
        put("sdp", sdp)
        if (conversationId.isNotBlank()) put("conversationId", conversationId)
      },
    )
  }

  fun sendIceCandidate(
    targetPeerId: String,
    targetPublicKey: String,
    candidate: IceCandidate,
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "ice",
      body = JSONObject().apply {
        put("candidate", candidate.sdp)
        put("sdpMid", candidate.sdpMid ?: "0")
        put("sdpMLineIndex", candidate.sdpMLineIndex)
      },
    )
  }

  fun sendCallInvite(
    targetPeerId: String,
    targetPublicKey: String,
    callId: String,
    isVideoCall: Boolean,
    conversationId: String = "",
    groupTitle: String = "",
    participants: List<CallRosterMember> = emptyList(),
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "call_invite",
      body = JSONObject().apply {
        put("callId", callId)
        put("isVideoCall", isVideoCall)
        if (conversationId.isNotBlank()) put("conversationId", conversationId)
        if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
        if (participants.isNotEmpty()) put("participants", encodeCallRosterArray(participants))
      },
    )
  }

  fun sendCallRoster(
    targetPeerId: String,
    targetPublicKey: String,
    callId: String,
    isVideoCall: Boolean,
    conversationId: String = "",
    groupTitle: String = "",
    participants: List<CallRosterMember>,
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "call_roster",
      body = JSONObject().apply {
        put("callId", callId)
        put("isVideoCall", isVideoCall)
        if (conversationId.isNotBlank()) put("conversationId", conversationId)
        if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
        put("participants", encodeCallRosterArray(participants))
      },
    )
  }

  fun sendCallAccept(
    targetPeerId: String,
    targetPublicKey: String,
    callId: String,
    isVideoCall: Boolean,
    conversationId: String = "",
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "call_accept",
      body = JSONObject().apply {
        put("callId", callId)
        put("isVideoCall", isVideoCall)
        if (conversationId.isNotBlank()) put("conversationId", conversationId)
      },
    )
  }

  fun sendCallDeclined(
    targetPeerId: String,
    targetPublicKey: String,
    callId: String = "",
    reason: String = "declined",
    conversationId: String = "",
  ) {
    publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "decline",
      body = JSONObject().apply {
        if (callId.isNotBlank()) put("callId", callId)
        put("reason", reason)
        if (conversationId.isNotBlank()) put("conversationId", conversationId)
      },
    )
  }

  fun sendCallCancelled(
    targetPeerId: String,
    targetPublicKey: String,
    callId: String = "",
    reason: String = "cancelled",
    conversationId: String = "",
  ) {
    publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "call_cancel",
      body = JSONObject().apply {
        if (callId.isNotBlank()) put("callId", callId)
        put("reason", reason)
        if (conversationId.isNotBlank()) put("conversationId", conversationId)
      },
    )
  }

  fun sendChatMessage(
    targetPeerId: String,
    targetPublicKey: String,
    id: String,
    conversationId: String,
    groupTitle: String = "",
    subscriberId: String = "",
    text: String,
    timestampMillis: Long,
    replyToId: String? = null,
    replyToSender: String? = null,
    replyToPreview: String? = null,
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "chat_msg",
      body = JSONObject().apply {
        put("id", id)
        put("conversationId", conversationId)
        if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
        if (subscriberId.isNotBlank()) put("subscriberId", subscriberId)
        put("text", text)
        put("timestampMillis", timestampMillis)
        if (!replyToId.isNullOrBlank()) put("replyToId", replyToId)
        if (!replyToSender.isNullOrBlank()) put("replyToSender", replyToSender)
        if (!replyToPreview.isNullOrBlank()) put("replyToPreview", replyToPreview)
      },
    )
  }

  fun sendMessageAck(
    targetPeerId: String,
    targetPublicKey: String,
    conversationId: String,
    messageId: String,
    isRead: Boolean,
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "msg_ack",
      body = JSONObject().apply {
        put("conversationId", conversationId)
        put("messageId", messageId)
        put("isRead", isRead)
      },
    )
  }

  fun sendReaction(
    targetPeerId: String,
    targetPublicKey: String,
    conversationId: String,
    messageId: String,
    emoji: String,
    reactorId: String,
    action: String = "",
    eventId: String = "",
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "reaction",
      body = JSONObject().apply {
        put("conversationId", conversationId)
        put("messageId", messageId)
        put("emoji", emoji)
        put("reactorId", reactorId)
        if (action.isNotBlank()) put("reactionAction", action)
        if (eventId.isNotBlank()) put("eventId", eventId)
      },
    )
  }

  fun sendSwarmJoin(
    targetPeerId: String,
    targetPublicKey: String,
    conversationId: String,
    groupTitle: String = "",
  ): Boolean {
    return publishEnvelope(
      targetPeerId = targetPeerId,
      targetPublicKey = targetPublicKey,
      kind = "swarm_join",
      body = JSONObject().apply {
        put("conversationId", conversationId)
        if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
      },
    )
  }

  fun hasAnyConnectedRelay(): Boolean = relays.values.any { it.isMqttReady }

  fun isAnyRelayReconnecting(): Boolean = relays.values.any { it.isReconnecting }

  fun stopAll() {
    relays.values.forEach { it.close() }
    relays.clear()
    publishStatusSnapshot()
  }

  fun dispose() {
    stopAll()
    runCatching { client.dispatcher.executorService.shutdown() }
    runCatching { client.connectionPool.evictAll() }
    runCatching { scope.cancel() }
  }

  private fun publishEnvelope(
    targetPeerId: String,
    targetPublicKey: String,
    kind: String,
    body: JSONObject,
  ): Boolean {
    val identity = myIdentity ?: return false
    val normalizedTarget = targetPeerId.trim().lowercase()
    if (normalizedTarget.isEmpty()) return false

    val msgId = UUID.randomUUID().toString()
    val payloadJson = JSONObject().apply {
      put("kind", kind)
      put("body", body)
    }.toString()

    val encrypted = if (targetPublicKey.isNotBlank()) {
      DecentralizedIdentityCrypto.encryptForPeer(
        myPrivateKeyBase64 = identity.privateKeyBase64,
        peerPublicKeyBase64 = targetPublicKey,
        plaintext = payloadJson.toByteArray(Charsets.UTF_8),
      )
    } else null

    val unsignedCore = "$msgId|${identity.peerId}|$normalizedTarget|$kind|${
      encrypted?.cipherBase64 ?: payloadJson
    }"
    val signature = DecentralizedIdentityCrypto.sign(
      identity.privateKeyBase64,
      unsignedCore.toByteArray(Charsets.UTF_8),
    )

    val envelope = JSONObject().apply {
      put("v", 1)
      put("msgId", msgId)
      put("from", identity.peerId)
      put("fromName", myDisplayName)
      put("fromPubKey", identity.publicKeyBase64)
      put("to", normalizedTarget)
      put("kind", kind)
      if (encrypted != null) {
        put("enc", true)
        put("iv", encrypted.ivBase64)
        put("cipher", encrypted.cipherBase64)
      } else {
        put("enc", false)
        put("plain", payloadJson)
      }
      put("sig", signature)
    }.toString()

    val topic = "$TOPIC_PREFIX$normalizedTarget"
    var sentCount = 0
    relays.values.forEach { conn ->
      if (conn.isMqttReady && conn.publish(topic, envelope)) {
        sentCount++
      }
    }
    return sentCount > 0
  }

  private fun handleIncomingRaw(rawText: String) {
    if (rawText.length > MAX_MQTT_PACKET_BYTES) return
    val identity = myIdentity ?: return
    val env = runCatching { JSONObject(rawText) }.getOrNull() ?: return
    val msgId = env.safeString("msgId").trim()
    if (msgId.isEmpty() || msgId.length > 128) return

    val fromPeerId = env.safeString("from").trim().lowercase()
    if (!DecentralizedIdentityCrypto.isValid40HexPeerId(fromPeerId)) return
    if (fromPeerId == identity.peerId.lowercase()) return
    val toPeerId = env.safeString("to").trim().lowercase()
    if (toPeerId != identity.peerId.lowercase()) return

    val fromName = env.safeString("fromName", "نظير Kaiba Cell").ifBlank { "نظير Kaiba Cell" }.take(80)
    val fromPubKey = env.safeString("fromPubKey", "")
    val kind = env.safeString("kind")
    val isEnc = env.safeBoolean("enc", false)
    val signature = env.safeString("sig", "")
    if (fromPubKey.isBlank() || signature.isBlank()) return

    val signedContent = if (isEnc) env.safeString("cipher") else env.safeString("plain")
    // Verify peerId matches public key fingerprint and verify ECDSA signature BEFORE recording msgId
    val expectedId = runCatching {
      val pubBytes = android.util.Base64.decode(fromPubKey, android.util.Base64.NO_WRAP)
      DecentralizedIdentityCrypto.derivePeerId(pubBytes)
    }.getOrNull()
    if (expectedId != fromPeerId) return

    val unsignedCore = "$msgId|$fromPeerId|$toPeerId|$kind|$signedContent"
    val validSig = DecentralizedIdentityCrypto.verify(
      fromPubKey,
      unsignedCore.toByteArray(Charsets.UTF_8),
      signature,
    )
    if (!validSig) return

    synchronized(seenMessageIds) {
      if (!seenMessageIds.add(msgId)) return
      if (seenMessageIds.size > 1024) {
        val iterator = seenMessageIds.iterator()
        if (iterator.hasNext()) {
          iterator.next()
          iterator.remove()
        }
      }
    }

    val payloadStr = if (isEnc) {
      val iv = env.safeString("iv")
      val cipher = env.safeString("cipher")
      DecentralizedIdentityCrypto.decryptFromPeer(
        myPrivateKeyBase64 = identity.privateKeyBase64,
        peerPublicKeyBase64 = fromPubKey,
        ivBase64 = iv,
        cipherBase64 = cipher,
      )?.toString(Charsets.UTF_8) ?: return
    } else {
      env.safeString("plain")
    }

    val payloadObj = runCatching { JSONObject(payloadStr) }.getOrNull() ?: return
    val body = payloadObj.optJSONObject("body") ?: JSONObject()

    scope.launch {
      when (payloadObj.safeString("kind", kind)) {
        "offer" -> {
          val sdp = body.safeString("sdp")
          val convId = body.safeString("conversationId", "")
          if (sdp.isNotEmpty()) {
            _events.emit(
              MeshSignalEvent.OfferReceived(
                fromPeerId = fromPeerId,
                fromName = fromName,
                fromPublicKey = fromPubKey,
                sdp = sdp,
                wasEncrypted = isEnc,
                conversationId = convId,
              )
            )
          }
        }
        "answer" -> {
          val sdp = body.safeString("sdp")
          val convId = body.safeString("conversationId", "")
          if (sdp.isNotEmpty()) {
            _events.emit(
              MeshSignalEvent.AnswerReceived(
                fromPeerId = fromPeerId,
                fromName = fromName,
                fromPublicKey = fromPubKey,
                sdp = sdp,
                conversationId = convId,
              )
            )
          }
        }
        "ice" -> {
          val cand = body.safeString("candidate")
          val mLine = body.safeInt("sdpMLineIndex", 0)
          if (cand.isNotEmpty() && mLine >= 0) {
            _events.emit(
              MeshSignalEvent.IceReceived(
                fromPeerId = fromPeerId,
                candidate = IceCandidate(
                  body.safeString("sdpMid", "0"),
                  mLine,
                  cand,
                ),
              )
            )
          }
        }
        "call_invite" -> {
          _events.emit(
            MeshSignalEvent.CallInviteReceived(
              fromPeerId = fromPeerId,
              fromName = fromName,
              fromPublicKey = fromPubKey,
              callId = body.safeString("callId", ""),
              isVideoCall = body.safeBoolean("isVideoCall", false),
              conversationId = body.safeString("conversationId", ""),
              groupTitle = body.safeString("groupTitle", ""),
              wasEncrypted = isEnc,
              targetPeerId = toPeerId,
              participants = parseCallRosterArray(body.optJSONArray("participants")),
            )
          )
        }
        "call_roster" -> {
          _events.emit(
            MeshSignalEvent.CallRosterReceived(
              fromPeerId = fromPeerId,
              fromName = fromName,
              fromPublicKey = fromPubKey,
              callId = body.safeString("callId", ""),
              isVideoCall = body.safeBoolean("isVideoCall", false),
              conversationId = body.safeString("conversationId", ""),
              groupTitle = body.safeString("groupTitle", ""),
              participants = parseCallRosterArray(body.optJSONArray("participants")),
              targetPeerId = toPeerId,
            )
          )
        }
        "call_accept" -> {
          _events.emit(
            MeshSignalEvent.CallAcceptReceived(
              fromPeerId = fromPeerId,
              fromName = fromName,
              fromPublicKey = fromPubKey,
              callId = body.safeString("callId", ""),
              isVideoCall = body.safeBoolean("isVideoCall", false),
              conversationId = body.safeString("conversationId", ""),
            )
          )
        }
        "decline" -> {
          _events.emit(
            MeshSignalEvent.CallDeclined(
              fromPeerId = fromPeerId,
              fromName = fromName,
              callId = body.safeString("callId", ""),
              reason = body.safeString("reason", "declined"),
              conversationId = body.safeString("conversationId", ""),
            )
          )
        }
        "call_cancel" -> {
          _events.emit(
            MeshSignalEvent.CallCancelled(
              fromPeerId = fromPeerId,
              fromName = fromName,
              callId = body.safeString("callId", ""),
              reason = body.safeString("reason", "cancelled"),
              conversationId = body.safeString("conversationId", ""),
            )
          )
        }
        "chat_msg" -> {
          val innerMsgId = body.safeString("id", "")
          val msgText = body.safeString("text", "")
          if (innerMsgId.isNotBlank() && msgText.isNotEmpty()) {
            _events.emit(
              MeshSignalEvent.ChatMessageReceived(
                id = innerMsgId,
                fromPeerId = fromPeerId,
                fromName = fromName,
                fromPublicKey = fromPubKey,
                conversationId = body.safeString("conversationId", ""),
                groupTitle = body.safeString("groupTitle", ""),
                subscriberId = body.safeString("subscriberId", ""),
                text = msgText,
                timestampMillis = body.safeLong("timestampMillis", System.currentTimeMillis()),
                replyToId = body.safeString("replyToId", "").takeIf { it.isNotBlank() },
                replyToSender = body.safeString("replyToSender", "").takeIf { it.isNotBlank() },
                replyToPreview = body.safeString("replyToPreview", "").takeIf { it.isNotBlank() },
                wasEncrypted = isEnc,
              )
            )
          }
        }
        "msg_ack" -> {
          val ackMsgId = body.safeString("messageId", "")
          if (ackMsgId.isNotBlank()) {
            _events.emit(
              MeshSignalEvent.MessageAckReceived(
                fromPeerId = fromPeerId,
                conversationId = body.safeString("conversationId", ""),
                messageId = ackMsgId,
                isRead = body.safeBoolean("isRead", false),
              )
            )
          }
        }
        "reaction" -> {
          val reactMsgId = body.safeString("messageId", "")
          val emoji = body.safeString("emoji", "")
          if (reactMsgId.isNotBlank() && emoji.isNotBlank()) {
            _events.emit(
              MeshSignalEvent.ReactionReceived(
                fromPeerId = fromPeerId,
                conversationId = body.safeString("conversationId", ""),
                messageId = reactMsgId,
                emoji = emoji,
                reactorId = body.safeString("reactorId", "").ifBlank { fromPeerId },
                action = body.safeString("reactionAction", ""),
                eventId = body.safeString("eventId", ""),
              )
            )
          }
        }
        "swarm_join" -> {
          val joinConvId = body.safeString("conversationId", "").trim()
          if (joinConvId.isNotEmpty()) {
            _events.emit(
              MeshSignalEvent.SwarmJoinReceived(
                fromPeerId = fromPeerId,
                fromName = fromName,
                fromPublicKey = fromPubKey,
                conversationId = joinConvId,
                groupTitle = body.safeString("groupTitle", ""),
              )
            )
          }
        }
      }
    }
  }

  private fun publishStatusSnapshot() {
    val snapshot = relays.mapValues { it.value.isMqttReady }
    _relayStatusMap.value = snapshot
    val reconnecting = relays.values.any { it.isReconnecting }
    scope.launch {
      _events.emit(
        MeshSignalEvent.RelayStateChanged(
          connectedCount = snapshot.values.count { it },
          totalCount = snapshot.size,
          isReconnecting = reconnecting,
        )
      )
    }
  }

  private inner class RelayConnection(
    private val url: String,
    private val peerId: String,
  ) {
    private var webSocket: WebSocket? = null
    private var pingJob: Job? = null
    private var reconnectJob: Job? = null
    private var closedManually = false
    private val rxBuffer = ByteArrayOutputStream()

    @Volatile
    var isMqttReady: Boolean = false
      private set

    @Volatile
    var isReconnecting: Boolean = false
      private set

    fun connect() {
      if (closedManually) return
      isReconnecting = true
      val request = runCatching {
        Request.Builder()
          .url(url)
          .header("Sec-WebSocket-Protocol", "mqtt")
          .build()
      }.getOrNull() ?: return

      webSocket = client.newWebSocket(
        request,
        object : WebSocketListener() {
          override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(rxBuffer) { rxBuffer.reset() }
            val clientId = "mrsl_${peerId.takeLast(8)}_${UUID.randomUUID().toString().take(4)}"
            runCatching { webSocket.send(buildMqttConnectPacket(clientId).toByteString()) }
          }

          override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            synchronized(rxBuffer) {
              runCatching {
                if (rxBuffer.size() + bytes.size > MAX_MQTT_BUFFER_BYTES) {
                  rxBuffer.reset()
                  handleDisconnect()
                  return
                }
                rxBuffer.write(bytes.toByteArray())
                processMqttBuffer(webSocket)
              }.onFailure {
                rxBuffer.reset()
              }
            }
          }

          override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            handleDisconnect()
          }

          override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            handleDisconnect()
          }
        },
      )
    }

    fun publish(topic: String, message: String): Boolean {
      val ws = webSocket ?: return false
      if (!isMqttReady) return false
      val frame = buildMqttPublishPacket(topic, message.toByteArray(Charsets.UTF_8))
      return runCatching { ws.send(frame.toByteString()) }.getOrDefault(false)
    }

    fun close() {
      closedManually = true
      isMqttReady = false
      isReconnecting = false
      pingJob?.cancel()
      reconnectJob?.cancel()
      runCatching { webSocket?.close(1000, "bye") }
      webSocket = null
    }

    private fun handleDisconnect() {
      isMqttReady = false
      isReconnecting = !closedManually
      pingJob?.cancel()
      publishStatusSnapshot()
      if (!closedManually && reconnectJob?.isActive != true) {
        reconnectJob = scope.launch {
          delay(5000L)
          if (!closedManually) connect()
        }
      }
    }

    private fun processMqttBuffer(ws: WebSocket) {
      while (true) {
        val data = rxBuffer.toByteArray()
        if (data.size < 2) return

        var multiplier = 1
        var remainingLength = 0
        var idx = 1
        var encodedByte: Int
        do {
          if (idx >= data.size) return
          encodedByte = data[idx].toInt() and 0xFF
          remainingLength += (encodedByte and 0x7F) * multiplier
          multiplier *= 128
          idx++
          if (remainingLength > MAX_MQTT_PACKET_BYTES) {
            rxBuffer.reset()
            return
          }
        } while ((encodedByte and 0x80) != 0 && idx < 5)

        if ((encodedByte and 0x80) != 0) {
          rxBuffer.reset()
          return
        }

        val totalLen = idx + remainingLength
        if (totalLen < idx || data.size < totalLen) return

        val headerByte = data[0].toInt() and 0xFF
        val packetType = headerByte ushr 4
        val payloadStart = idx
        val payloadEnd = totalLen

        // Consume packet from rxBuffer
        rxBuffer.reset()
        if (data.size > totalLen) {
          rxBuffer.write(data, totalLen, data.size - totalLen)
        }

        when (packetType) {
          2 -> { // CONNACK
            if (payloadEnd - payloadStart >= 2 && data[payloadStart + 1].toInt() == 0) {
              val topic = "$TOPIC_PREFIX$peerId"
              val subPkt = buildMqttSubscribePacket(packetIdSeq.getAndIncrement(), topic)
              runCatching { ws.send(subPkt.toByteString()) }
            }
          }
          9 -> { // SUBACK
            isMqttReady = true
            isReconnecting = false
            publishStatusSnapshot()
            startKeepAlive(ws)
          }
          3 -> { // PUBLISH
            val qos = (headerByte ushr 1) and 0x03
            if (payloadEnd - payloadStart >= 2) {
              val topicLen = ((data[payloadStart].toInt() and 0xFF) shl 8) or
                (data[payloadStart + 1].toInt() and 0xFF)
              var cursor = payloadStart + 2 + topicLen
              if (qos > 0) cursor += 2
              if (cursor in payloadStart..payloadEnd) {
                val msg = String(data, cursor, payloadEnd - cursor, Charsets.UTF_8)
                runCatching { handleIncomingRaw(msg) }
              }
            }
          }
        }
      }
    }

    private fun startKeepAlive(ws: WebSocket) {
      pingJob?.cancel()
      pingJob = scope.launch {
        while (isActive && isMqttReady) {
          delay(25_000L)
          if (isMqttReady) {
            runCatching { ws.send(byteArrayOf(0xC0.toByte(), 0x00).toByteString()) }
          }
        }
      }
    }
  }

  private fun buildMqttConnectPacket(clientId: String): ByteArray {
    val body = ByteArrayOutputStream().apply {
      writeMqttString("MQTT")
      write(0x04) // MQTT 3.1.1
      write(0x02) // Clean Session
      write(0x00)
      write(45)   // KeepAlive 45s
      writeMqttString(clientId)
    }.toByteArray()
    return wrapMqttPacket(0x10, body)
  }

  private fun buildMqttSubscribePacket(packetId: Int, topic: String): ByteArray {
    val body = ByteArrayOutputStream().apply {
      write((packetId ushr 8) and 0xFF)
      write(packetId and 0xFF)
      writeMqttString(topic)
      write(0x00) // QoS 0
    }.toByteArray()
    return wrapMqttPacket(0x82, body)
  }

  private fun buildMqttPublishPacket(topic: String, payload: ByteArray): ByteArray {
    val body = ByteArrayOutputStream().apply {
      writeMqttString(topic)
      write(payload)
    }.toByteArray()
    return wrapMqttPacket(0x30, body)
  }

  private fun ByteArrayOutputStream.writeMqttString(value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    write((bytes.size ushr 8) and 0xFF)
    write(bytes.size and 0xFF)
    write(bytes)
  }

  private fun wrapMqttPacket(header: Int, body: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(header)
    var len = body.size
    do {
      var encoded = len % 128
      len /= 128
      if (len > 0) encoded = encoded or 0x80
      out.write(encoded)
    } while (len > 0)
    out.write(body)
    return out.toByteArray()
  }

  companion object {
    private const val TOPIC_PREFIX = "mirsal/v1/inbox/"
    private const val MAX_MQTT_PACKET_BYTES = 1024 * 1024
    private const val MAX_MQTT_BUFFER_BYTES = 2 * 1024 * 1024
  }
}

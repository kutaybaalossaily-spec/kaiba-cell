package com.example.signaling

import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import android.util.Base64
import com.example.model.CallRosterMember
import org.json.JSONArray
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

sealed interface SignalingEvent {
  data object Connected : SignalingEvent
  data class PeerHelloReceived(val peerId: String) : SignalingEvent
  data class Disconnected(val reason: String) : SignalingEvent
  data class Error(val message: String) : SignalingEvent
  data class OfferReceived(
    val sdp: String,
    val peerName: String,
    val fromPeerId: String = "",
    val conversationId: String = "",
    val targetPeerId: String = "",
  ) : SignalingEvent

  data class AnswerReceived(
    val sdp: String,
    val peerName: String,
    val fromPeerId: String = "",
    val conversationId: String = "",
    val targetPeerId: String = "",
  ) : SignalingEvent

  data class IceReceived(
    val candidate: IceCandidate,
    val fromPeerId: String = "",
    val targetPeerId: String = "",
  ) : SignalingEvent

  data class CallInviteReceived(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val conversationId: String = "",
    val groupTitle: String = "",
    val isVideoCall: Boolean = false,
    val targetPeerId: String = "",
    val participants: List<CallRosterMember> = emptyList(),
  ) : SignalingEvent

  data class CallRosterReceived(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val conversationId: String = "",
    val groupTitle: String = "",
    val isVideoCall: Boolean = false,
    val participants: List<CallRosterMember> = emptyList(),
    val targetPeerId: String = "",
  ) : SignalingEvent

  data class CallAcceptReceived(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val conversationId: String = "",
    val isVideoCall: Boolean = false,
    val targetPeerId: String = "",
  ) : SignalingEvent

  data class CallDeclined(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val reason: String = "declined",
    val conversationId: String = "",
    val targetPeerId: String = "",
  ) : SignalingEvent

  data class Reconnecting(val attempt: Int, val reason: String) : SignalingEvent
  data class ChatMessageReceived(
    val id: String,
    val conversationId: String,
    val groupTitle: String = "",
    val senderId: String,
    val senderName: String,
    val subscriberId: String = "",
    val text: String,
    val timestampMillis: Long,
    val replyToId: String? = null,
    val replyToSender: String? = null,
    val replyToPreview: String? = null,
    val targetPeerId: String = "",
  ) : SignalingEvent
  data class CallCancelled(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val reason: String = "cancelled",
    val conversationId: String = "",
    val targetPeerId: String = "",
  ) : SignalingEvent
  data class MessageAckReceived(
    val conversationId: String,
    val messageId: String,
    val isRead: Boolean,
    val fromPeerId: String = "",
    val targetPeerId: String = "",
  ) : SignalingEvent
  data class ReactionReceived(
    val conversationId: String,
    val messageId: String,
    val emoji: String,
    val reactorId: String,
    val fromPeerId: String = "",
    val targetPeerId: String = "",
    val action: String = "",
    val eventId: String = "",
  ) : SignalingEvent
  data class SwarmJoinReceived(
    val conversationId: String,
    val peerId: String,
    val displayName: String,
    val groupTitle: String = "",
    val targetPeerId: String = "",
  ) : SignalingEvent
}

interface SignalingTransport {
  val events: SharedFlow<SignalingEvent>
  fun connect(endpoint: String)
  fun sendDescription(
    description: SessionDescription,
    peerName: String,
    fromPeerId: String = "",
    targetPeerId: String = "",
    conversationId: String = "",
  )
  fun sendIceCandidate(
    candidate: IceCandidate,
    fromPeerId: String = "",
    targetPeerId: String = "",
  )
  fun disconnect()
}

/**
 * Pluggable WebSocket signaling client (`ws://<local-ip>:<port>`) using OkHttp.
 * Easily connects to the built-in [LocalLanWebSocketServer] or any external LAN WebSocket server.
 */
class WebSocketSignalingTransport : SignalingTransport {
  private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.w("WsSignalingTransport", "WebSocket transport coroutine error: ${throwable.message}", throwable)
  }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
  private val client = OkHttpClient.Builder()
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .pingInterval(15, TimeUnit.SECONDS)
    .build()

  private var webSocket: WebSocket? = null
  private var reconnectJob: Job? = null
  private var heartbeatJob: Job? = null
  private var lastEndpointUrl: String? = null
  private var reconnectAttempts = 0

  @Volatile
  private var manuallyDisconnected = false

  @Volatile
  var isConnected: Boolean = false
    private set

  @Volatile
  var isReconnecting: Boolean = false
    private set

  @Volatile
  private var localPeerId: String = ""

  private val outboundQueue = java.util.concurrent.ConcurrentLinkedQueue<String>()
  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 64)
  override val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

  fun setLocalPeerId(peerId: String) {
    localPeerId = peerId.trim()
    val ws = webSocket
    if (localPeerId.isNotBlank() && ws != null && isConnected) {
      val helloJson = JSONObject().apply {
        put("type", "hello")
        put("fromPeerId", localPeerId)
      }.toString()
      runCatching { ws.send(helloJson) }
    }
  }

  fun currentEndpoint(): String? = lastEndpointUrl

  override fun connect(endpoint: String) {
    val normalizedUrl = endpoint.trim().let {
      if (it.startsWith("ws://") || it.startsWith("wss://")) it else "ws://$it"
    }
    if (isConnected && lastEndpointUrl == normalizedUrl) return
    manuallyDisconnected = false
    lastEndpointUrl = normalizedUrl
    reconnectAttempts = 0
    reconnectJob?.cancel()
    openSocket(normalizedUrl)
  }

  private fun openSocket(normalizedUrl: String) {
    heartbeatJob?.cancel()
    isConnected = false
    webSocket?.close(1000, "reconnecting")
    webSocket = null

    val request = runCatching { Request.Builder().url(normalizedUrl).build() }
      .getOrElse { err ->
        isReconnecting = false
        scope.launch { _events.emit(SignalingEvent.Error("عنوان الخادم غير صالح: ${err.message}")) }
        return
      }

    webSocket = client.newWebSocket(
      request,
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          isConnected = true
          isReconnecting = false
          reconnectAttempts = 0
          if (localPeerId.isNotBlank()) {
            val helloJson = JSONObject().apply {
              put("type", "hello")
              put("fromPeerId", localPeerId)
            }.toString()
            runCatching { webSocket.send(helloJson) }
          }
          flushOutboundQueue(webSocket)
          startHeartbeat(webSocket)
          scope.launch { _events.emit(SignalingEvent.Connected) }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
          parseInboundMessage(webSocket, text)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
          isConnected = false
          heartbeatJob?.cancel()
          webSocket.close(1000, null)
          scope.launch { _events.emit(SignalingEvent.Disconnected(reason)) }
          scheduleReconnectIfNeeded()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          isConnected = false
          heartbeatJob?.cancel()
          scope.launch {
            _events.emit(SignalingEvent.Error(t.message ?: "تعذر الاتصال بخادم WebSocket"))
          }
          scheduleReconnectIfNeeded()
        }
      },
    )
  }

  private fun startHeartbeat(socket: WebSocket) {
    heartbeatJob?.cancel()
    heartbeatJob = scope.launch {
      while (isConnected && !manuallyDisconnected) {
        kotlinx.coroutines.delay(15_000L)
        if (isConnected) {
          runCatching { socket.send("{\"type\":\"ping\"}") }
        }
      }
    }
  }

  private fun scheduleReconnectIfNeeded() {
    val endpoint = lastEndpointUrl
    if (manuallyDisconnected || endpoint.isNullOrBlank()) return
    if (reconnectJob?.isActive == true) return
    isReconnecting = true
    val attemptNum = reconnectAttempts + 1
    scope.launch {
      _events.emit(SignalingEvent.Reconnecting(attemptNum, "محاولة إعادة الاتصال بخادم الإشارة ($attemptNum)..."))
    }
    reconnectJob = scope.launch {
      val delayMs = when (reconnectAttempts) {
        0 -> 1_500L
        1 -> 3_000L
        2 -> 6_000L
        else -> 10_000L
      }
      reconnectAttempts++
      kotlinx.coroutines.delay(delayMs)
      if (!manuallyDisconnected && !isConnected && lastEndpointUrl == endpoint) {
        openSocket(endpoint)
      }
    }
  }

  private fun sendOrQueue(payload: String): Boolean {
    val ws = webSocket
    if (ws != null && isConnected) {
      val sent = runCatching { ws.send(payload) }.getOrDefault(false)
      if (sent) return true
    }
    if (outboundQueue.size < 64) {
      outboundQueue.add(payload)
    }
    return false
  }

  private fun flushOutboundQueue(ws: WebSocket) {
    while (true) {
      val next = outboundQueue.poll() ?: break
      runCatching { ws.send(next) }
    }
  }

  override fun sendDescription(
    description: SessionDescription,
    peerName: String,
    fromPeerId: String,
    targetPeerId: String,
    conversationId: String,
  ) {
    sendOrQueue(
      SignalingPayloadBuilder.description(description, peerName, fromPeerId, targetPeerId, conversationId)
    )
  }

  override fun sendIceCandidate(
    candidate: IceCandidate,
    fromPeerId: String,
    targetPeerId: String,
  ) {
    sendOrQueue(
      SignalingPayloadBuilder.ice(candidate, fromPeerId, targetPeerId)
    )
  }

  fun sendCallControl(
    type: String,
    callId: String,
    peerName: String,
    fromPeerId: String = "",
    targetPeerId: String = "",
    conversationId: String = "",
    groupTitle: String = "",
    isVideoCall: Boolean = false,
    reason: String = "",
    participants: List<CallRosterMember> = emptyList(),
  ): Boolean {
    return sendOrQueue(
      SignalingPayloadBuilder.callControl(
        type = type,
        callId = callId,
        peerName = peerName,
        fromPeerId = fromPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
        groupTitle = groupTitle,
        isVideoCall = isVideoCall,
        reason = reason,
        participants = participants,
      )
    )
  }

  fun sendChatMessage(
    id: String,
    conversationId: String,
    groupTitle: String = "",
    senderId: String,
    senderName: String,
    subscriberId: String = "",
    text: String,
    timestampMillis: Long,
    replyToId: String? = null,
    replyToSender: String? = null,
    replyToPreview: String? = null,
    targetPeerId: String = "",
  ): Boolean {
    return sendOrQueue(
      SignalingPayloadBuilder.chatMessage(
        id = id,
        conversationId = conversationId,
        groupTitle = groupTitle,
        senderId = senderId,
        senderName = senderName,
        subscriberId = subscriberId,
        text = text,
        timestampMillis = timestampMillis,
        replyToId = replyToId,
        replyToSender = replyToSender,
        replyToPreview = replyToPreview,
        targetPeerId = targetPeerId,
      )
    )
  }

  fun sendMessageAck(
    conversationId: String,
    messageId: String,
    isRead: Boolean,
    fromPeerId: String = "",
    targetPeerId: String = "",
  ): Boolean {
    return sendOrQueue(
      SignalingPayloadBuilder.messageAck(
        conversationId = conversationId,
        messageId = messageId,
        isRead = isRead,
        fromPeerId = fromPeerId,
        targetPeerId = targetPeerId,
      )
    )
  }

  fun sendReaction(
    conversationId: String,
    messageId: String,
    emoji: String,
    reactorId: String,
    action: String = "",
    eventId: String = "",
    targetPeerId: String = "",
  ): Boolean {
    return sendOrQueue(
      SignalingPayloadBuilder.reaction(
        conversationId = conversationId,
        messageId = messageId,
        emoji = emoji,
        reactorId = reactorId,
        action = action,
        eventId = eventId,
        targetPeerId = targetPeerId,
      )
    )
  }

  fun sendSwarmJoin(
    conversationId: String,
    peerId: String,
    displayName: String,
    groupTitle: String = "",
    targetPeerId: String = "",
  ): Boolean {
    return sendOrQueue(
      SignalingPayloadBuilder.swarmJoin(
        conversationId = conversationId,
        peerId = peerId,
        displayName = displayName,
        groupTitle = groupTitle,
        targetPeerId = targetPeerId,
      )
    )
  }

  override fun disconnect() {
    manuallyDisconnected = true
    isConnected = false
    isReconnecting = false
    reconnectJob?.cancel()
    reconnectJob = null
    heartbeatJob?.cancel()
    heartbeatJob = null
    outboundQueue.clear()
    webSocket?.close(1000, "closed")
    webSocket = null
  }

  fun dispose() {
    disconnect()
    runCatching { client.dispatcher.executorService.shutdown() }
    runCatching { client.connectionPool.evictAll() }
    runCatching { scope.cancel() }
  }

  private fun parseInboundMessage(ws: WebSocket, text: String) {
    if (text.length > MAX_WS_INBOUND_CHARS) return
    runCatching {
      val obj = JSONObject(text)
      val type = obj.safeString("type").lowercase()
      if (type == "ping") {
        runCatching { ws.send("{\"type\":\"pong\"}") }
        return
      }
      if (type == "pong") return
      val parsed = parseSignalingEventJson(obj, localPeerId) ?: return
      scope.launch { _events.emit(parsed) }
    }
  }

  private companion object {
    const val MAX_WS_INBOUND_CHARS = 4 * 1024 * 1024
  }
}

internal fun parseSignalingEventJson(obj: JSONObject, localPeerId: String = ""): SignalingEvent? {
  val targetPeerId = obj.safeString("targetPeerId", "").trim()
  if (localPeerId.isNotBlank() && targetPeerId.isNotBlank() && !targetPeerId.equals(localPeerId, ignoreCase = true)) {
    return null
  }
  val type = obj.safeString("type").lowercase()
  val fromPeerId = obj.safeString("fromPeerId", "")
  val convId = obj.safeString("conversationId", "")
  val peerName = obj.safeString("peerName", "").take(80)
  return when (type) {
    "offer" -> {
      val sdp = obj.safeString("sdp", "")
      if (sdp.isNotEmpty()) SignalingEvent.OfferReceived(sdp, peerName, fromPeerId, convId, targetPeerId) else null
    }
    "answer" -> {
      val sdp = obj.safeString("sdp", "")
      if (sdp.isNotEmpty()) SignalingEvent.AnswerReceived(sdp, peerName, fromPeerId, convId, targetPeerId) else null
    }
    "ice" -> {
      val cand = obj.safeString("candidate", "")
      val mLine = obj.safeInt("sdpMLineIndex", 0)
      if (cand.isNotEmpty() && mLine >= 0) {
        SignalingEvent.IceReceived(
          candidate = IceCandidate(
            obj.safeString("sdpMid", "0"),
            mLine,
            cand,
          ),
          fromPeerId = fromPeerId,
          targetPeerId = targetPeerId,
        )
      } else null
    }
    "call_invite" -> SignalingEvent.CallInviteReceived(
      callId = obj.safeString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "نظير LAN" },
      conversationId = convId,
      groupTitle = obj.safeString("groupTitle", ""),
      isVideoCall = obj.safeBoolean("isVideoCall", false),
      targetPeerId = targetPeerId,
      participants = parseCallRosterArray(obj.optJSONArray("participants")),
    )
    "call_roster" -> SignalingEvent.CallRosterReceived(
      callId = obj.safeString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "نظير LAN" },
      conversationId = convId,
      groupTitle = obj.safeString("groupTitle", ""),
      isVideoCall = obj.safeBoolean("isVideoCall", false),
      participants = parseCallRosterArray(obj.optJSONArray("participants")),
      targetPeerId = targetPeerId,
    )
    "call_accept" -> SignalingEvent.CallAcceptReceived(
      callId = obj.safeString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "نظير LAN" },
      conversationId = convId,
      isVideoCall = obj.safeBoolean("isVideoCall", false),
      targetPeerId = targetPeerId,
    )
    "call_decline" -> SignalingEvent.CallDeclined(
      callId = obj.safeString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "الطرف الآخر" },
      reason = obj.safeString("reason", "declined"),
      conversationId = convId,
      targetPeerId = targetPeerId,
    )
    "call_cancel" -> SignalingEvent.CallCancelled(
      callId = obj.safeString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "الطرف الآخر" },
      reason = obj.safeString("reason", "cancelled"),
      conversationId = convId,
      targetPeerId = targetPeerId,
    )
    "chat_msg" -> {
      val msgText = obj.safeString("text", "")
      val msgId = obj.safeString("id", "")
      if (msgId.isNotBlank() && msgText.isNotEmpty()) {
        SignalingEvent.ChatMessageReceived(
          id = msgId,
          conversationId = convId,
          groupTitle = obj.safeString("groupTitle", ""),
          senderId = fromPeerId,
          senderName = peerName.ifBlank { "نظير Kaiba Cell" },
          subscriberId = obj.safeString("subscriberId", ""),
          text = msgText,
          timestampMillis = obj.safeLong("timestampMillis", System.currentTimeMillis()),
          replyToId = obj.safeString("replyToId", "").takeIf { it.isNotBlank() },
          replyToSender = obj.safeString("replyToSender", "").takeIf { it.isNotBlank() },
          replyToPreview = obj.safeString("replyToPreview", "").takeIf { it.isNotBlank() },
          targetPeerId = targetPeerId,
        )
      } else null
    }
    "msg_ack" -> {
      val msgId = obj.safeString("messageId", "")
      if (msgId.isNotBlank()) {
        SignalingEvent.MessageAckReceived(
          conversationId = convId,
          messageId = msgId,
          isRead = obj.safeBoolean("isRead", false),
          fromPeerId = fromPeerId,
          targetPeerId = targetPeerId,
        )
      } else null
    }
    "reaction" -> {
      val msgId = obj.safeString("messageId", "")
      val emoji = obj.safeString("emoji", "")
      if (msgId.isNotBlank() && emoji.isNotBlank()) {
        SignalingEvent.ReactionReceived(
          conversationId = convId,
          messageId = msgId,
          emoji = emoji,
          reactorId = obj.safeString("reactorId", "").ifBlank { fromPeerId },
          fromPeerId = fromPeerId,
          targetPeerId = targetPeerId,
          action = obj.safeString("reactionAction", ""),
          eventId = obj.safeString("eventId", ""),
        )
      } else null
    }
    "swarm_join" -> {
      if (convId.isNotBlank() && fromPeerId.isNotBlank()) {
        SignalingEvent.SwarmJoinReceived(
          conversationId = convId,
          peerId = fromPeerId,
          displayName = peerName.ifBlank { "عضو جديد" },
          groupTitle = obj.safeString("groupTitle", ""),
          targetPeerId = targetPeerId,
        )
      } else null
    }
    else -> null
  }
}

internal object SignalingPayloadBuilder {
  fun description(
    description: SessionDescription,
    peerName: String,
    fromPeerId: String = "",
    targetPeerId: String = "",
    conversationId: String = "",
  ): String = JSONObject().apply {
    put("type", description.type.canonicalForm())
    put("sdp", description.description)
    put("peerName", peerName)
    if (fromPeerId.isNotBlank()) put("fromPeerId", fromPeerId)
    if (targetPeerId.isNotBlank()) put("targetPeerId", targetPeerId)
    if (conversationId.isNotBlank()) put("conversationId", conversationId)
  }.toString()

  fun ice(
    candidate: IceCandidate,
    fromPeerId: String = "",
    targetPeerId: String = "",
  ): String = JSONObject().apply {
    put("type", "ice")
    put("candidate", candidate.sdp)
    put("sdpMid", candidate.sdpMid ?: "0")
    put("sdpMLineIndex", candidate.sdpMLineIndex)
    if (fromPeerId.isNotBlank()) put("fromPeerId", fromPeerId)
    if (targetPeerId.isNotBlank()) put("targetPeerId", targetPeerId)
  }.toString()

  fun callControl(
    type: String,
    callId: String,
    peerName: String,
    fromPeerId: String = "",
    targetPeerId: String = "",
    conversationId: String = "",
    groupTitle: String = "",
    isVideoCall: Boolean = false,
    reason: String = "",
    participants: List<CallRosterMember> = emptyList(),
  ): String = JSONObject().apply {
    put("type", type)
    put("callId", callId)
    put("peerName", peerName)
    put("isVideoCall", isVideoCall)
    if (fromPeerId.isNotBlank()) put("fromPeerId", fromPeerId)
    if (targetPeerId.isNotBlank()) put("targetPeerId", targetPeerId)
    if (conversationId.isNotBlank()) put("conversationId", conversationId)
    if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
    if (reason.isNotBlank()) put("reason", reason)
    if (participants.isNotEmpty()) put("participants", encodeCallRosterArray(participants))
  }.toString()

  fun chatMessage(
    id: String,
    conversationId: String,
    groupTitle: String = "",
    senderId: String,
    senderName: String,
    subscriberId: String = "",
    text: String,
    timestampMillis: Long,
    replyToId: String? = null,
    replyToSender: String? = null,
    replyToPreview: String? = null,
    targetPeerId: String = "",
  ): String = JSONObject().apply {
    put("type", "chat_msg")
    put("id", id)
    put("conversationId", conversationId)
    if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
    put("fromPeerId", senderId)
    put("peerName", senderName)
    if (subscriberId.isNotBlank()) put("subscriberId", subscriberId)
    put("text", text)
    put("timestampMillis", timestampMillis)
    if (!replyToId.isNullOrBlank()) put("replyToId", replyToId)
    if (!replyToSender.isNullOrBlank()) put("replyToSender", replyToSender)
    if (!replyToPreview.isNullOrBlank()) put("replyToPreview", replyToPreview)
    if (targetPeerId.isNotBlank()) put("targetPeerId", targetPeerId)
  }.toString()

  fun messageAck(
    conversationId: String,
    messageId: String,
    isRead: Boolean,
    fromPeerId: String = "",
    targetPeerId: String = "",
  ): String = JSONObject().apply {
    put("type", "msg_ack")
    put("conversationId", conversationId)
    put("messageId", messageId)
    put("isRead", isRead)
    if (fromPeerId.isNotBlank()) put("fromPeerId", fromPeerId)
    if (targetPeerId.isNotBlank()) put("targetPeerId", targetPeerId)
  }.toString()

  fun reaction(
    conversationId: String,
    messageId: String,
    emoji: String,
    reactorId: String,
    action: String = "",
    eventId: String = "",
    targetPeerId: String = "",
  ): String = JSONObject().apply {
    put("type", "reaction")
    put("conversationId", conversationId)
    put("messageId", messageId)
    put("emoji", emoji)
    put("reactorId", reactorId)
    if (action.isNotBlank()) put("reactionAction", action)
    if (eventId.isNotBlank()) put("eventId", eventId)
    if (reactorId.isNotBlank()) put("fromPeerId", reactorId)
    if (targetPeerId.isNotBlank()) put("targetPeerId", targetPeerId)
  }.toString()

  fun swarmJoin(
    conversationId: String,
    peerId: String,
    displayName: String,
    groupTitle: String = "",
    targetPeerId: String = "",
  ): String = JSONObject().apply {
    put("type", "swarm_join")
    put("conversationId", conversationId)
    put("fromPeerId", peerId)
    put("peerName", displayName)
    if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
    if (targetPeerId.isNotBlank()) put("targetPeerId", targetPeerId)
  }.toString()
}

/**
 * Lightweight RFC-6455 LAN WebSocket relay server running directly on the Android device.
 * Relays signaling JSON messages between peers on the same Wi-Fi router without external cloud servers,
 * and delivers inbound client signaling/messages directly to the host device.
 */
class LocalLanWebSocketServer {
  private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.w("LocalLanWsServer", "LAN server coroutine error: ${throwable.message}", throwable)
  }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
  private var serverSocket: ServerSocket? = null
  private var acceptJob: Job? = null
  private val clients = CopyOnWriteArrayList<ClientSession>()
  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 64)
  val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

  @Volatile
  private var localPeerId: String = ""

  @Volatile
  var isRunning: Boolean = false
    private set

  fun setLocalPeerId(peerId: String) {
    localPeerId = peerId.trim()
  }

  fun hasConnectedClients(): Boolean = clients.isNotEmpty()

  fun start(port: Int, onError: (String) -> Unit) {
    stop()
    acceptJob = scope.launch {
      try {
        val server = ServerSocket(port)
        serverSocket = server
        isRunning = true
        while (isRunning && !server.isClosed) {
          val socket = server.accept()
          if (clients.size >= MAX_LAN_CLIENTS) {
            runCatching { socket.close() }
            continue
          }
          val session = ClientSession(socket)
          launch { handleClient(session) }
        }
      } catch (e: Exception) {
        if (isRunning) {
          onError("تعذر تشغيل خادم الإشارة المحلي: ${e.message}")
        }
      } finally {
        isRunning = false
      }
    }
  }

  fun stop() {
    isRunning = false
    acceptJob?.cancel()
    acceptJob = null
    clients.forEach { it.close() }
    clients.clear()
    runCatching { serverSocket?.close() }
    serverSocket = null
  }

  fun dispose() {
    stop()
    runCatching { scope.cancel() }
  }

  fun broadcastJson(payload: String): Boolean = sendJsonToTarget(payload)

  private fun sendJsonToTarget(
    payload: String,
    targetPeerId: String = "",
    exclude: ClientSession? = null,
  ): Boolean {
    if (!isRunning || clients.isEmpty()) return false
    val cleanTarget = targetPeerId.trim()
    val frame = buildTextFrame(payload)
    if (cleanTarget.isBlank()) {
      var sentAny = false
      clients.forEach { client ->
        if (client !== exclude) {
          client.sendFrame(frame)
          sentAny = true
        }
      }
      return sentAny
    }
    val matchingClients = clients.filter { client ->
      client !== exclude && client.peerId.equals(cleanTarget, ignoreCase = true)
    }
    if (matchingClients.isNotEmpty()) {
      matchingClients.forEach { it.sendFrame(frame) }
      return true
    }
    val unidentifiedClients = clients.filter { client ->
      client !== exclude && client.peerId.isBlank()
    }
    unidentifiedClients.forEach { it.sendFrame(frame) }
    return unidentifiedClients.isNotEmpty()
  }

  fun sendDescription(
    description: SessionDescription,
    peerName: String,
    fromPeerId: String = "",
    targetPeerId: String = "",
    conversationId: String = "",
  ): Boolean = sendJsonToTarget(
    payload = SignalingPayloadBuilder.description(description, peerName, fromPeerId, targetPeerId, conversationId),
    targetPeerId = targetPeerId,
  )

  fun sendIceCandidate(
    candidate: IceCandidate,
    fromPeerId: String = "",
    targetPeerId: String = "",
  ): Boolean = sendJsonToTarget(
    payload = SignalingPayloadBuilder.ice(candidate, fromPeerId, targetPeerId),
    targetPeerId = targetPeerId,
  )

  fun sendCallControl(
    type: String,
    callId: String,
    peerName: String,
    fromPeerId: String = "",
    targetPeerId: String = "",
    conversationId: String = "",
    groupTitle: String = "",
    isVideoCall: Boolean = false,
    reason: String = "",
    participants: List<CallRosterMember> = emptyList(),
  ): Boolean = sendJsonToTarget(
    payload = SignalingPayloadBuilder.callControl(
      type = type,
      callId = callId,
      peerName = peerName,
      fromPeerId = fromPeerId,
      targetPeerId = targetPeerId,
      conversationId = conversationId,
      groupTitle = groupTitle,
      isVideoCall = isVideoCall,
      reason = reason,
      participants = participants,
    ),
    targetPeerId = targetPeerId,
  )

  fun sendChatMessage(
    id: String,
    conversationId: String,
    groupTitle: String = "",
    senderId: String,
    senderName: String,
    subscriberId: String = "",
    text: String,
    timestampMillis: Long,
    replyToId: String? = null,
    replyToSender: String? = null,
    replyToPreview: String? = null,
    targetPeerId: String = "",
  ): Boolean = sendJsonToTarget(
    payload = SignalingPayloadBuilder.chatMessage(
      id = id,
      conversationId = conversationId,
      groupTitle = groupTitle,
      senderId = senderId,
      senderName = senderName,
      subscriberId = subscriberId,
      text = text,
      timestampMillis = timestampMillis,
      replyToId = replyToId,
      replyToSender = replyToSender,
      replyToPreview = replyToPreview,
      targetPeerId = targetPeerId,
    ),
    targetPeerId = targetPeerId,
  )

  fun sendMessageAck(
    conversationId: String,
    messageId: String,
    isRead: Boolean,
    fromPeerId: String = "",
    targetPeerId: String = "",
  ): Boolean = sendJsonToTarget(
    payload = SignalingPayloadBuilder.messageAck(
      conversationId = conversationId,
      messageId = messageId,
      isRead = isRead,
      fromPeerId = fromPeerId,
      targetPeerId = targetPeerId,
    ),
    targetPeerId = targetPeerId,
  )

  fun sendReaction(
    conversationId: String,
    messageId: String,
    emoji: String,
    reactorId: String,
    action: String = "",
    eventId: String = "",
    targetPeerId: String = "",
  ): Boolean = sendJsonToTarget(
    payload = SignalingPayloadBuilder.reaction(
      conversationId = conversationId,
      messageId = messageId,
      emoji = emoji,
      reactorId = reactorId,
      action = action,
      eventId = eventId,
      targetPeerId = targetPeerId,
    ),
    targetPeerId = targetPeerId,
  )

  fun sendSwarmJoin(
    conversationId: String,
    peerId: String,
    displayName: String,
    groupTitle: String = "",
    targetPeerId: String = "",
  ): Boolean = sendJsonToTarget(
    payload = SignalingPayloadBuilder.swarmJoin(
      conversationId = conversationId,
      peerId = peerId,
      displayName = displayName,
      groupTitle = groupTitle,
      targetPeerId = targetPeerId,
    ),
    targetPeerId = targetPeerId,
  )

  private fun handleClient(session: ClientSession) {
    try {
      runCatching { session.socket.soTimeout = HANDSHAKE_TIMEOUT_MS }
      val input = BufferedInputStream(session.socket.getInputStream())
      val output = session.socket.getOutputStream()
      if (!performHandshake(input, output) || clients.size >= MAX_LAN_CLIENTS) {
        session.close()
        clients.remove(session)
        return
      }
      session.startWriter(scope)
      clients.add(session)
      runCatching { session.socket.soTimeout = 0 }
      while (isRunning && !session.socket.isClosed) {
        val message = readTextFrame(input) ?: break
        val obj = runCatching { JSONObject(message) }.getOrNull() ?: continue
        val msgType = obj.safeString("type").lowercase()
        when (msgType) {
          "ping" -> session.sendFrame(buildTextFrame("{\"type\":\"pong\"}"))
          "pong" -> Unit
          "hello" -> {
            val fromPeerId = obj.safeString("fromPeerId", "").trim()
            if (fromPeerId.isNotBlank()) {
              session.peerId = fromPeerId
              scope.launch { _events.emit(SignalingEvent.PeerHelloReceived(fromPeerId)) }
            }
          }
          else -> {
            val fromPeerId = obj.safeString("fromPeerId", "").trim()
            if (fromPeerId.isNotBlank()) {
              session.peerId = fromPeerId
            }
            val targetPeerId = obj.safeString("targetPeerId", "").trim()
            parseSignalingEventJson(obj, localPeerId)?.let { event ->
              scope.launch { _events.emit(event) }
            }
            sendJsonToTarget(message, targetPeerId = targetPeerId, exclude = session)
          }
        }
      }
    } catch (_: Exception) {
      // Client disconnected
    } finally {
      clients.remove(session)
      session.close()
    }
  }

  private fun performHandshake(input: InputStream, output: OutputStream): Boolean {
    val headerLines = mutableListOf<String>()
    val lineBuf = StringBuilder()
    while (true) {
      val b = input.read()
      if (b == -1) return false
      if (b == '\n'.code) {
        val line = lineBuf.toString().trimEnd('\r')
        lineBuf.clear()
        if (line.isEmpty()) break
        if (headerLines.size >= 64) return false
        headerLines.add(line)
      } else {
        if (lineBuf.length >= 4096) return false
        lineBuf.append(b.toChar())
      }
    }
    if (headerLines.isEmpty()) return false
    val requestLine = headerLines.first()
    if (!requestLine.startsWith("GET ", ignoreCase = false) || !requestLine.contains("HTTP/", ignoreCase = true)) {
      return false
    }
    val upgradeValue = headerLines.firstOrNull {
      it.startsWith("Upgrade:", ignoreCase = true)
    }?.substringAfter(":")?.trim().orEmpty()
    if (!upgradeValue.equals("websocket", ignoreCase = true)) return false

    val connectionValue = headerLines.firstOrNull {
      it.startsWith("Connection:", ignoreCase = true)
    }?.substringAfter(":")?.trim().orEmpty()
    if (!connectionValue.contains("upgrade", ignoreCase = true)) return false

    val keyLine = headerLines.firstOrNull {
      it.startsWith("Sec-WebSocket-Key:", ignoreCase = true)
    } ?: return false
    val clientKey = keyLine.substringAfter(":").trim()
    if (clientKey.isBlank() || clientKey.length > 64) return false
    val acceptHash = MessageDigest.getInstance("SHA-1")
      .digest((clientKey + WS_GUID).toByteArray(Charsets.UTF_8))
    val acceptKey = Base64.encodeToString(acceptHash, Base64.NO_WRAP)
    val response = buildString {
      append("HTTP/1.1 101 Switching Protocols\r\n")
      append("Upgrade: websocket\r\n")
      append("Connection: Upgrade\r\n")
      append("Sec-WebSocket-Accept: $acceptKey\r\n\r\n")
    }
    output.write(response.toByteArray(Charsets.UTF_8))
    output.flush()
    return true
  }

  private fun readTextFrame(input: InputStream): String? {
    while (true) {
      val b1 = input.read()
      if (b1 == -1) return null
      val b2 = input.read()
      if (b2 == -1) return null

      val opcode = b1 and 0x0F
      if (opcode == 0x8) return null // Close frame

      val masked = (b2 and 0x80) != 0
      var length = (b2 and 0x7F).toLong()
      if (length == 126L) {
        val len1 = input.read()
        val len2 = input.read()
        if (len1 == -1 || len2 == -1) return null
        length = ((len1 shl 8) or len2).toLong()
      } else if (length == 127L) {
        var len = 0L
        for (i in 0 until 8) {
          val byteVal = input.read()
          if (byteVal == -1) return null
          len = (len shl 8) or byteVal.toLong()
        }
        length = len
      }

      if (length < 0L || length > MAX_WS_FRAME_BYTES) {
        return null
      }

      val maskKey = if (masked) {
        ByteArray(4).also { readFully(input, it) }
      } else {
        null
      }

      val payload = ByteArray(length.toInt())
      readFully(input, payload)
      if (maskKey != null) {
        for (i in payload.indices) {
          payload[i] = (payload[i].toInt() xor maskKey[i % 4].toInt()).toByte()
        }
      }

      if (opcode == 0x9 || opcode == 0xA) {
        // Ping/Pong -> continue reading
        continue
      }
      if (opcode == 0x1 || opcode == 0x0) {
        return payload.toString(Charsets.UTF_8)
      }
    }
  }

  private fun readFully(input: InputStream, buffer: ByteArray) {
    var offset = 0
    while (offset < buffer.size) {
      val read = input.read(buffer, offset, buffer.size - offset)
      if (read == -1) throw EOFException("Unexpected EOF")
      offset += read
    }
  }

  private fun buildTextFrame(message: String): ByteArray {
    val payload = message.toByteArray(Charsets.UTF_8)
    val out = ByteArrayOutputStream()
    out.write(0x81) // FIN + text frame
    when {
      payload.size <= 125 -> out.write(payload.size)
      payload.size <= 65535 -> {
        out.write(126)
        out.write((payload.size shr 8) and 0xFF)
        out.write(payload.size and 0xFF)
      }
      else -> {
        out.write(127)
        val len = payload.size.toLong()
        for (shift in 56 downTo 0 step 8) {
          out.write(((len shr shift) and 0xFF).toInt())
        }
      }
    }
    out.write(payload)
    return out.toByteArray()
  }

  private class ClientSession(val socket: Socket) {
    @Volatile
    var peerId: String = ""
    private val sendChannel = Channel<ByteArray>(capacity = 128, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var writerJob: Job? = null

    fun startWriter(scope: CoroutineScope) {
      if (writerJob != null) return
      writerJob = scope.launch(Dispatchers.IO) {
        try {
          val out = socket.getOutputStream()
          for (frame in sendChannel) {
            out.write(frame)
            out.flush()
          }
        } catch (_: Exception) {
          close()
        }
      }
    }

    fun sendFrame(frame: ByteArray) {
      if (!socket.isClosed) {
        sendChannel.trySend(frame)
      }
    }

    fun close() {
      sendChannel.close()
      writerJob?.cancel()
      writerJob = null
      runCatching { socket.close() }
    }
  }

  companion object {
    private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
    private const val MAX_WS_FRAME_BYTES = 4L * 1024L * 1024L
    private const val HANDSHAKE_TIMEOUT_MS = 10_000
    private const val MAX_LAN_CLIENTS = 64
  }
}

private const val MAX_CALL_ROSTER_MEMBERS = 64

internal fun encodeCallRosterArray(members: List<CallRosterMember>): JSONArray = JSONArray().apply {
  members.distinctBy { it.peerId.trim().lowercase() }.take(MAX_CALL_ROSTER_MEMBERS).forEach { member ->
    if (member.peerId.isNotBlank()) {
      put(
        JSONObject().apply {
          put("peerId", member.peerId.trim())
          put("displayName", member.displayName)
          if (member.publicKey.isNotBlank()) put("publicKey", member.publicKey)
          put("isJoined", member.isJoined)
        }
      )
    }
  }
}

internal fun parseCallRosterArray(array: JSONArray?): List<CallRosterMember> {
  if (array == null || array.length() == 0) return emptyList()
  val result = mutableListOf<CallRosterMember>()
  val seen = HashSet<String>()
  val limit = minOf(array.length(), MAX_CALL_ROSTER_MEMBERS)
  for (i in 0 until limit) {
    val item = array.optJSONObject(i) ?: continue
    val peerId = item.safeString("peerId", "").trim()
    if (peerId.isBlank()) continue
    val key = peerId.lowercase()
    if (!seen.add(key)) continue
    result += CallRosterMember(
      peerId = peerId,
      displayName = item.safeString("displayName", peerId.take(8)).take(80),
      publicKey = item.safeString("publicKey", ""),
      isJoined = item.safeBoolean("isJoined", false),
    )
  }
  return result
}


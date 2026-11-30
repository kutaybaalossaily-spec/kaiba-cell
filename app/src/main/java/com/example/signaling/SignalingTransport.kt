package com.example.signaling

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

sealed interface SignalingEvent {
  data object Connected : SignalingEvent
  data class Disconnected(val reason: String) : SignalingEvent
  data class Error(val message: String) : SignalingEvent
  data class OfferReceived(
    val sdp: String,
    val peerName: String,
    val fromPeerId: String = "",
    val conversationId: String = "",
  ) : SignalingEvent

  data class AnswerReceived(
    val sdp: String,
    val peerName: String,
    val fromPeerId: String = "",
    val conversationId: String = "",
  ) : SignalingEvent

  data class IceReceived(
    val candidate: IceCandidate,
    val fromPeerId: String = "",
  ) : SignalingEvent

  data class CallInviteReceived(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val conversationId: String = "",
    val groupTitle: String = "",
    val isVideoCall: Boolean = false,
  ) : SignalingEvent

  data class CallAcceptReceived(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val conversationId: String = "",
    val isVideoCall: Boolean = false,
  ) : SignalingEvent

  data class CallDeclined(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val reason: String = "declined",
    val conversationId: String = "",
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
  ) : SignalingEvent
  data class CallCancelled(
    val callId: String,
    val fromPeerId: String,
    val peerName: String,
    val reason: String = "cancelled",
    val conversationId: String = "",
  ) : SignalingEvent
  data class MessageAckReceived(
    val conversationId: String,
    val messageId: String,
    val isRead: Boolean,
    val fromPeerId: String = "",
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
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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

  private val outboundQueue = java.util.concurrent.ConcurrentLinkedQueue<String>()
  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 64)
  override val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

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

  private fun parseInboundMessage(ws: WebSocket, text: String) {
    runCatching {
      val obj = JSONObject(text)
      val type = obj.optString("type").lowercase()
      if (type == "ping") {
        runCatching { ws.send("{\"type\":\"pong\"}") }
        return
      }
      if (type == "pong") return
      val parsed = parseSignalingEventJson(obj) ?: return
      scope.launch { _events.emit(parsed) }
    }
  }
}

internal fun parseSignalingEventJson(obj: JSONObject): SignalingEvent? {
  val type = obj.optString("type").lowercase()
  val fromPeerId = obj.optString("fromPeerId", "")
  val convId = obj.optString("conversationId", "")
  val peerName = obj.optString("peerName", "")
  return when (type) {
    "offer" -> {
      val sdp = obj.optString("sdp", "")
      if (sdp.isNotEmpty()) SignalingEvent.OfferReceived(sdp, peerName, fromPeerId, convId) else null
    }
    "answer" -> {
      val sdp = obj.optString("sdp", "")
      if (sdp.isNotEmpty()) SignalingEvent.AnswerReceived(sdp, peerName, fromPeerId, convId) else null
    }
    "ice" -> {
      val cand = obj.optString("candidate", "")
      if (cand.isNotEmpty()) {
        SignalingEvent.IceReceived(
          candidate = IceCandidate(
            obj.optString("sdpMid", "0"),
            obj.optInt("sdpMLineIndex", 0),
            cand,
          ),
          fromPeerId = fromPeerId,
        )
      } else null
    }
    "call_invite" -> SignalingEvent.CallInviteReceived(
      callId = obj.optString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "نظير LAN" },
      conversationId = convId,
      groupTitle = obj.optString("groupTitle", ""),
      isVideoCall = obj.optBoolean("isVideoCall", false),
    )
    "call_accept" -> SignalingEvent.CallAcceptReceived(
      callId = obj.optString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "نظير LAN" },
      conversationId = convId,
      isVideoCall = obj.optBoolean("isVideoCall", false),
    )
    "call_decline" -> SignalingEvent.CallDeclined(
      callId = obj.optString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "الطرف الآخر" },
      reason = obj.optString("reason", "declined"),
      conversationId = convId,
    )
    "call_cancel" -> SignalingEvent.CallCancelled(
      callId = obj.optString("callId", ""),
      fromPeerId = fromPeerId,
      peerName = peerName.ifBlank { "الطرف الآخر" },
      reason = obj.optString("reason", "cancelled"),
      conversationId = convId,
    )
    "chat_msg" -> {
      val msgText = obj.optString("text", "")
      val msgId = obj.optString("id", "")
      if (msgId.isNotBlank() && msgText.isNotEmpty()) {
        SignalingEvent.ChatMessageReceived(
          id = msgId,
          conversationId = convId,
          groupTitle = obj.optString("groupTitle", ""),
          senderId = fromPeerId,
          senderName = peerName.ifBlank { "نظير Kaiba Cell" },
          subscriberId = obj.optString("subscriberId", ""),
          text = msgText,
          timestampMillis = obj.optLong("timestampMillis", System.currentTimeMillis()),
          replyToId = obj.optString("replyToId", "").takeIf { it.isNotBlank() },
          replyToSender = obj.optString("replyToSender", "").takeIf { it.isNotBlank() },
          replyToPreview = obj.optString("replyToPreview", "").takeIf { it.isNotBlank() },
        )
      } else null
    }
    "msg_ack" -> {
      val msgId = obj.optString("messageId", "")
      if (msgId.isNotBlank()) {
        SignalingEvent.MessageAckReceived(
          conversationId = convId,
          messageId = msgId,
          isRead = obj.optBoolean("isRead", false),
          fromPeerId = fromPeerId,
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
}

/**
 * Lightweight RFC-6455 LAN WebSocket relay server running directly on the Android device.
 * Relays signaling JSON messages between peers on the same Wi-Fi router without external cloud servers,
 * and delivers inbound client signaling/messages directly to the host device.
 */
class LocalLanWebSocketServer {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var serverSocket: ServerSocket? = null
  private var acceptJob: Job? = null
  private val clients = CopyOnWriteArrayList<ClientSession>()
  private val _events = MutableSharedFlow<SignalingEvent>(extraBufferCapacity = 64)
  val events: SharedFlow<SignalingEvent> = _events.asSharedFlow()

  @Volatile
  var isRunning: Boolean = false
    private set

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
          val session = ClientSession(socket)
          clients.add(session)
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

  fun broadcastJson(payload: String): Boolean {
    if (!isRunning || clients.isEmpty()) return false
    val frame = buildTextFrame(payload)
    clients.forEach { it.sendFrame(frame) }
    return true
  }

  fun sendDescription(
    description: SessionDescription,
    peerName: String,
    fromPeerId: String = "",
    targetPeerId: String = "",
    conversationId: String = "",
  ): Boolean = broadcastJson(
    SignalingPayloadBuilder.description(description, peerName, fromPeerId, targetPeerId, conversationId)
  )

  fun sendIceCandidate(
    candidate: IceCandidate,
    fromPeerId: String = "",
    targetPeerId: String = "",
  ): Boolean = broadcastJson(
    SignalingPayloadBuilder.ice(candidate, fromPeerId, targetPeerId)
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
  ): Boolean = broadcastJson(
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
    )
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
  ): Boolean = broadcastJson(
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

  fun sendMessageAck(
    conversationId: String,
    messageId: String,
    isRead: Boolean,
    fromPeerId: String = "",
    targetPeerId: String = "",
  ): Boolean = broadcastJson(
    SignalingPayloadBuilder.messageAck(
      conversationId = conversationId,
      messageId = messageId,
      isRead = isRead,
      fromPeerId = fromPeerId,
      targetPeerId = targetPeerId,
    )
  )

  private fun handleClient(session: ClientSession) {
    try {
      val input = BufferedInputStream(session.socket.getInputStream())
      val output = session.socket.getOutputStream()
      if (!performHandshake(input, output)) {
        session.close()
        clients.remove(session)
        return
      }
      while (isRunning && !session.socket.isClosed) {
        val message = readTextFrame(input) ?: break
        val obj = runCatching { JSONObject(message) }.getOrNull() ?: continue
        val msgType = obj.optString("type").lowercase()
        when (msgType) {
          "ping" -> session.sendFrame(buildTextFrame("{\"type\":\"pong\"}"))
          "pong" -> Unit
          else -> {
            parseSignalingEventJson(obj)?.let { event ->
              scope.launch { _events.emit(event) }
            }
            broadcast(message, exclude = session)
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

  private fun broadcast(message: String, exclude: ClientSession) {
    val frame = buildTextFrame(message)
    clients.forEach { client ->
      if (client !== exclude) {
        client.sendFrame(frame)
      }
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
        headerLines.add(line)
      } else {
        lineBuf.append(b.toChar())
      }
    }
    val keyLine = headerLines.firstOrNull {
      it.startsWith("Sec-WebSocket-Key:", ignoreCase = true)
    } ?: return false
    val clientKey = keyLine.substringAfter(":").trim()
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

      if (opcode == 0x9) {
        // Ping -> ignore or continue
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
    private val writeLock = Any()

    fun sendFrame(frame: ByteArray) {
      synchronized(writeLock) {
        runCatching {
          socket.getOutputStream().write(frame)
          socket.getOutputStream().flush()
        }
      }
    }

    fun close() {
      runCatching { socket.close() }
    }
  }

  companion object {
    private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
  }
}

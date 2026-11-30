package com.example.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import com.example.model.IceServerSettings
import com.example.model.NetworkPathType
import com.example.model.PresenceStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class RemotePeerMediaState(
  val peerKey: String,
  val hasVideo: Boolean = false,
  val hasAudio: Boolean = false,
  val isDataChannelOpen: Boolean = false,
)

sealed interface WebRtcEvent {
  data class LocalDescriptionReady(
    val peerKey: String,
    val description: SessionDescription,
    val candidates: List<IceCandidate>,
    val isRenegotiation: Boolean,
  ) : WebRtcEvent

  data class LocalIceCandidate(val peerKey: String, val candidate: IceCandidate) : WebRtcEvent
  data class IceGatheringChanged(val peerKey: String, val isGathering: Boolean) : WebRtcEvent
  data class IceConnectionStateChanged(val peerKey: String, val state: PeerConnection.IceConnectionState) : WebRtcEvent
  data class DataChannelStateChanged(val peerKey: String, val isOpen: Boolean) : WebRtcEvent
  data class ChatMessageReceived(
    val id: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val subscriberId: String,
    val text: String,
    val timestampMillis: Long,
    val replyToId: String?,
    val replyToSender: String?,
    val replyToPreview: String?,
  ) : WebRtcEvent

  data class FileMetadataReceived(
    val messageId: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val fileId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isVoiceNote: Boolean,
    val durationSeconds: Long,
    val timestampMillis: Long,
  ) : WebRtcEvent

  data class FileDownloadRequested(
    val fileId: String,
    val requesterPeerKey: String,
  ) : WebRtcEvent

  data class FileAttachmentReceived(
    val messageId: String,
    val conversationId: String,
    val senderId: String,
    val senderName: String,
    val fileId: String,
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray,
    val isVoiceNote: Boolean,
    val durationSeconds: Long,
    val timestampMillis: Long,
  ) : WebRtcEvent

  data class MessageAckReceived(val conversationId: String, val messageId: String, val isRead: Boolean) : WebRtcEvent
  data class ReactionReceived(val conversationId: String, val messageId: String, val emoji: String, val reactorId: String) : WebRtcEvent
  data class RemotePeerInfo(val peerKey: String, val peerName: String, val peerId: String = "", val presence: PresenceStatus = PresenceStatus.ONLINE) : WebRtcEvent
  data class RemoteCallState(val peerKey: String, val audioActive: Boolean, val videoActive: Boolean) : WebRtcEvent
  data class CallInviteReceived(
    val peerKey: String,
    val callId: String,
    val conversationId: String,
    val callerId: String,
    val callerName: String,
    val groupTitle: String,
    val isVideoCall: Boolean,
  ) : WebRtcEvent
  data class CallAcceptReceived(
    val peerKey: String,
    val callId: String,
    val conversationId: String,
    val isVideoCall: Boolean,
  ) : WebRtcEvent
  data class CallDeclineReceived(
    val peerKey: String,
    val callId: String,
    val conversationId: String,
    val reason: String,
  ) : WebRtcEvent
  data class CallCancelReceived(
    val peerKey: String,
    val callId: String,
    val conversationId: String,
    val reason: String,
  ) : WebRtcEvent
  data class NetworkPathDetected(val peerKey: String, val pathType: NetworkPathType) : WebRtcEvent
  data class MediaWarning(val arabicMessage: String) : WebRtcEvent
  data class Error(val arabicMessage: String) : WebRtcEvent
}

private class ChunkAssemblyBuffer(
  val messageId: String,
  val conversationId: String,
  val senderId: String,
  val senderName: String,
  val fileId: String,
  val fileName: String,
  val mimeType: String,
  val isVoiceNote: Boolean,
  val durationSeconds: Long,
  val timestampMillis: Long,
  val totalChunks: Int,
) {
  private val chunks = ConcurrentHashMap<Int, ByteArray>()

  fun putChunk(index: Int, data: ByteArray): ByteArray? {
    chunks[index] = data
    if (chunks.size < totalChunks) return null
    val out = ByteArrayOutputStream()
    for (i in 0 until totalChunks) {
      val part = chunks[i] ?: return null
      out.write(part)
    }
    return out.toByteArray()
  }
}

private class PeerSessionSlot(val peerKey: String) {
  var peerConnection: PeerConnection? = null
  var dataChannel: DataChannel? = null
  var audioSender: RtpSender? = null
  var videoSender: RtpSender? = null
  var remoteAudioTrack: AudioTrack? = null
  var remoteVideoTrack: VideoTrack? = null
  var remoteRenderer: SurfaceViewRenderer? = null
  var hasRemoteVideo: Boolean = false
  var hasRemoteAudio: Boolean = false
  var hasRemoteDescription: Boolean = false
  var isLocalOfferer: Boolean = false
  var pendingRenegotiation: Boolean = false
  var renegotiatedOnIceConnect: Boolean = false
  var detectedPathType: NetworkPathType = NetworkPathType.UNKNOWN
  val gatheredCandidates = mutableListOf<IceCandidate>()
  val pendingRemoteCandidates = mutableListOf<IceCandidate>()
}

/**
 * Multi-peer WebRTC engine supporting both 1:1 sessions (default [DEFAULT_PEER_KEY])
 * and multi-participant Swarm group sessions (`RTCPeerConnection` + `RTCDataChannel` per peer),
 * sharing local audio/video tracks cleanly across all connected peers.
 */
class WebRtcEngine(context: Context) {
  companion object {
    const val DEFAULT_PEER_KEY = "primary"
  }

  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

  @Volatile
  private var _eglBase: EglBase? = null
  private val eglLock = Any()
  val eglBase: EglBase?
    get() {
      _eglBase?.let { return it }
      return synchronized(eglLock) {
        _eglBase ?: runCatching { EglBase.create() }.getOrNull().also { _eglBase = it }
      }
    }

  val eglContext: EglBase.Context? get() = eglBase?.eglBaseContext

  @Volatile
  private var _peerConnectionFactory: PeerConnectionFactory? = null
  private var audioDeviceModule: JavaAudioDeviceModule? = null
  private val factoryLock = Any()
  private val sessionLock = Any()
  private val mediaLock = Any()

  private val peerSessions = ConcurrentHashMap<String, PeerSessionSlot>()
  private val remoteRenderersByPeer = ConcurrentHashMap<String, SurfaceViewRenderer>()

  private var audioSource: AudioSource? = null
  private var localAudioTrack: AudioTrack? = null
  private var callAudioFocusRequest: AudioFocusRequest? = null
  private var lastSpeakerOn: Boolean = false

  private var videoCapturer: CameraVideoCapturer? = null
  private var surfaceTextureHelper: SurfaceTextureHelper? = null
  private var videoSource: VideoSource? = null
  private var localVideoTrack: VideoTrack? = null
  private var localRenderer: SurfaceViewRenderer? = null

  private var isFrontCameraSelected = true
  private var preferredCameraDeviceName: String? = null
  private val incomingFileBuffers = ConcurrentHashMap<String, ChunkAssemblyBuffer>()
  private val approvedDownloadFileIds = ConcurrentHashMap.newKeySet<String>()
  private val deferredMetadataEmitted = ConcurrentHashMap.newKeySet<String>()
  private val deferredFileChunks = ConcurrentHashMap<String, MutableList<JSONObject>>()
  private var savedAudioStatesBeforeVoiceNote: Pair<Boolean, Map<String, Boolean>>? = null

  private val _events = MutableSharedFlow<WebRtcEvent>(extraBufferCapacity = 128)
  val events: SharedFlow<WebRtcEvent> = _events.asSharedFlow()

  private val _hasRemoteVideo = MutableStateFlow(false)
  val hasRemoteVideo: StateFlow<Boolean> = _hasRemoteVideo.asStateFlow()

  private val _hasRemoteAudio = MutableStateFlow(false)
  val hasRemoteAudio: StateFlow<Boolean> = _hasRemoteAudio.asStateFlow()

  private val _remotePeerMedia = MutableStateFlow<Map<String, RemotePeerMediaState>>(emptyMap())
  val remotePeerMedia: StateFlow<Map<String, RemotePeerMediaState>> = _remotePeerMedia.asStateFlow()

  @Volatile
  private var isCallMediaAllowed: Boolean = false
  private var iceSettings: IceServerSettings = IceServerSettings()
  val upnpPortMapper = UpnpPortMapper(appContext)

  private fun ensurePeerConnectionFactory(): PeerConnectionFactory? {
    _peerConnectionFactory?.let { return it }
    return synchronized(factoryLock) {
      _peerConnectionFactory ?: try {
        val ctx = eglBase?.eglBaseContext
        PeerConnectionFactory.initialize(
          PeerConnectionFactory.InitializationOptions.builder(appContext)
            .setEnableInternalTracer(false)
            .createInitializationOptions()
        )
        val adm = runCatching {
          JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioAttributes(
              AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            )
            .createAudioDeviceModule()
        }.getOrElse {
          runCatching {
            JavaAudioDeviceModule.builder(appContext).createAudioDeviceModule()
          }.getOrNull()
        }
        audioDeviceModule = adm
        val builder = PeerConnectionFactory.builder()
        if (adm != null) {
          builder.setAudioDeviceModule(adm)
        }
        builder
          .setVideoEncoderFactory(DefaultVideoEncoderFactory(ctx, true, true))
          .setVideoDecoderFactory(DefaultVideoDecoderFactory(ctx))
          .createPeerConnectionFactory()
          .also { _peerConnectionFactory = it }
      } catch (_: Throwable) {
        null
      }
    }
  }

  private fun processApprovedFileChunk(parsed: JSONObject) {
    val fileId = parsed.optString("fileId")
    val chunkIndex = parsed.optInt("chunkIndex", 0)
    val totalChunks = parsed.optInt("totalChunks", 1)
    val chunkData = Base64.decode(parsed.optString("data"), Base64.NO_WRAP)
    val buf = incomingFileBuffers.getOrPut(fileId) {
      ChunkAssemblyBuffer(
        messageId = parsed.optString("messageId").ifEmpty { UUID.randomUUID().toString() },
        conversationId = parsed.optString("conversationId"),
        senderId = parsed.optString("senderId"),
        senderName = parsed.optString("senderName", "الطرف الآخر"),
        fileId = fileId,
        fileName = parsed.optString("fileName", "ملف"),
        mimeType = parsed.optString("mimeType", "application/octet-stream"),
        isVoiceNote = parsed.optBoolean("isVoiceNote", false),
        durationSeconds = parsed.optLong("durationSeconds", 0L),
        timestampMillis = parsed.optLong("ts", System.currentTimeMillis()),
        totalChunks = totalChunks,
      )
    }
    val completeBytes = buf.putChunk(chunkIndex, chunkData)
    if (completeBytes != null) {
      incomingFileBuffers.remove(fileId)
      deferredMetadataEmitted.remove(fileId)
      emitEvent(
        WebRtcEvent.FileAttachmentReceived(
          messageId = buf.messageId,
          conversationId = buf.conversationId,
          senderId = buf.senderId,
          senderName = buf.senderName,
          fileId = buf.fileId,
          fileName = buf.fileName,
          mimeType = buf.mimeType,
          bytes = completeBytes,
          isVoiceNote = buf.isVoiceNote,
          durationSeconds = buf.durationSeconds,
          timestampMillis = buf.timestampMillis,
        )
      )
    }
  }

  fun updateIceSettings(settings: IceServerSettings) {
    iceSettings = settings
  }

  fun setPreferredCameraDevice(deviceName: String?) {
    preferredCameraDeviceName = deviceName?.ifBlank { null }
  }

  fun activePeerCount(): Int = peerSessions.size

  fun hasCameraHardware(): Boolean = runCatching {
    Camera2Enumerator(appContext).deviceNames.isNotEmpty()
  }.getOrDefault(false)

  fun hasBothCameras(): Boolean = runCatching {
    val enumerator = Camera2Enumerator(appContext)
    val hasFront = enumerator.deviceNames.any { enumerator.isFrontFacing(it) }
    val hasBack = enumerator.deviceNames.any { enumerator.isBackFacing(it) }
    hasFront && hasBack
  }.getOrDefault(false)

  fun attachLocalRenderer(renderer: SurfaceViewRenderer?) {
    if (localRenderer === renderer) {
      if (renderer != null) {
        localVideoTrack?.let { track ->
          runCatching { track.removeSink(renderer) }
          runCatching { track.addSink(renderer) }
          runCatching { renderer.setMirror(isFrontCameraSelected) }
        }
      }
      return
    }
    localRenderer?.let { old -> runCatching { localVideoTrack?.removeSink(old) } }
    localRenderer = renderer
    if (renderer != null) {
      localVideoTrack?.let { track ->
        runCatching { track.removeSink(renderer) }
        runCatching { track.addSink(renderer) }
      }
      runCatching { renderer.setMirror(isFrontCameraSelected) }
    }
  }

  fun attachRemoteRenderer(renderer: SurfaceViewRenderer?, peerKey: String = DEFAULT_PEER_KEY) {
    val norm = normalizePeerKey(peerKey)
    if (renderer != null) {
      remoteRenderersByPeer[norm] = renderer
    } else {
      remoteRenderersByPeer.remove(norm)
    }
    synchronized(sessionLock) {
      val slot = findBestSlot(peerKey) ?: if (renderer != null && peerSessions.isNotEmpty()) {
        peerSessions.values.firstOrNull { it.peerConnection != null } ?: peerSessions.values.firstOrNull()
      } else {
        null
      }
      if (slot != null) {
        if (slot.remoteRenderer !== renderer) {
          slot.remoteRenderer?.let { old -> runCatching { slot.remoteVideoTrack?.removeSink(old) } }
          slot.remoteRenderer = renderer
        }
        if (renderer != null) {
          runCatching { renderer.setMirror(false) }
          slot.remoteVideoTrack?.let { track ->
            runCatching { track.setEnabled(true) }
            runCatching { track.removeSink(renderer) }
            runCatching { track.addSink(renderer) }
            if (isCallMediaAllowed) {
              slot.hasRemoteVideo = true
            }
            publishAggregateMediaState()
          }
        }
      } else if (renderer != null) {
        val created = getOrCreateSlot(peerKey)
        runCatching { renderer.setMirror(false) }
        created.remoteRenderer = renderer
      }
    }
  }

  fun detachRemoteRenderer(renderer: SurfaceViewRenderer) {
    val iter = remoteRenderersByPeer.entries.iterator()
    while (iter.hasNext()) {
      if (iter.next().value === renderer) {
        iter.remove()
      }
    }
    synchronized(sessionLock) {
      peerSessions.values.forEach { slot ->
        if (slot.remoteRenderer === renderer) {
          runCatching { slot.remoteVideoTrack?.removeSink(renderer) }
          slot.remoteRenderer = null
        }
      }
    }
  }

  fun setCallMediaAllowed(allowed: Boolean) {
    isCallMediaAllowed = allowed
    peerSessions.values.forEach { slot ->
      runCatching { slot.remoteAudioTrack?.setEnabled(allowed) }
      runCatching { slot.remoteVideoTrack?.setEnabled(allowed) }
      slot.hasRemoteAudio = allowed && slot.remoteAudioTrack != null
      val pc = slot.peerConnection
      val hasReceivingVideo = pc?.transceivers?.any { t ->
        t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO &&
          (t.currentDirection == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY ||
            t.currentDirection == RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
      } == true
      slot.hasRemoteVideo = allowed && slot.remoteVideoTrack != null && hasReceivingVideo
      if (allowed) {
        slot.remoteVideoTrack?.let { track ->
          slot.remoteRenderer?.let { renderer ->
            runCatching { track.removeSink(renderer) }
            runCatching { track.addSink(renderer) }
          }
        }
      }
    }
    publishAggregateMediaState()
  }

  fun isCallMediaEnabled(): Boolean = isCallMediaAllowed

  fun isPeerDataChannelOpen(peerKey: String): Boolean =
    findBestSlot(peerKey)?.dataChannel?.state() == DataChannel.State.OPEN

  private fun normalizePeerKey(peerKey: String): String =
    peerKey.trim().lowercase().ifBlank { DEFAULT_PEER_KEY }

  private fun findBestSlot(peerKey: String): PeerSessionSlot? = synchronized(sessionLock) {
    val norm = normalizePeerKey(peerKey)
    peerSessions[norm]?.let { return it }
    if (norm == DEFAULT_PEER_KEY) {
      return peerSessions.values.firstOrNull()
    }
    if (peerSessions.size == 1 && peerSessions.containsKey(DEFAULT_PEER_KEY)) {
      return peerSessions[DEFAULT_PEER_KEY]
    }
    return null
  }

  private fun getOrCreateSlot(peerKey: String): PeerSessionSlot = synchronized(sessionLock) {
    val norm = normalizePeerKey(peerKey)
    val cachedRenderer = remoteRenderersByPeer[norm]
      ?: if (peerSessions.isEmpty() || norm == DEFAULT_PEER_KEY) remoteRenderersByPeer[DEFAULT_PEER_KEY] else null
    peerSessions[norm]?.let { existing ->
      if (existing.remoteRenderer == null && cachedRenderer != null) {
        existing.remoteRenderer = cachedRenderer
      }
      return existing
    }
    if (norm == DEFAULT_PEER_KEY && peerSessions.size == 1) {
      val soleEntry = peerSessions.entries.firstOrNull()
      if (soleEntry != null && soleEntry.value.peerConnection == null && soleEntry.value.remoteRenderer != null) {
        return soleEntry.value
      }
    }
    if (norm != DEFAULT_PEER_KEY && peerSessions.size == 1 && peerSessions.containsKey(DEFAULT_PEER_KEY)) {
      val existingPrimary = peerSessions.remove(DEFAULT_PEER_KEY)
      if (existingPrimary != null) {
        val migrated = PeerSessionSlot(norm).apply {
          peerConnection = existingPrimary.peerConnection
          dataChannel = existingPrimary.dataChannel
          audioSender = existingPrimary.audioSender
          videoSender = existingPrimary.videoSender
          remoteAudioTrack = existingPrimary.remoteAudioTrack
          remoteVideoTrack = existingPrimary.remoteVideoTrack
          remoteRenderer = existingPrimary.remoteRenderer ?: cachedRenderer
          hasRemoteVideo = existingPrimary.hasRemoteVideo
          hasRemoteAudio = existingPrimary.hasRemoteAudio
          hasRemoteDescription = existingPrimary.hasRemoteDescription
          isLocalOfferer = existingPrimary.isLocalOfferer
          pendingRenegotiation = existingPrimary.pendingRenegotiation
          renegotiatedOnIceConnect = existingPrimary.renegotiatedOnIceConnect
          detectedPathType = existingPrimary.detectedPathType
          gatheredCandidates.addAll(existingPrimary.gatheredCandidates)
          pendingRemoteCandidates.addAll(existingPrimary.pendingRemoteCandidates)
        }
        peerSessions[norm] = migrated
        return migrated
      }
    }
    return peerSessions.getOrPut(norm) {
      PeerSessionSlot(norm).apply {
        remoteRenderer = cachedRenderer
      }
    }
  }

  private fun publishAggregateMediaState() {
    val map = peerSessions.mapValues { (key, slot) ->
      RemotePeerMediaState(
        peerKey = key,
        hasVideo = slot.hasRemoteVideo,
        hasAudio = slot.hasRemoteAudio,
        isDataChannelOpen = slot.dataChannel?.state() == DataChannel.State.OPEN,
      )
    }
    _remotePeerMedia.value = map
    _hasRemoteVideo.value = map.values.any { it.hasVideo }
    _hasRemoteAudio.value = map.values.any { it.hasAudio }
  }

  private fun buildIceServers(): List<PeerConnection.IceServer> {
    val servers = mutableListOf<PeerConnection.IceServer>()

    // 1. STUN (للاتصال المباشر على الشبكة المحلية)
    servers += PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
    servers += PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
    servers += PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()

    if (iceSettings.customStunUrl.isNotBlank()) {
      servers += PeerConnection.IceServer.builder(iceSettings.customStunUrl.trim()).createIceServer()
    }

    // 2. TURN الافتراضي (Jami Fallback) - UDP و TCP معاً لضمان العمل على شبكات 4G
    servers += PeerConnection.IceServer.builder("turn:turn.jami.net:3478?transport=udp")
      .setUsername("ring")
      .setPassword("ring")
      .createIceServer()

    servers += PeerConnection.IceServer.builder("turn:turn.jami.net:3478?transport=tcp")
      .setUsername("ring")
      .setPassword("ring")
      .createIceServer()

    // 3. TURN مخصص (إذا أدخله المستخدم في الإعدادات)
    if (iceSettings.customTurnUrl.isNotBlank()) {
      val builder = PeerConnection.IceServer.builder(iceSettings.customTurnUrl.trim())
      if (iceSettings.customTurnUsername.isNotBlank()) builder.setUsername(iceSettings.customTurnUsername.trim())
      if (iceSettings.customTurnCredential.isNotBlank()) builder.setPassword(iceSettings.customTurnCredential.trim())
      servers += builder.createIceServer()
    }

    return servers
  }

  private fun ensurePeerConnection(peerKey: String = DEFAULT_PEER_KEY): PeerConnection? {
    val slot = getOrCreateSlot(peerKey)
    slot.peerConnection?.let { return it }
    upnpPortMapper.ensurePortMappedAsync()

    val rtcConfig = PeerConnection.RTCConfiguration(buildIceServers()).apply {
      sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
      iceTransportsType = PeerConnection.IceTransportsType.ALL
      bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
      rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
      tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
      continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
    }

    val factory = ensurePeerConnectionFactory() ?: return null
    val created = factory.createPeerConnection(
      rtcConfig,
      object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) {
          if (state == PeerConnection.SignalingState.STABLE && slot.pendingRenegotiation) {
            slot.pendingRenegotiation = false
            scope.launch {
              createOffer(
                isRenegotiation = slot.dataChannel?.state() == DataChannel.State.OPEN,
                peerKey = slot.peerKey,
              )
            }
          }
        }

        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
          emitEvent(WebRtcEvent.IceConnectionStateChanged(slot.peerKey, state))
          if (state == PeerConnection.IceConnectionState.CONNECTED) {
            enableTracksAndRenegotiateOnConnected(slot)
          } else if (state == PeerConnection.IceConnectionState.DISCONNECTED ||
            state == PeerConnection.IceConnectionState.FAILED ||
            state == PeerConnection.IceConnectionState.CLOSED
          ) {
            slot.renegotiatedOnIceConnect = false
          }
          if (state == PeerConnection.IceConnectionState.CONNECTED ||
            state == PeerConnection.IceConnectionState.COMPLETED
          ) {
            inspectActiveCandidatePath(slot)
          }
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
          val gathering = state == PeerConnection.IceGatheringState.GATHERING
          emitEvent(WebRtcEvent.IceGatheringChanged(slot.peerKey, gathering))
        }

        override fun onIceCandidate(candidate: IceCandidate) {
          slot.gatheredCandidates.add(candidate)
          updatePathHintFromCandidate(slot, candidate.sdp)
          emitEvent(WebRtcEvent.LocalIceCandidate(slot.peerKey, candidate))
          if (slot.dataChannel?.state() == DataChannel.State.OPEN) {
            sendControlMessageToSlot(
              slot,
              JSONObject().apply {
                put("kind", "ctrl")
                put("action", "ice")
                put("candidate", candidate.sdp)
                put("sdpMid", candidate.sdpMid ?: "0")
                put("sdpMLineIndex", candidate.sdpMLineIndex)
              },
            )
          }
        }

        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) = attachDataChannel(slot, channel)
        override fun onRenegotiationNeeded() = Unit
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit

        override fun onTrack(transceiver: RtpTransceiver) {
          val track = transceiver.receiver.track() ?: return
          when (track) {
            is VideoTrack -> {
              slot.remoteVideoTrack = track
              track.setEnabled(true)
              val receiving = isCallMediaAllowed &&
                (transceiver.currentDirection == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY ||
                  transceiver.currentDirection == RtpTransceiver.RtpTransceiverDirection.SEND_RECV ||
                  transceiver.direction == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY ||
                  transceiver.direction == RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
              slot.hasRemoteVideo = receiving
              scope.launch {
                val renderer = slot.remoteRenderer
                  ?: remoteRenderersByPeer[slot.peerKey]
                  ?: remoteRenderersByPeer[DEFAULT_PEER_KEY]
                if (renderer != null) {
                  slot.remoteRenderer = renderer
                  runCatching { renderer.setMirror(false) }
                  runCatching { track.removeSink(renderer) }
                  runCatching { track.addSink(renderer) }
                }
                publishAggregateMediaState()
              }
            }
            is AudioTrack -> {
              slot.remoteAudioTrack = track
              track.setEnabled(isCallMediaAllowed)
              slot.hasRemoteAudio = isCallMediaAllowed
              publishAggregateMediaState()
            }
          }
        }
      },
    )

    if (created == null) {
      emitEvent(WebRtcEvent.Error("تعذر تهيئة اتصال WebRTC للنظير"))
      return null
    }

    slot.peerConnection = created
    val audioTransceiverInit = RtpTransceiver.RtpTransceiverInit(
      RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
      listOf("ARDAMS"),
    )
    val videoTransceiverInit = RtpTransceiver.RtpTransceiverInit(
      RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
      listOf("ARDAMS"),
    )

    val currentAudioTrack = localAudioTrack
    if (currentAudioTrack != null) {
      slot.audioSender = runCatching {
        created.addTrack(currentAudioTrack, listOf("ARDAMS")).also { sender ->
          created.transceivers.firstOrNull { it.sender == sender }?.let { t ->
            runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
          }
        }
      }.getOrNull()
    } else if (created.transceivers.none { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO }) {
      runCatching {
        slot.audioSender = created.addTransceiver(
          MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
          audioTransceiverInit,
        )?.sender
      }
    }

    val currentVideoTrack = localVideoTrack
    if (currentVideoTrack != null) {
      slot.videoSender = runCatching {
        created.addTrack(currentVideoTrack, listOf("ARDAMS")).also { sender ->
          created.transceivers.firstOrNull { it.sender == sender }?.let { t ->
            runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
          }
        }
      }.getOrNull()
    } else if (created.transceivers.none { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }) {
      runCatching {
        slot.videoSender = created.addTransceiver(
          MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
          videoTransceiverInit,
        )?.sender
      }
    }
    return created
  }

  private fun enableTracksAndRenegotiateOnConnected(slot: PeerSessionSlot) {
    runCatching { localAudioTrack?.setEnabled(true) }
    runCatching { localVideoTrack?.setEnabled(true) }
    if (slot.isLocalOfferer && !slot.renegotiatedOnIceConnect) {
      slot.renegotiatedOnIceConnect = true
      scope.launch {
        triggerAutoRenegotiationForSlot(slot)
      }
    }
  }

  private fun attachOrUpdateTrack(
    pc: PeerConnection,
    mediaType: MediaStreamTrack.MediaType,
    track: MediaStreamTrack,
    existingSender: RtpSender?,
  ): RtpSender? {
    if (existingSender != null) {
      runCatching { existingSender.setTrack(track, false) }
      pc.transceivers.firstOrNull { it.sender == existingSender }?.let { t ->
        runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
      }
      return existingSender
    }
    val reusableTransceiver = pc.transceivers.firstOrNull { t ->
      t.mediaType == mediaType && t.sender.track() == null && !t.mid.isNullOrEmpty()
    } ?: pc.transceivers.firstOrNull { t ->
      t.mediaType == mediaType && t.sender.track() == null
    }
    if (reusableTransceiver != null) {
      runCatching {
        reusableTransceiver.sender.setTrack(track, false)
        reusableTransceiver.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
      }
      return reusableTransceiver.sender
    }
    val addedSender = runCatching { pc.addTrack(track, listOf("ARDAMS")) }.getOrNull()
    if (addedSender != null) {
      pc.transceivers.firstOrNull { it.sender == addedSender }?.let { t ->
        runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
      }
    }
    return addedSender
  }

  private fun syncSlotRemoteTracks(slot: PeerSessionSlot) {
    val pc = slot.peerConnection ?: return
    var videoTrackFound: VideoTrack? = null
    var videoReceiving = false
    var audioTrackFound: AudioTrack? = null
    var audioReceiving = false
    pc.transceivers.forEach { t ->
      val dir = t.currentDirection ?: t.direction
      val isReceiving = dir == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY ||
        dir == RtpTransceiver.RtpTransceiverDirection.SEND_RECV
      when (val tr = t.receiver.track()) {
        is VideoTrack -> {
          if (videoTrackFound == null || isReceiving) {
            videoTrackFound = tr
            if (isReceiving) videoReceiving = true
          }
        }
        is AudioTrack -> {
          if (audioTrackFound == null || isReceiving) {
            audioTrackFound = tr
            if (isReceiving) audioReceiving = true
          }
        }
      }
    }
    audioTrackFound?.let { audio ->
      slot.remoteAudioTrack = audio
      audio.setEnabled(isCallMediaAllowed)
      slot.hasRemoteAudio = isCallMediaAllowed && audioReceiving
    }
    videoTrackFound?.let { video ->
      slot.remoteVideoTrack = video
      video.setEnabled(true)
      slot.hasRemoteVideo = isCallMediaAllowed && videoReceiving
      scope.launch {
        val renderer = slot.remoteRenderer
          ?: remoteRenderersByPeer[slot.peerKey]
          ?: remoteRenderersByPeer[DEFAULT_PEER_KEY]
        if (renderer != null) {
          slot.remoteRenderer = renderer
          runCatching { renderer.setMirror(false) }
          runCatching { video.removeSink(renderer) }
          runCatching { video.addSink(renderer) }
        }
        publishAggregateMediaState()
      }
    } ?: publishAggregateMediaState()
  }

  fun createOffer(isRenegotiation: Boolean = false, peerKey: String = DEFAULT_PEER_KEY) {
    upnpPortMapper.ensurePortMappedAsync()
    val slot = getOrCreateSlot(peerKey)
    val pc = ensurePeerConnection(slot.peerKey) ?: return
    if (!isRenegotiation) {
      slot.isLocalOfferer = true
      slot.renegotiatedOnIceConnect = false
      slot.gatheredCandidates.clear()
      if (slot.dataChannel == null) {
        val init = DataChannel.Init().apply { ordered = true }
        val dc = pc.createDataChannel("kaibacell-swarm", init)
        if (dc != null) attachDataChannel(slot, dc)
      }
    }

    if (pc.transceivers.none { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO }) {
      runCatching {
        val init = RtpTransceiver.RtpTransceiverInit(
          RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
          listOf("ARDAMS"),
        )
        slot.audioSender = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, init)?.sender
      }
    }
    if (pc.transceivers.none { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }) {
      runCatching {
        val init = RtpTransceiver.RtpTransceiverInit(
          RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
          listOf("ARDAMS"),
        )
        slot.videoSender = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO, init)?.sender
      }
    }
    localAudioTrack?.let { audioTrack ->
      slot.audioSender = attachOrUpdateTrack(
        pc = pc,
        mediaType = MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
        track = audioTrack,
        existingSender = slot.audioSender,
      )
    }
    localVideoTrack?.let { videoTrack ->
      slot.videoSender = attachOrUpdateTrack(
        pc = pc,
        mediaType = MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
        track = videoTrack,
        existingSender = slot.videoSender,
      )
    }

    val constraints = MediaConstraints().apply {
      mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
      mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
    }

    pc.createOffer(
      object : SimpleSdpObserver() {
        override fun onCreateSuccess(sdp: SessionDescription) {
          pc.setLocalDescription(
            object : SimpleSdpObserver() {
              override fun onSetSuccess() {
                emitEvent(
                  WebRtcEvent.LocalDescriptionReady(
                    peerKey = slot.peerKey,
                    description = sdp,
                    candidates = slot.gatheredCandidates.toList(),
                    isRenegotiation = isRenegotiation,
                  )
                )
              }

              override fun onSetFailure(error: String?) {
                emitEvent(WebRtcEvent.Error("فشل ضبط الوصف المحلي: $error"))
              }
            },
            sdp,
          )
        }

        override fun onCreateFailure(error: String?) {
          emitEvent(WebRtcEvent.Error("فشل إنشاء عرض الاتصال: $error"))
        }
      },
      constraints,
    )
  }

  fun handleRemoteOfferAndCreateAnswer(
    sdpString: String,
    candidates: List<IceCandidate> = emptyList(),
    isRenegotiation: Boolean = false,
    peerKey: String = DEFAULT_PEER_KEY,
  ) {
    val slot = getOrCreateSlot(peerKey)
    val pc = ensurePeerConnection(slot.peerKey) ?: return
    if (!isRenegotiation) {
      slot.isLocalOfferer = false
      slot.renegotiatedOnIceConnect = false
      slot.gatheredCandidates.clear()
    }

    val applyOfferBlock = {
      val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, sdpString)
      pc.setRemoteDescription(
        object : SimpleSdpObserver() {
          override fun onSetSuccess() {
            slot.hasRemoteDescription = true
            flushPendingCandidates(slot, pc)
            candidates.forEach { pc.addIceCandidate(it) }

            localAudioTrack?.let { audioTrack ->
              val negotiatedAudio = pc.transceivers.firstOrNull {
                it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO && !it.mid.isNullOrEmpty()
              }
              if (negotiatedAudio != null) {
                runCatching {
                  negotiatedAudio.sender.setTrack(audioTrack, false)
                  negotiatedAudio.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
                }
                slot.audioSender = negotiatedAudio.sender
              }
            }
            localVideoTrack?.let { videoTrack ->
              val negotiatedVideo = pc.transceivers.firstOrNull {
                it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO && !it.mid.isNullOrEmpty()
              }
              if (negotiatedVideo != null) {
                runCatching {
                  negotiatedVideo.sender.setTrack(videoTrack, false)
                  negotiatedVideo.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
                }
                slot.videoSender = negotiatedVideo.sender
              }
            }

            val constraints = MediaConstraints().apply {
              mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
              mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
            }
            pc.createAnswer(
              object : SimpleSdpObserver() {
                override fun onCreateSuccess(answerSdp: SessionDescription) {
                  pc.setLocalDescription(
                    object : SimpleSdpObserver() {
                      override fun onSetSuccess() {
                        syncSlotRemoteTracks(slot)
                        emitEvent(
                          WebRtcEvent.LocalDescriptionReady(
                            peerKey = slot.peerKey,
                            description = answerSdp,
                            candidates = slot.gatheredCandidates.toList(),
                            isRenegotiation = isRenegotiation,
                          )
                        )
                      }

                      override fun onSetFailure(error: String?) {
                        emitEvent(WebRtcEvent.Error("فشل ضبط إجابة الاتصال: $error"))
                      }
                    },
                    answerSdp,
                  )
                }

                override fun onCreateFailure(error: String?) {
                  emitEvent(WebRtcEvent.Error("فشل إنشاء إجابة الاتصال: $error"))
                }
              },
              constraints,
            )
          }

          override fun onSetFailure(error: String?) {
            emitEvent(WebRtcEvent.Error("تعذر قبول عرض الاتصال: $error"))
          }
        },
        remoteDesc,
      )
    }

    if (pc.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER) {
      pc.setLocalDescription(
        object : SimpleSdpObserver() {
          override fun onSetSuccess() {
            applyOfferBlock()
          }

          override fun onSetFailure(error: String?) {
            applyOfferBlock()
          }
        },
        SessionDescription(SessionDescription.Type.ROLLBACK, ""),
      )
    } else {
      applyOfferBlock()
    }
  }

  fun applyRemoteAnswer(
    sdpString: String,
    candidates: List<IceCandidate> = emptyList(),
    peerKey: String = DEFAULT_PEER_KEY,
  ) {
    val slot = findBestSlot(peerKey) ?: run {
      emitEvent(WebRtcEvent.Error("يرجى إنشاء عرض الاتصال أولاً قبل تطبيق الإجابة"))
      return
    }
    val pc = slot.peerConnection ?: run {
      emitEvent(WebRtcEvent.Error("يرجى إنشاء عرض الاتصال أولاً قبل تطبيق الإجابة"))
      return
    }
    val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, sdpString)
    pc.setRemoteDescription(
      object : SimpleSdpObserver() {
        override fun onSetSuccess() {
          slot.hasRemoteDescription = true
          flushPendingCandidates(slot, pc)
          candidates.forEach { pc.addIceCandidate(it) }
          syncSlotRemoteTracks(slot)
        }

        override fun onSetFailure(error: String?) {
          emitEvent(WebRtcEvent.Error("تعذر تطبيق إجابة الاتصال: $error"))
        }
      },
      remoteDesc,
    )
  }

  fun addRemoteIceCandidate(candidate: IceCandidate, peerKey: String = DEFAULT_PEER_KEY) {
    val slot = getOrCreateSlot(peerKey)
    val pc = slot.peerConnection
    if (pc != null && slot.hasRemoteDescription) {
      pc.addIceCandidate(candidate)
    } else {
      slot.pendingRemoteCandidates.add(candidate)
    }
  }

  private fun flushPendingCandidates(slot: PeerSessionSlot, pc: PeerConnection) {
    if (slot.pendingRemoteCandidates.isNotEmpty()) {
      slot.pendingRemoteCandidates.forEach { pc.addIceCandidate(it) }
      slot.pendingRemoteCandidates.clear()
    }
  }

  private fun openDataChannels(): List<DataChannel> =
    peerSessions.values.mapNotNull { it.dataChannel }.filter { it.state() == DataChannel.State.OPEN }

  fun sendChatMessage(
    id: String,
    conversationId: String,
    senderId: String,
    senderName: String,
    subscriberId: String,
    text: String,
    timestampMillis: Long,
    replyToId: String? = null,
    replyToSender: String? = null,
    replyToPreview: String? = null,
  ): Boolean {
    val channels = openDataChannels()
    if (channels.isEmpty()) return false
    val payload = JSONObject().apply {
      put("kind", "chat")
      put("id", id)
      put("conversationId", conversationId)
      put("senderId", senderId)
      put("sender", senderName)
      put("subscriberId", subscriberId)
      put("text", text)
      put("ts", timestampMillis)
      if (!replyToId.isNullOrBlank()) put("replyToId", replyToId)
      if (!replyToSender.isNullOrBlank()) put("replyToSender", replyToSender)
      if (!replyToPreview.isNullOrBlank()) put("replyToPreview", replyToPreview)
    }.toString()
    val bytes = payload.toByteArray(Charsets.UTF_8)
    var sentAny = false
    channels.forEach { dc ->
      if (dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))) sentAny = true
    }
    return sentAny
  }

  fun sendFileOverDataChannel(
    messageId: String,
    conversationId: String,
    senderId: String,
    senderName: String,
    fileId: String,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
    isVoiceNote: Boolean,
    durationSeconds: Long,
    timestampMillis: Long,
  ): Boolean {
    val channels = openDataChannels()
    if (channels.isEmpty()) return false

    val chunkSize = 16 * 1024
    val totalChunks = ((bytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
    for (index in 0 until totalChunks) {
      val start = index * chunkSize
      val end = minOf(start + chunkSize, bytes.size)
      val slice = if (bytes.isEmpty()) ByteArray(0) else bytes.copyOfRange(start, end)
      val b64 = Base64.encodeToString(slice, Base64.NO_WRAP)
      val chunkJson = JSONObject().apply {
        put("kind", "file_chunk")
        put("messageId", messageId)
        put("conversationId", conversationId)
        put("senderId", senderId)
        put("senderName", senderName)
        put("fileId", fileId)
        put("fileName", fileName)
        put("mimeType", mimeType)
        put("isVoiceNote", isVoiceNote)
        put("durationSeconds", durationSeconds)
        put("ts", timestampMillis)
        put("chunkIndex", index)
        put("totalChunks", totalChunks)
        put("data", b64)
      }.toString()
      val payloadBytes = chunkJson.toByteArray(Charsets.UTF_8)
      var sentAny = false
      channels.forEach { dc ->
        if (dc.send(DataChannel.Buffer(ByteBuffer.wrap(payloadBytes), false))) sentAny = true
      }
      if (!sentAny) return false
    }
    return true
  }

  fun sendFileMetadataOffer(
    messageId: String,
    conversationId: String,
    senderId: String,
    senderName: String,
    fileId: String,
    fileName: String,
    mimeType: String,
    sizeBytes: Long,
    isVoiceNote: Boolean,
    durationSeconds: Long,
    timestampMillis: Long,
  ): Boolean {
    val channels = openDataChannels()
    if (channels.isEmpty()) return false
    val metaJson = JSONObject().apply {
      put("kind", "file_meta")
      put("messageId", messageId)
      put("conversationId", conversationId)
      put("senderId", senderId)
      put("senderName", senderName)
      put("fileId", fileId)
      put("fileName", fileName)
      put("mimeType", mimeType)
      put("sizeBytes", sizeBytes)
      put("isVoiceNote", isVoiceNote)
      put("durationSeconds", durationSeconds)
      put("ts", timestampMillis)
    }.toString()
    val payloadBytes = metaJson.toByteArray(Charsets.UTF_8)
    var sentAny = false
    channels.forEach { dc ->
      if (dc.send(DataChannel.Buffer(ByteBuffer.wrap(payloadBytes), false))) sentAny = true
    }
    return sentAny
  }

  fun requestFileDownload(fileId: String, senderPeerId: String = ""): Boolean {
    if (fileId.isBlank()) return false
    approvedDownloadFileIds.add(fileId)
    val buffered = deferredFileChunks.remove(fileId)
    if (!buffered.isNullOrEmpty()) {
      buffered.forEach { chunkJson ->
        processApprovedFileChunk(chunkJson)
      }
      return true
    }
    broadcastControlMessage(
      JSONObject().apply {
        put("kind", "ctrl")
        put("action", "file_request")
        put("fileId", fileId)
        if (senderPeerId.isNotBlank()) put("targetPeerId", senderPeerId)
      }
    )
    return openDataChannels().isNotEmpty()
  }

  fun sendReaction(conversationId: String, messageId: String, emoji: String, reactorId: String) {
    broadcastControlMessage(
      JSONObject().apply {
        put("kind", "ctrl")
        put("action", "reaction")
        put("conversationId", conversationId)
        put("messageId", messageId)
        put("emoji", emoji)
        put("reactorId", reactorId)
      }
    )
  }

  fun sendMessageAck(
    conversationId: String,
    messageId: String,
    isRead: Boolean,
    targetPeerKey: String? = null,
  ) {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "msg_ack")
      put("conversationId", conversationId)
      put("messageId", messageId)
      put("isRead", isRead)
    }
    if (!targetPeerKey.isNullOrBlank()) {
      sendControlMessageToSlotBoolean(peerSessions[targetPeerKey], payload)
    } else {
      broadcastControlMessage(payload)
    }
  }

  fun sendPeerGreeting(peerName: String, peerId: String = "", presence: PresenceStatus = PresenceStatus.ONLINE) {
    broadcastControlMessage(
      JSONObject().apply {
        put("kind", "ctrl")
        put("action", "peer_info")
        put("peerName", peerName)
        if (peerId.isNotBlank()) put("peerId", peerId)
        put("presence", presence.name)
      }
    )
  }

  fun sendCallStateNotice(audioActive: Boolean, videoActive: Boolean) {
    broadcastControlMessage(
      JSONObject().apply {
        put("kind", "ctrl")
        put("action", "call_state")
        put("audioActive", audioActive)
        put("videoActive", videoActive)
      }
    )
  }

  fun sendCallInvite(
    callId: String,
    conversationId: String,
    callerId: String,
    callerName: String,
    groupTitle: String,
    isVideoCall: Boolean,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_invite")
      put("callId", callId)
      put("conversationId", conversationId)
      put("callerId", callerId)
      put("callerName", callerName)
      put("groupTitle", groupTitle)
      put("isVideoCall", isVideoCall)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      sendControlMessageToSlotBoolean(peerSessions[targetPeerKey], payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendCallAccept(
    callId: String,
    conversationId: String,
    isVideoCall: Boolean,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_accept")
      put("callId", callId)
      put("conversationId", conversationId)
      put("isVideoCall", isVideoCall)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      sendControlMessageToSlotBoolean(peerSessions[targetPeerKey], payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendCallDecline(
    callId: String,
    conversationId: String,
    reason: String = "declined",
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_decline")
      put("callId", callId)
      put("conversationId", conversationId)
      put("reason", reason)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      sendControlMessageToSlotBoolean(peerSessions[targetPeerKey], payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendCallCancel(
    callId: String,
    conversationId: String,
    reason: String = "cancelled",
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_cancel")
      put("callId", callId)
      put("conversationId", conversationId)
      put("reason", reason)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      sendControlMessageToSlotBoolean(peerSessions[targetPeerKey], payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  private fun sendControlMessageToSlot(slot: PeerSessionSlot, json: JSONObject) {
    sendControlMessageToSlotBoolean(slot, json)
  }

  private fun sendControlMessageToSlotBoolean(slot: PeerSessionSlot?, json: JSONObject): Boolean {
    val dc = slot?.dataChannel ?: return false
    if (dc.state() != DataChannel.State.OPEN) return false
    val bytes = json.toString().toByteArray(Charsets.UTF_8)
    return dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
  }

  private fun broadcastControlMessage(json: JSONObject) {
    broadcastControlMessageBoolean(json)
  }

  private fun broadcastControlMessageBoolean(json: JSONObject): Boolean {
    val bytes = json.toString().toByteArray(Charsets.UTF_8)
    var sent = false
    openDataChannels().forEach { dc ->
      if (dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))) sent = true
    }
    return sent
  }

  private fun attachDataChannel(slot: PeerSessionSlot, channel: DataChannel) {
    slot.dataChannel = channel
    channel.registerObserver(
      object : DataChannel.Observer {
        override fun onBufferedAmountChange(previousAmount: Long) = Unit

        override fun onStateChange() {
          val isOpen = channel.state() == DataChannel.State.OPEN
          publishAggregateMediaState()
          emitEvent(WebRtcEvent.DataChannelStateChanged(slot.peerKey, isOpen))
        }

        override fun onMessage(buffer: DataChannel.Buffer) {
          val bytes = ByteArray(buffer.data.remaining())
          buffer.data.get(bytes)
          val raw = bytes.toString(Charsets.UTF_8)
          handleInboundDataChannelMessage(slot, raw)
        }
      }
    )
    if (channel.state() == DataChannel.State.OPEN) {
      publishAggregateMediaState()
      emitEvent(WebRtcEvent.DataChannelStateChanged(slot.peerKey, true))
    }
  }

  private fun handleInboundDataChannelMessage(slot: PeerSessionSlot, raw: String) {
    val parsed = runCatching { JSONObject(raw) }.getOrNull()
    if (parsed == null) {
      emitEvent(
        WebRtcEvent.ChatMessageReceived(
          id = UUID.randomUUID().toString(),
          conversationId = "",
          senderId = slot.peerKey,
          senderName = "الطرف الآخر",
          subscriberId = "P2P",
          text = raw,
          timestampMillis = System.currentTimeMillis(),
          replyToId = null,
          replyToSender = null,
          replyToPreview = null,
        )
      )
      return
    }

    when (parsed.optString("kind")) {
      "ctrl" -> {
        when (parsed.optString("action")) {
          "renegotiate_offer" -> {
            val sdp = parsed.optString("sdp")
            if (sdp.isNotEmpty()) {
              scope.launch {
                handleRemoteOfferAndCreateAnswer(sdpString = sdp, isRenegotiation = true, peerKey = slot.peerKey)
              }
            }
          }
          "renegotiate_answer" -> {
            val sdp = parsed.optString("sdp")
            if (sdp.isNotEmpty()) {
              scope.launch { applyRemoteAnswer(sdpString = sdp, peerKey = slot.peerKey) }
            }
          }
          "ice" -> {
            val cand = parsed.optString("candidate")
            if (cand.isNotEmpty()) {
              addRemoteIceCandidate(
                IceCandidate(
                  parsed.optString("sdpMid", "0"),
                  parsed.optInt("sdpMLineIndex", 0),
                  cand,
                ),
                peerKey = slot.peerKey,
              )
            }
          }
          "peer_info" -> {
            val name = parsed.optString("peerName")
            val pid = parsed.optString("peerId", "")
            val pres = runCatching {
              PresenceStatus.valueOf(parsed.optString("presence", PresenceStatus.ONLINE.name))
            }.getOrDefault(PresenceStatus.ONLINE)
            if (name.isNotEmpty()) emitEvent(WebRtcEvent.RemotePeerInfo(slot.peerKey, name, pid, pres))
          }
          "call_state" -> {
            val audio = parsed.optBoolean("audioActive", false)
            val video = parsed.optBoolean("videoActive", false)
            if (isCallMediaAllowed) {
              slot.hasRemoteAudio = audio
              slot.hasRemoteVideo = video && slot.remoteVideoTrack != null
              publishAggregateMediaState()
            }
            emitEvent(WebRtcEvent.RemoteCallState(slot.peerKey, audio, video))
          }
          "call_invite" -> {
            emitEvent(
              WebRtcEvent.CallInviteReceived(
                peerKey = slot.peerKey,
                callId = parsed.optString("callId"),
                conversationId = parsed.optString("conversationId"),
                callerId = parsed.optString("callerId"),
                callerName = parsed.optString("callerName", "الطرف الآخر"),
                groupTitle = parsed.optString("groupTitle"),
                isVideoCall = parsed.optBoolean("isVideoCall", false),
              )
            )
          }
          "call_accept" -> {
            emitEvent(
              WebRtcEvent.CallAcceptReceived(
                peerKey = slot.peerKey,
                callId = parsed.optString("callId"),
                conversationId = parsed.optString("conversationId"),
                isVideoCall = parsed.optBoolean("isVideoCall", false),
              )
            )
          }
          "call_decline" -> {
            emitEvent(
              WebRtcEvent.CallDeclineReceived(
                peerKey = slot.peerKey,
                callId = parsed.optString("callId"),
                conversationId = parsed.optString("conversationId"),
                reason = parsed.optString("reason", "declined"),
              )
            )
          }
          "call_cancel" -> {
            emitEvent(
              WebRtcEvent.CallCancelReceived(
                peerKey = slot.peerKey,
                callId = parsed.optString("callId"),
                conversationId = parsed.optString("conversationId"),
                reason = parsed.optString("reason", "cancelled"),
              )
            )
          }
          "reaction" -> {
            emitEvent(
              WebRtcEvent.ReactionReceived(
                conversationId = parsed.optString("conversationId"),
                messageId = parsed.optString("messageId"),
                emoji = parsed.optString("emoji"),
                reactorId = parsed.optString("reactorId"),
              )
            )
          }
          "msg_ack" -> {
            emitEvent(
              WebRtcEvent.MessageAckReceived(
                conversationId = parsed.optString("conversationId"),
                messageId = parsed.optString("messageId"),
                isRead = parsed.optBoolean("isRead", false),
              )
            )
          }
          "file_request" -> {
            val requestedFileId = parsed.optString("fileId")
            if (requestedFileId.isNotBlank()) {
              emitEvent(
                WebRtcEvent.FileDownloadRequested(
                  fileId = requestedFileId,
                  requesterPeerKey = slot.peerKey,
                )
              )
            }
          }
        }
      }
      "file_meta" -> {
        val fileId = parsed.optString("fileId").ifBlank { UUID.randomUUID().toString() }
        emitEvent(
          WebRtcEvent.FileMetadataReceived(
            messageId = parsed.optString("messageId").ifEmpty { UUID.randomUUID().toString() },
            conversationId = parsed.optString("conversationId"),
            senderId = parsed.optString("senderId"),
            senderName = parsed.optString("senderName", "الطرف الآخر"),
            fileId = fileId,
            fileName = parsed.optString("fileName", "ملف"),
            mimeType = parsed.optString("mimeType", "application/octet-stream"),
            sizeBytes = parsed.optLong("sizeBytes", 0L),
            isVoiceNote = parsed.optBoolean("isVoiceNote", false),
            durationSeconds = parsed.optLong("durationSeconds", 0L),
            timestampMillis = parsed.optLong("ts", System.currentTimeMillis()),
          )
        )
      }
      "file_chunk" -> {
        val fileId = parsed.optString("fileId")
        val isVoiceNote = parsed.optBoolean("isVoiceNote", false)
        if (!isVoiceNote && !approvedDownloadFileIds.contains(fileId)) {
          val list = deferredFileChunks.getOrPut(fileId) { java.util.Collections.synchronizedList(mutableListOf()) }
          list.add(parsed)
          if (deferredMetadataEmitted.add(fileId)) {
            val totalChunks = parsed.optInt("totalChunks", 1).coerceAtLeast(1)
            val estSize = parsed.optLong("sizeBytes", totalChunks.toLong() * 16L * 1024L)
            emitEvent(
              WebRtcEvent.FileMetadataReceived(
                messageId = parsed.optString("messageId").ifEmpty { UUID.randomUUID().toString() },
                conversationId = parsed.optString("conversationId"),
                senderId = parsed.optString("senderId"),
                senderName = parsed.optString("senderName", "الطرف الآخر"),
                fileId = fileId,
                fileName = parsed.optString("fileName", "ملف"),
                mimeType = parsed.optString("mimeType", "application/octet-stream"),
                sizeBytes = estSize,
                isVoiceNote = false,
                durationSeconds = parsed.optLong("durationSeconds", 0L),
                timestampMillis = parsed.optLong("ts", System.currentTimeMillis()),
              )
            )
          }
        } else {
          processApprovedFileChunk(parsed)
        }
      }
      else -> {
        val msgId = parsed.optString("id").ifEmpty { UUID.randomUUID().toString() }
        val convId = parsed.optString("conversationId")
        emitEvent(
          WebRtcEvent.ChatMessageReceived(
            id = msgId,
            conversationId = convId,
            senderId = parsed.optString("senderId"),
            senderName = parsed.optString("sender", "الطرف الآخر"),
            subscriberId = parsed.optString("subscriberId", "P2P"),
            text = parsed.optString("text", raw),
            timestampMillis = parsed.optLong("ts", System.currentTimeMillis()),
            replyToId = parsed.optString("replyToId").ifBlank { null },
            replyToSender = parsed.optString("replyToSender").ifBlank { null },
            replyToPreview = parsed.optString("replyToPreview").ifBlank { null },
          )
        )
      }
    }
  }

  private fun requestCallAudioFocus() {
    val am = audioManager ?: return
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        if (callAudioFocusRequest == null) {
          val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
          callAudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .build()
        }
        callAudioFocusRequest?.let { req -> runCatching { am.requestAudioFocus(req) } }
      } else {
        @Suppress("DEPRECATION")
        runCatching {
          am.requestAudioFocus(
            null,
            AudioManager.STREAM_VOICE_CALL,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
          )
        }
      }
    }
  }

  private fun abandonCallAudioFocus() {
    val am = audioManager ?: return
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        callAudioFocusRequest?.let { req -> runCatching { am.abandonAudioFocusRequest(req) } }
        callAudioFocusRequest = null
      } else {
        @Suppress("DEPRECATION")
        runCatching { am.abandonAudioFocus(null) }
      }
    }
  }

  fun startAudio(speakerOn: Boolean, renegotiate: Boolean = true): Boolean = synchronized(mediaLock) {
    return@synchronized runCatching {
      isCallMediaAllowed = true
      requestCallAudioFocus()
      runCatching { audioDeviceModule?.setMicrophoneMute(false) }
      runCatching { audioDeviceModule?.setSpeakerMute(false) }
      runCatching { audioManager?.isMicrophoneMute = false }
      if (peerSessions.isEmpty()) ensurePeerConnection(DEFAULT_PEER_KEY)
      if (localAudioTrack == null) {
        val audioConstraints = MediaConstraints().apply {
          mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
          mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
          mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
          mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
          mandatory.add(MediaConstraints.KeyValuePair("googTypingNoiseDetection", "true"))
        }
        val factory = ensurePeerConnectionFactory()
          ?: throw IllegalStateException("محرك WebRTC غير متاح في هذه البيئة")
        val source = factory.createAudioSource(audioConstraints)
        val track = factory.createAudioTrack("ARDAMSa0", source)
        track.setEnabled(true)
        audioSource = source
        localAudioTrack = track
        peerSessions.values.forEach { slot ->
          slot.peerConnection?.let { pc ->
            slot.audioSender = attachOrUpdateTrack(
              pc = pc,
              mediaType = MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
              track = track,
              existingSender = slot.audioSender,
            )
          }
        }
      } else {
        localAudioTrack?.let { track ->
          track.setEnabled(true)
          peerSessions.values.forEach { slot ->
            slot.peerConnection?.let { pc ->
              slot.audioSender = attachOrUpdateTrack(
                pc = pc,
                mediaType = MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                track = track,
                existingSender = slot.audioSender,
              )
            }
          }
        }
      }
      peerSessions.values.forEach { slot ->
        runCatching { slot.remoteAudioTrack?.setEnabled(true) }
      }
      configureAudioRouting(speakerOn)
      if (renegotiate) triggerAutoRenegotiationIfReady()
      true
    }.getOrElse { err ->
      emitEvent(
        WebRtcEvent.MediaWarning(
          "تعذر تشغيل الميكروفون (${err.localizedMessage ?: "مقيد"}). الدردشة النصية وتبادل الإشارات ما زالا يعملان."
        )
      )
      false
    }
  }

  fun setMicMuted(muted: Boolean) {
    runCatching { localAudioTrack?.setEnabled(!muted) }
    runCatching { audioDeviceModule?.setMicrophoneMute(muted) }
  }

  fun pauseCallAudioForVoiceNote(pause: Boolean) {
    runCatching {
      if (pause) {
        if (savedAudioStatesBeforeVoiceNote == null) {
          val localWasEnabled = localAudioTrack?.enabled() ?: false
          val remoteMap = peerSessions.entries.associate { (k, slot) ->
            k to (slot.remoteAudioTrack?.enabled() ?: false)
          }
          savedAudioStatesBeforeVoiceNote = localWasEnabled to remoteMap
        }
        runCatching { localAudioTrack?.setEnabled(false) }
        runCatching { audioDeviceModule?.setMicrophoneMute(true) }
        peerSessions.values.forEach { slot -> runCatching { slot.remoteAudioTrack?.setEnabled(false) } }
      } else {
        val saved = savedAudioStatesBeforeVoiceNote
        savedAudioStatesBeforeVoiceNote = null
        if (saved != null) {
          runCatching { localAudioTrack?.setEnabled(saved.first) }
          runCatching { audioDeviceModule?.setMicrophoneMute(!saved.first) }
          saved.second.forEach { (k, wasEnabled) ->
            runCatching { peerSessions[k]?.remoteAudioTrack?.setEnabled(wasEnabled) }
          }
        }
        if (localAudioTrack != null || localVideoTrack != null) {
          requestCallAudioFocus()
          configureAudioRouting(lastSpeakerOn)
        }
      }
    }
  }

  fun setSpeakerphoneOn(speakerOn: Boolean) {
    configureAudioRouting(speakerOn)
  }

  private fun configureAudioRouting(speakerOn: Boolean) {
    lastSpeakerOn = speakerOn
    val am = audioManager ?: return
    runCatching {
      am.mode = AudioManager.MODE_IN_COMMUNICATION
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      runCatching {
        val devices = runCatching { am.availableCommunicationDevices }.getOrDefault(emptyList())
        val targetDevice = if (speakerOn) {
          devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        } else {
          devices.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
              it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
              it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
              it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
              it.type == AudioDeviceInfo.TYPE_USB_HEADSET
          } ?: devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
        }
        if (targetDevice != null) {
          runCatching { am.setCommunicationDevice(targetDevice) }
        } else {
          runCatching { am.clearCommunicationDevice() }
        }
      }
    }
    runCatching {
      @Suppress("DEPRECATION")
      am.isSpeakerphoneOn = speakerOn
    }
  }

  fun stopAudio() = synchronized(mediaLock) {
    runCatching {
      runCatching { localAudioTrack?.setEnabled(false) }
      peerSessions.values.forEach { slot ->
        slot.audioSender?.let { sender ->
          runCatching { sender.setTrack(null, false) }
          slot.peerConnection?.transceivers?.firstOrNull { it.sender == sender }?.let { t ->
            runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.RECV_ONLY }
          }
        }
        slot.audioSender = null
      }
      runCatching { localAudioTrack?.dispose() }
      localAudioTrack = null
      runCatching { audioSource?.dispose() }
      audioSource = null
      abandonCallAudioFocus()
      if (localVideoTrack == null) {
        val am = audioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          runCatching { am?.clearCommunicationDevice() }
        }
        runCatching { am?.mode = AudioManager.MODE_NORMAL }
        runCatching {
          @Suppress("DEPRECATION")
          if (am != null) am.isSpeakerphoneOn = false
        }
      }
    }
  }

  fun startVideo(renegotiate: Boolean = true): Boolean = synchronized(mediaLock) {
    return@synchronized runCatching {
      isCallMediaAllowed = true
      if (peerSessions.isEmpty()) ensurePeerConnection(DEFAULT_PEER_KEY)
      if (localVideoTrack != null) {
        localVideoTrack?.let { track ->
          runCatching { track.setEnabled(true) }
          localRenderer?.let { renderer ->
            runCatching { track.removeSink(renderer) }
            runCatching { track.addSink(renderer) }
            runCatching { renderer.setMirror(isFrontCameraSelected) }
          }
          peerSessions.values.forEach { slot ->
            slot.peerConnection?.let { pc ->
              slot.videoSender = attachOrUpdateTrack(
                pc = pc,
                mediaType = MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                track = track,
                existingSender = slot.videoSender,
              )
            }
          }
        }
        if (renegotiate) triggerAutoRenegotiationIfReady()
        return@synchronized true
      }
      val enumerator = Camera2Enumerator(appContext)
      val deviceName = pickCameraDevice(enumerator, front = isFrontCameraSelected)
        ?: throw IllegalStateException("لا توجد كاميرا متاحة على هذا الجهاز")

      val capturer = enumerator.createCapturer(deviceName, null)
        ?: throw IllegalStateException("تعذر فتح وحدة التقاط الكاميرا")

      val factory = ensurePeerConnectionFactory()
        ?: throw IllegalStateException("محرك WebRTC غير متاح في هذه البيئة")
      val ctx = eglBase?.eglBaseContext
        ?: throw IllegalStateException("سياق الرسوميات غير متاح")
      val helper = SurfaceTextureHelper.create("KaibaCaptureThread", ctx)
      val source = factory.createVideoSource(capturer.isScreencast)
      capturer.initialize(helper, appContext, source.capturerObserver)
      capturer.startCapture(640, 480, 30)

      val track = factory.createVideoTrack("ARDAMSv0", source)
      track.setEnabled(true)

      videoCapturer = capturer
      surfaceTextureHelper = helper
      videoSource = source
      localVideoTrack = track
      localRenderer?.let { renderer ->
        runCatching { track.removeSink(renderer) }
        runCatching { track.addSink(renderer) }
        runCatching { renderer.setMirror(isFrontCameraSelected) }
      }
      peerSessions.values.forEach { slot ->
        slot.peerConnection?.let { pc ->
          slot.videoSender = attachOrUpdateTrack(
            pc = pc,
            mediaType = MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
            track = track,
            existingSender = slot.videoSender,
          )
        }
      }
      if (renegotiate) triggerAutoRenegotiationIfReady()
      true
    }.getOrElse { err ->
      stopVideo()
      emitEvent(
        WebRtcEvent.MediaWarning(
          "تعذر تشغيل الكاميرا (${err.localizedMessage ?: "غير متاحة"}). يمكنك الاستمرار في المحادثة النصية أو الصوتية."
        )
      )
      false
    }
  }

  fun setCameraEnabled(enabled: Boolean) {
    runCatching { localVideoTrack?.setEnabled(enabled) }
  }

  fun switchCamera(onSwitched: (Boolean) -> Unit) {
    val capturer = videoCapturer ?: return
    runCatching {
      capturer.switchCamera(
        object : CameraVideoCapturer.CameraSwitchHandler {
          override fun onCameraSwitchDone(isFrontCamera: Boolean) {
            isFrontCameraSelected = isFrontCamera
            scope.launch {
              runCatching { localRenderer?.setMirror(isFrontCamera) }
              onSwitched(isFrontCamera)
            }
          }

          override fun onCameraSwitchError(errorDescription: String?) {
            emitEvent(WebRtcEvent.MediaWarning("تعذر تبديل الكاميرا: $errorDescription"))
          }
        }
      )
    }
  }

  fun stopVideo() = synchronized(mediaLock) {
    runCatching {
      runCatching { localVideoTrack?.setEnabled(false) }
      localRenderer?.let { renderer -> runCatching { localVideoTrack?.removeSink(renderer) } }
      runCatching { videoCapturer?.stopCapture() }
    }
    runCatching { videoCapturer?.dispose() }
    videoCapturer = null
    peerSessions.values.forEach { slot ->
      slot.videoSender?.let { sender ->
        runCatching { sender.setTrack(null, false) }
        slot.peerConnection?.transceivers?.firstOrNull { it.sender == sender }?.let { t ->
          runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.RECV_ONLY }
        }
      }
      slot.videoSender = null
    }
    runCatching { localVideoTrack?.dispose() }
    localVideoTrack = null
    runCatching { videoSource?.dispose() }
    videoSource = null
    runCatching { surfaceTextureHelper?.dispose() }
    surfaceTextureHelper = null
  }

  fun sendRenegotiationOfferOverDataChannel(sdp: SessionDescription, peerKey: String = DEFAULT_PEER_KEY): Boolean {
    val slot = findBestSlot(peerKey) ?: return false
    return sendControlMessageToSlotBoolean(
      slot,
      JSONObject().apply {
        put("kind", "ctrl")
        put("action", "renegotiate_offer")
        put("sdp", sdp.description)
      },
    )
  }

  fun sendRenegotiationAnswerOverDataChannel(sdp: SessionDescription, peerKey: String = DEFAULT_PEER_KEY): Boolean {
    val slot = findBestSlot(peerKey) ?: return false
    return sendControlMessageToSlotBoolean(
      slot,
      JSONObject().apply {
        put("kind", "ctrl")
        put("action", "renegotiate_answer")
        put("sdp", sdp.description)
      },
    )
  }

  private fun triggerAutoRenegotiationForSlot(slot: PeerSessionSlot) {
    val pc = slot.peerConnection ?: return
    if (pc.signalingState() == PeerConnection.SignalingState.STABLE) {
      slot.pendingRenegotiation = false
      createOffer(
        isRenegotiation = slot.dataChannel?.state() == DataChannel.State.OPEN,
        peerKey = slot.peerKey,
      )
    } else {
      slot.pendingRenegotiation = true
    }
  }

  fun triggerAutoRenegotiationIfReady() {
    peerSessions.values.forEach { slot ->
      triggerAutoRenegotiationForSlot(slot)
    }
  }

  private fun pickCameraDevice(enumerator: Camera2Enumerator, front: Boolean): String? {
    val preferredOverride = preferredCameraDeviceName
    if (preferredOverride != null && preferredOverride in enumerator.deviceNames) {
      isFrontCameraSelected = enumerator.isFrontFacing(preferredOverride)
      return preferredOverride
    }
    val preferred = enumerator.deviceNames.firstOrNull {
      if (front) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
    }
    return preferred ?: enumerator.deviceNames.firstOrNull()
  }

  private fun updatePathHintFromCandidate(slot: PeerSessionSlot, sdp: String) {
    val next = when {
      sdp.contains(" typ relay ") -> NetworkPathType.TURN_RELAY
      sdp.contains(" typ srflx ") && slot.detectedPathType != NetworkPathType.TURN_RELAY -> NetworkPathType.WAN_DIRECT
      sdp.contains(" typ host ") && slot.detectedPathType == NetworkPathType.UNKNOWN -> NetworkPathType.LAN_HOST
      else -> slot.detectedPathType
    }
    if (next != slot.detectedPathType) {
      slot.detectedPathType = next
      emitEvent(WebRtcEvent.NetworkPathDetected(slot.peerKey, next))
    }
  }

  private fun inspectActiveCandidatePath(slot: PeerSessionSlot) {
    val pc = slot.peerConnection ?: return
    pc.getStats { report ->
      val statsMap = report.statsMap
      val succeededPair = statsMap.values.firstOrNull { stat ->
        stat.type == "candidate-pair" && stat.members["state"] == "succeeded"
      }
      val remoteCandId = succeededPair?.members?.get("remoteCandidateId") as? String
      val localCandId = succeededPair?.members?.get("localCandidateId") as? String
      val remoteType = (statsMap[remoteCandId]?.members?.get("candidateType") as? String).orEmpty()
      val localType = (statsMap[localCandId]?.members?.get("candidateType") as? String).orEmpty()
      val path = when {
        remoteType == "relay" || localType == "relay" -> NetworkPathType.TURN_RELAY
        remoteType == "srflx" || remoteType == "prflx" || localType == "srflx" -> NetworkPathType.WAN_DIRECT
        localType == "host" || remoteType == "host" -> NetworkPathType.LAN_HOST
        else -> slot.detectedPathType
      }
      if (path != NetworkPathType.UNKNOWN) {
        slot.detectedPathType = path
        emitEvent(WebRtcEvent.NetworkPathDetected(slot.peerKey, path))
      }
    }
  }

  private fun disposeSlotResources(slot: PeerSessionSlot) {
    slot.remoteRenderer?.let { r -> runCatching { slot.remoteVideoTrack?.removeSink(r) } }
    slot.remoteRenderer = null
    runCatching { slot.remoteAudioTrack?.setEnabled(false) }
    runCatching { slot.remoteVideoTrack?.setEnabled(false) }
    slot.remoteAudioTrack = null
    slot.remoteVideoTrack = null
    slot.audioSender = null
    slot.videoSender = null
    slot.hasRemoteVideo = false
    slot.hasRemoteAudio = false
    slot.hasRemoteDescription = false
    slot.isLocalOfferer = false
    slot.pendingRenegotiation = false
    slot.renegotiatedOnIceConnect = false
    slot.detectedPathType = NetworkPathType.UNKNOWN
    slot.gatheredCandidates.clear()
    slot.pendingRemoteCandidates.clear()
    val dc = slot.dataChannel
    slot.dataChannel = null
    runCatching { dc?.unregisterObserver() }
    runCatching { dc?.close() }
    runCatching { dc?.dispose() }
    val pc = slot.peerConnection
    slot.peerConnection = null
    runCatching { pc?.close() }
    runCatching { pc?.dispose() }
  }

  fun resetPeerSession(peerKey: String) {
    val norm = normalizePeerKey(peerKey)
    val slot = synchronized(sessionLock) {
      peerSessions.remove(norm)
        ?: if (norm != DEFAULT_PEER_KEY && peerSessions.size == 1 && peerSessions.containsKey(DEFAULT_PEER_KEY)) {
          peerSessions.remove(DEFAULT_PEER_KEY)
        } else null
    } ?: return
    disposeSlotResources(slot)
    publishAggregateMediaState()
  }

  fun resetForNewCall(peerKey: String? = null) {
    stopVideo()
    stopAudio()
    isCallMediaAllowed = false
    savedAudioStatesBeforeVoiceNote = null
    incomingFileBuffers.clear()
    val slotsToDispose = synchronized(sessionLock) {
      if (peerKey.isNullOrBlank()) {
        peerSessions.values.toList().also { peerSessions.clear() }
      } else {
        val norm = normalizePeerKey(peerKey)
        val removed = mutableListOf<PeerSessionSlot>()
        peerSessions.remove(norm)?.let { removed += it }
        if (norm != DEFAULT_PEER_KEY) {
          peerSessions.remove(DEFAULT_PEER_KEY)?.let { removed += it }
        } else if (removed.isEmpty() && peerSessions.size == 1) {
          val soleKey = peerSessions.keys.firstOrNull()
          if (soleKey != null) {
            peerSessions.remove(soleKey)?.let { removed += it }
          }
        }
        removed
      }
    }
    slotsToDispose.forEach { disposeSlotResources(it) }
    publishAggregateMediaState()
  }

  fun resetUnhealthyPeerSessions() {
    val toDispose = synchronized(sessionLock) {
      val unhealthyKeys = peerSessions.entries.mapNotNull { (key, slot) ->
        val ice = slot.peerConnection?.iceConnectionState()
        val dcState = slot.dataChannel?.state()
        val isDead = slot.peerConnection == null ||
          ice == PeerConnection.IceConnectionState.FAILED ||
          ice == PeerConnection.IceConnectionState.CLOSED ||
          ice == PeerConnection.IceConnectionState.DISCONNECTED ||
          dcState == DataChannel.State.CLOSED ||
          dcState == DataChannel.State.CLOSING
        if (isDead) {
          key
        } else {
          slot.renegotiatedOnIceConnect = false
          slot.pendingRenegotiation = false
          null
        }
      }
      unhealthyKeys.mapNotNull { peerSessions.remove(it) }
    }
    toDispose.forEach { disposeSlotResources(it) }
    if (toDispose.isNotEmpty()) {
      publishAggregateMediaState()
    }
  }

  fun resetConnection() {
    stopVideo()
    stopAudio()
    runCatching {
  audioManager.mode = AudioManager.MODE_NORMAL
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    audioManager.clearCommunicationDevice()
  }
  @Suppress("DEPRECATION")
  audioManager.isSpeakerphoneOn = false
}
    isCallMediaAllowed = false
    savedAudioStatesBeforeVoiceNote = null
    val allSlots = synchronized(sessionLock) {
      peerSessions.values.toList().also { peerSessions.clear() }
    }
    allSlots.forEach { disposeSlotResources(it) }
    incomingFileBuffers.clear()
    deferredFileChunks.clear()
    deferredMetadataEmitted.clear()
    approvedDownloadFileIds.clear()
    publishAggregateMediaState()
    emitEvent(WebRtcEvent.NetworkPathDetected(DEFAULT_PEER_KEY, NetworkPathType.UNKNOWN))
  }

  fun dispose() {
    upnpPortMapper.closePortMapping()
    resetConnection()
    runCatching { _peerConnectionFactory?.dispose() }
    _peerConnectionFactory = null
    runCatching { audioDeviceModule?.release() }
    audioDeviceModule = null
    synchronized(eglLock) {
      runCatching { _eglBase?.release() }
      _eglBase = null
    }
  }

  private fun emitEvent(event: WebRtcEvent) {
    scope.launch { _events.emit(event) }
  }

  private open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription) = Unit
    override fun onSetSuccess() = Unit
    override fun onCreateFailure(error: String?) = Unit
    override fun onSetFailure(error: String?) = Unit
  }
}

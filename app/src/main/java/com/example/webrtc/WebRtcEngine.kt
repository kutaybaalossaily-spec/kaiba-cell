package com.example.webrtc

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.DecentralizedRepository
import com.example.model.CallRosterMember
import com.example.model.IceServerSettings
import com.example.model.NetworkPathType
import com.example.model.PresenceStatus
import com.example.model.VideoQuality
import com.example.model.VideoQualityMode
import com.example.signaling.encodeCallRosterArray
import com.example.signaling.parseCallRosterArray
import com.example.signaling.safeBoolean
import com.example.signaling.safeInt
import com.example.signaling.safeLong
import com.example.signaling.safeString
import com.example.signaling.safeStringAt
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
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
import org.webrtc.RtpParameters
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
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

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
    val linkUrl: String? = null,
    val linkTitle: String? = null,
    val mentionedPeerIds: List<String> = emptyList(),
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
    val isViewOnce: Boolean = false,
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
    val isViewOnce: Boolean = false,
  ) : WebRtcEvent

  data class MessageAckReceived(val conversationId: String, val messageId: String, val isRead: Boolean) : WebRtcEvent
  data class ReactionReceived(
    val conversationId: String,
    val messageId: String,
    val emoji: String,
    val reactorId: String,
    val action: String = "",
    val eventId: String = "",
  ) : WebRtcEvent
  data class TypingStatusReceived(
    val peerKey: String,
    val conversationId: String,
    val senderId: String,
    val isTyping: Boolean,
  ) : WebRtcEvent
  data class PinMessageReceived(
    val conversationId: String,
    val messageId: String,
    val isPinned: Boolean,
    val senderId: String,
  ) : WebRtcEvent
  data class MessageEdited(
    val conversationId: String,
    val messageId: String,
    val newText: String,
    val senderId: String,
  ) : WebRtcEvent
  data class MessageDeleted(
    val conversationId: String,
    val messageId: String,
    val senderId: String,
  ) : WebRtcEvent
  data class DisappearingTimerChanged(
    val conversationId: String,
    val durationMillis: Long,
    val senderId: String,
  ) : WebRtcEvent
  data class ViewOnceOpenedReceived(
    val conversationId: String,
    val messageId: String,
    val fileId: String,
    val senderId: String,
  ) : WebRtcEvent
  data class MentionReceived(
    val conversationId: String,
    val messageId: String,
    val targetPeerId: String,
    val senderId: String,
    val senderName: String,
  ) : WebRtcEvent
  data class SwarmJoinReceived(
    val conversationId: String,
    val peerId: String,
    val displayName: String,
    val groupTitle: String = "",
  ) : WebRtcEvent
  data class RemotePeerInfo(
    val peerKey: String,
    val peerName: String,
    val peerId: String = "",
    val presence: PresenceStatus = PresenceStatus.ONLINE,
    val avatarBase64: String? = null,
  ) : WebRtcEvent
  data class RemoteCallState(val peerKey: String, val audioActive: Boolean, val videoActive: Boolean) : WebRtcEvent
  data class CallInviteReceived(
    val peerKey: String,
    val callId: String,
    val conversationId: String,
    val callerId: String,
    val callerName: String,
    val groupTitle: String,
    val isVideoCall: Boolean,
    val targetPeerId: String = "",
    val participants: List<CallRosterMember> = emptyList(),
  ) : WebRtcEvent
  data class CallRosterReceived(
    val peerKey: String,
    val callId: String,
    val conversationId: String,
    val fromPeerId: String,
    val peerName: String,
    val groupTitle: String,
    val isVideoCall: Boolean,
    val targetPeerId: String = "",
    val participants: List<CallRosterMember> = emptyList(),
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
  data class RemotePeerLeftGroupCall(val peerKey: String) : WebRtcEvent
  data class NetworkPathDetected(val peerKey: String, val pathType: NetworkPathType) : WebRtcEvent
  data class MediaWarning(val arabicMessage: String) : WebRtcEvent
  data class Error(val arabicMessage: String) : WebRtcEvent
}

internal class ChunkAssemblyBuffer(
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
  val isViewOnce: Boolean = false,
  private val maxTotalBytes: Long = 20L * 1024L * 1024L,
) {
  private val chunks = HashMap<Int, ByteArray>()
  private var accumulatedBytes: Long = 0L

  @Synchronized
  fun putChunk(index: Int, data: ByteArray): ByteArray? {
    if (index !in 0 until totalChunks) return null
    val previousSize = chunks[index]?.size?.toLong() ?: 0L
    val nextTotal = accumulatedBytes - previousSize + data.size.toLong()
    if (nextTotal > maxTotalBytes) {
      chunks.clear()
      accumulatedBytes = 0L
      throw IllegalStateException("File size exceeds limit")
    }
    chunks[index] = data
    accumulatedBytes = nextTotal
    if (chunks.size < totalChunks) return null
    val out = ByteArrayOutputStream(accumulatedBytes.toInt().coerceAtLeast(0))
    for (i in 0 until totalChunks) {
      val part = chunks[i] ?: return null
      out.write(part)
    }
    chunks.clear()
    accumulatedBytes = 0L
    return out.toByteArray()
  }
}

internal object InboundPayloadSanitizer {
  const val MAX_FILE_BYTES: Long = 20L * 1024L * 1024L

  fun sanitizeFileName(raw: String, fallback: String = "ملف"): String {
    val cleaned = raw
      .replace('\\', '/')
      .substringAfterLast('/')
      .replace("..", "_")
      .replace(Regex("[\\u0000-\\u001F\\u007F]"), "")
      .trim()
      .take(120)
    return cleaned.ifBlank { fallback }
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
  var boundVideoTrack: VideoTrack? = null
  var boundRenderer: SurfaceViewRenderer? = null
  var hasRemoteVideo: Boolean = false
  var remoteDeclaredVideoActive: Boolean? = null
  var hasRemoteAudio: Boolean = false
  var hasRemoteDescription: Boolean = false
  var isLocalOfferer: Boolean = false
  var pendingRenegotiation: Boolean = false
  var renegotiatedOnIceConnect: Boolean = false
  var detectedPathType: NetworkPathType = NetworkPathType.UNKNOWN
  val gatheredCandidates: MutableList<IceCandidate> = java.util.Collections.synchronizedList(mutableListOf())
  val pendingRemoteCandidates: MutableList<IceCandidate> = java.util.Collections.synchronizedList(mutableListOf())
}

/**
 * Multi-peer WebRTC engine supporting both 1:1 sessions (default [DEFAULT_PEER_KEY])
 * and multi-participant Swarm group sessions (`RTCPeerConnection` + `RTCDataChannel` per peer),
 * sharing local audio/video tracks cleanly across all connected peers.
 */
class WebRtcEngine(context: Context) {
  companion object {
    const val DEFAULT_PEER_KEY = "primary"
    private const val MAX_FILE_CHUNKS = 4096
    private const val MAX_INCOMING_FILE_BUFFERS = 32
    private const val MAX_TRACKED_FILE_IDS = 512
    private const val MAX_DATA_CHANNEL_MESSAGE_BYTES = 4 * 1024 * 1024

    private val sharedFactoryLock = Any()

    @Volatile
    private var sharedPeerConnectionFactory: PeerConnectionFactory? = null

    @Volatile
    private var sharedAudioDeviceModule: JavaAudioDeviceModule? = null

    @Volatile
    private var isPeerConnectionFactoryInitialized: Boolean = false

    fun buildMentionControlJson(
      conversationId: String,
      targetPeerId: String,
      senderId: String,
      senderName: String,
      messageId: String = "",
    ): JSONObject = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "mention")
      put("conversationId", conversationId)
      put("targetPeerId", targetPeerId)
      put("senderId", senderId)
      put("senderName", senderName)
      if (messageId.isNotBlank()) put("messageId", messageId)
    }

    fun buildSwarmJoinControlJson(
      conversationId: String,
      peerId: String,
      displayName: String,
      groupTitle: String = "",
    ): JSONObject = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "swarm_join")
      put("conversationId", conversationId)
      put("peerId", peerId)
      put("displayName", displayName)
      if (groupTitle.isNotBlank()) put("groupTitle", groupTitle)
    }
  }

  private val appContext = context.applicationContext
  private val decentralizedRepo by lazy { DecentralizedRepository(appContext) }
  @Volatile private var cachedAvatarUri: String? = null
  @Volatile private var cachedAvatarBase64: String? = null
  private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.e("WebRtcEngine", "Uncaught WebRTC coroutine error: ${throwable.message}", throwable)
  }
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + exceptionHandler)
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

  private val sessionLock = Any()
  private val mediaLock = Any()

  private val peerSessions = ConcurrentHashMap<String, PeerSessionSlot>()
  private val remoteRenderersByPeer = ConcurrentHashMap<String, SurfaceViewRenderer>()

  private var audioSource: AudioSource? = null
  @Volatile
  private var localAudioTrack: AudioTrack? = null
  private var callAudioFocusRequest: AudioFocusRequest? = null
  private var lastSpeakerOn: Boolean = false

  private var videoCapturer: CameraVideoCapturer? = null
  private var surfaceTextureHelper: SurfaceTextureHelper? = null
  private var videoSource: VideoSource? = null
  private var localVideoTrack: VideoTrack? = null
  private var localRenderer: SurfaceViewRenderer? = null
  private var boundLocalRendererTrack: VideoTrack? = null
  private val localTileRenderers = CopyOnWriteArraySet<SurfaceViewRenderer>()

  @Volatile
  private var localPeerId: String = ""

  @Volatile
  private var currentVideoQualityMode: VideoQualityMode = VideoQualityMode.AUTO

  @Volatile
  private var currentVideoQuality: VideoQuality = VideoQuality.AUTO

  private var isFrontCameraSelected = true
  private var preferredCameraDeviceName: String? = null
  private val incomingFileBuffers = ConcurrentHashMap<String, ChunkAssemblyBuffer>()
  private val approvedDownloadFileIds = ConcurrentHashMap.newKeySet<String>()
  private val deferredMetadataEmitted = ConcurrentHashMap.newKeySet<String>()
  private val deferredFileChunks = ConcurrentHashMap<String, MutableList<JSONObject>>()
  private var savedAudioStatesBeforeVoiceNote: Pair<Boolean, Map<String, Boolean>>? = null
  private var audioResetJob: Job? = null
  private var audioWatchdogJob: Job? = null
  private var audioModeListener: Any? = null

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

  private val audioDeviceModule: JavaAudioDeviceModule?
    get() = sharedAudioDeviceModule

  private fun isPeerConnectionAlive(pc: PeerConnection?): Boolean {
    if (pc == null) return false
    return runCatching { pc.signalingState() != PeerConnection.SignalingState.CLOSED }.getOrDefault(false)
  }

  private fun safeGetTransceivers(pc: PeerConnection?): List<RtpTransceiver> {
    if (!isPeerConnectionAlive(pc)) return emptyList()
    return runCatching { pc?.transceivers.orEmpty() }.getOrDefault(emptyList())
  }

  fun isCallMediaActive(): Boolean = isCallMediaAllowed || localAudioTrack != null

  private fun ensurePeerConnectionFactory(): PeerConnectionFactory? {
    sharedPeerConnectionFactory?.let { return it }
    return synchronized(sharedFactoryLock) {
      sharedPeerConnectionFactory ?: try {
        val ctx = eglBase?.eglBaseContext
        if (!isPeerConnectionFactoryInitialized) {
          PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
              .setEnableInternalTracer(false)
              .createInitializationOptions()
          )
          isPeerConnectionFactoryInitialized = true
        }
        val adm = sharedAudioDeviceModule ?: runCatching {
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
        }.also { sharedAudioDeviceModule = it }
        val builder = PeerConnectionFactory.builder()
        if (adm != null) {
          builder.setAudioDeviceModule(adm)
        }
        builder
          .setVideoEncoderFactory(DefaultVideoEncoderFactory(ctx, true, true))
          .setVideoDecoderFactory(DefaultVideoDecoderFactory(ctx))
          .createPeerConnectionFactory()
          .also {
            sharedPeerConnectionFactory = it
          }
      } catch (_: Throwable) {
        null
      }
    }
  }

  private fun processApprovedFileChunk(parsed: JSONObject) {
    val fileId = parsed.safeString("fileId").trim()
    if (fileId.isBlank()) return
    val chunkIndex = parsed.safeInt("chunkIndex", -1)
    val totalChunks = parsed.safeInt("totalChunks", 1)
    if (totalChunks !in 1..MAX_FILE_CHUNKS || chunkIndex !in 0 until totalChunks) return
    val rawData = parsed.safeString("data")
    if (rawData.length > MAX_DATA_CHANNEL_MESSAGE_BYTES) return
    val chunkData = runCatching { Base64.decode(rawData, Base64.NO_WRAP) }.getOrNull() ?: return
    if (chunkData.size.toLong() > InboundPayloadSanitizer.MAX_FILE_BYTES) return
    if (incomingFileBuffers.size >= MAX_INCOMING_FILE_BUFFERS && !incomingFileBuffers.containsKey(fileId)) {
      incomingFileBuffers.keys.firstOrNull()?.let { incomingFileBuffers.remove(it) }
    }
    val buf = incomingFileBuffers.getOrPut(fileId) {
      ChunkAssemblyBuffer(
        messageId = parsed.safeString("messageId").ifEmpty { UUID.randomUUID().toString() },
        conversationId = parsed.safeString("conversationId"),
        senderId = parsed.safeString("senderId"),
        senderName = parsed.safeString("senderName", "الطرف الآخر").take(80),
        fileId = fileId,
        fileName = InboundPayloadSanitizer.sanitizeFileName(parsed.safeString("fileName", "ملف")),
        mimeType = parsed.safeString("mimeType", "application/octet-stream").take(120),
        isVoiceNote = parsed.safeBoolean("isVoiceNote", false),
        durationSeconds = parsed.safeLong("durationSeconds", 0L).coerceAtLeast(0L),
        timestampMillis = parsed.safeLong("ts", System.currentTimeMillis()),
        totalChunks = totalChunks,
        isViewOnce = parsed.safeBoolean("isViewOnce", false),
      )
    }
    if (buf.totalChunks != totalChunks) {
      incomingFileBuffers.remove(fileId)
      return
    }
    val completeBytes = runCatching { buf.putChunk(chunkIndex, chunkData) }.getOrElse {
      incomingFileBuffers.remove(fileId)
      deferredMetadataEmitted.remove(fileId)
      return
    }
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
          isViewOnce = buf.isViewOnce,
        )
      )
    }
  }

  fun updateIceSettings(settings: IceServerSettings) {
    iceSettings = settings
  }

  fun setLocalPeerId(peerId: String) {
    localPeerId = peerId.trim()
  }

  fun setVideoQualityMode(mode: VideoQualityMode) {
    val mapped = when (mode) {
      VideoQualityMode.AUTO -> VideoQuality.AUTO
      VideoQualityMode.P360 -> VideoQuality.HIGH_360P
    }
    synchronized(mediaLock) {
      currentVideoQualityMode = mode
      currentVideoQuality = mapped
      val slots = synchronized(sessionLock) { peerSessions.values.toList() }
      slots.forEach { slot ->
        applyVideoQualityToSender(slot.videoSender, mapped)
      }
    }
  }

  fun updateVideoQuality(quality: VideoQuality) {
    synchronized(mediaLock) {
      if (currentVideoQuality == quality &&
        currentVideoQualityMode == (if (quality == VideoQuality.AUTO) VideoQualityMode.AUTO else VideoQualityMode.P360)
      ) {
        val slots = synchronized(sessionLock) { peerSessions.values.toList() }
        slots.forEach { slot -> applyVideoQualityToSender(slot.videoSender, quality) }
        return
      }
      currentVideoQuality = quality
      currentVideoQualityMode = if (quality == VideoQuality.AUTO) VideoQualityMode.AUTO else VideoQualityMode.P360
    }
    scope.launch(Dispatchers.Default) {
      synchronized(mediaLock) {
        val slots = synchronized(sessionLock) { peerSessions.values.toList() }
        slots.forEach { slot ->
          applyVideoQualityToSender(slot.videoSender, quality)
        }
      }
    }
  }

  fun isAnyPeerIceConnected(): Boolean = synchronized(sessionLock) {
    peerSessions.values.any { slot ->
      val state = slot.peerConnection?.iceConnectionState()
      state == PeerConnection.IceConnectionState.CONNECTED ||
        state == PeerConnection.IceConnectionState.COMPLETED
    }
  }

  fun hasSessionForPeer(peerKey: String): Boolean = synchronized(sessionLock) {
    val norm = normalizePeerKey(peerKey)
    val slot = peerSessions[norm] ?: return@synchronized false
    val state = slot.peerConnection?.iceConnectionState()
    slot.peerConnection != null &&
      state != PeerConnection.IceConnectionState.FAILED &&
      state != PeerConnection.IceConnectionState.CLOSED
  }

  fun setPreferredCameraDevice(deviceName: String?) {
    preferredCameraDeviceName = deviceName?.ifBlank { null }
  }

  fun hasCameraHardware(): Boolean = runCatching {
    Camera2Enumerator(appContext).deviceNames.isNotEmpty()
  }.getOrDefault(false)

  fun attachLocalRenderer(renderer: SurfaceViewRenderer?) {
    if (localRenderer === renderer) {
      if (renderer != null) {
        localVideoTrack?.let { track ->
          if (boundLocalRendererTrack !== track) {
            runCatching { track.removeSink(renderer) }
            runCatching { track.addSink(renderer) }
            boundLocalRendererTrack = track
          }
          runCatching { renderer.setMirror(isFrontCameraSelected) }
        }
      }
      return
    }
    localRenderer?.let { old -> runCatching { localVideoTrack?.removeSink(old) } }
    boundLocalRendererTrack = null
    localRenderer = renderer
    if (renderer != null) {
      localVideoTrack?.let { track ->
        runCatching { track.removeSink(renderer) }
        runCatching { track.addSink(renderer) }
        boundLocalRendererTrack = track
      }
      runCatching { renderer.setMirror(isFrontCameraSelected) }
    }
  }

  fun attachLocalTileRenderer(renderer: SurfaceViewRenderer) {
    localTileRenderers.add(renderer)
    localVideoTrack?.let { track ->
      runCatching { track.removeSink(renderer) }
      runCatching { track.addSink(renderer) }
    }
    runCatching { renderer.setMirror(isFrontCameraSelected) }
  }

  fun detachLocalTileRenderer(renderer: SurfaceViewRenderer) {
    localTileRenderers.remove(renderer)
    runCatching { localVideoTrack?.removeSink(renderer) }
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
          slot.boundRenderer = null
          slot.boundVideoTrack = null
        }
        if (renderer != null) {
          runCatching { renderer.setMirror(false) }
          slot.remoteVideoTrack?.let { track ->
            runCatching { track.setEnabled(true) }
            if (slot.boundVideoTrack !== track || slot.boundRenderer !== renderer) {
              runCatching { track.removeSink(renderer) }
              runCatching { track.addSink(renderer) }
              slot.boundVideoTrack = track
              slot.boundRenderer = renderer
            }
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
          slot.boundRenderer = null
          slot.boundVideoTrack = null
        }
      }
    }
  }

  fun setCallMediaAllowed(allowed: Boolean) {
    isCallMediaAllowed = allowed
    if (allowed) {
      stopAudioWatchdog()
    }
    val slots = synchronized(sessionLock) { peerSessions.values.toList() }
    slots.forEach { slot ->
      runCatching { slot.remoteAudioTrack?.setEnabled(allowed) }
      runCatching { slot.remoteVideoTrack?.setEnabled(allowed) }
      slot.hasRemoteAudio = allowed && slot.remoteAudioTrack != null
      val pc = slot.peerConnection
      val hasReceivingVideo = safeGetTransceivers(pc).any { t ->
        runCatching {
          val dir = t.currentDirection ?: t.direction
          t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO &&
            (dir == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY ||
              dir == RtpTransceiver.RtpTransceiverDirection.SEND_RECV)
        }.getOrDefault(false)
      }
      slot.hasRemoteVideo = allowed && slot.remoteVideoTrack != null && hasReceivingVideo &&
        (slot.remoteDeclaredVideoActive != false)
      if (allowed) {
        slot.remoteVideoTrack?.let { track ->
          slot.remoteRenderer?.let { renderer ->
            if (slot.boundVideoTrack !== track || slot.boundRenderer !== renderer) {
              runCatching { track.removeSink(renderer) }
              runCatching { track.addSink(renderer) }
              slot.boundVideoTrack = track
              slot.boundRenderer = renderer
            }
          }
        }
      }
    }
    publishAggregateMediaState()
  }

  fun isPeerDataChannelOpen(peerKey: String): Boolean =
    findBestSlot(peerKey)?.dataChannel?.state() == DataChannel.State.OPEN

  fun activePeerCount(): Int = synchronized(sessionLock) {
    peerSessions.values.count { it.peerConnection != null }
  }

  fun openPeerKeys(): List<String> = synchronized(sessionLock) {
    peerSessions.entries
      .filter { (key, slot) ->
        key != DEFAULT_PEER_KEY && runCatching { slot.dataChannel?.state() == DataChannel.State.OPEN }.getOrDefault(false)
      }
      .map { it.key }
  }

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
          remoteDeclaredVideoActive = existingPrimary.remoteDeclaredVideoActive
          hasRemoteAudio = existingPrimary.hasRemoteAudio
          hasRemoteDescription = existingPrimary.hasRemoteDescription
          isLocalOfferer = existingPrimary.isLocalOfferer
          pendingRenegotiation = existingPrimary.pendingRenegotiation
          renegotiatedOnIceConnect = existingPrimary.renegotiatedOnIceConnect
          detectedPathType = existingPrimary.detectedPathType
          synchronized(existingPrimary.gatheredCandidates) {
            gatheredCandidates.addAll(existingPrimary.gatheredCandidates)
          }
          synchronized(existingPrimary.pendingRemoteCandidates) {
            pendingRemoteCandidates.addAll(existingPrimary.pendingRemoteCandidates)
          }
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
    val map = synchronized(sessionLock) {
      peerSessions.mapValues { (key, slot) ->
        RemotePeerMediaState(
          peerKey = key,
          hasVideo = slot.hasRemoteVideo,
          hasAudio = slot.hasRemoteAudio,
          isDataChannelOpen = runCatching { slot.dataChannel?.state() == DataChannel.State.OPEN }.getOrDefault(false),
        )
      }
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

    val customStun = iceSettings.customStunUrl.trim()
    if (customStun.startsWith("stun:", ignoreCase = true) || customStun.startsWith("stuns:", ignoreCase = true)) {
      runCatching { PeerConnection.IceServer.builder(customStun).createIceServer() }.getOrNull()?.let {
        servers += it
      }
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
    val customTurn = iceSettings.customTurnUrl.trim()
    if (customTurn.startsWith("turn:", ignoreCase = true) || customTurn.startsWith("turns:", ignoreCase = true)) {
      runCatching {
        val builder = PeerConnection.IceServer.builder(customTurn)
        if (iceSettings.customTurnUsername.isNotBlank()) builder.setUsername(iceSettings.customTurnUsername.trim())
        if (iceSettings.customTurnCredential.isNotBlank()) builder.setPassword(iceSettings.customTurnCredential.trim())
        builder.createIceServer()
      }.getOrNull()?.let { servers += it }
    }

    return servers
  }

  private fun ensurePeerConnection(peerKey: String = DEFAULT_PEER_KEY): PeerConnection? {
    if (isCallMediaAllowed || localAudioTrack != null) {
      stopAudioWatchdog()
    }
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
          if (!isPeerConnectionAlive(slot.peerConnection)) return
          val track = runCatching { transceiver.receiver.track() }.getOrNull() ?: return
          when (track) {
            is VideoTrack -> {
              val prevTrack = slot.remoteVideoTrack
              if (prevTrack != null && prevTrack !== track) {
                slot.remoteRenderer?.let { r -> runCatching { prevTrack.removeSink(r) } }
                slot.boundRenderer?.let { r -> runCatching { prevTrack.removeSink(r) } }
                runCatching { prevTrack.setEnabled(false) }
                slot.boundVideoTrack = null
                slot.boundRenderer = null
              }
              slot.remoteVideoTrack = track
              runCatching { track.setEnabled(true) }
              val receiving = isCallMediaAllowed && runCatching {
                val curDir = transceiver.currentDirection
                val dir = transceiver.direction
                curDir == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY ||
                  curDir == RtpTransceiver.RtpTransceiverDirection.SEND_RECV ||
                  dir == RtpTransceiver.RtpTransceiverDirection.RECV_ONLY ||
                  dir == RtpTransceiver.RtpTransceiverDirection.SEND_RECV
              }.getOrDefault(false)
              slot.hasRemoteVideo = receiving && (slot.remoteDeclaredVideoActive != false)
              scope.launch {
                if (!isPeerConnectionAlive(slot.peerConnection)) return@launch
                val normKey = normalizePeerKey(slot.peerKey)
                val renderer = slot.remoteRenderer
                  ?: remoteRenderersByPeer[normKey]
                  ?: remoteRenderersByPeer[DEFAULT_PEER_KEY]
                if (renderer != null) {
                  slot.boundVideoTrack?.let { oldTrack ->
                    if (oldTrack !== track) {
                      runCatching { oldTrack.removeSink(renderer) }
                    }
                  }
                  slot.boundRenderer?.let { oldRenderer ->
                    if (oldRenderer !== renderer) {
                      runCatching { track.removeSink(oldRenderer) }
                    }
                  }
                  runCatching { renderer.setMirror(false) }
                  if (slot.boundVideoTrack !== track || slot.boundRenderer !== renderer) {
                    runCatching { track.removeSink(renderer) }
                    runCatching { track.addSink(renderer) }
                    slot.boundVideoTrack = track
                    slot.boundRenderer = renderer
                  }
                  slot.remoteRenderer = renderer
                }
                publishAggregateMediaState()
              }
            }
            is AudioTrack -> {
              val prevAudio = slot.remoteAudioTrack
              if (prevAudio != null && prevAudio !== track) {
                runCatching { prevAudio.setEnabled(false) }
              }
              slot.remoteAudioTrack = track
              runCatching { track.setEnabled(isCallMediaAllowed) }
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
          safeGetTransceivers(created).firstOrNull { runCatching { it.sender == sender }.getOrDefault(false) }?.let { t ->
            runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
          }
        }
      }.getOrNull()
    } else if (safeGetTransceivers(created).none { runCatching { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO }.getOrDefault(false) }) {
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
          safeGetTransceivers(created).firstOrNull { runCatching { it.sender == sender }.getOrDefault(false) }?.let { t ->
            runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
          }
          applyVideoQualityToSender(sender, currentVideoQuality)
        }
      }.getOrNull()
    } else if (safeGetTransceivers(created).none { runCatching { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }.getOrDefault(false) }) {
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
    if (slot.isLocalOfferer &&
      !slot.renegotiatedOnIceConnect &&
      isCallMediaAllowed &&
      (localAudioTrack != null || localVideoTrack != null)
    ) {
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
    if (!isPeerConnectionAlive(pc)) return null
    val transceivers = safeGetTransceivers(pc)
    if (existingSender != null) {
      runCatching { existingSender.setTrack(track, false) }
      transceivers.firstOrNull { runCatching { it.sender == existingSender }.getOrDefault(false) }?.let { t ->
        runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
      }
      return existingSender
    }
    val reusableTransceiver = transceivers.firstOrNull { t ->
      runCatching {
        t.mediaType == mediaType && t.sender.track() == null && !t.mid.isNullOrEmpty()
      }.getOrDefault(false)
    } ?: transceivers.firstOrNull { t ->
      runCatching {
        t.mediaType == mediaType && t.sender.track() == null
      }.getOrDefault(false)
    }
    if (reusableTransceiver != null) {
      val updated = runCatching {
        reusableTransceiver.sender.setTrack(track, false)
        reusableTransceiver.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
        reusableTransceiver.sender
      }.getOrNull()
      if (updated != null) return updated
    }
    val addedSender = runCatching { pc.addTrack(track, listOf("ARDAMS")) }.getOrNull()
    if (addedSender != null) {
      safeGetTransceivers(pc).firstOrNull { runCatching { it.sender == addedSender }.getOrDefault(false) }?.let { t ->
        runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV }
      }
    }
    return addedSender
  }

  private fun syncSlotRemoteTracks(slot: PeerSessionSlot) {
    val pc = slot.peerConnection ?: return
    if (!isPeerConnectionAlive(pc)) return
    var videoTrackFound: VideoTrack? = null
    var videoReceiving = false
    var audioTrackFound: AudioTrack? = null
    var audioReceiving = false
    safeGetTransceivers(pc).forEach { t ->
      runCatching {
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
    }
    audioTrackFound?.let { audio ->
      val prevAudio = slot.remoteAudioTrack
      if (prevAudio != null && prevAudio !== audio) {
        runCatching { prevAudio.setEnabled(false) }
      }
      slot.remoteAudioTrack = audio
      runCatching { audio.setEnabled(isCallMediaAllowed) }
      slot.hasRemoteAudio = isCallMediaAllowed && audioReceiving
    }
    videoTrackFound?.let { video ->
      val prevVideo = slot.remoteVideoTrack
      if (prevVideo != null && prevVideo !== video) {
        slot.remoteRenderer?.let { r -> runCatching { prevVideo.removeSink(r) } }
        runCatching { prevVideo.setEnabled(false) }
        slot.boundVideoTrack = null
        slot.boundRenderer = null
      }
      slot.remoteVideoTrack = video
      runCatching { video.setEnabled(true) }
      slot.hasRemoteVideo = isCallMediaAllowed && videoReceiving && (slot.remoteDeclaredVideoActive != false)
      scope.launch {
        if (!isPeerConnectionAlive(slot.peerConnection)) return@launch
        val renderer = slot.remoteRenderer
          ?: remoteRenderersByPeer[slot.peerKey]
          ?: remoteRenderersByPeer[DEFAULT_PEER_KEY]
        if (renderer != null) {
          slot.remoteRenderer = renderer
          runCatching { renderer.setMirror(false) }
          if (slot.boundVideoTrack !== video || slot.boundRenderer !== renderer) {
            runCatching { video.removeSink(renderer) }
            runCatching { video.addSink(renderer) }
            slot.boundVideoTrack = video
            slot.boundRenderer = renderer
          }
        }
        publishAggregateMediaState()
      }
    } ?: publishAggregateMediaState()
  }

  fun createOffer(isRenegotiation: Boolean = false, peerKey: String = DEFAULT_PEER_KEY) {
    upnpPortMapper.ensurePortMappedAsync()
    val slot = getOrCreateSlot(peerKey)
    val pc = ensurePeerConnection(slot.peerKey) ?: return
    if (!isPeerConnectionAlive(pc)) return
    if (!isRenegotiation) {
      slot.isLocalOfferer = true
      slot.renegotiatedOnIceConnect = false
      slot.gatheredCandidates.clear()
      if (slot.dataChannel == null) {
        val init = DataChannel.Init().apply { ordered = true }
        val dc = runCatching { pc.createDataChannel("kaibacell-swarm", init) }.getOrNull()
        if (dc != null) attachDataChannel(slot, dc)
      }
    }

    if (safeGetTransceivers(pc).none { runCatching { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO }.getOrDefault(false) }) {
      runCatching {
        val init = RtpTransceiver.RtpTransceiverInit(
          RtpTransceiver.RtpTransceiverDirection.SEND_RECV,
          listOf("ARDAMS"),
        )
        slot.audioSender = pc.addTransceiver(MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO, init)?.sender
      }
    }
    if (safeGetTransceivers(pc).none { runCatching { it.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO }.getOrDefault(false) }) {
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
      applyVideoQualityToSender(slot.videoSender, currentVideoQuality)
    }

    val constraints = MediaConstraints().apply {
      mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
      mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
    }

    runCatching {
      pc.createOffer(
        object : SimpleSdpObserver() {
          override fun onCreateSuccess(sdp: SessionDescription) {
            if (runCatching { pc.signalingState() == PeerConnection.SignalingState.CLOSED }.getOrDefault(true)) return
            runCatching {
              pc.setLocalDescription(
                object : SimpleSdpObserver() {
                  override fun onSetSuccess() {
                    val cands = synchronized(slot.gatheredCandidates) { slot.gatheredCandidates.toList() }
                    emitEvent(
                      WebRtcEvent.LocalDescriptionReady(
                        peerKey = slot.peerKey,
                        description = sdp,
                        candidates = cands,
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
          }

          override fun onCreateFailure(error: String?) {
            emitEvent(WebRtcEvent.Error("فشل إنشاء عرض الاتصال: $error"))
          }
        },
        constraints,
      )
    }
  }

  fun handleRemoteOfferAndCreateAnswer(
    sdpString: String,
    candidates: List<IceCandidate> = emptyList(),
    isRenegotiation: Boolean = false,
    peerKey: String = DEFAULT_PEER_KEY,
  ) {
    if (sdpString.isBlank()) return
    val slot = getOrCreateSlot(peerKey)
    val pc = ensurePeerConnection(slot.peerKey) ?: return
    if (runCatching { pc.signalingState() == PeerConnection.SignalingState.CLOSED }.getOrDefault(true)) return
    if (!isRenegotiation) {
      slot.isLocalOfferer = false
      slot.renegotiatedOnIceConnect = false
      slot.gatheredCandidates.clear()
    }

    val applyOfferBlock = {
      if (runCatching { pc.signalingState() != PeerConnection.SignalingState.CLOSED }.getOrDefault(false)) {
        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, sdpString)
        runCatching {
          pc.setRemoteDescription(
            object : SimpleSdpObserver() {
              override fun onSetSuccess() {
                if (runCatching { pc.signalingState() == PeerConnection.SignalingState.CLOSED }.getOrDefault(true)) return
                slot.hasRemoteDescription = true
                flushPendingCandidates(slot, pc)
                candidates.forEach { cand -> runCatching { pc.addIceCandidate(cand) } }

                val negotiatedAudio = safeGetTransceivers(pc).firstOrNull { t ->
                  runCatching {
                    t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO && !t.mid.isNullOrEmpty()
                  }.getOrDefault(false)
                }
                if (negotiatedAudio != null) {
                  runCatching {
                    localAudioTrack?.let { audioTrack ->
                      negotiatedAudio.sender.setTrack(audioTrack, false)
                    }
                    negotiatedAudio.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
                    slot.audioSender = negotiatedAudio.sender
                  }
                }
                val negotiatedVideo = safeGetTransceivers(pc).firstOrNull { t ->
                  runCatching {
                    t.mediaType == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO && !t.mid.isNullOrEmpty()
                  }.getOrDefault(false)
                }
                if (negotiatedVideo != null) {
                  runCatching {
                    localVideoTrack?.let { videoTrack ->
                      negotiatedVideo.sender.setTrack(videoTrack, false)
                    }
                    negotiatedVideo.direction = RtpTransceiver.RtpTransceiverDirection.SEND_RECV
                    slot.videoSender = negotiatedVideo.sender
                  }
                }

                val constraints = MediaConstraints().apply {
                  mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                  mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                }
                runCatching {
                  pc.createAnswer(
                    object : SimpleSdpObserver() {
                      override fun onCreateSuccess(answerSdp: SessionDescription) {
                        if (runCatching { pc.signalingState() == PeerConnection.SignalingState.CLOSED }.getOrDefault(true)) return
                        runCatching {
                          pc.setLocalDescription(
                            object : SimpleSdpObserver() {
                              override fun onSetSuccess() {
                                syncSlotRemoteTracks(slot)
                                val cands = synchronized(slot.gatheredCandidates) { slot.gatheredCandidates.toList() }
                                emitEvent(
                                  WebRtcEvent.LocalDescriptionReady(
                                    peerKey = slot.peerKey,
                                    description = answerSdp,
                                    candidates = cands,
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
                      }

                      override fun onCreateFailure(error: String?) {
                        emitEvent(WebRtcEvent.Error("فشل إنشاء إجابة الاتصال: $error"))
                      }
                    },
                    constraints,
                  )
                }
              }

              override fun onSetFailure(error: String?) {
                emitEvent(WebRtcEvent.Error("تعذر قبول عرض الاتصال: $error"))
              }
            },
            remoteDesc,
          )
        }
      }
    }

    if (runCatching { pc.signalingState() == PeerConnection.SignalingState.HAVE_LOCAL_OFFER }.getOrDefault(false)) {
      runCatching {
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
      }.onFailure {
        applyOfferBlock()
      }
    } else {
      applyOfferBlock()
    }
  }

  fun applyRemoteAnswer(
    sdpString: String,
    candidates: List<IceCandidate> = emptyList(),
    peerKey: String = DEFAULT_PEER_KEY,
  ) {
    if (sdpString.isBlank()) return
    val slot = findBestSlot(peerKey) ?: run {
      emitEvent(WebRtcEvent.Error("يرجى إنشاء عرض الاتصال أولاً قبل تطبيق الإجابة"))
      return
    }
    val pc = slot.peerConnection ?: run {
      emitEvent(WebRtcEvent.Error("يرجى إنشاء عرض الاتصال أولاً قبل تطبيق الإجابة"))
      return
    }
    val sigState = runCatching { pc.signalingState() }.getOrNull()
    if (sigState == null || sigState == PeerConnection.SignalingState.CLOSED) return
    if (sigState != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return
    val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, sdpString)
    runCatching {
      pc.setRemoteDescription(
        object : SimpleSdpObserver() {
          override fun onSetSuccess() {
            if (runCatching { pc.signalingState() == PeerConnection.SignalingState.CLOSED }.getOrDefault(true)) return
            slot.hasRemoteDescription = true
            flushPendingCandidates(slot, pc)
            candidates.forEach { cand -> runCatching { pc.addIceCandidate(cand) } }
            syncSlotRemoteTracks(slot)
          }

          override fun onSetFailure(error: String?) {
            emitEvent(WebRtcEvent.Error("تعذر تطبيق إجابة الاتصال: $error"))
          }
        },
        remoteDesc,
      )
    }
  }

  fun addRemoteIceCandidate(candidate: IceCandidate, peerKey: String = DEFAULT_PEER_KEY) {
    val slot = getOrCreateSlot(peerKey)
    val pc = slot.peerConnection
    if (pc != null &&
      slot.hasRemoteDescription &&
      runCatching { pc.signalingState() != PeerConnection.SignalingState.CLOSED }.getOrDefault(false)
    ) {
      runCatching { pc.addIceCandidate(candidate) }
    } else {
      slot.pendingRemoteCandidates.add(candidate)
    }
  }

  private fun flushPendingCandidates(slot: PeerSessionSlot, pc: PeerConnection) {
    val pending = synchronized(slot.pendingRemoteCandidates) {
      if (slot.pendingRemoteCandidates.isEmpty()) emptyList()
      else slot.pendingRemoteCandidates.toList().also { slot.pendingRemoteCandidates.clear() }
    }
    pending.forEach { cand -> runCatching { pc.addIceCandidate(cand) } }
  }

  private fun openDataChannels(): List<DataChannel> = synchronized(sessionLock) {
    peerSessions.values.mapNotNull { it.dataChannel }
      .filter { runCatching { it.state() == DataChannel.State.OPEN }.getOrDefault(false) }
  }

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
    targetPeerKey: String? = null,
    mentionedPeerIds: List<String> = emptyList(),
  ): Boolean {
    val extractedLink = com.example.model.LinkPreviewExtractor.extract(text)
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
      if (extractedLink != null) {
        put("linkUrl", extractedLink.url)
        put("linkTitle", extractedLink.title)
      }
      if (mentionedPeerIds.isNotEmpty()) {
        put("mentionedPeerIds", JSONArray(mentionedPeerIds))
      }
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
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
    targetPeerKey: String? = null,
    isViewOnce: Boolean = false,
  ): Boolean {
    val targetSlot = if (!targetPeerKey.isNullOrBlank()) {
      val slot = peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      if (slot?.dataChannel?.state() != DataChannel.State.OPEN) return false
      slot
    } else {
      if (openDataChannels().isEmpty()) return false
      null
    }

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
        if (isViewOnce) put("isViewOnce", true)
      }
      val sent = if (targetSlot != null) {
        sendControlMessageToSlotBoolean(targetSlot, chunkJson)
      } else {
        broadcastControlMessageBoolean(chunkJson)
      }
      if (!sent) return false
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
    targetPeerKey: String? = null,
    isViewOnce: Boolean = false,
  ): Boolean {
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
      if (isViewOnce) put("isViewOnce", true)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      sendControlMessageToSlotBoolean(slot, metaJson)
    } else {
      broadcastControlMessageBoolean(metaJson)
    }
  }

  fun requestFileDownload(fileId: String, senderPeerId: String = ""): Boolean {
    if (fileId.isBlank()) return false
    if (approvedDownloadFileIds.size >= MAX_TRACKED_FILE_IDS) {
      approvedDownloadFileIds.clear()
    }
    approvedDownloadFileIds.add(fileId)
    val buffered = deferredFileChunks.remove(fileId)
    if (!buffered.isNullOrEmpty()) {
      buffered.forEach { chunkJson ->
        processApprovedFileChunk(chunkJson)
      }
      return true
    }
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "file_request")
      put("fileId", fileId)
      if (senderPeerId.isNotBlank()) put("targetPeerId", senderPeerId)
    }
    if (senderPeerId.isNotBlank()) {
      val slot = peerSessions[normalizePeerKey(senderPeerId)] ?: peerSessions[senderPeerId]
      if (sendControlMessageToSlotBoolean(slot, payload)) return true
    }
    broadcastControlMessage(payload)
    return openDataChannels().isNotEmpty()
  }

  fun sendReaction(
    conversationId: String,
    messageId: String,
    emoji: String,
    reactorId: String,
    action: String = "",
    eventId: String = "",
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "reaction")
      put("conversationId", conversationId)
      put("messageId", messageId)
      put("emoji", emoji)
      put("reactorId", reactorId)
      if (action.isNotBlank()) put("reactionAction", action)
      if (eventId.isNotBlank()) put("eventId", eventId)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendTypingStatus(
    conversationId: String,
    senderId: String,
    isTyping: Boolean,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "typing")
      put("conversationId", conversationId)
      put("senderId", senderId)
      put("isTyping", isTyping)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendPinMessage(
    conversationId: String,
    messageId: String,
    isPinned: Boolean,
    senderId: String,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "pin_message")
      put("conversationId", conversationId)
      put("messageId", messageId)
      put("isPinned", isPinned)
      put("senderId", senderId)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendEditMessage(
    conversationId: String,
    messageId: String,
    newText: String,
    senderId: String,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "edit_message")
      put("conversationId", conversationId)
      put("messageId", messageId)
      put("newText", newText)
      put("senderId", senderId)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendDeleteMessage(
    conversationId: String,
    messageId: String,
    senderId: String,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "delete_message")
      put("conversationId", conversationId)
      put("messageId", messageId)
      put("senderId", senderId)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendDisappearingTimer(
    conversationId: String,
    durationMillis: Long,
    senderId: String,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "disappearing_timer")
      put("conversationId", conversationId)
      put("durationMillis", durationMillis.coerceAtLeast(0L))
      put("senderId", senderId)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendViewOnceOpened(
    conversationId: String,
    messageId: String,
    fileId: String,
    senderId: String,
    targetPeerKey: String? = null,
  ): Boolean {
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "view_once_opened")
      put("conversationId", conversationId)
      put("messageId", messageId)
      put("fileId", fileId)
      put("senderId", senderId)
    }
    return if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendMentionSignal(
    conversationId: String,
    targetPeerId: String,
    senderId: String,
    senderName: String,
    messageId: String = "",
    targetPeerKey: String? = null,
  ): Boolean {
    val cleanTarget = targetPeerId.trim()
    if (cleanTarget.isEmpty()) return false
    val payload = buildMentionControlJson(
      conversationId = conversationId,
      targetPeerId = cleanTarget,
      senderId = senderId,
      senderName = senderName,
      messageId = messageId,
    )
    val preferredKey = targetPeerKey?.takeIf { it.isNotBlank() } ?: cleanTarget
    val slot = synchronized(sessionLock) {
      peerSessions[normalizePeerKey(preferredKey)] ?: peerSessions[preferredKey]
    }
    if (sendControlMessageToSlotBoolean(slot, payload)) {
      return true
    }
    return broadcastControlMessageBoolean(payload)
  }

  fun sendSwarmJoinSignal(
    conversationId: String,
    peerId: String,
    displayName: String,
    groupTitle: String = "",
    targetPeerKey: String? = null,
  ): Boolean {
    if (conversationId.isBlank() || peerId.isBlank()) return false
    val payload = buildSwarmJoinControlJson(
      conversationId = conversationId,
      peerId = peerId,
      displayName = displayName,
      groupTitle = groupTitle,
    )
    if (!targetPeerKey.isNullOrBlank()) {
      val slot = synchronized(sessionLock) {
        peerSessions[normalizePeerKey(targetPeerKey)] ?: peerSessions[targetPeerKey]
      }
      if (sendControlMessageToSlotBoolean(slot, payload)) return true
    }
    return broadcastControlMessageBoolean(payload)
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
    scope.launch(Dispatchers.IO) {
      val avatarUri = runCatching { decentralizedRepo.profileImageUriFlow.first() }.getOrDefault("").trim()
      val avatarBase64 = if (avatarUri.isBlank()) {
        cachedAvatarUri = ""
        cachedAvatarBase64 = null
        null
      } else if (avatarUri == cachedAvatarUri && cachedAvatarBase64 != null) {
        cachedAvatarBase64
      } else {
        encodeAvatarUriToBase64(avatarUri)?.also { encoded ->
          cachedAvatarUri = avatarUri
          cachedAvatarBase64 = encoded
        }
      }
      broadcastControlMessage(
        JSONObject().apply {
          put("kind", "ctrl")
          put("action", "peer_info")
          put("peerName", peerName)
          if (peerId.isNotBlank()) put("peerId", peerId)
          put("presence", presence.name)
          if (!avatarBase64.isNullOrBlank()) put("avatarBase64", avatarBase64)
        }
      )
    }
  }

  private fun openAvatarInputStream(uriString: String) = runCatching {
    val uri = Uri.parse(uriString)
    if (uri.scheme.isNullOrBlank()) {
      File(uriString).takeIf { it.exists() && it.isFile }?.inputStream()
    } else {
      appContext.contentResolver.openInputStream(uri)
    }
  }.getOrNull()

  private fun encodeAvatarUriToBase64(uriString: String): String? {
    if (uriString.isBlank()) return null
    var decoded: Bitmap? = null
    var cropped: Bitmap? = null
    var scaled: Bitmap? = null
    return try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      openAvatarInputStream(uriString)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
      }
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

      var sampleSize = 1
      while ((bounds.outWidth / sampleSize) >= 200 && (bounds.outHeight / sampleSize) >= 200) {
        sampleSize *= 2
      }
      val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }
      decoded = openAvatarInputStream(uriString)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
      } ?: return null

      val squareSize = minOf(decoded.width, decoded.height).coerceAtLeast(1)
      val xOffset = ((decoded.width - squareSize) / 2).coerceAtLeast(0)
      val yOffset = ((decoded.height - squareSize) / 2).coerceAtLeast(0)
      cropped = if (decoded.width == decoded.height) {
        decoded
      } else {
        Bitmap.createBitmap(decoded, xOffset, yOffset, squareSize, squareSize)
      }
      scaled = if (cropped.width == 100 && cropped.height == 100) {
        cropped
      } else {
        Bitmap.createScaledBitmap(cropped, 100, 100, true)
      }

      val out = ByteArrayOutputStream()
      scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
      if (out.size() > 24 * 1024) {
        out.reset()
        scaled.compress(Bitmap.CompressFormat.JPEG, 50, out)
      }
      val bytes = out.toByteArray()
      if (bytes.isEmpty() || bytes.size > 64 * 1024) {
        null
      } else {
        Base64.encodeToString(bytes, Base64.NO_WRAP)
      }
    } catch (_: Throwable) {
      null
    } finally {
      if (scaled != null && scaled !== cropped && scaled !== decoded) runCatching { scaled.recycle() }
      if (cropped != null && cropped !== decoded) runCatching { cropped.recycle() }
      if (decoded != null) runCatching { decoded.recycle() }
    }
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
    participants: List<CallRosterMember> = emptyList(),
    allowBroadcast: Boolean = false,
  ): Boolean {
    val cleanTarget = targetPeerKey?.trim().orEmpty()
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_invite")
      put("callId", callId)
      put("conversationId", conversationId)
      put("callerId", callerId)
      put("callerName", callerName)
      put("groupTitle", groupTitle)
      put("isVideoCall", isVideoCall)
      if (cleanTarget.isNotBlank() && cleanTarget != DEFAULT_PEER_KEY) {
        put("targetPeerId", cleanTarget)
      }
      if (participants.isNotEmpty()) {
        put("participants", encodeCallRosterArray(participants))
      }
    }
    return if (cleanTarget.isNotBlank()) {
      val slot = peerSessions[normalizePeerKey(cleanTarget)] ?: peerSessions[cleanTarget]
      sendControlMessageToSlotBoolean(slot, payload)
    } else if (allowBroadcast) {
      broadcastControlMessageBoolean(payload)
    } else {
      false
    }
  }

  fun sendCallRoster(
    callId: String,
    conversationId: String,
    fromPeerId: String,
    peerName: String,
    groupTitle: String,
    isVideoCall: Boolean,
    participants: List<CallRosterMember>,
    targetPeerKey: String? = null,
  ): Boolean {
    if (participants.isEmpty()) return false
    val cleanTarget = targetPeerKey?.trim().orEmpty()
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_roster")
      put("callId", callId)
      put("conversationId", conversationId)
      put("fromPeerId", fromPeerId)
      put("peerName", peerName)
      put("groupTitle", groupTitle)
      put("isVideoCall", isVideoCall)
      put("participants", encodeCallRosterArray(participants))
      if (cleanTarget.isNotBlank() && cleanTarget != DEFAULT_PEER_KEY) {
        put("targetPeerId", cleanTarget)
      }
    }
    return if (cleanTarget.isNotBlank()) {
      val slot = peerSessions[normalizePeerKey(cleanTarget)] ?: peerSessions[cleanTarget]
      sendControlMessageToSlotBoolean(slot, payload)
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
    val cleanTarget = targetPeerKey?.trim().orEmpty()
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_accept")
      put("callId", callId)
      put("conversationId", conversationId)
      put("isVideoCall", isVideoCall)
      if (cleanTarget.isNotBlank() && cleanTarget != DEFAULT_PEER_KEY) {
        put("targetPeerId", cleanTarget)
      }
    }
    return if (cleanTarget.isNotBlank()) {
      val slot = peerSessions[normalizePeerKey(cleanTarget)] ?: peerSessions[cleanTarget]
      sendControlMessageToSlotBoolean(slot, payload)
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
    val cleanTarget = targetPeerKey?.trim().orEmpty()
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_decline")
      put("callId", callId)
      put("conversationId", conversationId)
      put("reason", reason)
      if (cleanTarget.isNotBlank() && cleanTarget != DEFAULT_PEER_KEY) {
        put("targetPeerId", cleanTarget)
      }
    }
    return if (cleanTarget.isNotBlank()) {
      val slot = peerSessions[normalizePeerKey(cleanTarget)] ?: peerSessions[cleanTarget]
      sendControlMessageToSlotBoolean(slot, payload)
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
    val cleanTarget = targetPeerKey?.trim().orEmpty()
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "call_cancel")
      put("callId", callId)
      put("conversationId", conversationId)
      put("reason", reason)
      if (cleanTarget.isNotBlank() && cleanTarget != DEFAULT_PEER_KEY) {
        put("targetPeerId", cleanTarget)
      }
    }
    return if (cleanTarget.isNotBlank()) {
      val slot = peerSessions[normalizePeerKey(cleanTarget)] ?: peerSessions[cleanTarget]
      sendControlMessageToSlotBoolean(slot, payload)
    } else {
      broadcastControlMessageBoolean(payload)
    }
  }

  fun sendPeerLeftGroupCall(peerKey: String): Boolean {
    val cleanTarget = peerKey.trim()
    if (cleanTarget.isBlank()) return false
    val payload = JSONObject().apply {
      put("kind", "ctrl")
      put("action", "peer_left_group")
      if (localPeerId.isNotBlank()) {
        put("fromPeerId", localPeerId)
      }
      if (cleanTarget != DEFAULT_PEER_KEY) {
        put("targetPeerId", cleanTarget)
      }
    }
    val slot = synchronized(sessionLock) {
      peerSessions[normalizePeerKey(cleanTarget)] ?: peerSessions[cleanTarget]
    }
    return sendControlMessageToSlotBoolean(slot, payload)
  }

  private fun sendControlMessageToSlot(slot: PeerSessionSlot, json: JSONObject) {
    sendControlMessageToSlotBoolean(slot, json)
  }

  private fun sendControlMessageToSlotBoolean(slot: PeerSessionSlot?, json: JSONObject): Boolean {
    val dc = slot?.dataChannel ?: return false
    return runCatching {
      if (dc.state() != DataChannel.State.OPEN) return false
      val bytes = json.toString().toByteArray(Charsets.UTF_8)
      dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
    }.getOrDefault(false)
  }

  private fun broadcastControlMessage(json: JSONObject) {
    broadcastControlMessageBoolean(json)
  }

  private fun broadcastControlMessageBoolean(json: JSONObject): Boolean {
    val bytes = json.toString().toByteArray(Charsets.UTF_8)
    var sent = false
    openDataChannels().forEach { dc ->
      runCatching {
        if (dc.state() == DataChannel.State.OPEN && dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))) {
          sent = true
        }
      }
    }
    return sent
  }

  private fun attachDataChannel(slot: PeerSessionSlot, channel: DataChannel) {
    val previous = slot.dataChannel
    if (previous != null && previous !== channel) {
      runCatching { previous.unregisterObserver() }
      runCatching { previous.close() }
      runCatching { previous.dispose() }
    }
    slot.dataChannel = channel
    runCatching {
      channel.registerObserver(
        object : DataChannel.Observer {
          override fun onBufferedAmountChange(previousAmount: Long) = Unit

          override fun onStateChange() {
            val isOpen = runCatching { channel.state() == DataChannel.State.OPEN }.getOrDefault(false)
            publishAggregateMediaState()
            emitEvent(WebRtcEvent.DataChannelStateChanged(slot.peerKey, isOpen))
          }

          override fun onMessage(buffer: DataChannel.Buffer) {
            runCatching {
              val remaining = buffer.data.remaining()
              if (remaining <= 0 || remaining > MAX_DATA_CHANNEL_MESSAGE_BYTES) return
              val bytes = ByteArray(remaining)
              buffer.data.get(bytes)
              val raw = bytes.toString(Charsets.UTF_8)
              handleInboundDataChannelMessage(slot, raw)
            }
          }
        }
      )
    }
    if (runCatching { channel.state() == DataChannel.State.OPEN }.getOrDefault(false)) {
      publishAggregateMediaState()
      emitEvent(WebRtcEvent.DataChannelStateChanged(slot.peerKey, true))
    }
  }

  private fun handleInboundDataChannelMessage(slot: PeerSessionSlot, raw: String) {
    val parsed = runCatching { JSONObject(raw) }.getOrNull()
    if (parsed == null) {
      val extractedLink = com.example.model.LinkPreviewExtractor.extract(raw)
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
          linkUrl = extractedLink?.url,
          linkTitle = extractedLink?.title,
        )
      )
      return
    }
    val targetPeerId = parsed.safeString("targetPeerId", "").trim()
    if (localPeerId.isNotBlank() && targetPeerId.isNotBlank() && !targetPeerId.equals(localPeerId, ignoreCase = true)) {
      return
    }

    when (parsed.safeString("kind")) {
      "ctrl" -> {
        when (parsed.safeString("action")) {
          "renegotiate_offer" -> {
            val sdp = parsed.safeString("sdp")
            if (sdp.isNotEmpty()) {
              scope.launch {
                handleRemoteOfferAndCreateAnswer(sdpString = sdp, isRenegotiation = true, peerKey = slot.peerKey)
              }
            }
          }
          "renegotiate_answer" -> {
            val sdp = parsed.safeString("sdp")
            if (sdp.isNotEmpty()) {
              scope.launch { applyRemoteAnswer(sdpString = sdp, peerKey = slot.peerKey) }
            }
          }
          "ice" -> {
            val cand = parsed.safeString("candidate")
            val mLine = parsed.safeInt("sdpMLineIndex", 0)
            if (cand.isNotEmpty() && mLine >= 0) {
              addRemoteIceCandidate(
                IceCandidate(
                  parsed.safeString("sdpMid", "0"),
                  mLine,
                  cand,
                ),
                peerKey = slot.peerKey,
              )
            }
          }
          "peer_info" -> {
            val name = parsed.safeString("peerName").take(80)
            val pid = parsed.safeString("peerId", "")
            val pres = runCatching {
              PresenceStatus.valueOf(parsed.safeString("presence", PresenceStatus.ONLINE.name))
            }.getOrDefault(PresenceStatus.ONLINE)
            val avatarB64 = parsed.safeString("avatarBase64").trim().takeIf {
              it.isNotEmpty() && it.length <= 128 * 1024
            }
            if (name.isNotEmpty()) {
              emitEvent(WebRtcEvent.RemotePeerInfo(slot.peerKey, name, pid, pres, avatarB64))
            }
          }
          "call_state" -> {
            val audio = parsed.safeBoolean("audioActive", false)
            val video = parsed.safeBoolean("videoActive", false)
            slot.remoteDeclaredVideoActive = video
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
                callId = parsed.safeString("callId"),
                conversationId = parsed.safeString("conversationId"),
                callerId = parsed.safeString("callerId"),
                callerName = parsed.safeString("callerName", "الطرف الآخر").take(80),
                groupTitle = parsed.safeString("groupTitle").take(120),
                isVideoCall = parsed.safeBoolean("isVideoCall", false),
                targetPeerId = targetPeerId,
                participants = parseCallRosterArray(parsed.optJSONArray("participants")),
              )
            )
          }
          "call_roster" -> {
            emitEvent(
              WebRtcEvent.CallRosterReceived(
                peerKey = slot.peerKey,
                callId = parsed.safeString("callId"),
                conversationId = parsed.safeString("conversationId"),
                fromPeerId = parsed.safeString("fromPeerId").ifBlank { slot.peerKey },
                peerName = parsed.safeString("peerName", "الطرف الآخر").take(80),
                groupTitle = parsed.safeString("groupTitle").take(120),
                isVideoCall = parsed.safeBoolean("isVideoCall", false),
                targetPeerId = targetPeerId,
                participants = parseCallRosterArray(parsed.optJSONArray("participants")),
              )
            )
          }
          "call_accept" -> {
            emitEvent(
              WebRtcEvent.CallAcceptReceived(
                peerKey = slot.peerKey,
                callId = parsed.safeString("callId"),
                conversationId = parsed.safeString("conversationId"),
                isVideoCall = parsed.safeBoolean("isVideoCall", false),
              )
            )
          }
          "call_decline" -> {
            emitEvent(
              WebRtcEvent.CallDeclineReceived(
                peerKey = slot.peerKey,
                callId = parsed.safeString("callId"),
                conversationId = parsed.safeString("conversationId"),
                reason = parsed.safeString("reason", "declined"),
              )
            )
          }
          "call_cancel" -> {
            emitEvent(
              WebRtcEvent.CallCancelReceived(
                peerKey = slot.peerKey,
                callId = parsed.safeString("callId"),
                conversationId = parsed.safeString("conversationId"),
                reason = parsed.safeString("reason", "cancelled"),
              )
            )
          }
          "peer_left_group" -> {
            val senderPeerKey = parsed.safeString("fromPeerId").trim().ifBlank { slot.peerKey }
            val slotKey = slot.peerKey
            scope.launch {
              resetPeerSession(slotKey)
              if (senderPeerKey.isNotBlank() && !senderPeerKey.equals(slotKey, ignoreCase = true)) {
                resetPeerSession(senderPeerKey)
              }
              emitEvent(WebRtcEvent.RemotePeerLeftGroupCall(senderPeerKey))
            }
          }
          "reaction" -> {
            emitEvent(
              WebRtcEvent.ReactionReceived(
                conversationId = parsed.safeString("conversationId"),
                messageId = parsed.safeString("messageId"),
                emoji = parsed.safeString("emoji"),
                reactorId = parsed.safeString("reactorId").ifBlank { slot.peerKey },
                action = parsed.safeString("reactionAction", ""),
                eventId = parsed.safeString("eventId", ""),
              )
            )
          }
          "typing" -> {
            emitEvent(
              WebRtcEvent.TypingStatusReceived(
                peerKey = slot.peerKey,
                conversationId = parsed.safeString("conversationId"),
                senderId = parsed.safeString("senderId").ifBlank { slot.peerKey },
                isTyping = parsed.safeBoolean("isTyping", false),
              )
            )
          }
          "pin_message" -> {
            emitEvent(
              WebRtcEvent.PinMessageReceived(
                conversationId = parsed.safeString("conversationId"),
                messageId = parsed.safeString("messageId"),
                isPinned = parsed.safeBoolean("isPinned", false),
                senderId = parsed.safeString("senderId").ifBlank { slot.peerKey },
              )
            )
          }
          "edit_message" -> {
            val messageId = parsed.safeString("messageId").trim()
            val newText = parsed.safeString("newText").trim().take(4096)
            if (messageId.isNotEmpty() && newText.isNotEmpty()) {
              emitEvent(
                WebRtcEvent.MessageEdited(
                  conversationId = parsed.safeString("conversationId"),
                  messageId = messageId,
                  newText = newText,
                  senderId = parsed.safeString("senderId").ifBlank { slot.peerKey },
                )
              )
            }
          }
          "delete_message" -> {
            val messageId = parsed.safeString("messageId").trim()
            if (messageId.isNotEmpty()) {
              emitEvent(
                WebRtcEvent.MessageDeleted(
                  conversationId = parsed.safeString("conversationId"),
                  messageId = messageId,
                  senderId = parsed.safeString("senderId").ifBlank { slot.peerKey },
                )
              )
            }
          }
          "disappearing_timer" -> {
            val durationMillis = parsed.safeLong("durationMillis", 0L).coerceAtLeast(0L)
            emitEvent(
              WebRtcEvent.DisappearingTimerChanged(
                conversationId = parsed.safeString("conversationId"),
                durationMillis = durationMillis,
                senderId = parsed.safeString("senderId").ifBlank { slot.peerKey },
              )
            )
          }
          "msg_ack" -> {
            emitEvent(
              WebRtcEvent.MessageAckReceived(
                conversationId = parsed.safeString("conversationId"),
                messageId = parsed.safeString("messageId"),
                isRead = parsed.safeBoolean("isRead", false),
              )
            )
          }
          "file_request" -> {
            val requestedFileId = parsed.safeString("fileId")
            if (requestedFileId.isNotBlank()) {
              emitEvent(
                WebRtcEvent.FileDownloadRequested(
                  fileId = requestedFileId,
                  requesterPeerKey = slot.peerKey,
                )
              )
            }
          }
          "view_once_opened" -> {
            val msgId = parsed.safeString("messageId").trim()
            val openedFileId = parsed.safeString("fileId").trim()
            if (msgId.isNotEmpty() || openedFileId.isNotEmpty()) {
              emitEvent(
                WebRtcEvent.ViewOnceOpenedReceived(
                  conversationId = parsed.safeString("conversationId"),
                  messageId = msgId,
                  fileId = openedFileId,
                  senderId = parsed.safeString("senderId").ifBlank { slot.peerKey },
                )
              )
            }
          }
          "mention" -> {
            val mentionedId = parsed.safeString("targetPeerId").trim()
            if (mentionedId.isNotEmpty()) {
              emitEvent(
                WebRtcEvent.MentionReceived(
                  conversationId = parsed.safeString("conversationId"),
                  messageId = parsed.safeString("messageId"),
                  targetPeerId = mentionedId,
                  senderId = parsed.safeString("senderId").ifBlank { slot.peerKey },
                  senderName = parsed.safeString("senderName", "الطرف الآخر").take(80),
                )
              )
            }
          }
          "swarm_join" -> {
            val convId = parsed.safeString("conversationId").trim()
            val joinedPeerId = parsed.safeString("peerId").ifBlank { slot.peerKey }.trim()
            if (convId.isNotEmpty() && joinedPeerId.isNotEmpty()) {
              emitEvent(
                WebRtcEvent.SwarmJoinReceived(
                  conversationId = convId,
                  peerId = joinedPeerId,
                  displayName = parsed.safeString("displayName", "عضو جديد").take(80),
                  groupTitle = parsed.safeString("groupTitle", "").take(120),
                )
              )
            }
          }
        }
      }
      "file_meta" -> {
        val fileId = parsed.safeString("fileId").trim().ifBlank { UUID.randomUUID().toString() }
        emitEvent(
          WebRtcEvent.FileMetadataReceived(
            messageId = parsed.safeString("messageId").ifEmpty { UUID.randomUUID().toString() },
            conversationId = parsed.safeString("conversationId"),
            senderId = parsed.safeString("senderId"),
            senderName = parsed.safeString("senderName", "الطرف الآخر").take(80),
            fileId = fileId,
            fileName = InboundPayloadSanitizer.sanitizeFileName(parsed.safeString("fileName", "ملف")),
            mimeType = parsed.safeString("mimeType", "application/octet-stream").take(120),
            sizeBytes = parsed.safeLong("sizeBytes", 0L).coerceAtLeast(0L),
            isVoiceNote = parsed.safeBoolean("isVoiceNote", false),
            durationSeconds = parsed.safeLong("durationSeconds", 0L).coerceAtLeast(0L),
            timestampMillis = parsed.safeLong("ts", System.currentTimeMillis()),
            isViewOnce = parsed.safeBoolean("isViewOnce", false),
          )
        )
      }
      "file_chunk" -> {
        val fileId = parsed.safeString("fileId").trim()
        if (fileId.isBlank()) return
        val totalChunks = parsed.safeInt("totalChunks", 1)
        val chunkIndex = parsed.safeInt("chunkIndex", -1)
        if (totalChunks !in 1..MAX_FILE_CHUNKS || chunkIndex !in 0 until totalChunks) return
        val isVoiceNote = parsed.safeBoolean("isVoiceNote", false)
        if (!isVoiceNote && !approvedDownloadFileIds.contains(fileId)) {
          if (deferredFileChunks.size >= MAX_INCOMING_FILE_BUFFERS && !deferredFileChunks.containsKey(fileId)) {
            deferredFileChunks.keys.firstOrNull()?.let { deferredFileChunks.remove(it) }
          }
          val list = deferredFileChunks.getOrPut(fileId) { java.util.Collections.synchronizedList(mutableListOf()) }
          synchronized(list) {
            val currentApproxBytes = list.sumOf { it.safeString("data").length.toLong() * 3L / 4L }
            val incomingApproxBytes = parsed.safeString("data").length.toLong() * 3L / 4L
            if (list.size < MAX_FILE_CHUNKS && currentApproxBytes + incomingApproxBytes <= InboundPayloadSanitizer.MAX_FILE_BYTES) {
              list.add(parsed)
            }
          }
          if (deferredMetadataEmitted.size >= MAX_TRACKED_FILE_IDS) {
            deferredMetadataEmitted.clear()
          }
          if (deferredMetadataEmitted.add(fileId)) {
            val estSize = parsed.safeLong("sizeBytes", totalChunks.toLong() * 16L * 1024L).coerceAtLeast(0L)
            emitEvent(
              WebRtcEvent.FileMetadataReceived(
                messageId = parsed.safeString("messageId").ifEmpty { UUID.randomUUID().toString() },
                conversationId = parsed.safeString("conversationId"),
                senderId = parsed.safeString("senderId"),
                senderName = parsed.safeString("senderName", "الطرف الآخر").take(80),
                fileId = fileId,
                fileName = InboundPayloadSanitizer.sanitizeFileName(parsed.safeString("fileName", "ملف")),
                mimeType = parsed.safeString("mimeType", "application/octet-stream").take(120),
                sizeBytes = estSize,
                isVoiceNote = false,
                durationSeconds = parsed.safeLong("durationSeconds", 0L).coerceAtLeast(0L),
                timestampMillis = parsed.safeLong("ts", System.currentTimeMillis()),
                isViewOnce = parsed.safeBoolean("isViewOnce", false),
              )
            )
          }
        } else {
          processApprovedFileChunk(parsed)
        }
      }
      else -> {
        val msgId = parsed.safeString("id").ifEmpty { UUID.randomUUID().toString() }
        val convId = parsed.safeString("conversationId")
        val msgText = parsed.safeString("text", raw)
        val extractedFromText = com.example.model.LinkPreviewExtractor.extract(msgText)
        val safeRemoteUrl = com.example.model.LinkPreviewExtractor.sanitizeHttpUrl(
          parsed.safeString("linkUrl")
        )
        val resolvedLinkUrl = safeRemoteUrl ?: extractedFromText?.url
        val resolvedLinkTitle = if (resolvedLinkUrl != null) {
          parsed.safeString("linkTitle").trim().take(120).ifBlank {
            com.example.model.LinkPreviewExtractor.extractSiteTitle(resolvedLinkUrl)
          }
        } else null
        val mentionedIds = buildList {
          val mArr = parsed.optJSONArray("mentionedPeerIds")
          if (mArr != null) {
            for (idx in 0 until mArr.length()) {
              val pid = mArr.safeStringAt(idx).trim()
              if (pid.isNotEmpty()) add(pid)
            }
          }
        }
        emitEvent(
          WebRtcEvent.ChatMessageReceived(
            id = msgId,
            conversationId = convId,
            senderId = parsed.safeString("senderId"),
            senderName = parsed.safeString("sender", "الطرف الآخر").take(80),
            subscriberId = parsed.safeString("subscriberId", "P2P"),
            text = msgText,
            timestampMillis = parsed.safeLong("ts", System.currentTimeMillis()),
            replyToId = parsed.safeString("replyToId").ifBlank { null },
            replyToSender = parsed.safeString("replyToSender").ifBlank { null },
            replyToPreview = parsed.safeString("replyToPreview").ifBlank { null },
            linkUrl = resolvedLinkUrl,
            linkTitle = resolvedLinkTitle,
            mentionedPeerIds = mentionedIds,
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
    if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      emitEvent(
        WebRtcEvent.MediaWarning(
          "إذن الميكروفون غير ممنوح حالياً. يمكنك الاستمرار في المحادثة النصية حتى يتم تفعيل الإذن."
        )
      )
      return@synchronized false
    }
    return@synchronized runCatching {
      audioResetJob?.cancel()
      audioResetJob = null
      stopAudioWatchdog()
      isCallMediaAllowed = true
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
      // ضبط تركيز الصوت ومسار السماعة بعد تفعيل الميكروفون بالكامل
      requestCallAudioFocus()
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
    if (!isCallMediaAllowed) return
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

  fun forceReleaseAudio() {
    val am = audioManager ?: return
    // 1. إلغاء تركيز الصوت في بداية الدالة
    runCatching {
      @Suppress("DEPRECATION")
      am.abandonAudioFocus(null)
    }
    abandonCallAudioFocus()
    // 2. إجبار النظام على العودة لوضع الصوت الطبيعي
    runCatching {
      am.mode = AudioManager.MODE_NORMAL
    }
    // 3. إجبار السبيكر وتحرير جهاز الاتصال العالق
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      runCatching {
        val speaker = am.availableCommunicationDevices
          .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (speaker != null) am.setCommunicationDevice(speaker)
      }
      runCatching {
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = true
      }
      runCatching { am.clearCommunicationDevice() }
    } else {
      runCatching {
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = true
      }
    }
    runCatching {
      am.isMicrophoneMute = false
    }
    runCatching { audioDeviceModule?.setMicrophoneMute(false) }
    runCatching { audioDeviceModule?.setSpeakerMute(false) }
  }

  fun prepareAudioForRinging() {
    audioResetJob?.cancel()
    audioResetJob = null
    stopAudioWatchdog()
    isCallMediaAllowed = false
    val am = audioManager ?: return
    runCatching {
      @Suppress("DEPRECATION")
      am.abandonAudioFocus(null)
    }
    abandonCallAudioFocus()
    runCatching {
      am.mode = AudioManager.MODE_NORMAL
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      runCatching { am.clearCommunicationDevice() }
    } else {
      @Suppress("DEPRECATION")
      runCatching { am.isSpeakerphoneOn = true }
    }
  }

  private fun scheduleDelayedAudioRoutingReset() {
    audioResetJob?.cancel()
    audioResetJob = scope.launch(Dispatchers.Main) {
      delay(250)
      if (!isCallMediaAllowed && localAudioTrack == null) {
        forceReleaseAudio()
      }
      delay(400)
      if (!isCallMediaAllowed && localAudioTrack == null) {
        forceReleaseAudio()
      }
    }
  }

  fun stopAudioWatchdog() {
    audioWatchdogJob?.cancel()
    audioWatchdogJob = null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val listener = audioModeListener as? AudioManager.OnModeChangedListener
      if (listener != null) {
        runCatching { audioManager?.removeOnModeChangedListener(listener) }
      }
    }
    audioModeListener = null
  }

  fun startAudioWatchdog() {
    stopAudioWatchdog()
    val am = audioManager ?: return
    val isCurrentlyIdle = (!isCallMediaAllowed && localAudioTrack == null) || activePeerCount() == 0
    if (isCurrentlyIdle && runCatching { am.mode == AudioManager.MODE_IN_COMMUNICATION }.getOrDefault(false)) {
      enforceNormalSpeakerAudioState(am)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      // Event-driven listener on API 31+ avoids periodic polling wakeups when idle.
      val listener = AudioManager.OnModeChangedListener { mode ->
        val noActiveCall = (!isCallMediaAllowed && localAudioTrack == null) || activePeerCount() == 0
        if (noActiveCall && mode == AudioManager.MODE_IN_COMMUNICATION) {
          enforceNormalSpeakerAudioState(am)
        }
      }
      audioModeListener = listener
      runCatching { am.addOnModeChangedListener(appContext.mainExecutor, listener) }
      return
    }
    // Pre-API 31 fallback: bounded post-call settle check (exits cleanly once audio mode settles).
    audioWatchdogJob = scope.launch(Dispatchers.Default) {
      repeat(15) { attempt ->
        delay(1_000L)
        if (!isActive) return@launch
        val noActiveCall = (!isCallMediaAllowed && localAudioTrack == null) || activePeerCount() == 0
        if (!noActiveCall) return@launch
        val currentMode = runCatching { am.mode }.getOrNull()
        if (currentMode == AudioManager.MODE_IN_COMMUNICATION) {
          enforceNormalSpeakerAudioState(am)
        } else if (attempt >= 3) {
          return@launch
        }
      }
    }
  }

  private fun enforceNormalSpeakerAudioState(am: AudioManager) {
    runCatching {
      am.mode = AudioManager.MODE_NORMAL
    }
    runCatching {
      @Suppress("DEPRECATION")
      am.abandonAudioFocus(null)
    }
    abandonCallAudioFocus()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      runCatching {
        val speaker = am.availableCommunicationDevices
          .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        if (speaker != null) {
          am.setCommunicationDevice(speaker)
        }
      }
      runCatching { am.clearCommunicationDevice() }
    } else {
      runCatching {
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = false
      }
    }
    runCatching { am.isMicrophoneMute = false }
    runCatching { audioDeviceModule?.setMicrophoneMute(false) }
    runCatching { audioDeviceModule?.setSpeakerMute(false) }
  }

  fun resetAudioRouting() {
    synchronized(mediaLock) {
      isCallMediaAllowed = false
      val slots = synchronized(sessionLock) { peerSessions.values.toList() }
      slots.forEach { slot ->
        runCatching { slot.remoteAudioTrack?.setEnabled(false) }
        val pc = slot.peerConnection
        if (isPeerConnectionAlive(pc)) {
          slot.audioSender?.let { sender ->
            runCatching {
              sender.setTrack(null, false)
              safeGetTransceivers(pc).firstOrNull { runCatching { it.sender == sender }.getOrDefault(false) }?.let { t ->
                runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.RECV_ONLY }
              }
              pc?.removeTrack(sender)
            }
          }
        }
        slot.audioSender = null
      }
      try {
        localAudioTrack?.setEnabled(false)
        localAudioTrack?.dispose()
      } catch (e: Exception) {
        e.printStackTrace()
      }
      localAudioTrack = null
      try {
        audioSource?.dispose()
      } catch (e: Exception) {
        e.printStackTrace()
      }
      audioSource = null
      forceReleaseAudio()
    }
    scheduleDelayedAudioRoutingReset()
  }

  fun stopAudio(resetRouting: Boolean = true) = synchronized(mediaLock) {
    val slots = synchronized(sessionLock) { peerSessions.values.toList() }
    slots.forEach { slot ->
      if (resetRouting) {
        runCatching { slot.remoteAudioTrack?.setEnabled(false) }
      }
      val pc = slot.peerConnection
      if (isPeerConnectionAlive(pc)) {
        slot.audioSender?.let { sender ->
          runCatching {
            sender.setTrack(null, false)
            safeGetTransceivers(pc).firstOrNull { runCatching { it.sender == sender }.getOrDefault(false) }?.let { t ->
              runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.RECV_ONLY }
            }
            pc?.removeTrack(sender)
          }
        }
      }
      slot.audioSender = null
    }

    // 1. إيقاف وتدمير مسارات الصوت في WebRTC أولاً
    try {
      localAudioTrack?.setEnabled(false)
      localAudioTrack?.dispose()
    } catch (e: Exception) {
      e.printStackTrace()
    }
    localAudioTrack = null
    try {
      audioSource?.dispose()
    } catch (e: Exception) {
      e.printStackTrace()
    }
    audioSource = null

    // 2 & 3. تحرير الصوت قسرياً وإعادة تعيين وضع الصوت إلى MODE_NORMAL ومسح جهاز الاتصال
    if (resetRouting) {
      forceReleaseAudio()
    }
  }

  private fun applyVideoQualityToSender(sender: RtpSender?, quality: VideoQuality) {
    if (sender == null) return
    runCatching {
      val params = sender.parameters ?: return
      params.degradationPreference = when (quality) {
        VideoQuality.AUTO -> RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE
        VideoQuality.HIGH_360P, VideoQuality.LOW_240P -> RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
      }
      val minBitrate: Int = when (quality) {
        VideoQuality.AUTO -> 150_000
        VideoQuality.HIGH_360P -> 150_000
        VideoQuality.LOW_240P -> 100_000
      }
      val targetBitrate: Int = when (quality) {
        VideoQuality.AUTO -> 900_000
        VideoQuality.HIGH_360P, VideoQuality.LOW_240P -> quality.maxBitrate
      }
      val targetFps: Int = quality.fps
      val scaleDown: Double = when (quality) {
        VideoQuality.AUTO -> 1.0
        VideoQuality.HIGH_360P -> 1.33
        VideoQuality.LOW_240P -> 2.0
      }
      params.encodings?.forEach { enc: RtpParameters.Encoding ->
        enc.minBitrateBps = minBitrate
        enc.maxBitrateBps = targetBitrate
        enc.maxFramerate = targetFps
        enc.scaleResolutionDownBy = scaleDown
      }
      sender.setParameters(params)
    }
  }

  fun startVideo(
    renegotiate: Boolean = true,
    quality: VideoQuality = currentVideoQuality,
  ): Boolean = synchronized(mediaLock) {
    if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      emitEvent(
        WebRtcEvent.MediaWarning(
          "إذن الكاميرا غير ممنوح حالياً. يمكنك الاستمرار في المحادثة الصوتية أو النصية."
        )
      )
      return@synchronized false
    }
    var createdCapturer: CameraVideoCapturer? = null
    var createdHelper: SurfaceTextureHelper? = null
    var createdSource: VideoSource? = null
    var createdTrack: VideoTrack? = null
    return@synchronized runCatching {
      isCallMediaAllowed = true
      currentVideoQuality = quality
      currentVideoQualityMode = if (quality == VideoQuality.AUTO) VideoQualityMode.AUTO else VideoQualityMode.P360
      if (peerSessions.isEmpty()) ensurePeerConnection(DEFAULT_PEER_KEY)
      val capWidth = quality.width
      val capHeight = quality.height
      val capFps = quality.fps
      if (localVideoTrack != null) {
        localVideoTrack?.let { track ->
          runCatching { track.setEnabled(true) }
          localRenderer?.let { renderer ->
            if (boundLocalRendererTrack !== track) {
              runCatching { track.removeSink(renderer) }
              runCatching { track.addSink(renderer) }
              boundLocalRendererTrack = track
            }
            runCatching { renderer.setMirror(isFrontCameraSelected) }
          }
          localTileRenderers.forEach { renderer ->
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
              applyVideoQualityToSender(slot.videoSender, quality)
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
      createdCapturer = capturer

      val factory = ensurePeerConnectionFactory()
        ?: throw IllegalStateException("محرك WebRTC غير متاح في هذه البيئة")
      val ctx = eglBase?.eglBaseContext
        ?: throw IllegalStateException("سياق الرسوميات غير متاح")
      val helper = SurfaceTextureHelper.create("KaibaCaptureThread", ctx)
      createdHelper = helper
      val source = factory.createVideoSource(capturer.isScreencast)
      createdSource = source
      capturer.initialize(helper, appContext, source.capturerObserver)
      capturer.startCapture(capWidth, capHeight, capFps)

      val track = factory.createVideoTrack("ARDAMSv0", source)
      createdTrack = track
      track.setEnabled(true)

      videoCapturer = capturer
      surfaceTextureHelper = helper
      videoSource = source
      localVideoTrack = track
      localRenderer?.let { renderer ->
        runCatching { track.removeSink(renderer) }
        runCatching { track.addSink(renderer) }
        boundLocalRendererTrack = track
        runCatching { renderer.setMirror(isFrontCameraSelected) }
      }
      localTileRenderers.forEach { renderer ->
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
          applyVideoQualityToSender(slot.videoSender, quality)
        }
      }
      if (renegotiate) triggerAutoRenegotiationIfReady()
      true
    }.getOrElse { err ->
      if (localVideoTrack == null) {
        runCatching { createdTrack?.setEnabled(false) }
        runCatching { createdTrack?.dispose() }
      }
      if (videoCapturer == null) {
        runCatching { createdCapturer?.stopCapture() }
        runCatching { createdCapturer?.dispose() }
      }
      if (videoSource == null) {
        runCatching { createdSource?.dispose() }
      }
      if (surfaceTextureHelper == null) {
        runCatching { createdHelper?.dispose() }
      }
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
              localTileRenderers.forEach { renderer ->
                runCatching { renderer.setMirror(isFrontCamera) }
              }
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
      localTileRenderers.forEach { renderer -> runCatching { localVideoTrack?.removeSink(renderer) } }
      runCatching { videoCapturer?.stopCapture() }
    }
    runCatching { videoCapturer?.dispose() }
    videoCapturer = null
    val slots = synchronized(sessionLock) { peerSessions.values.toList() }
    slots.forEach { slot ->
      val pc = slot.peerConnection
      if (isPeerConnectionAlive(pc)) {
        slot.videoSender?.let { sender ->
          runCatching { sender.setTrack(null, false) }
          safeGetTransceivers(pc).firstOrNull { runCatching { it.sender == sender }.getOrDefault(false) }?.let { t ->
            runCatching { t.direction = RtpTransceiver.RtpTransceiverDirection.RECV_ONLY }
          }
        }
      }
      slot.videoSender = null
    }
    runCatching { localVideoTrack?.dispose() }
    localVideoTrack = null
    boundLocalRendererTrack = null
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
    val slots = synchronized(sessionLock) { peerSessions.values.toList() }
    slots.forEach { slot ->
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
    if (runCatching { pc.signalingState() == PeerConnection.SignalingState.CLOSED }.getOrDefault(true)) return
    runCatching {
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
  }

  private fun disposeSlotResources(slot: PeerSessionSlot) {
    slot.remoteRenderer?.let { r -> runCatching { slot.remoteVideoTrack?.removeSink(r) } }
    slot.remoteRenderer = null
    slot.boundVideoTrack = null
    slot.boundRenderer = null
    runCatching { slot.remoteAudioTrack?.setEnabled(false) }
    runCatching { slot.remoteVideoTrack?.setEnabled(false) }
    slot.remoteAudioTrack = null
    slot.remoteVideoTrack = null
    slot.audioSender = null
    slot.videoSender = null
    slot.hasRemoteVideo = false
    slot.remoteDeclaredVideoActive = null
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

  fun resetForNewCall(peerKey: String? = null, forIncomingRing: Boolean = false) {
    stopAudioWatchdog()
    stopVideo()
    stopAudio(resetRouting = !forIncomingRing)
    isCallMediaAllowed = false
    if (forIncomingRing) {
      prepareAudioForRinging()
    }
    if (peerKey.isNullOrBlank()) {
      currentVideoQualityMode = VideoQualityMode.AUTO
      currentVideoQuality = VideoQuality.AUTO
    }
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

  fun resetConnection(restartAudioWatchdog: Boolean = true) {
    // 1. إغلاق وتدمير مسارات الصوت والفيديو وإلغاء أي مراقب صوت قديم لمنع التكرار
    audioResetJob?.cancel()
    audioResetJob = null
    stopAudioWatchdog()
    isCallMediaAllowed = false
    stopVideo()
    stopAudio()
    currentVideoQualityMode = VideoQualityMode.AUTO
    currentVideoQuality = VideoQuality.AUTO
    savedAudioStatesBeforeVoiceNote = null

    // 2. إغلاق اتصالات الأقران (PeerConnections) وتدميرها بشكل ذري آمن
    val slotsToDispose = synchronized(sessionLock) {
      peerSessions.values.toList().also { peerSessions.clear() }
    }
    slotsToDispose.forEach { disposeSlotResources(it) }
    incomingFileBuffers.clear()
    deferredFileChunks.clear()
    deferredMetadataEmitted.clear()
    approvedDownloadFileIds.clear()
    publishAggregateMediaState()
    emitEvent(WebRtcEvent.NetworkPathDetected(DEFAULT_PEER_KEY, NetworkPathType.UNKNOWN))

    // 3. تحرير الصوت قسرياً وتفعيل المراقب الدائم عند الحاجة
    forceReleaseAudio()
    if (restartAudioWatchdog) {
      scheduleDelayedAudioRoutingReset()
      startAudioWatchdog()
    }
  }

  fun dispose() {
    audioResetJob?.cancel()
    audioResetJob = null
    stopAudioWatchdog()
    upnpPortMapper.dispose()
    resetConnection(restartAudioWatchdog = false)
    forceReleaseAudio()
    attachLocalRenderer(null)
    localTileRenderers.clear()
    remoteRenderersByPeer.clear()
    synchronized(sharedFactoryLock) {
      runCatching { sharedPeerConnectionFactory?.dispose() }
      sharedPeerConnectionFactory = null
      runCatching { sharedAudioDeviceModule?.release() }
      sharedAudioDeviceModule = null
    }
    synchronized(eglLock) {
      runCatching { _eglBase?.release() }
      _eglBase = null
    }
    scope.cancel()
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

package com.example.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.crypto.LocalCryptoIdentity
import com.example.crypto.SecureStorageCrypto
import com.example.data.DecentralizedRepository
import com.example.data.SubscriberRepository
import com.example.data.WorkspaceRepository
import com.example.data.WorkspaceSnapshot
import com.example.media.MediaDeviceEnumerator
import com.example.media.VoiceNotePlayer
import com.example.media.VoiceNoteRecorder
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.AttachmentInfo
import com.example.model.BlockedPeer
import com.example.model.CallLifecycleState
import com.example.model.CallParticipant
import com.example.model.CallRosterMember
import com.example.model.CallState
import com.example.model.ChatMessage
import com.example.model.ConnectionStatus
import com.example.model.ConversationThread
import com.example.model.ConversationType
import com.example.model.DecentralizedPeer
import com.example.model.IceServerSettings
import com.example.model.InAppMessageBanner
import com.example.model.IncomingCallPrompt
import com.example.model.MediaAccessState
import com.example.model.MessageDeliveryState
import com.example.model.MirsalUiState
import com.example.model.NetworkPathType
import com.example.model.PendingRequest
import com.example.model.PresenceStatus
import com.example.model.SettingsTab
import com.example.model.SignalingListenerStatus
import com.example.model.SignalingTransportMode
import com.example.model.SwarmMember
import com.example.model.VideoQuality
import com.example.model.VideoQualityMode
import com.example.model.VoiceRecordingState
import com.example.notifications.DeviceNotificationAdapter
import com.example.signaling.DecentralizedMeshSignaling
import com.example.signaling.LanDiscoveryService
import com.example.signaling.LocalLanWebSocketServer
import com.example.signaling.MeshSignalEvent
import com.example.signaling.SignalingCodec
import com.example.signaling.SignalingEvent
import com.example.signaling.WebSocketSignalingTransport
import com.example.signaling.safeBoolean
import com.example.signaling.safeString
import com.example.webrtc.WebRtcEngine
import com.example.webrtc.WebRtcEvent
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-scoped core engine for Kaiba Cell.
 */
class KaibaCellEngine private constructor(private val appContext: Context) {

  private val engineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
    Log.e("KaibaCellEngine", "Uncaught engine coroutine error: ${throwable.message}", throwable)
  }
  private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + engineExceptionHandler)
  @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
  private val mediaDispatcher = Dispatchers.Default.limitedParallelism(1)

  private val storageCrypto = SecureStorageCrypto.forContext(appContext)
  private val subscriberRepo = SubscriberRepository(appContext, storageCrypto)
  private val decentralizedRepo = DecentralizedRepository(appContext, storageCrypto)
  private val workspaceRepo = WorkspaceRepository(appContext)
  val webRtcEngine = WebRtcEngine(appContext)
  private val wsTransport = WebSocketSignalingTransport()
  private val localWsServer = LocalLanWebSocketServer()
  private val lanDiscovery = LanDiscoveryService(appContext)
  private val meshSignaling = DecentralizedMeshSignaling()
  private val voiceRecorder = VoiceNoteRecorder(appContext)
  private val voicePlayer = VoiceNotePlayer(appContext)
  private val notificationAdapter = DeviceNotificationAdapter(appContext)

  private val _uiState = MutableStateFlow(MirsalUiState())
  val uiState: StateFlow<MirsalUiState> = _uiState.asStateFlow()

  private sealed interface QueuedOutgoingPayload {
    val messageId: String
    val conversationId: String

    data class TextMessage(
      override val messageId: String,
      override val conversationId: String,
      val senderId: String,
      val senderName: String,
      val subscriberId: String,
      val text: String,
      val timestampMillis: Long,
      val replyToId: String?,
      val replyToSender: String?,
      val replyToPreview: String?,
      val mentionedPeerIds: List<String> = emptyList(),
    ) : QueuedOutgoingPayload

    data class AttachmentMessage(
      override val messageId: String,
      override val conversationId: String,
      val senderId: String,
      val senderName: String,
      val fileId: String,
      val fileName: String,
      val mimeType: String,
      val sizeBytes: Long,
      val bytes: ByteArray,
      val isVoiceNote: Boolean,
      val durationSeconds: Long,
      val timestampMillis: Long,
      val isViewOnce: Boolean = false,
    ) : QueuedOutgoingPayload
  }

  private var localIdentity: LocalCryptoIdentity? = null
  private val meshTargetPublicKeys = ConcurrentHashMap<String, String>()
  private val peerOfferConversationMap = ConcurrentHashMap<String, String>()
  private val acceptedCallPeers = ConcurrentHashMap<String, String>()
  private val outgoingCallTargets = ConcurrentHashMap<String, Boolean>()
  private val pendingCallRosters = ConcurrentHashMap<String, List<CallRosterMember>>()
  private val pendingOutgoingQueue = CopyOnWriteArrayList<QueuedOutgoingPayload>()
  private val pendingAutoOfferPeers = CopyOnWriteArrayList<String>()
  private val autoPairingInFlight = ConcurrentHashMap<String, Long>()
  private val processedReactionEvents = ConcurrentHashMap<String, Long>()
  private val pendingDraftMentions = ConcurrentHashMap<String, String>()
  private val workspacePersistMutex = Mutex()
  private val isFlushingOutgoing = AtomicBoolean(false)
  private val pendingFlushRequested = AtomicBoolean(false)
  @Volatile
  private var connectivityCallbackRegistered = false
  @Volatile
  private var networkCallback: ConnectivityManager.NetworkCallback? = null
  private var callTimerJob: Job? = null
  private var callTimeoutJob: Job? = null
  private var ringingTimeoutJob: Job? = null
  private var incomingConnectTimeoutJob: Job? = null
  private var mediaActivationJob: Job? = null
  private var voiceRecTimerJob: Job? = null
  private var bannerDismissJob: Job? = null
  private var statusBannerDismissJob: Job? = null
  private var groupCallNoticeJob: Job? = null
  private var localTypingIdleJob: Job? = null
  private var disappearingCleanupJob: Job? = null
  private var lastTypingSentAtMillis: Long = 0L
  private var lastTypingSentConvId: String = ""
  private val remoteTypingExpiryJobs = ConcurrentHashMap<String, Job>()
  private var pendingMeshTargetPeerId: String = ""
  private var pendingMeshTargetPublicKey: String = ""
  private var pendingAutoOfferForWs = false

  @Volatile
  private var isAppInForeground = false

  // ✅ FIX #2: متغير لتمييز من بدأ المكالمة
  @Volatile
  private var isCurrentCallInitiator = false

  @Volatile
  private var pendingLaunchConversationId: String? = null

  @Volatile
  private var pendingInviteDeepLinkUri: String? = null

  companion object {
    private const val CALL_RING_TIMEOUT_MS = 30_000L
    private const val INCOMING_RING_BACKUP_TIMEOUT_MS = 32_000L
    private const val INCOMING_CONNECT_TIMEOUT_MS = 15_000L
    private const val AUTO_PAIR_COOLDOWN_MS = 4_000L
    private const val MAX_FILE_TRANSFER_BYTES = 20L * 1024L * 1024L

    @Volatile
    private var instance: KaibaCellEngine? = null

    fun getInstance(context: Context): KaibaCellEngine {
      return instance ?: synchronized(this) {
        instance ?: KaibaCellEngine(context.applicationContext).also { instance = it }
      }
    }

    fun startIfAutoLoginEnabled(context: Context) {
      getInstance(context).ensureStartedInBackground()
    }
  }

  init {
    pendingLaunchConversationId = null
    engineScope.launch(Dispatchers.IO) {
      try {
        runCatching { subscriberRepo.ensureSeeded() }
          .onFailure { Log.e("KaibaCellEngine", "subscriberRepo.ensureSeeded failed", it) }

        val identity = runCatching { decentralizedRepo.getOrCreateIdentity() }
          .getOrElse { err ->
            Log.e("KaibaCellEngine", "decentralizedRepo.getOrCreateIdentity failed; using session identity", err)
            DecentralizedIdentityCrypto.generateIdentity()
          }
        localIdentity = identity

        val snapshot = runCatching { workspaceRepo.loadWorkspace() }.getOrDefault(WorkspaceSnapshot())
        val savedAutoLogin = runCatching { subscriberRepo.autoLoginEnabledFlow.first() }.getOrDefault(false)
        val savedName = runCatching { subscriberRepo.lastDisplayNameFlow.first() }.getOrDefault("")
        val savedCode = runCatching { subscriberRepo.lastSubscriberCodeFlow.first() }.getOrDefault("")
        val savedCell = runCatching { subscriberRepo.lastCellKeyFlow.first() }.getOrDefault("")
        val savedAlias = runCatching { decentralizedRepo.aliasFlow.first() }.getOrDefault("")
        val savedAvatarUri = runCatching { decentralizedRepo.profileImageUriFlow.first() }.getOrDefault("")
        val savedLanguage = runCatching { decentralizedRepo.appLanguageFlow.first() }.getOrDefault(AppLanguage.ARABIC)
        val savedTheme = runCatching { decentralizedRepo.themeModeFlow.first() }.getOrDefault(AppThemeMode.DARK)
        val savedAppLockEnabled = runCatching { decentralizedRepo.appLockEnabledFlow.first() }.getOrDefault(false)
        val savedHasPin = runCatching { decentralizedRepo.hasAppLockPinFlow.first() }.getOrDefault(false)
        val initialNotifSettings = runCatching {
          decentralizedRepo.notificationSettingsFlow.first().copy(
            hasNotificationPermission = notificationAdapter.hasNotificationPermission(),
            hasOverlayPermission = notificationAdapter.hasOverlayPermission(),
            hasFullScreenIntentPermission = notificationAdapter.hasFullScreenIntentPermission(),
          )
        }.getOrDefault(_uiState.value.notificationSettings)
        runCatching { notificationAdapter.ensureChannelsCreated(savedLanguage) }
        val nowInit = System.currentTimeMillis()
        val (cleanedConvs, cleanedMsgs, expiredFiles) = stripExpiredMessages(
          conversations = snapshot.conversations,
          messagesByConversation = snapshot.messagesByConversation,
          nowMillis = nowInit,
        )

        _uiState.update { state ->
          state.copy(
            displayName = savedName.ifBlank { state.displayName },
            currentSubscriberCode = savedCode.ifBlank { state.currentSubscriberCode },
            cellKey = savedCell.ifBlank { state.cellKey },
            alias = savedAlias.ifBlank { state.alias },
            profileImageUri = savedAvatarUri,
            appLanguage = savedLanguage,
            themeMode = savedTheme,
            conversations = cleanedConvs,
            messagesByConversation = cleanedMsgs,
            pendingRequests = snapshot.pendingRequests,
            activeConversationId = null,
            notificationSettings = initialNotifSettings,
            appLockEnabled = savedAppLockEnabled,
            hasAppLockPin = savedHasPin,
            isPreferencesHydrated = true,
          )
        }
        if (expiredFiles.isNotEmpty() || cleanedMsgs != snapshot.messagesByConversation) {
          deleteAttachmentFilesAsync(expiredFiles)
          persistWorkspaceAsync()
        }
        updateShareableCard(identity, _uiState.value.displayName, _uiState.value.alias)
        hydratePendingOutgoingQueue(cleanedMsgs)

        if (savedAutoLogin && savedName.isNotBlank() && savedCode.isNotBlank()) {
          unlockRoom()
        }
      } finally {
        _uiState.update { state ->
          if (state.isPreferencesHydrated) state else state.copy(isPreferencesHydrated = true)
        }
      }

      launch {
        subscriberRepo.subscribersFlow.collect { list ->
          _uiState.update { it.copy(authorizedSubscribers = list) }
        }
      }
      launch {
        subscriberRepo.lastDisplayNameFlow.collect { name ->
          if (_uiState.value.displayName.isBlank() && name.isNotBlank()) {
            _uiState.update { it.copy(displayName = name) }
            localIdentity?.let { updateShareableCard(it, name, _uiState.value.alias) }
          }
        }
      }
      launch {
        subscriberRepo.lastSubscriberCodeFlow.collect { code ->
          if (_uiState.value.currentSubscriberCode.isBlank() && code.isNotBlank()) {
            _uiState.update { it.copy(currentSubscriberCode = code) }
          }
        }
      }
      launch {
        subscriberRepo.lastCellKeyFlow.collect { cellKey ->
          if (_uiState.value.cellKey.isBlank() && cellKey.isNotBlank()) {
            _uiState.update { it.copy(cellKey = cellKey) }
          }
        }
      }
      launch {
        decentralizedRepo.aliasFlow.collect { alias ->
          _uiState.update { it.copy(alias = alias) }
          localIdentity?.let { updateShareableCard(it, _uiState.value.displayName, alias) }
        }
      }
      launch {
        decentralizedRepo.profileImageUriFlow.collect { uri ->
          _uiState.update { it.copy(profileImageUri = uri) }
        }
      }
      launch {
        decentralizedRepo.presenceFlow.collect { presence ->
          _uiState.update { it.copy(presence = presence) }
        }
      }
      launch {
        decentralizedRepo.strictAuthorizedOnlyFlow.collect { strict ->
          _uiState.update { it.copy(strictAuthorizedOnly = strict) }
        }
      }
      launch {
        decentralizedRepo.contactsFlow.collect { contacts ->
          _uiState.update { it.copy(contacts = contacts) }
        }
      }
      launch {
        decentralizedRepo.blockedPeersFlow.collect { blocked ->
          _uiState.update { it.copy(blockedPeers = blocked) }
        }
      }
      launch {
        decentralizedRepo.appLanguageFlow.collect { lang ->
          _uiState.update { it.copy(appLanguage = lang) }
          notificationAdapter.ensureChannelsCreated(lang)
          updateListenerDiagnostics()
        }
      }
      launch {
        decentralizedRepo.themeModeFlow.collect { mode ->
          _uiState.update { it.copy(themeMode = mode) }
        }
      }
      launch {
        decentralizedRepo.appLockEnabledFlow.collect { enabled ->
          _uiState.update { it.copy(appLockEnabled = enabled) }
        }
      }
      launch {
        decentralizedRepo.hasAppLockPinFlow.collect { hasPin ->
          _uiState.update { it.copy(hasAppLockPin = hasPin) }
        }
      }
      launch {
        decentralizedRepo.relaysFlow.collect { relays ->
          val statusMap = meshSignaling.relayStatusMap.value
          val merged = relays.map { node -> node.copy(isConnected = statusMap[node.url] == true) }
          _uiState.update { state ->
            state.copy(
              signaling = state.signaling.copy(
                relayNodes = merged,
                connectedRelayCount = merged.count { it.isConnected },
              )
            )
          }
          if (_uiState.value.isUnlocked) {
            localIdentity?.let { id ->
              meshSignaling.start(
                identity = id,
                displayName = _uiState.value.displayName,
                relayUrls = relays.filter { it.isEnabled }.map { it.url },
              )
            }
          }
        }
      }
      launch {
        decentralizedRepo.iceSettingsFlow.collect { settings ->
          webRtcEngine.updateIceSettings(settings)
          _uiState.update { state ->
            state.copy(signaling = state.signaling.copy(iceSettings = settings))
          }
        }
      }
      launch {
        decentralizedRepo.notificationSettingsFlow.collect { notifSettings ->
          _uiState.update { state ->
            state.copy(
              notificationSettings = notifSettings.copy(
                hasNotificationPermission = notificationAdapter.hasNotificationPermission(),
                hasOverlayPermission = notificationAdapter.hasOverlayPermission(),
                hasFullScreenIntentPermission = notificationAdapter.hasFullScreenIntentPermission(),
              )
            )
          }
        }
      }
    }

    refreshMediaPermissions()
    refreshNotificationPermission()
    refreshMediaDevices()
    refreshLanIp()
    observeWebRtcEvents()
    observeWsEvents()
    observeMeshEvents()
    observeDiscoveryAndRelayStatus()
    observeRemoteMediaState()
    observeNativeBackgroundBridge()
    registerNetworkConnectivityObserver()
    startDisappearingMessagesCleanupJob()
  }

  private fun isEnglish(): Boolean = _uiState.value.appLanguage == AppLanguage.ENGLISH

  fun ensurePreferencesHydrated() {
    _uiState.update { state ->
      if (state.isPreferencesHydrated) state else state.copy(isPreferencesHydrated = true)
    }
  }

  fun ensureStartedInBackground() {
    val state = _uiState.value
    if (state.isUnlocked) {
      val needsWsReconnect = !wsTransport.currentEndpoint().isNullOrBlank() && !wsTransport.isConnected
      if (!NativeBackgroundBridge.isKeepAliveActive.value ||
        !localWsServer.isRunning ||
        !meshSignaling.hasAnyConnectedRelay() ||
        needsWsReconnect
      ) {
        reconnectSignalingNow(quiet = true)
      }
      if (pendingOutgoingQueue.isNotEmpty()) {
        triggerPendingQueuePairing()
        flushPendingOutgoingMessages()
      }
    }
  }

  private fun observeNativeBackgroundBridge() {
    engineScope.launch {
      NativeBackgroundBridge.isKeepAliveActive.collect { active ->
        _uiState.update { state ->
          state.copy(signaling = state.signaling.copy(isNativeBridgeActive = active))
        }
        updateListenerDiagnostics()
      }
    }
  }

  private fun updateShareableCard(identity: LocalCryptoIdentity, name: String, alias: String) {
    wsTransport.setLocalPeerId(identity.peerId)
    localWsServer.setLocalPeerId(identity.peerId)
    webRtcEngine.setLocalPeerId(identity.peerId)
    val card = DecentralizedIdentityCrypto.encodePeerCard(
      peerId = identity.peerId,
      displayName = name.ifBlank { "مستخدم Kaiba Cell" },
      alias = alias,
      publicKeyBase64 = identity.publicKeyBase64,
    )
    _uiState.update {
      it.copy(
        myPeerId = identity.peerId,
        myPublicKeyBase64 = identity.publicKeyBase64,
        myShareableCard = card,
      )
    }
  }

  private fun directTargetPeerKey(conversationId: String): String? {
    val conv = _uiState.value.conversations.firstOrNull { it.id == conversationId }
    return if (conv?.type == ConversationType.DIRECT) {
      conv.peerId.takeIf { it.isNotBlank() }
    } else null
  }

  private fun persistWorkspaceAsync() {
    engineScope.launch(Dispatchers.IO) {
      workspacePersistMutex.withLock {
        val state = _uiState.value
        workspaceRepo.saveWorkspace(
          WorkspaceSnapshot(
            conversations = state.conversations,
            messagesByConversation = state.messagesByConversation,
            pendingRequests = state.pendingRequests,
          )
        )
      }
    }
  }

  private fun observeDiscoveryAndRelayStatus() {
    engineScope.launch {
      lanDiscovery.discoveredPeers.collect { peers ->
        _uiState.update { state ->
          val lanIds = peers.map { it.peerId.lowercase() }.toSet()
          val updatedConversations = state.conversations.map { conv ->
            if (conv.type != ConversationType.DIRECT || conv.peerId.isBlank()) {
              conv
            } else {
              val isLan = conv.peerId.lowercase() in lanIds
              val isDcOpen = webRtcEngine.isPeerDataChannelOpen(conv.peerId)
              val nextPresence = when {
                isLan || isDcOpen -> PresenceStatus.ONLINE
                conv.presence == PresenceStatus.BUSY -> PresenceStatus.BUSY
                else -> PresenceStatus.OFFLINE
              }
              if (conv.presence != nextPresence) conv.copy(presence = nextPresence) else conv
            }
          }
          state.copy(
            lanDiscoveredPeers = peers,
            conversations = updatedConversations,
          )
        }
        if (_uiState.value.isUnlocked && peers.isNotEmpty()) {
          handleAutoLanPeerDiscovery(peers)
        }
      }
    }
    engineScope.launch {
      meshSignaling.relayStatusMap.collect { statusMap ->
        _uiState.update { state ->
          val updatedRelays = state.signaling.relayNodes.map { node ->
            node.copy(isConnected = statusMap[node.url] == true)
          }
          state.copy(
            signaling = state.signaling.copy(
              relayNodes = updatedRelays,
              connectedRelayCount = updatedRelays.count { it.isConnected },
            )
          )
        }
        updateListenerDiagnostics()
        if (_uiState.value.isUnlocked && statusMap.values.any { it } && pendingOutgoingQueue.isNotEmpty()) {
          flushPendingOutgoingMessages()
          triggerPendingQueuePairing()
        }
      }
    }
  }

  private fun observeRemoteMediaState() {
    engineScope.launch {
      webRtcEngine.hasRemoteVideo.collect { hasVideo ->
        _uiState.update { state ->
          state.copy(callState = state.callState.copy(hasRemoteVideo = hasVideo))
        }
      }
    }
    engineScope.launch {
      webRtcEngine.hasRemoteAudio.collect { hasAudio ->
        _uiState.update { state ->
          state.copy(callState = state.callState.copy(hasRemoteAudio = hasAudio))
        }
      }
    }
    engineScope.launch {
      webRtcEngine.remotePeerMedia.collect { mediaMap ->
        _uiState.update { state ->
          val updatedParticipants = state.callState.participants.map { participant ->
            if (participant.isLocal) {
              participant
            } else {
              val media = mediaMap[participant.peerId]
                ?: mediaMap[participant.peerId.trim().lowercase()]
                ?: if (!state.callState.isGroupCall && mediaMap.size == 1) mediaMap.values.firstOrNull() else null
              if (media != null) {
                participant.copy(
                  isVideoActive = media.hasVideo,
                  isAudioActive = media.hasAudio || participant.isAudioActive,
                  connectionStatus = if (media.isDataChannelOpen) {
                    connectedStatusForPath(state.signaling.networkPathType)
                  } else {
                    participant.connectionStatus
                  },
                )
              } else {
                participant
              }
            }
          }
          state.copy(
            signaling = state.signaling.copy(activePeerSessionCount = mediaMap.size),
            callState = state.callState.copy(participants = updatedParticipants),
          )
        }
      }
    }
  }

  private fun dispatchDescriptionOverSignaling(
    description: SessionDescription,
    targetPeerId: String,
    conversationId: String,
  ) {
    val state = _uiState.value
    if (wsTransport.isConnected || state.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
      wsTransport.sendDescription(
        description = description,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
      )
    }
    if (localWsServer.hasConnectedClients()) {
      localWsServer.sendDescription(
        description = description,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
      )
    }
    if (targetPeerId.isNotBlank() && meshSignaling.hasAnyConnectedRelay()) {
      val targetPub = meshTargetPublicKeys[targetPeerId] ?: pendingMeshTargetPublicKey
      when (description.type) {
        SessionDescription.Type.OFFER -> meshSignaling.sendOffer(
          targetPeerId = targetPeerId,
          targetPublicKey = targetPub,
          sdp = description.description,
          conversationId = conversationId,
        )
        SessionDescription.Type.ANSWER -> meshSignaling.sendAnswer(
          targetPeerId = targetPeerId,
          targetPublicKey = targetPub,
          sdp = description.description,
          conversationId = conversationId,
        )
        else -> Unit
      }
    }
  }

  private fun observeWebRtcEvents() {
    engineScope.launch {
      webRtcEngine.events.collect { event ->
        when (event) {
          is WebRtcEvent.LocalDescriptionReady -> {
            val resolvedTargetPeerId = if (event.peerKey != WebRtcEngine.DEFAULT_PEER_KEY) {
              event.peerKey
            } else {
              pendingMeshTargetPeerId
            }
            val resolvedConvId = peerOfferConversationMap[event.peerKey]
              ?: _uiState.value.callState.activeCallConversationId.ifBlank {
                _uiState.value.activeConversationId.orEmpty()
              }

            if (event.isRenegotiation) {
              val sentViaDc = when (event.description.type) {
                SessionDescription.Type.OFFER ->
                  webRtcEngine.sendRenegotiationOfferOverDataChannel(event.description, event.peerKey)
                SessionDescription.Type.ANSWER ->
                  webRtcEngine.sendRenegotiationAnswerOverDataChannel(event.description, event.peerKey)
                else -> false
              }
              if (!sentViaDc) {
                dispatchDescriptionOverSignaling(event.description, resolvedTargetPeerId, resolvedConvId)
              }
              return@collect
            }

            _uiState.update { state ->
              val feedback = when (event.description.type) {
                SessionDescription.Type.OFFER -> if (isEnglish()) {
                  "Completing automatic P2P pairing..."
                } else if (resolvedTargetPeerId.isNotBlank()) {
                  "جاري إتمام الاقتران التلقائي عبر الشبكة..."
                } else {
                  "تم إرسال إشارة الاقتران التلقائي..."
                }
                SessionDescription.Type.ANSWER -> if (isEnglish()) {
                  "Automatic pairing answer exchanged"
                } else {
                  "تم تبادل إجابة الاقتران التلقائي بنجاح"
                }
                else -> state.signaling.signalingFeedback
              }
              state.copy(
                signaling = state.signaling.copy(signalingFeedback = feedback),
                connectionStatus = if (isConnectedStatus(state.connectionStatus)) {
                  state.connectionStatus
                } else {
                  ConnectionStatus.SIGNALING
                },
              )
            }

            dispatchDescriptionOverSignaling(event.description, resolvedTargetPeerId, resolvedConvId)
          }

          is WebRtcEvent.LocalIceCandidate -> {
            val resolvedTargetPeerId = if (event.peerKey != WebRtcEngine.DEFAULT_PEER_KEY) {
              event.peerKey
            } else {
              pendingMeshTargetPeerId
            }
            if (wsTransport.isConnected || _uiState.value.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
              wsTransport.sendIceCandidate(
                candidate = event.candidate,
                fromPeerId = _uiState.value.myPeerId,
                targetPeerId = resolvedTargetPeerId,
              )
            }
            if (localWsServer.hasConnectedClients()) {
              localWsServer.sendIceCandidate(
                candidate = event.candidate,
                fromPeerId = _uiState.value.myPeerId,
                targetPeerId = resolvedTargetPeerId,
              )
            }
            if (resolvedTargetPeerId.isNotBlank() && meshSignaling.hasAnyConnectedRelay()) {
              val targetPub = meshTargetPublicKeys[resolvedTargetPeerId] ?: pendingMeshTargetPublicKey
              meshSignaling.sendIceCandidate(
                targetPeerId = resolvedTargetPeerId,
                targetPublicKey = targetPub,
                candidate = event.candidate,
              )
            }
          }

          is WebRtcEvent.IceGatheringChanged -> {
            _uiState.update { state ->
              state.copy(signaling = state.signaling.copy(isGatheringIce = event.isGathering))
            }
          }

          is WebRtcEvent.NetworkPathDetected -> {
            _uiState.update { state ->
              val updatedConn = if (isConnectedStatus(state.connectionStatus) || state.isDataChannelOpen) {
                connectedStatusForPath(event.pathType)
              } else state.connectionStatus
              state.copy(
                connectionStatus = updatedConn,
                signaling = state.signaling.copy(networkPathType = event.pathType),
              )
            }
          }

          is WebRtcEvent.IceConnectionStateChanged -> {
            val newStatus = when (event.state) {
              PeerConnection.IceConnectionState.CONNECTED,
              PeerConnection.IceConnectionState.COMPLETED -> connectedStatusForPath(_uiState.value.signaling.networkPathType)
              PeerConnection.IceConnectionState.CHECKING -> ConnectionStatus.CONNECTING
              PeerConnection.IceConnectionState.FAILED -> ConnectionStatus.FAILED
              PeerConnection.IceConnectionState.DISCONNECTED,
              PeerConnection.IceConnectionState.CLOSED -> {
                if (_uiState.value.isUnlocked) ConnectionStatus.DISCONNECTED else ConnectionStatus.LOCKED
              }
              else -> _uiState.value.connectionStatus
            }
            if (event.state == PeerConnection.IceConnectionState.CONNECTED ||
              event.state == PeerConnection.IceConnectionState.COMPLETED
            ) {
              incomingConnectTimeoutJob?.cancel()
              incomingConnectTimeoutJob = null
            }
            _uiState.update { state ->
              val updatedParticipants = state.callState.participants.map { p ->
                if (p.peerId.equals(event.peerKey, ignoreCase = true) ||
                  (!state.callState.isGroupCall && !p.isLocal)
                ) {
                  p.copy(connectionStatus = newStatus)
                } else p
              }
              state.copy(
                connectionStatus = newStatus,
                callState = state.callState.copy(participants = updatedParticipants),
              )
            }
            if (isConnectedStatus(newStatus)) {
              updatePeerPresence(event.peerKey, PresenceStatus.ONLINE)
              webRtcEngine.sendPeerGreeting(
                _uiState.value.displayName,
                _uiState.value.myPeerId,
                _uiState.value.presence,
              )
            } else if (newStatus == ConnectionStatus.DISCONNECTED || newStatus == ConnectionStatus.FAILED) {
              val onLan = _uiState.value.lanDiscoveredPeers.any { it.peerId.equals(event.peerKey, ignoreCase = true) }
              if (!onLan && !webRtcEngine.isPeerDataChannelOpen(event.peerKey)) {
                updatePeerPresence(event.peerKey, PresenceStatus.OFFLINE)
              }
            }
          }

          is WebRtcEvent.DataChannelStateChanged -> {
            val anyOpen = event.isOpen || webRtcEngine.remotePeerMedia.value.values.any { it.isDataChannelOpen }
            _uiState.update { state ->
              val connectedStatus = connectedStatusForPath(state.signaling.networkPathType)
              val updatedParticipants = state.callState.participants.map { p ->
                if ((p.peerId.equals(event.peerKey, ignoreCase = true) || (!state.callState.isGroupCall && !p.isLocal)) && event.isOpen) {
                  p.copy(connectionStatus = connectedStatus)
                } else p
              }
              state.copy(
                isDataChannelOpen = anyOpen,
                connectionStatus = if (anyOpen) connectedStatus else state.connectionStatus,
                callState = state.callState.copy(participants = updatedParticipants),
              )
            }
            if (event.isOpen) {
              updatePeerPresence(event.peerKey, PresenceStatus.ONLINE)
              autoPairingInFlight.remove(event.peerKey)
              webRtcEngine.sendPeerGreeting(
                _uiState.value.displayName,
                _uiState.value.myPeerId,
                _uiState.value.presence,
              )
              val activeCall = _uiState.value.callState
              if (activeCall.lifecycleState == CallLifecycleState.CONNECTED) {
                webRtcEngine.sendCallStateNotice(
                  audioActive = !activeCall.isMicMuted,
                  videoActive = activeCall.isVideoActive && activeCall.isCameraEnabled,
                )
              }
              flushPendingOutgoingMessages()
            } else {
              val onLan = _uiState.value.lanDiscoveredPeers.any { it.peerId.equals(event.peerKey, ignoreCase = true) }
              if (!onLan) {
                updatePeerPresence(event.peerKey, PresenceStatus.OFFLINE)
              }
            }
          }

          is WebRtcEvent.ChatMessageReceived -> {
            val curState = _uiState.value
            val senderBlocked = event.senderId.isNotBlank() &&
              curState.blockedPeers.any { it.peerId.equals(event.senderId, ignoreCase = true) }
            if (senderBlocked) return@collect
            val senderAuthorized = event.senderId.isBlank() || curState.contacts.any {
              it.peerId.equals(event.senderId, ignoreCase = true) && it.isTrusted
            }
            if (curState.strictAuthorizedOnly && !senderAuthorized) return@collect
            if (event.senderId.isNotBlank()) {
              upsertContactImmediateAndPersist(
                peer = DecentralizedPeer(
                  peerId = event.senderId,
                  displayName = event.senderName.ifBlank { if (isEnglish()) "Connected Peer" else "طرف متصل" },
                  isTrusted = true,
                  presence = PresenceStatus.ONLINE,
                ),
                isAutoAdd = true,
              )
            }
            val targetConvId = resolveInboundConversation(
              suggestedConvId = event.conversationId,
              senderId = event.senderId,
              senderName = event.senderName,
            )
            clearRemoteTypingForPeer(targetConvId, event.senderId)
            val msg = ChatMessage(
              id = event.id,
              conversationId = targetConvId,
              senderId = event.senderId,
              senderName = event.senderName,
              subscriberId = event.subscriberId,
              text = event.text,
              timestampMillis = event.timestampMillis,
              isLocal = false,
              deliveryState = MessageDeliveryState.DELIVERED,
              replyToId = event.replyToId,
              replyToSender = event.replyToSender,
              replyToPreview = event.replyToPreview,
              linkUrl = event.linkUrl,
              linkTitle = event.linkTitle,
              mentionedPeerIds = event.mentionedPeerIds,
              expiryTimeMillis = computeExpiryForConversation(targetConvId, System.currentTimeMillis()),
            )
            appendMessageToConversation(targetConvId, msg, previewOverride = event.text)
          }

          is WebRtcEvent.FileMetadataReceived -> {
            val targetConvId = resolveInboundConversation(
              suggestedConvId = event.conversationId,
              senderId = event.senderId,
              senderName = event.senderName,
            )
            clearRemoteTypingForPeer(targetConvId, event.senderId)
            val alreadyHasMessage = _uiState.value.messagesByConversation[targetConvId].orEmpty()
              .any { it.attachment?.id == event.fileId }
            if (!alreadyHasMessage) {
              val preview = when {
                event.isVoiceNote -> if (isEnglish()) "Voice message (${event.durationSeconds}s)" else "رسالة صوتية (${event.durationSeconds} ث)"
                event.isViewOnce -> if (isEnglish()) "Photo (View once)" else "صورة (عرض لمرة واحدة)"
                else -> if (isEnglish()) "Attachment: ${event.fileName}" else "مرفق: ${event.fileName}"
              }
              val msg = ChatMessage(
                id = event.messageId,
                conversationId = targetConvId,
                senderId = event.senderId,
                senderName = event.senderName,
                text = when {
                  event.isVoiceNote -> if (isEnglish()) "Voice message" else "رسالة صوتية"
                  event.isViewOnce -> if (isEnglish()) "View once photo" else "صورة تُعرض لمرة واحدة"
                  else -> event.fileName
                },
                timestampMillis = event.timestampMillis,
                isLocal = false,
                deliveryState = MessageDeliveryState.DELIVERED,
                attachment = AttachmentInfo(
                  id = event.fileId,
                  fileName = event.fileName,
                  mimeType = event.mimeType,
                  sizeBytes = event.sizeBytes,
                  localPathOrUri = "",
                  isVoiceNote = event.isVoiceNote,
                  durationSeconds = event.durationSeconds,
                  isDownloaded = false,
                  isDownloading = false,
                  senderPeerId = event.senderId,
                  isViewOnce = event.isViewOnce,
                  isOpened = false,
                ),
                expiryTimeMillis = computeExpiryForConversation(targetConvId, System.currentTimeMillis()),
              )
              appendMessageToConversation(targetConvId, msg, previewOverride = preview)
            }
          }

          is WebRtcEvent.FileDownloadRequested -> {
            val requestedAttachment = _uiState.value.messagesByConversation.entries.firstNotNullOfOrNull { (convId, list) ->
              list.firstOrNull { it.attachment?.id == event.fileId }?.let { convId to it }
            }
            if (requestedAttachment != null) {
              val (convId, msg) = requestedAttachment
              val att = msg.attachment
              if (att != null && !att.isOpened && att.localPathOrUri.isNotBlank()) {
                engineScope.launch(Dispatchers.IO) {
                  val file = File(att.localPathOrUri)
                  val fileLen = if (file.exists()) file.length() else 0L
                  if (fileLen in 1L..MAX_FILE_TRANSFER_BYTES) {
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@launch
                    webRtcEngine.sendFileOverDataChannel(
                      messageId = msg.id,
                      conversationId = convId,
                      senderId = _uiState.value.myPeerId,
                      senderName = _uiState.value.displayName,
                      fileId = att.id,
                      fileName = att.fileName,
                      mimeType = att.mimeType,
                      bytes = bytes,
                      isVoiceNote = att.isVoiceNote,
                      durationSeconds = att.durationSeconds,
                      timestampMillis = msg.timestampMillis,
                      targetPeerKey = event.requesterPeerKey.takeIf { it.isNotBlank() } ?: directTargetPeerKey(convId),
                      isViewOnce = att.isViewOnce,
                    )
                  }
                }
              }
            }
          }

          is WebRtcEvent.FileAttachmentReceived -> {
            val attachment = workspaceRepo.saveReceivedAttachmentBytes(
              id = event.fileId,
              fileName = event.fileName,
              mimeType = event.mimeType,
              bytes = event.bytes,
              isVoiceNote = event.isVoiceNote,
              durationSeconds = event.durationSeconds,
              isViewOnce = event.isViewOnce,
            ).copy(
              isDownloaded = true,
              isDownloading = false,
              senderPeerId = event.senderId,
              isViewOnce = event.isViewOnce,
              isOpened = false,
            )
            val targetConvId = resolveInboundConversation(
              suggestedConvId = event.conversationId,
              senderId = event.senderId,
              senderName = event.senderName,
            )
            clearRemoteTypingForPeer(targetConvId, event.senderId)
            val existingPlaceholder = _uiState.value.messagesByConversation[targetConvId].orEmpty()
              .firstOrNull { it.attachment?.id == event.fileId }
            if (existingPlaceholder != null) {
              if (existingPlaceholder.attachment?.isOpened == true) {
                attachment.localPathOrUri.takeIf { it.isNotBlank() }?.let { path ->
                  deleteAttachmentFilesAsync(listOf(path))
                }
              } else {
                _uiState.update { state ->
                  val updatedMsgs = state.messagesByConversation[targetConvId].orEmpty().map { m ->
                    if (m.attachment?.id == event.fileId) {
                      m.copy(attachment = attachment)
                    } else m
                  }
                  state.copy(
                    messagesByConversation = state.messagesByConversation + (targetConvId to updatedMsgs)
                  )
                }
                persistWorkspaceAsync()
              }
            } else {
              val preview = when {
                event.isVoiceNote -> if (isEnglish()) "Voice message (${event.durationSeconds}s)" else "رسالة صوتية (${event.durationSeconds} ث)"
                event.isViewOnce -> if (isEnglish()) "Photo (View once)" else "صورة (عرض لمرة واحدة)"
                else -> if (isEnglish()) "Attachment: ${event.fileName}" else "مرفق: ${event.fileName}"
              }
              val msg = ChatMessage(
                id = event.messageId,
                conversationId = targetConvId,
                senderId = event.senderId,
                senderName = event.senderName,
                text = when {
                  event.isVoiceNote -> if (isEnglish()) "Voice message" else "رسالة صوتية"
                  event.isViewOnce -> if (isEnglish()) "View once photo" else "صورة تُعرض لمرة واحدة"
                  else -> event.fileName
                },
                timestampMillis = event.timestampMillis,
                isLocal = false,
                deliveryState = MessageDeliveryState.DELIVERED,
                attachment = attachment,
                expiryTimeMillis = computeExpiryForConversation(targetConvId, System.currentTimeMillis()),
              )
              appendMessageToConversation(targetConvId, msg, previewOverride = preview)
            }
          }

          is WebRtcEvent.MessageAckReceived -> {
            applyMessageAck(
              conversationId = event.conversationId,
              messageId = event.messageId,
              isRead = event.isRead,
            )
          }

          is WebRtcEvent.ReactionReceived -> {
            val convId = event.conversationId.takeIf { id ->
              id.isNotBlank() && _uiState.value.messagesByConversation[id]?.any { it.id == event.messageId } == true
            } ?: _uiState.value.messagesByConversation.entries.firstOrNull { (_, msgs) ->
              msgs.any { it.id == event.messageId }
            }?.key ?: event.conversationId.ifBlank { _uiState.value.activeConversationId.orEmpty() }
            applyIncomingReaction(
              conversationId = convId,
              messageId = event.messageId,
              emoji = event.emoji,
              reactorId = event.reactorId,
              action = event.action,
              eventId = event.eventId,
            )
          }

          is WebRtcEvent.TypingStatusReceived -> {
            val senderKey = event.senderId.ifBlank { event.peerKey }.trim().lowercase()
            if (senderKey.isNotBlank() && !senderKey.equals(_uiState.value.myPeerId, ignoreCase = true)) {
              val targetConvId = resolveExistingConversationId(event.conversationId, senderKey)
              if (targetConvId != null) {
                if (event.isTyping) {
                  val peerName = _uiState.value.contacts
                    .firstOrNull { it.peerId.equals(senderKey, ignoreCase = true) }
                    ?.displayName
                    ?: _uiState.value.conversations.firstOrNull { it.id == targetConvId }?.let { conv ->
                      if (conv.type == ConversationType.DIRECT) conv.title
                      else conv.members.firstOrNull { it.peerId.equals(senderKey, ignoreCase = true) }?.displayName
                    }
                    ?: ""
                  setRemoteTypingForPeer(targetConvId, senderKey, peerName)
                } else {
                  clearRemoteTypingForPeer(targetConvId, senderKey)
                }
              }
            }
          }

          is WebRtcEvent.PinMessageReceived -> {
            val targetConvId = resolveExistingConversationId(
              suggestedConvId = event.conversationId,
              senderKey = event.senderId,
              messageId = event.messageId,
            )
            if (targetConvId != null) {
              var changed = false
              _uiState.update { state ->
                val msgExists = state.messagesByConversation[targetConvId].orEmpty().any { it.id == event.messageId }
                val nextPinId = if (event.isPinned && msgExists) event.messageId else null
                val updatedConvs = state.conversations.map { conv ->
                  if (conv.id == targetConvId) {
                    if (conv.pinnedMessageId != nextPinId) {
                      changed = true
                      conv.copy(pinnedMessageId = nextPinId)
                    } else conv
                  } else conv
                }
                state.copy(conversations = updatedConvs)
              }
              if (changed) {
                persistWorkspaceAsync()
              }
            }
          }

          is WebRtcEvent.MessageEdited -> {
            applyRemoteMessageEdit(
              conversationId = event.conversationId,
              messageId = event.messageId,
              newText = event.newText,
              senderId = event.senderId,
            )
          }

          is WebRtcEvent.MessageDeleted -> {
            applyRemoteMessageDelete(
              conversationId = event.conversationId,
              messageId = event.messageId,
              senderId = event.senderId,
            )
          }

          is WebRtcEvent.DisappearingTimerChanged -> {
            applyRemoteDisappearingTimer(
              conversationId = event.conversationId,
              durationMillis = event.durationMillis,
              senderId = event.senderId,
            )
          }

          is WebRtcEvent.ViewOnceOpenedReceived -> {
            applyViewOnceOpened(
              conversationId = event.conversationId,
              messageId = event.messageId,
              fileId = event.fileId,
              senderId = event.senderId,
              sendAckToPeers = false,
            )
          }

          is WebRtcEvent.MentionReceived -> {
            applyRemoteMentionSignal(
              conversationId = event.conversationId,
              messageId = event.messageId,
              targetPeerId = event.targetPeerId,
            )
          }

          is WebRtcEvent.SwarmJoinReceived -> {
            applyRemoteSwarmJoin(
              conversationId = event.conversationId,
              peerId = event.peerId,
              displayName = event.displayName,
              groupTitle = event.groupTitle,
            )
          }

          is WebRtcEvent.RemotePeerInfo -> {
            val resolvedPeerId = event.peerId.ifBlank { event.peerKey }
            val sanitizedAvatar = event.avatarBase64?.trim()?.takeIf { it.isNotEmpty() }
            ensureDirectConversation(
              peerId = resolvedPeerId.ifBlank { _uiState.value.callState.remotePeerId.ifBlank { "peer_${event.peerName}" } },
              displayName = event.peerName,
              presence = event.presence,
              avatarBase64 = sanitizedAvatar,
            )
            _uiState.update { state ->
              val updatedParticipants = state.callState.participants.map { p ->
                if (p.peerId == event.peerKey || p.peerId == resolvedPeerId) {
                  p.copy(displayName = event.peerName)
                } else p
              }
              state.copy(
                callState = state.callState.copy(
                  remotePeerName = event.peerName,
                  remotePeerId = event.peerId.ifBlank { state.callState.remotePeerId },
                  participants = updatedParticipants,
                ),
              )
            }
          }

          is WebRtcEvent.RemoteCallState -> {
            val currentCall = _uiState.value.callState
            if (currentCall.lifecycleState == CallLifecycleState.CONNECTED) {
              _uiState.update { state ->
                val updatedParticipants = state.callState.participants.map { p ->
                  if (p.peerId == event.peerKey || (!state.callState.isGroupCall && !p.isLocal)) {
                    p.copy(
                      isAudioActive = event.audioActive,
                      isVideoActive = event.videoActive,
                      isSpeaking = event.audioActive,
                    )
                  } else p
                }
                val nextSpeaker = if (event.audioActive && state.callState.activeSpeakerId.isBlank()) {
                  event.peerKey
                } else state.callState.activeSpeakerId
                state.copy(
                  callState = state.callState.copy(
                    participants = updatedParticipants,
                    activeSpeakerId = nextSpeaker,
                  )
                )
              }
              if (!event.audioActive && !event.videoActive && !currentCall.isGroupCall &&
                (currentCall.hasRemoteAudio || currentCall.hasRemoteVideo)
              ) {
                val convId = currentCall.activeCallConversationId.ifBlank {
                  _uiState.value.activeConversationId.orEmpty()
                }
                resetCallStateToIdle()
                if (convId.isNotBlank()) {
                  appendSystemEvent(convId, if (isEnglish()) "Call ended by peer" else "أنهى الطرف الآخر المكالمة")
                }
              }
            }
          }

          is WebRtcEvent.CallInviteReceived -> {
            handleIncomingCallInvite(
              callId = event.callId,
              fromPeerId = event.callerId.ifBlank { event.peerKey },
              callerName = event.callerName,
              fromPublicKey = "",
              conversationId = event.conversationId,
              groupTitle = event.groupTitle,
              isVideoCall = event.isVideoCall,
              targetPeerId = event.targetPeerId,
              rosterParticipants = event.participants,
            )
          }

          is WebRtcEvent.CallRosterReceived -> {
            val myId = _uiState.value.myPeerId
            if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) {
              return@collect
            }
            handleRemoteCallRoster(
              callId = event.callId,
              fromPeerId = event.fromPeerId.ifBlank { event.peerKey },
              fromName = event.peerName,
              conversationId = event.conversationId,
              groupTitle = event.groupTitle,
              isVideoCall = event.isVideoCall,
              roster = event.participants,
            )
          }

          is WebRtcEvent.CallAcceptReceived -> {
            handleRemoteCallAccepted(
              callId = event.callId,
              fromPeerId = event.peerKey,
              fromName = _uiState.value.callState.remotePeerName,
              conversationId = event.conversationId,
              isVideoCall = event.isVideoCall,
            )
          }

          is WebRtcEvent.CallDeclineReceived -> {
            handleRemoteCallDeclined(
              callId = event.callId,
              fromPeerId = event.peerKey,
              fromName = _uiState.value.callState.remotePeerName.ifBlank { if (isEnglish()) "Peer" else "الطرف الآخر" },
              reason = event.reason,
              conversationId = event.conversationId,
            )
          }

          is WebRtcEvent.CallCancelReceived -> {
            handleRemoteCallCancelled(
              callId = event.callId,
              fromPeerId = event.peerKey,
              fromName = _uiState.value.incomingCallPrompt?.callerName ?: if (isEnglish()) "Peer" else "الطرف الآخر",
              reason = event.reason,
              conversationId = event.conversationId,
            )
          }

          is WebRtcEvent.RemotePeerLeftGroupCall -> {
            handleRemotePeerLeftGroupCall(event.peerKey)
          }

          is WebRtcEvent.MediaWarning -> {
            _uiState.update { state ->
              state.copy(mediaAccess = state.mediaAccess.copy(mediaNoticeArabic = event.arabicMessage))
            }
          }

          is WebRtcEvent.Error -> {
            _uiState.update { state ->
              state.copy(signaling = state.signaling.copy(signalingFeedback = event.arabicMessage))
            }
          }
        }
      }
    }
  }

  private fun observeWsEvents() {
    engineScope.launch {
      wsTransport.events.collect { event ->
        handleLanSignalingEvent(event)
      }
    }
    engineScope.launch {
      localWsServer.events.collect { event ->
        handleLanSignalingEvent(event)
      }
    }
  }

  private fun handleLanSignalingEvent(event: SignalingEvent) {
    NativeBackgroundBridge.recordSignalActivity()
    when (event) {
      SignalingEvent.Connected -> {
        _uiState.update { state ->
          state.copy(
            signaling = state.signaling.copy(
              isWsConnected = true,
              isWsReconnecting = false,
              wsStatusText = if (isEnglish()) "Connected to local signaling server" else "متصل تلقائياً بخادم الإشارة المحلي",
              signalingFeedback = if (isEnglish()) "Auto-linked to signaling server" else "تم الربط بخادم الإشارة تلقائياً",
            )
          )
        }
        updateListenerDiagnostics()
        flushPendingOutgoingMessages()
        if (pendingAutoOfferForWs) {
          pendingAutoOfferForWs = false
          val peerKey = _uiState.value.signaling.activeRemotePeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
          webRtcEngine.createOffer(isRenegotiation = false, peerKey = peerKey)
        }
        val queuedPeers = pendingAutoOfferPeers.toList()
        pendingAutoOfferPeers.clear()
        queuedPeers.distinct().forEach { peerKey ->
          if (!webRtcEngine.isPeerDataChannelOpen(peerKey)) {
            webRtcEngine.createOffer(isRenegotiation = false, peerKey = peerKey)
          }
        }
      }
      is SignalingEvent.PeerHelloReceived -> {
        updatePeerPresence(event.peerId, PresenceStatus.ONLINE)
        if (_uiState.value.isUnlocked && pendingOutgoingQueue.isNotEmpty()) {
          flushPendingOutgoingMessages()
        }
      }
      is SignalingEvent.Reconnecting -> {
        _uiState.update { state ->
          state.copy(
            signaling = state.signaling.copy(
              isWsConnected = false,
              isWsReconnecting = true,
              wsStatusText = event.reason,
            )
          )
        }
        updateListenerDiagnostics()
      }
      is SignalingEvent.Disconnected -> {
        _uiState.update { state ->
          state.copy(
            signaling = state.signaling.copy(
              isWsConnected = false,
              isWsReconnecting = wsTransport.isReconnecting,
              wsStatusText = if (wsTransport.isReconnecting) {
                if (isEnglish()) "Reconnecting to signaling..." else "جاري إعادة الاتصال بخادم الإشارة..."
              } else {
                if (isEnglish()) "Signaling disconnected" else "تم قطع الاتصال بخادم الإشارة"
              },
            )
          )
        }
        updateListenerDiagnostics()
      }
      is SignalingEvent.Error -> {
        pendingAutoOfferForWs = false
        _uiState.update { state ->
          state.copy(
            signaling = state.signaling.copy(
              isWsConnected = false,
              isWsReconnecting = wsTransport.isReconnecting,
              wsStatusText = event.message,
              signalingFeedback = event.message,
            )
          )
        }
        updateListenerDiagnostics()
      }
      is SignalingEvent.OfferReceived -> {
        val peerKey = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && peerKey.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        if (event.conversationId.isNotBlank()) {
          peerOfferConversationMap[peerKey] = event.conversationId
        }
        if (event.fromPeerId.isNotBlank()) {
          ensureDirectConversation(
            peerId = event.fromPeerId,
            displayName = event.peerName.ifBlank { if (isEnglish()) "LAN Peer" else "نظير LAN" },
            presence = PresenceStatus.ONLINE,
          )
        }
        if (event.peerName.isNotBlank()) {
          _uiState.update { state ->
            state.copy(callState = state.callState.copy(remotePeerName = event.peerName))
          }
        }
        _uiState.update { it.copy(connectionStatus = ConnectionStatus.CONNECTING) }
        webRtcEngine.handleRemoteOfferAndCreateAnswer(event.sdp, peerKey = peerKey)
      }
      is SignalingEvent.AnswerReceived -> {
        val peerKey = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && peerKey.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        if (event.peerName.isNotBlank()) {
          _uiState.update { state ->
            state.copy(callState = state.callState.copy(remotePeerName = event.peerName))
          }
        }
        _uiState.update { it.copy(connectionStatus = ConnectionStatus.CONNECTING) }
        webRtcEngine.applyRemoteAnswer(event.sdp, peerKey = peerKey)
      }
      is SignalingEvent.IceReceived -> {
        val peerKey = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && peerKey.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        webRtcEngine.addRemoteIceCandidate(event.candidate, peerKey = peerKey)
      }
      is SignalingEvent.ChatMessageReceived -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        handleInboundSignalingChatMessage(
          id = event.id,
          conversationId = event.conversationId,
          groupTitle = event.groupTitle,
          senderId = event.senderId,
          senderName = event.senderName,
          senderPublicKey = "",
          subscriberId = event.subscriberId,
          text = event.text,
          timestampMillis = event.timestampMillis,
          replyToId = event.replyToId,
          replyToSender = event.replyToSender,
          replyToPreview = event.replyToPreview,
        )
      }
      is SignalingEvent.MessageAckReceived -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.fromPeerId.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        applyMessageAck(
          conversationId = event.conversationId,
          messageId = event.messageId,
          isRead = event.isRead,
        )
      }
      is SignalingEvent.ReactionReceived -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.fromPeerId.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        applyIncomingReaction(
          conversationId = event.conversationId,
          messageId = event.messageId,
          emoji = event.emoji,
          reactorId = event.reactorId.ifBlank { event.fromPeerId },
          action = event.action,
          eventId = event.eventId,
        )
      }
      is SignalingEvent.CallInviteReceived -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.fromPeerId.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        handleIncomingCallInvite(
          callId = event.callId,
          fromPeerId = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY },
          callerName = event.peerName,
          fromPublicKey = "",
          conversationId = event.conversationId,
          groupTitle = event.groupTitle,
          isVideoCall = event.isVideoCall,
          targetPeerId = event.targetPeerId,
          rosterParticipants = event.participants,
        )
      }
      is SignalingEvent.CallRosterReceived -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.fromPeerId.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        handleRemoteCallRoster(
          callId = event.callId,
          fromPeerId = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY },
          fromName = event.peerName,
          conversationId = event.conversationId,
          groupTitle = event.groupTitle,
          isVideoCall = event.isVideoCall,
          roster = event.participants,
        )
      }
      is SignalingEvent.CallAcceptReceived -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.fromPeerId.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        handleRemoteCallAccepted(
          callId = event.callId,
          fromPeerId = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY },
          fromName = event.peerName,
          conversationId = event.conversationId,
          isVideoCall = event.isVideoCall,
        )
      }
      is SignalingEvent.CallDeclined -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        handleRemoteCallDeclined(
          callId = event.callId,
          fromPeerId = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY },
          fromName = event.peerName,
          reason = event.reason,
          conversationId = event.conversationId,
        )
      }
      is SignalingEvent.CallCancelled -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        handleRemoteCallCancelled(
          callId = event.callId,
          fromPeerId = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY },
          fromName = event.peerName,
          reason = event.reason,
          conversationId = event.conversationId,
        )
      }
      is SignalingEvent.SwarmJoinReceived -> {
        val myId = _uiState.value.myPeerId
        if (myId.isNotBlank() && event.peerId.equals(myId, ignoreCase = true)) return
        if (myId.isNotBlank() && event.targetPeerId.isNotBlank() && !event.targetPeerId.equals(myId, ignoreCase = true)) return
        applyRemoteSwarmJoin(
          conversationId = event.conversationId,
          peerId = event.peerId,
          displayName = event.displayName,
          groupTitle = event.groupTitle,
        )
      }
    }
  }

  private fun observeMeshEvents() {
    engineScope.launch {
      meshSignaling.events.collect { event ->
        NativeBackgroundBridge.recordSignalActivity()
        when (event) {
          is MeshSignalEvent.OfferReceived -> {
            val state = _uiState.value
            val isBlocked = state.blockedPeers.any { it.peerId.equals(event.fromPeerId, ignoreCase = true) }
            if (isBlocked) {
              meshSignaling.sendCallDeclined(event.fromPeerId, event.fromPublicKey, reason = "blocked")
              return@collect
            }
            val isAuthorizedContact = state.contacts.any {
              it.peerId.equals(event.fromPeerId, ignoreCase = true) && it.isTrusted
            }
            if (state.strictAuthorizedOnly && !isAuthorizedContact) {
              meshSignaling.sendCallDeclined(event.fromPeerId, event.fromPublicKey, reason = "unauthorized")
              setStatusBanner(
                if (isEnglish()) "Blocked request from unauthorized ID: ${DecentralizedIdentityCrypto.shortPeerId(event.fromPeerId)}"
                else "تم حجب طلب اتصال من معرّف غير مصرح به: ${DecentralizedIdentityCrypto.shortPeerId(event.fromPeerId)}"
              )
              return@collect
            }

            if (event.fromPublicKey.isNotBlank()) {
              meshTargetPublicKeys[event.fromPeerId] = event.fromPublicKey
            }
            if (event.conversationId.isNotBlank()) {
              peerOfferConversationMap[event.fromPeerId] = event.conversationId
            }

            if (!isAuthorizedContact) {
              upsertContactImmediateAndPersist(
                peer = DecentralizedPeer(
                  peerId = event.fromPeerId,
                  displayName = event.fromName,
                  publicKeyBase64 = event.fromPublicKey,
                  isTrusted = true,
                  presence = PresenceStatus.ONLINE,
                ),
                isAutoAdd = true,
              )
            }

            ensureDirectConversation(event.fromPeerId, event.fromName, PresenceStatus.ONLINE)
            _uiState.update { it.copy(connectionStatus = ConnectionStatus.CONNECTING) }
            webRtcEngine.handleRemoteOfferAndCreateAnswer(event.sdp, peerKey = event.fromPeerId)
          }

          is MeshSignalEvent.AnswerReceived -> {
            if (event.fromPublicKey.isNotBlank()) {
              pendingMeshTargetPublicKey = event.fromPublicKey
              meshTargetPublicKeys[event.fromPeerId] = event.fromPublicKey
              upsertContactImmediateAndPersist(
                peer = DecentralizedPeer(
                  peerId = event.fromPeerId,
                  displayName = event.fromName,
                  publicKeyBase64 = event.fromPublicKey,
                  presence = PresenceStatus.ONLINE,
                ),
                isAutoAdd = true,
              )
            }
            ensureDirectConversation(event.fromPeerId, event.fromName, PresenceStatus.ONLINE)
            _uiState.update { state ->
              val existingParticipants = state.callState.participants
              val updatedParticipants = if (existingParticipants.any { it.peerId == event.fromPeerId }) {
                existingParticipants.map {
                  if (it.peerId == event.fromPeerId) {
                    it.copy(displayName = event.fromName, connectionStatus = ConnectionStatus.CONNECTING)
                  } else it
                }
              } else {
                existingParticipants + CallParticipant(
                  peerId = event.fromPeerId,
                  displayName = event.fromName,
                  connectionStatus = ConnectionStatus.CONNECTING,
                )
              }
              state.copy(
                connectionStatus = ConnectionStatus.CONNECTING,
                callState = state.callState.copy(
                  remotePeerName = event.fromName,
                  remotePeerId = event.fromPeerId,
                  participants = updatedParticipants,
                ),
                signaling = state.signaling.copy(
                  signalingFeedback = if (isEnglish()) {
                    "«${event.fromName}» paired — establishing P2P..."
                  } else {
                    "قبل «${event.fromName}» الطلب — جاري تثبيت اتصال P2P..."
                  },
                ),
              )
            }
            webRtcEngine.applyRemoteAnswer(event.sdp, peerKey = event.fromPeerId)
          }

          is MeshSignalEvent.IceReceived -> {
            webRtcEngine.addRemoteIceCandidate(
              event.candidate,
              peerKey = event.fromPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY },
            )
          }

          is MeshSignalEvent.CallInviteReceived -> {
            handleIncomingCallInvite(
              callId = event.callId,
              fromPeerId = event.fromPeerId,
              callerName = event.fromName,
              fromPublicKey = event.fromPublicKey,
              conversationId = event.conversationId,
              groupTitle = event.groupTitle,
              isVideoCall = event.isVideoCall,
              wasEncrypted = event.wasEncrypted,
              targetPeerId = event.targetPeerId,
              rosterParticipants = event.participants,
            )
          }

          is MeshSignalEvent.CallRosterReceived -> {
            handleRemoteCallRoster(
              callId = event.callId,
              fromPeerId = event.fromPeerId,
              fromName = event.fromName,
              conversationId = event.conversationId,
              groupTitle = event.groupTitle,
              isVideoCall = event.isVideoCall,
              roster = event.participants,
            )
          }

          is MeshSignalEvent.CallAcceptReceived -> {
            if (event.fromPublicKey.isNotBlank()) {
              meshTargetPublicKeys[event.fromPeerId] = event.fromPublicKey
            }
            handleRemoteCallAccepted(
              callId = event.callId,
              fromPeerId = event.fromPeerId,
              fromName = event.fromName,
              conversationId = event.conversationId,
              isVideoCall = event.isVideoCall,
            )
          }

          is MeshSignalEvent.CallDeclined -> {
            handleRemoteCallDeclined(
              callId = event.callId,
              fromPeerId = event.fromPeerId,
              fromName = event.fromName,
              reason = event.reason,
              conversationId = event.conversationId,
            )
          }

          is MeshSignalEvent.CallCancelled -> {
            handleRemoteCallCancelled(
              callId = event.callId,
              fromPeerId = event.fromPeerId,
              fromName = event.fromName,
              reason = event.reason,
              conversationId = event.conversationId,
            )
          }

          is MeshSignalEvent.ChatMessageReceived -> {
            updatePeerPresence(event.fromPeerId, PresenceStatus.ONLINE)
            handleInboundSignalingChatMessage(
              id = event.id,
              conversationId = event.conversationId,
              groupTitle = event.groupTitle,
              senderId = event.fromPeerId,
              senderName = event.fromName,
              senderPublicKey = event.fromPublicKey,
              subscriberId = event.subscriberId,
              text = event.text,
              timestampMillis = event.timestampMillis,
              replyToId = event.replyToId,
              replyToSender = event.replyToSender,
              replyToPreview = event.replyToPreview,
            )
            if (_uiState.value.isUnlocked && pendingOutgoingQueue.isNotEmpty()) {
              flushPendingOutgoingMessages()
            }
          }

          is MeshSignalEvent.MessageAckReceived -> {
            updatePeerPresence(event.fromPeerId, PresenceStatus.ONLINE)
            applyMessageAck(
              conversationId = event.conversationId,
              messageId = event.messageId,
              isRead = event.isRead,
            )
            if (_uiState.value.isUnlocked && pendingOutgoingQueue.isNotEmpty()) {
              flushPendingOutgoingMessages()
            }
          }

          is MeshSignalEvent.ReactionReceived -> {
            updatePeerPresence(event.fromPeerId, PresenceStatus.ONLINE)
            applyIncomingReaction(
              conversationId = event.conversationId,
              messageId = event.messageId,
              emoji = event.emoji,
              reactorId = event.reactorId.ifBlank { event.fromPeerId },
              action = event.action,
              eventId = event.eventId,
            )
          }

          is MeshSignalEvent.RelayStateChanged -> {
            updateListenerDiagnostics()
            if (event.connectedCount > 0 && _uiState.value.isUnlocked && pendingOutgoingQueue.isNotEmpty()) {
              flushPendingOutgoingMessages()
              triggerPendingQueuePairing()
            }
          }

          is MeshSignalEvent.RelayNotice -> setSignalingFeedback(event.message)

          is MeshSignalEvent.SwarmJoinReceived -> {
            updatePeerPresence(event.fromPeerId, PresenceStatus.ONLINE)
            if (event.fromPublicKey.isNotBlank()) {
              meshTargetPublicKeys[event.fromPeerId] = event.fromPublicKey
            }
            applyRemoteSwarmJoin(
              conversationId = event.conversationId,
              peerId = event.fromPeerId,
              displayName = event.fromName,
              groupTitle = event.groupTitle,
            )
          }
        }
      }
    }
  }

  private fun isConnectedStatus(status: ConnectionStatus): Boolean =
    status == ConnectionStatus.CONNECTED_LAN || status == ConnectionStatus.CONNECTED_WAN

  private fun connectedStatusForPath(pathType: NetworkPathType): ConnectionStatus =
    when (pathType) {
      NetworkPathType.WAN_DIRECT, NetworkPathType.TURN_RELAY -> ConnectionStatus.CONNECTED_WAN
      else -> ConnectionStatus.CONNECTED_LAN
    }

  fun setAppLanguage(language: AppLanguage) {
    _uiState.update { it.copy(appLanguage = language) }
    notificationAdapter.ensureChannelsCreated(language)
    updateListenerDiagnostics()
    engineScope.launch { decentralizedRepo.saveAppLanguage(language) }
  }

  fun setThemeMode(mode: AppThemeMode) {
    _uiState.update { it.copy(themeMode = mode) }
    engineScope.launch { decentralizedRepo.saveThemeMode(mode) }
  }

  fun updateGateInputs(
    displayName: String? = null,
    alias: String? = null,
    subscriberCode: String? = null,
    cellKey: String? = null,
  ) {
    _uiState.update { state ->
      state.copy(
        displayName = displayName ?: state.displayName,
        alias = alias ?: state.alias,
        currentSubscriberCode = subscriberCode ?: state.currentSubscriberCode,
        cellKey = cellKey ?: state.cellKey,
        gateError = null,
      )
    }
  }

  fun unlockRoom() {
    Log.d("Login", "Attempting to unlock...")
    if (_uiState.value.isUnlocking) {
      Log.d("Login", "Unlock already in progress; ignoring duplicate tap")
      return
    }

    val name = _uiState.value.displayName.trim()
    val alias = _uiState.value.alias.trim()
    val code = _uiState.value.currentSubscriberCode.trim()
    val cellKey = _uiState.value.cellKey.trim()
    if (name.isEmpty()) {
      _uiState.update {
        it.copy(
          isUnlocking = false,
          gateError = if (isEnglish()) "Please enter a display name" else "يرجى إدخال الاسم المعروض",
        )
      }
      return
    }
    if (code.isEmpty()) {
      _uiState.update {
        it.copy(
          isUnlocking = false,
          gateError = if (isEnglish()) "Please enter an access passcode"
          else "يرجى إدخال رمز دخول للجلسة (يُقبل أي رمز جديد تلقائياً)",
        )
      }
      return
    }

    _uiState.update { it.copy(isUnlocking = true, gateError = null) }

    engineScope.launch {
      try {
        val matched = try {
          subscriberRepo.registerOrUnlockPasscode(
            codeInput = code,
            displayName = name,
            cellKeyInput = cellKey,
          )
        } catch (e: Exception) {
          Log.e("Login", "Error: ${e.message}", e)
          val errMsg = if (isEnglish()) {
            "Encryption error while saving access passcode. Please try again."
          } else {
            "توجد مشكلة في التشفير أثناء تسجيل الدخول. يرجى المحاولة مرة أخرى."
          }
          _uiState.update { it.copy(isUnlocking = false, gateError = errMsg) }
          withContext(Dispatchers.Main) {
            runCatching { Toast.makeText(appContext, errMsg, Toast.LENGTH_LONG).show() }
          }
          return@launch
        }

        if (matched == null) {
          _uiState.update {
            it.copy(
              isUnlocking = false,
              gateError = if (isEnglish()) "Could not register passcode." else "تعذر تسجيل رمز الدخول. تأكد من كتابة الرمز.",
            )
          }
          return@launch
        }

        runCatching {
          decentralizedRepo.saveProfileMeta(alias = alias)
        }.onFailure { err ->
          Log.e("Login", "Error: ${err.message}", err)
        }

        refreshLanIp()
        val identity = try {
          localIdentity ?: decentralizedRepo.getOrCreateIdentity().also { localIdentity = it }
        } catch (e: Exception) {
          Log.e("Login", "Error: ${e.message}", e)
          val errMsg = if (isEnglish()) {
            "Encryption error while initializing identity. Using recovery key."
          } else {
            "حدثت مشكلة في التشفير، تم استخدام هوية احتياطية للدخول."
          }
          withContext(Dispatchers.Main) {
            runCatching { Toast.makeText(appContext, errMsg, Toast.LENGTH_LONG).show() }
          }
          DecentralizedIdentityCrypto.generateIdentity().also { localIdentity = it }
        }

        updateShareableCard(identity, name, alias)

        val enabledRelayUrls = _uiState.value.signaling.relayNodes
          .filter { it.isEnabled }
          .map { it.url }
        runCatching { meshSignaling.start(identity, name, enabledRelayUrls) }
        runCatching {
          lanDiscovery.start(
            myPeerId = identity.peerId,
            displayName = name,
            publicKeyBase64 = identity.publicKeyBase64,
            wsPort = _uiState.value.signaling.localServerPort,
          )
        }
        runCatching { startLocalLanServerInternal(quiet = true) }
        runCatching { NativeBackgroundBridge.startKeepAlive(appContext, name) }

        var updatedConvs = _uiState.value.conversations
        var updatedMsgs = _uiState.value.messagesByConversation

        if (updatedConvs.isEmpty()) {
          val welcomeGroupId = "swarm_general"
          val welcomeThread = ConversationThread(
            id = welcomeGroupId,
            type = ConversationType.SWARM_GROUP,
            title = if (isEnglish()) "Local Swarm Group" else "مجموعة الشبكة المحلية (Swarm)",
            members = listOf(
              SwarmMember(
                peerId = identity.peerId,
                displayName = name,
                isAdmin = true,
                presence = PresenceStatus.ONLINE,
              )
            ),
            lastMessagePreview = if (isEnglish()) "Decentralized Swarm initialized" else "تم تهيئة سجل Swarm اللامركزي",
            lastTimestampMillis = System.currentTimeMillis(),
          )
          val eventMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            conversationId = welcomeGroupId,
            senderId = identity.peerId,
            senderName = if (isEnglish()) "Swarm Log" else "سجل Swarm",
            text = if (isEnglish()) {
              "$name created this decentralized group. Add members by Peer ID or start calling directly."
            } else {
              "أنشأ $name هذه المجموعة اللامركزية. يمكنك إضافة أعضاء بالمعرّف أو إنشاء مجموعات جديدة والاتصال مباشرة."
            },
            timestampMillis = System.currentTimeMillis(),
            isLocal = false,
            isSystem = true,
          )
          updatedConvs = listOf(welcomeThread)
          updatedMsgs = mapOf(welcomeGroupId to listOf(eventMsg))
        }

        if (cellKey.isNotEmpty()) {
          val slug = cellKey.lowercase().replace(Regex("[^a-z0-9_\\u0600-\\u06FF]"), "_").ifBlank { "cell" }
          val cellConvId = "cell_$slug"
          val existingCell = updatedConvs.firstOrNull { it.id == cellConvId }
          if (existingCell == null) {
            val cellThread = ConversationThread(
              id = cellConvId,
              type = ConversationType.SWARM_GROUP,
              title = if (isEnglish()) "Cell: $cellKey" else "خلية: $cellKey",
              cellKey = cellKey,
              members = listOf(
                SwarmMember(
                  peerId = identity.peerId,
                  displayName = name,
                  isAdmin = true,
                  presence = PresenceStatus.ONLINE,
                )
              ),
              lastMessagePreview = if (isEnglish()) "Linked to Cell key: $cellKey" else "تم ربط الجلسة بمفتاح الخلية: $cellKey",
              lastTimestampMillis = System.currentTimeMillis(),
            )
            val cellEvent = ChatMessage(
              id = UUID.randomUUID().toString(),
              conversationId = cellConvId,
              senderId = identity.peerId,
              senderName = if (isEnglish()) "Cell Log" else "سجل الخلية",
              text = if (isEnglish()) {
                "«$name» joined Cell «$cellKey»."
              } else {
                "انضم «$name» برمز (${matched.code}) إلى الخلية المرتبطة بالمفتاح «$cellKey»."
              },
              timestampMillis = System.currentTimeMillis(),
              isLocal = false,
              isSystem = true,
            )
            updatedConvs = listOf(cellThread) + updatedConvs
            updatedMsgs = updatedMsgs + (cellConvId to listOf(cellEvent))
          } else {
            updatedConvs = updatedConvs.map { conv ->
              if (conv.id == cellConvId) {
                val hasMe = conv.members.any { it.peerId == identity.peerId }
                val nextMembers = if (hasMe) conv.members else {
                  conv.members + SwarmMember(identity.peerId, name, isAdmin = false, presence = PresenceStatus.ONLINE)
                }
                conv.copy(cellKey = cellKey, members = nextMembers)
              } else conv
            }
          }
        }

        val targetActiveConvId = pendingLaunchConversationId?.takeIf { cid ->
          updatedConvs.any { it.id == cid }
        }
        pendingLaunchConversationId = null

        _uiState.update { state ->
          state.copy(
            isUnlocked = true,
            isUnlocking = false,
            currentSubscriberCode = matched.code,
            cellKey = cellKey,
            displayName = name,
            alias = alias,
            conversations = updatedConvs,
            messagesByConversation = updatedMsgs,
            activeConversationId = targetActiveConvId,
            gateError = null,
            connectionStatus = ConnectionStatus.DISCONNECTED,
          )
        }
        if (!targetActiveConvId.isNullOrBlank()) {
          markConversationIncomingMessagesAsRead(targetActiveConvId)
        }
        pendingInviteDeepLinkUri?.let { pendingUri ->
          pendingInviteDeepLinkUri = null
          handleInviteDeepLink(pendingUri)
        }
        updateListenerDiagnostics()
        startDisappearingMessagesCleanupJob()
        hydratePendingOutgoingQueue(updatedMsgs)
        if (pendingOutgoingQueue.isNotEmpty()) {
          triggerPendingQueuePairing()
          flushPendingOutgoingMessages()
        }
        persistWorkspaceAsync()
      } catch (e: Exception) {
        Log.e("Login", "Error: ${e.message}", e)
        val errMsg = if (isEnglish()) {
          "Encryption or login error: ${e.message ?: "Unknown error"}"
        } else {
          "توجد مشكلة في التشفير أو تسجيل الدخول: ${e.message ?: "خطأ غير متوقع"}"
        }
        _uiState.update { it.copy(isUnlocking = false, gateError = errMsg) }
        withContext(Dispatchers.Main) {
          runCatching { Toast.makeText(appContext, errMsg, Toast.LENGTH_LONG).show() }
        }
      } finally {
        _uiState.update { state ->
          if (state.isUnlocking) state.copy(isUnlocking = false) else state
        }
      }
    }
  }

  fun lockRoom() {
    endCall()
    notificationAdapter.stopAllAlerts()
    NativeBackgroundBridge.stopKeepAlive(appContext)
    unregisterNetworkConnectivityObserver()
    callTimerJob?.cancel()
    callTimerJob = null
    callTimeoutJob?.cancel()
    callTimeoutJob = null
    ringingTimeoutJob?.cancel()
    ringingTimeoutJob = null
    incomingConnectTimeoutJob?.cancel()
    incomingConnectTimeoutJob = null
    mediaActivationJob?.cancel()
    mediaActivationJob = null
    voiceRecTimerJob?.cancel()
    voiceRecTimerJob = null
    groupCallNoticeJob?.cancel()
    groupCallNoticeJob = null
    bannerDismissJob?.cancel()
    bannerDismissJob = null
    statusBannerDismissJob?.cancel()
    statusBannerDismissJob = null
    localTypingIdleJob?.cancel()
    localTypingIdleJob = null
    disappearingCleanupJob?.cancel()
    disappearingCleanupJob = null
    lastTypingSentAtMillis = 0L
    lastTypingSentConvId = ""
    remoteTypingExpiryJobs.values.forEach { it.cancel() }
    remoteTypingExpiryJobs.clear()
    voiceRecorder.stopAndDiscard()
    voicePlayer.stop()
    wsTransport.disconnect()
    localWsServer.stop()
    lanDiscovery.stop()
    meshSignaling.stopAll()
    webRtcEngine.resetConnection(restartAudioWatchdog = false)
    pendingOutgoingQueue.clear()
    pendingAutoOfferPeers.clear()
    autoPairingInFlight.clear()
    pendingMeshTargetPeerId = ""
    pendingMeshTargetPublicKey = ""
    pendingLaunchConversationId = null
    engineScope.launch {
      subscriberRepo.setAutoLoginEnabled(false)
    }
    _uiState.update { state ->
      state.copy(
        isUnlocked = false,
        activeConversationId = null,
        connectionStatus = ConnectionStatus.LOCKED,
        isDataChannelOpen = false,
        showSettingsModal = false,
        showDetailsDrawer = false,
        showConnectionSheet = false,
        showQrModal = false,
        showAddContactModal = false,
        showCreateSwarmModal = false,
        incomingCallPrompt = null,
        activeMessageBanner = null,
        unreadAnchorMessageId = null,
        typingPeersByConversation = emptyMap(),
        signaling = state.signaling.copy(
          isLocalServerRunning = false,
          isWsConnected = false,
          isWsReconnecting = false,
          activePeerSessionCount = 0,
        ),
      )
    }
    updateListenerDiagnostics()
  }

  fun cyclePresence() {
    val next = when (_uiState.value.presence) {
      PresenceStatus.ONLINE -> PresenceStatus.BUSY
      PresenceStatus.BUSY -> PresenceStatus.OFFLINE
      PresenceStatus.OFFLINE -> PresenceStatus.ONLINE
    }
    _uiState.update { it.copy(presence = next) }
    engineScope.launch { decentralizedRepo.saveProfileMeta(presence = next) }
    webRtcEngine.sendPeerGreeting(_uiState.value.displayName, _uiState.value.myPeerId, next)
  }

  fun updateProfileDetails(displayName: String, alias: String) {
    val cleanName = displayName.trim().ifBlank { _uiState.value.displayName }
    val cleanAlias = alias.trim()
    _uiState.update { it.copy(displayName = cleanName, alias = cleanAlias) }
    localIdentity?.let { updateShareableCard(it, cleanName, cleanAlias) }
    meshSignaling.updateDisplayName(cleanName)
    engineScope.launch {
      decentralizedRepo.saveProfileMeta(alias = cleanAlias)
      subscriberRepo.verifyAndSaveSession(_uiState.value.currentSubscriberCode, cleanName)
    }
  }

  fun updateProfilePicture(uri: Uri) {
    engineScope.launch(Dispatchers.IO) {
      val storedUri = runCatching {
        val dir = File(appContext.filesDir, "profile_avatars").apply { mkdirs() }
        val destFile = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        appContext.contentResolver.openInputStream(uri)?.use { input ->
          destFile.outputStream().use { output ->
            input.copyTo(output)
          }
        }
        if (destFile.exists() && destFile.length() > 0L) {
          dir.listFiles()?.forEach { existing ->
            if (existing.name != destFile.name) {
              runCatching { existing.delete() }
            }
          }
          Uri.fromFile(destFile).toString()
        } else {
          uri.toString()
        }
      }.getOrElse { uri.toString() }

      _uiState.update { it.copy(profileImageUri = storedUri) }
      decentralizedRepo.saveProfileMeta(profileImageUri = storedUri)
      if (_uiState.value.isUnlocked) {
        webRtcEngine.sendPeerGreeting(
          _uiState.value.displayName,
          _uiState.value.myPeerId,
          _uiState.value.presence,
        )
      }
      withContext(Dispatchers.Main) {
        Toast.makeText(
          appContext,
          if (isEnglish()) "Profile photo updated" else "تم تحديث الصورة الشخصية",
          Toast.LENGTH_SHORT,
        ).show()
      }
    }
  }

  fun saveConversationPeerAsContact(conversationId: String) {
    val state = _uiState.value
    val conv = state.conversations.firstOrNull { it.id == conversationId } ?: return
    if (conv.type != ConversationType.DIRECT || conv.peerId.isBlank()) return
    val normalizedId = conv.peerId.trim().lowercase()
    val lanMatch = state.lanDiscoveredPeers.firstOrNull { it.peerId.equals(normalizedId, ignoreCase = true) }
    val pubKey = meshTargetPublicKeys[normalizedId]
      ?: meshTargetPublicKeys[conv.peerId]
      ?: lanMatch?.publicKeyBase64.orEmpty()
    val peer = DecentralizedPeer(
      peerId = normalizedId,
      displayName = conv.title.ifBlank { "Kaiba Peer" },
      alias = conv.alias,
      publicKeyBase64 = pubKey,
      isTrusted = true,
      presence = conv.presence,
      lastKnownLanIp = lanMatch?.lastKnownLanIp,
      lanWsPort = lanMatch?.lanWsPort ?: 8765,
    )
    upsertContactImmediateAndPersist(
      peer = peer,
      unblockIfBlocked = true,
      showSavedToast = true,
      isAutoAdd = false,
    )
  }

  private fun isGenericPeerDisplayName(name: String): Boolean {
    val clean = name.trim()
    return clean.isBlank() ||
      clean.equals("Kaiba Peer", ignoreCase = true) ||
      clean.equals("Connected Peer", ignoreCase = true) ||
      clean.equals("Kaiba Cell", ignoreCase = true) ||
      clean.equals("LAN Peer", ignoreCase = true) ||
      clean == "طرف متصل" ||
      clean == "نظير Kaiba Cell" ||
      clean == "نظير LAN"
  }

  private fun upsertContactImmediateAndPersist(
    peer: DecentralizedPeer,
    unblockIfBlocked: Boolean = false,
    showSavedToast: Boolean = false,
    isAutoAdd: Boolean = false,
  ) {
    val normalizedId = peer.peerId.trim().lowercase()
    val myId = _uiState.value.myPeerId.trim().lowercase()
    if (
      normalizedId.isBlank() ||
      normalizedId == myId ||
      normalizedId == WebRtcEngine.DEFAULT_PEER_KEY ||
      normalizedId.startsWith("peer_")
    ) {
      return
    }
    val lanMatch = _uiState.value.lanDiscoveredPeers.firstOrNull {
      it.peerId.equals(normalizedId, ignoreCase = true)
    }
    val pubKey = peer.publicKeyBase64.ifBlank {
      meshTargetPublicKeys[normalizedId]
        ?: meshTargetPublicKeys[peer.peerId]
        ?: lanMatch?.publicKeyBase64.orEmpty()
    }
    if (pubKey.isNotBlank()) {
      meshTargetPublicKeys[normalizedId] = pubKey
    }
    var mergedToPersist: DecentralizedPeer? = null
    _uiState.update { state ->
      val existing = state.contacts.toMutableList()
      val idx = existing.indexOfFirst { it.peerId.equals(normalizedId, ignoreCase = true) }
      val merged = if (idx >= 0) {
        val old = existing[idx]
        val chosenName = when {
          !isAutoAdd && peer.displayName.isNotBlank() -> peer.displayName.trim()
          isGenericPeerDisplayName(old.displayName) && peer.displayName.isNotBlank() -> peer.displayName.trim()
          else -> old.displayName.ifBlank { peer.displayName.trim().ifBlank { "Kaiba Peer" } }
        }
        old.copy(
          displayName = chosenName,
          alias = peer.alias.ifBlank { old.alias },
          publicKeyBase64 = pubKey.ifBlank { old.publicKeyBase64 },
          isTrusted = true,
          presence = if (peer.presence != PresenceStatus.OFFLINE) peer.presence else old.presence,
          lastKnownLanIp = peer.lastKnownLanIp ?: old.lastKnownLanIp,
          lanWsPort = lanMatch?.lanWsPort ?: peer.lanWsPort,
          avatarBase64 = peer.avatarBase64?.takeIf { it.isNotBlank() } ?: old.avatarBase64,
        )
      } else {
        peer.copy(
          peerId = normalizedId,
          displayName = peer.displayName.trim().ifBlank { if (isEnglish()) "Kaiba Peer" else "نظير Kaiba Cell" },
          publicKeyBase64 = pubKey,
          isTrusted = true,
          lastKnownLanIp = peer.lastKnownLanIp ?: lanMatch?.lastKnownLanIp,
          lanWsPort = lanMatch?.lanWsPort ?: peer.lanWsPort,
        )
      }
      mergedToPersist = merged
      if (idx >= 0) existing[idx] = merged else existing.add(0, merged)
      val nextBlocked = if (unblockIfBlocked) {
        state.blockedPeers.filterNot { it.peerId.equals(normalizedId, ignoreCase = true) }
      } else {
        state.blockedPeers
      }
      state.copy(
        contacts = existing,
        blockedPeers = nextBlocked,
      )
    }
    val finalPeer = mergedToPersist ?: return
    engineScope.launch {
      decentralizedRepo.upsertContact(finalPeer)
      if (unblockIfBlocked) {
        decentralizedRepo.unblockPeer(normalizedId)
      }
      if (showSavedToast) {
        withContext(Dispatchers.Main) {
          Toast.makeText(
            appContext,
            if (isEnglish()) "Saved to contacts" else "تم حفظ جهة الاتصال",
            Toast.LENGTH_SHORT,
          ).show()
        }
      }
    }
  }

  fun setStrictAuthorizedOnly(enabled: Boolean) {
    _uiState.update { it.copy(strictAuthorizedOnly = enabled) }
    engineScope.launch { decentralizedRepo.setStrictAuthorizedOnly(enabled) }
  }

  fun regenerateDecentralizedIdentity() {
    engineScope.launch {
      val identity = decentralizedRepo.regenerateIdentity()
      localIdentity = identity
      updateShareableCard(identity, _uiState.value.displayName, _uiState.value.alias)
      if (_uiState.value.isUnlocked) {
        val enabledRelayUrls = _uiState.value.signaling.relayNodes
          .filter { it.isEnabled }
          .map { it.url }
        meshSignaling.start(identity, _uiState.value.displayName, enabledRelayUrls)
        lanDiscovery.start(
          myPeerId = identity.peerId,
          displayName = _uiState.value.displayName,
          publicKeyBase64 = identity.publicKeyBase64,
          wsPort = _uiState.value.signaling.localServerPort,
        )
      }
      setStatusBanner(
        if (isEnglish()) "Generated new Peer ID: ${DecentralizedIdentityCrypto.shortPeerId(identity.peerId)}"
        else "تم توليد معرّف جديد: ${DecentralizedIdentityCrypto.shortPeerId(identity.peerId)}"
      )
    }
  }

  fun updateSearchQuery(query: String) {
    _uiState.update { it.copy(searchQuery = query) }
  }

  fun setAppForeground(inForeground: Boolean) {
    isAppInForeground = inForeground
    val state = _uiState.value
    if (inForeground) {
      purgeExpiredMessagesNow()
      refreshNotificationPermission()
      val activeId = state.activeConversationId
      if (state.isUnlocked && !activeId.isNullOrBlank() && !state.callState.isInCall) {
        markConversationIncomingMessagesAsRead(activeId)
      }
    } else if (state.isUnlocked) {
      NativeBackgroundBridge.startKeepAlive(appContext, state.displayName)
      ensureStartedInBackground()
    }
  }

  fun handleNotificationIntent(conversationId: String?, isIncomingCallWake: Boolean) {
    if (isIncomingCallWake) {
      _uiState.update {
        it.copy(
          showSettingsModal = false,
          showAddContactModal = false,
          showQrModal = false,
          showCreateSwarmModal = false,
          showSubscribersModal = false,
          showConnectionSheet = false,
          showDetailsDrawer = false,
        )
      }
      return
    }
    if (!conversationId.isNullOrBlank()) {
      if (_uiState.value.isUnlocked) {
        selectConversation(conversationId)
      } else {
        pendingLaunchConversationId = conversationId
      }
    }
  }

  fun handleInviteDeepLink(rawUri: String) {
    val cleanUri = rawUri.trim()
    if (cleanUri.isEmpty()) return
    if (!_uiState.value.isUnlocked) {
      pendingInviteDeepLinkUri = cleanUri
      return
    }
    if (DecentralizedIdentityCrypto.isSwarmJoinUri(cleanUri)) {
      joinSwarmFromInviteLink(cleanUri)
      return
    }
    addPeerOrStartDirectChat(cleanUri) { error ->
      if (error == null) {
        _uiState.update { it.copy(showAddContactModal = false) }
        setStatusBanner(
          if (isEnglish()) "Contact added via invite link!" else "تمت إضافة جهة الاتصال عبر رابط الدعوة بنجاح"
        )
      } else {
        setStatusBanner(error)
      }
    }
  }

  fun buildSwarmInviteLink(conversation: ConversationThread): String {
    val state = _uiState.value
    return DecentralizedIdentityCrypto.buildSwarmInviteLink(
      groupId = conversation.id,
      title = conversation.title,
      cellKey = conversation.cellKey,
      adminPeerId = state.myPeerId,
      adminName = state.displayName,
    )
  }

  fun joinSwarmFromInviteLink(rawUri: String, onResult: ((String?) -> Unit)? = null) {
    val decoded = DecentralizedIdentityCrypto.decodeSwarmInviteLink(rawUri)
    decoded.onFailure { err ->
      val msg = err.message ?: if (isEnglish()) "Invalid group invite link" else "رابط الدعوة للمجموعة غير صالح"
      setStatusBanner(msg)
      onResult?.invoke(msg)
      return
    }
    val invite = decoded.getOrThrow()
    val stateSnapshot = _uiState.value
    val myId = stateSnapshot.myPeerId
    val myName = stateSnapshot.displayName.ifBlank { if (isEnglish()) "Me" else "أنا" }

    val existing = stateSnapshot.conversations.firstOrNull {
      it.type == ConversationType.SWARM_GROUP && it.id.equals(invite.groupId, ignoreCase = true)
    }

    if (existing != null) {
      val alreadyMember = existing.members.any { it.peerId.equals(myId, ignoreCase = true) }
      val nextMembers = if (alreadyMember || myId.isBlank()) {
        existing.members
      } else {
        existing.members + SwarmMember(
          peerId = myId,
          displayName = myName,
          isAdmin = false,
          presence = stateSnapshot.presence,
        )
      }
      _uiState.update { state ->
        state.copy(
          conversations = state.conversations.map { conv ->
            if (conv.id == existing.id) conv.copy(members = nextMembers) else conv
          },
          activeConversationId = existing.id,
          showAddContactModal = false,
          showCreateSwarmModal = false,
          showDetailsDrawer = false,
        )
      }
      if (!alreadyMember) {
        appendSystemEvent(
          existing.id,
          if (isEnglish()) "$myName joined via invite link" else "انضم $myName إلى المجموعة عبر رابط الدعوة",
        )
      }
      broadcastSwarmJoinSignal(existing.id, existing.title, existing.members.map { it.peerId } + invite.adminPeerId)
      persistWorkspaceAsync()
      setStatusBanner(
        if (isEnglish()) "Joined group \"${existing.title}\" via invite link" else "تم الانضمام إلى مجموعة «${existing.title}» عبر رابط الدعوة"
      )
      onResult?.invoke(null)
      return
    }

    val members = buildList {
      if (myId.isNotBlank()) {
        add(SwarmMember(peerId = myId, displayName = myName, isAdmin = false, presence = stateSnapshot.presence))
      }
      if (invite.adminPeerId.isNotBlank() && !invite.adminPeerId.equals(myId, ignoreCase = true)) {
        val matchedContact = stateSnapshot.contacts.firstOrNull {
          it.peerId.equals(invite.adminPeerId, ignoreCase = true)
        }
        if (invite.adminPublicKey.isNotBlank()) {
          meshTargetPublicKeys[invite.adminPeerId] = invite.adminPublicKey
        }
        add(
          SwarmMember(
            peerId = invite.adminPeerId,
            displayName = invite.adminName.ifBlank { matchedContact?.displayName ?: DecentralizedIdentityCrypto.shortPeerId(invite.adminPeerId) },
            isAdmin = true,
            presence = matchedContact?.presence ?: PresenceStatus.ONLINE,
          )
        )
      }
    }
    val resolvedTitle = invite.title.ifBlank {
      if (invite.cellKey.isNotBlank()) invite.cellKey else invite.groupId
    }
    val now = System.currentTimeMillis()
    val joinedThread = ConversationThread(
      id = invite.groupId,
      type = ConversationType.SWARM_GROUP,
      title = resolvedTitle,
      cellKey = invite.cellKey,
      members = members,
      lastMessagePreview = if (isEnglish()) "$myName joined via invite link" else "انضم $myName عبر رابط الدعوة",
      lastTimestampMillis = now,
    )
    val joinEventMsg = ChatMessage(
      id = UUID.randomUUID().toString(),
      conversationId = invite.groupId,
      senderId = myId,
      senderName = if (isEnglish()) "Swarm Log" else "سجل Swarm",
      text = if (isEnglish()) "$myName joined «$resolvedTitle» via invite link" else "انضم $myName إلى مجموعة «$resolvedTitle» عبر رابط الدعوة",
      timestampMillis = now,
      isLocal = false,
      isSystem = true,
    )
    _uiState.update { state ->
      state.copy(
        conversations = listOf(joinedThread) + state.conversations,
        messagesByConversation = state.messagesByConversation + (invite.groupId to listOf(joinEventMsg)),
        activeConversationId = invite.groupId,
        showAddContactModal = false,
        showCreateSwarmModal = false,
        showDetailsDrawer = false,
      )
    }
    broadcastSwarmJoinSignal(invite.groupId, resolvedTitle, listOf(invite.adminPeerId))
    ensureAutoPairingForConversation(invite.groupId)
    persistWorkspaceAsync()
    setStatusBanner(
      if (isEnglish()) "Joined group \"$resolvedTitle\" via invite link" else "تم الانضمام إلى مجموعة «$resolvedTitle» عبر رابط الدعوة"
    )
    onResult?.invoke(null)
  }

  private fun broadcastSwarmJoinSignal(
    conversationId: String,
    groupTitle: String,
    candidatePeerIds: List<String>,
  ) {
    val state = _uiState.value
    val myId = state.myPeerId
    val myName = state.displayName.ifBlank { if (isEnglish()) "Member" else "عضو" }
    if (myId.isBlank() || conversationId.isBlank()) return

    val targets = candidatePeerIds
      .map { it.trim().lowercase() }
      .filter { it.isNotBlank() && !it.equals(myId, ignoreCase = true) }
      .distinct()

    if (targets.isEmpty()) {
      webRtcEngine.sendSwarmJoinSignal(
        conversationId = conversationId,
        peerId = myId,
        displayName = myName,
        groupTitle = groupTitle,
      )
      if (wsTransport.isConnected) {
        wsTransport.sendSwarmJoin(
          conversationId = conversationId,
          peerId = myId,
          displayName = myName,
          groupTitle = groupTitle,
        )
      }
      if (localWsServer.hasConnectedClients()) {
        localWsServer.sendSwarmJoin(
          conversationId = conversationId,
          peerId = myId,
          displayName = myName,
          groupTitle = groupTitle,
        )
      }
      return
    }

    targets.forEach { targetId ->
      webRtcEngine.sendSwarmJoinSignal(
        conversationId = conversationId,
        peerId = myId,
        displayName = myName,
        groupTitle = groupTitle,
        targetPeerKey = targetId,
      )
      if (wsTransport.isConnected) {
        wsTransport.sendSwarmJoin(
          conversationId = conversationId,
          peerId = myId,
          displayName = myName,
          groupTitle = groupTitle,
          targetPeerId = targetId,
        )
      }
      if (localWsServer.hasConnectedClients()) {
        localWsServer.sendSwarmJoin(
          conversationId = conversationId,
          peerId = myId,
          displayName = myName,
          groupTitle = groupTitle,
          targetPeerId = targetId,
        )
      }
      val pubKey = meshTargetPublicKeys[targetId]
        ?: state.contacts.firstOrNull { it.peerId.equals(targetId, ignoreCase = true) }?.publicKeyBase64.orEmpty()
      if (meshSignaling.hasAnyConnectedRelay() && DecentralizedIdentityCrypto.isValid40HexPeerId(targetId)) {
        meshSignaling.sendSwarmJoin(
          targetPeerId = targetId,
          targetPublicKey = pubKey,
          conversationId = conversationId,
          groupTitle = groupTitle,
        )
      }
    }
  }

  private fun applyRemoteSwarmJoin(
    conversationId: String,
    peerId: String,
    displayName: String,
    groupTitle: String,
  ) {
    if (conversationId.isBlank() || peerId.isBlank()) return
    val existing = _uiState.value.conversations.firstOrNull {
      it.type == ConversationType.SWARM_GROUP && it.id.equals(conversationId, ignoreCase = true)
    } ?: return
    if (existing.members.any { it.peerId.equals(peerId, ignoreCase = true) }) return

    val newMember = SwarmMember(
      peerId = peerId,
      displayName = displayName.ifBlank { DecentralizedIdentityCrypto.shortPeerId(peerId) },
      isAdmin = false,
      presence = PresenceStatus.ONLINE,
    )
    _uiState.update { state ->
      state.copy(
        conversations = state.conversations.map { conv ->
          if (conv.id == existing.id) {
            conv.copy(
              title = conv.title.ifBlank { groupTitle },
              members = conv.members + newMember,
            )
          } else conv
        }
      )
    }
    appendSystemEvent(
      existing.id,
      if (isEnglish()) "${newMember.displayName} joined the group via invite link" else "انضم «${newMember.displayName}» إلى المجموعة عبر رابط الدعوة",
    )
    persistWorkspaceAsync()
  }

  private fun applyRemoteMentionSignal(
    conversationId: String,
    messageId: String,
    targetPeerId: String,
  ) {
    val myId = _uiState.value.myPeerId
    if (myId.isBlank() || !targetPeerId.equals(myId, ignoreCase = true)) return
    if (messageId.isBlank()) return
    var changed = false
    _uiState.update { state ->
      val targetConvId = conversationId.takeIf { cid ->
        cid.isNotBlank() && state.messagesByConversation[cid]?.any { it.id == messageId } == true
      } ?: state.messagesByConversation.entries.firstOrNull { (_, msgs) ->
        msgs.any { it.id == messageId }
      }?.key ?: return@update state
      val list = state.messagesByConversation[targetConvId].orEmpty()
      val updatedList = list.map { msg ->
        if (msg.id == messageId && msg.mentionedPeerIds.none { it.equals(myId, ignoreCase = true) }) {
          changed = true
          msg.copy(mentionedPeerIds = msg.mentionedPeerIds + myId)
        } else msg
      }
      if (!changed) state else state.copy(messagesByConversation = state.messagesByConversation + (targetConvId to updatedList))
    }
    if (changed) {
      persistWorkspaceAsync()
    }
  }

  private fun computeUnreadAnchorId(state: MirsalUiState, conversationId: String): String? {
    val conv = state.conversations.firstOrNull { it.id == conversationId }
    val list = state.messagesByConversation[conversationId].orEmpty()
    val firstUnread = list.firstOrNull {
      !it.isLocal && !it.isSystem && it.deliveryState != MessageDeliveryState.READ
    }?.id
    if (firstUnread != null) return firstUnread
    val unread = conv?.unreadCount ?: 0
    if (unread > 0) {
      return list.filter { !it.isLocal && !it.isSystem }.takeLast(unread).firstOrNull()?.id
    }
    return null
  }

  fun selectConversation(conversationId: String) {
    _uiState.update { state ->
      val anchorId = computeUnreadAnchorId(state, conversationId)
      val updatedConvs = state.conversations.map { conv ->
        if (conv.id == conversationId) conv.copy(unreadCount = 0) else conv
      }
      val nextBanner = if (state.activeMessageBanner?.conversationId == conversationId) null else state.activeMessageBanner
      state.copy(
        activeConversationId = conversationId,
        conversations = updatedConvs,
        replyingToMessage = null,
        activeMessageBanner = nextBanner,
        unreadAnchorMessageId = anchorId,
      )
    }
    markConversationIncomingMessagesAsRead(conversationId)
    ensureAutoPairingForConversation(conversationId)
    persistWorkspaceAsync()
  }

  fun openDirectChatWithContact(peer: DecentralizedPeer) {
    val convId = ensureDirectConversation(
      peerId = peer.peerId,
      displayName = peer.displayName,
      presence = peer.presence,
      alias = peer.alias,
    )
    _uiState.update { state ->
      val anchorId = computeUnreadAnchorId(state, convId)
      val updatedConvs = state.conversations.map { conv ->
        if (conv.id == convId) conv.copy(unreadCount = 0) else conv
      }
      state.copy(
        activeConversationId = convId,
        conversations = updatedConvs,
        replyingToMessage = null,
        showContactsSheet = false,
        unreadAnchorMessageId = anchorId,
      )
    }
    markConversationIncomingMessagesAsRead(convId)
    ensureAutoPairingForConversation(convId)
    persistWorkspaceAsync()
  }

  private fun markConversationIncomingMessagesAsRead(conversationId: String) {
    val toAck = mutableListOf<ChatMessage>()
    _uiState.update { state ->
      toAck.clear()
      val list = state.messagesByConversation[conversationId].orEmpty()
      if (list.isEmpty()) return@update state
      var changed = false
      val updatedList = list.map { msg ->
        if (!msg.isLocal && !msg.isSystem && msg.deliveryState != MessageDeliveryState.READ) {
          toAck += msg
          changed = true
          msg.copy(deliveryState = MessageDeliveryState.READ)
        } else msg
      }
      val updatedConvs = state.conversations.map { conv ->
        if (conv.id == conversationId && conv.unreadCount > 0) conv.copy(unreadCount = 0) else conv
      }
      if (!changed) {
        state.copy(conversations = updatedConvs)
      } else {
        state.copy(
          conversations = updatedConvs,
          messagesByConversation = state.messagesByConversation + (conversationId to updatedList),
        )
      }
    }
    if (toAck.isNotEmpty()) {
      toAck.forEach { msg ->
        sendMessageAckSignals(
          conversationId = conversationId,
          messageId = msg.id,
          targetPeerId = msg.senderId,
          isRead = true,
        )
      }
      persistWorkspaceAsync()
    }
  }

  fun openConversationFromBanner(conversationId: String) {
    bannerDismissJob?.cancel()
    if (_uiState.value.callState.isInCall) {
      _uiState.update {
        it.copy(
          activeMessageBanner = null,
          activeConversationId = conversationId,
          unreadAnchorMessageId = computeUnreadAnchorId(it, conversationId),
        )
      }
    } else {
      selectConversation(conversationId)
    }
  }

  fun dismissMessageBanner() {
    bannerDismissJob?.cancel()
    _uiState.update { it.copy(activeMessageBanner = null) }
  }

  fun clearActiveConversationSelection() {
    _uiState.update {
      it.copy(
        activeConversationId = null,
        showDetailsDrawer = false,
        unreadAnchorMessageId = null,
      )
    }
  }

  fun addPeerOrStartDirectChat(rawInput: String, customName: String = "", onResult: (String?) -> Unit) {
    val decoded = DecentralizedIdentityCrypto.decodePeerCard(rawInput)
    decoded.onSuccess { card ->
      if (card.peerId == _uiState.value.myPeerId) {
        onResult(if (isEnglish()) "Cannot message your own Peer ID" else "لا يمكنك مراسلة معرّفك الشخصي")
        return@onSuccess
      }
      val displayName = customName.trim().ifBlank { card.displayName }
      val peer = DecentralizedPeer(
        peerId = card.peerId,
        displayName = displayName,
        alias = card.alias,
        publicKeyBase64 = card.publicKeyBase64,
        isTrusted = true,
        presence = PresenceStatus.ONLINE,
      )
      if (peer.publicKeyBase64.isNotBlank()) {
        meshTargetPublicKeys[peer.peerId] = peer.publicKeyBase64
      }
      upsertContactImmediateAndPersist(
        peer = peer,
        unblockIfBlocked = true,
        showSavedToast = true,
        isAutoAdd = false,
      )
      val convId = ensureDirectConversation(peer.peerId, peer.displayName, PresenceStatus.ONLINE, peer.alias)
      _uiState.update { it.copy(activeConversationId = convId, searchQuery = "") }
      ensureAutoPairingForConversation(convId)
      persistWorkspaceAsync()
      onResult(null)
    }.onFailure { err ->
      onResult(err.message ?: if (isEnglish()) "Invalid Peer ID" else "تعذر قراءة المعرّف")
    }
  }

  fun createSwarmGroup(
    title: String,
    memberInputs: List<String>,
    avatarUri: Uri? = null,
    onResult: (String?) -> Unit,
  ) {
    val cleanTitle = title.trim()
    if (cleanTitle.isEmpty()) {
      onResult(if (isEnglish()) "Please enter a Swarm group name" else "يرجى إدخال اسم لمجموعة Swarm")
      return
    }
    val myId = _uiState.value.myPeerId
    val myName = _uiState.value.displayName.ifBlank { if (isEnglish()) "Me" else "أنا" }
    val members = mutableListOf(
      SwarmMember(peerId = myId, displayName = myName, isAdmin = true, presence = _uiState.value.presence)
    )
    memberInputs.forEach { raw ->
      val trimmed = raw.trim()
      if (trimmed.isNotEmpty()) {
        val matchedContact = _uiState.value.contacts.firstOrNull {
          it.peerId.equals(trimmed, ignoreCase = true) || it.displayName.equals(trimmed, ignoreCase = true)
        }
        if (matchedContact != null && members.none { it.peerId == matchedContact.peerId }) {
          members += SwarmMember(
            peerId = matchedContact.peerId,
            displayName = matchedContact.displayName,
            isAdmin = false,
            presence = matchedContact.presence,
          )
        } else {
          DecentralizedIdentityCrypto.decodePeerCard(trimmed).onSuccess { card ->
            if (card.peerId != myId && members.none { it.peerId == card.peerId }) {
              if (card.publicKeyBase64.isNotBlank()) {
                meshTargetPublicKeys[card.peerId] = card.publicKeyBase64
              }
              members += SwarmMember(peerId = card.peerId, displayName = card.displayName, isAdmin = false)
            }
          }
        }
      }
    }

    val convId = "swarm_${UUID.randomUUID().toString().take(8)}"
    val thread = ConversationThread(
      id = convId,
      type = ConversationType.SWARM_GROUP,
      title = cleanTitle,
      members = members,
      lastMessagePreview = if (isEnglish()) "$myName created the group (${members.size})" else "أنشأ $myName المجموعة (${members.size} أعضاء)",
      lastTimestampMillis = System.currentTimeMillis(),
      avatarUri = avatarUri?.toString().orEmpty(),
    )
    val eventMsg = ChatMessage(
      id = UUID.randomUUID().toString(),
      conversationId = convId,
      senderId = myId,
      senderName = if (isEnglish()) "Swarm Log" else "سجل Swarm",
      text = if (isEnglish()) "$myName created «$cleanTitle» (${members.size} members)" else "أنشأ $myName مجموعة «$cleanTitle» (${members.size} أعضاء)",
      timestampMillis = System.currentTimeMillis(),
      isLocal = false,
      isSystem = true,
    )
    _uiState.update { state ->
      state.copy(
        conversations = listOf(thread) + state.conversations,
        messagesByConversation = state.messagesByConversation + (convId to listOf(eventMsg)),
        activeConversationId = convId,
        showCreateSwarmModal = false,
      )
    }
    if (avatarUri != null) {
      engineScope.launch(Dispatchers.IO) {
        val localAvatarPath = workspaceRepo.copyUriToLocalGroupAvatar(avatarUri, convId)
        if (!localAvatarPath.isNullOrBlank()) {
          _uiState.update { state ->
            state.copy(
              conversations = state.conversations.map { conv ->
                if (conv.id == convId) conv.copy(avatarUri = localAvatarPath) else conv
              }
            )
          }
          persistWorkspaceAsync()
        }
      }
    }
    persistWorkspaceAsync()
    onResult(null)
  }

  fun updateSwarmGroupAvatar(conversationId: String, uri: Uri) {
    val targetConv = _uiState.value.conversations.firstOrNull {
      it.id == conversationId && it.type == ConversationType.SWARM_GROUP
    } ?: return
    engineScope.launch(Dispatchers.IO) {
      val storedUri = workspaceRepo.copyUriToLocalGroupAvatar(uri, targetConv.id) ?: uri.toString()
      _uiState.update { state ->
        state.copy(
          conversations = state.conversations.map { conv ->
            if (conv.id == targetConv.id) conv.copy(avatarUri = storedUri) else conv
          }
        )
      }
      persistWorkspaceAsync()
      withContext(Dispatchers.Main) {
        Toast.makeText(
          appContext,
          if (isEnglish()) "Group photo updated" else "تم تحديث صورة المجموعة بنجاح",
          Toast.LENGTH_SHORT,
        ).show()
      }
    }
  }

  fun addMemberToActiveSwarm(rawPeerInput: String, onResult: (String?) -> Unit) {
    val convId = _uiState.value.activeConversationId ?: return
    val conv = _uiState.value.conversations.firstOrNull { it.id == convId } ?: return
    if (conv.type != ConversationType.SWARM_GROUP) return

    val decoded = DecentralizedIdentityCrypto.decodePeerCard(rawPeerInput)
    decoded.onSuccess { card ->
      if (conv.members.any { it.peerId == card.peerId }) {
        onResult(if (isEnglish()) "Member already in group" else "هذا العضو موجود بالفعل في المجموعة")
        return@onSuccess
      }
      if (card.publicKeyBase64.isNotBlank()) {
        meshTargetPublicKeys[card.peerId] = card.publicKeyBase64
      }
      val newMember = SwarmMember(peerId = card.peerId, displayName = card.displayName, isAdmin = false)
      _uiState.update { state ->
        state.copy(
          conversations = state.conversations.map {
            if (it.id == convId) it.copy(members = it.members + newMember) else it
          }
        )
      }
      appendSystemEvent(
        convId,
        if (isEnglish()) "Invited «${card.displayName}» to group" else "تمت دعوة «${card.displayName}» إلى المجموعة",
      )
      onResult(null)
    }.onFailure { err ->
      onResult(err.message ?: if (isEnglish()) "Could not add member" else "تعذر إضافة العضو")
    }
  }

  fun toggleMemberAdmin(peerId: String) {
    val convId = _uiState.value.activeConversationId ?: return
    var targetName = ""
    var promoted = false
    _uiState.update { state ->
      state.copy(
        conversations = state.conversations.map { conv ->
          if (conv.id == convId) {
            conv.copy(
              members = conv.members.map { m ->
                if (m.peerId == peerId) {
                  targetName = m.displayName
                  promoted = !m.isAdmin
                  m.copy(isAdmin = !m.isAdmin)
                } else m
              }
            )
          } else conv
        }
      )
    }
    if (targetName.isNotBlank()) {
      appendSystemEvent(
        convId,
        if (isEnglish()) {
          if (promoted) "Promoted «$targetName» to Admin" else "Removed Admin role from «$targetName»"
        } else {
          if (promoted) "تمت ترقية «$targetName» إلى مشرف (Admin)" else "تمت إزالة صلاحية الإشراف من «$targetName»"
        },
      )
    }
  }

  fun removeMemberFromSwarm(peerId: String) {
    val convId = _uiState.value.activeConversationId ?: return
    var removedName = ""
    _uiState.update { state ->
      state.copy(
        conversations = state.conversations.map { conv ->
          if (conv.id == convId) {
            val target = conv.members.firstOrNull { it.peerId == peerId }
            removedName = target?.displayName.orEmpty()
            conv.copy(members = conv.members.filterNot { it.peerId == peerId })
          } else conv
        }
      )
    }
    if (removedName.isNotBlank()) {
      appendSystemEvent(
        convId,
        if (isEnglish()) "«$removedName» left the group" else "غادر «$removedName» المجموعة",
      )
    }
  }

  fun leaveOrDeleteActiveConversation() {
    val convId = _uiState.value.activeConversationId ?: return
    _uiState.update { state ->
      val remaining = state.conversations.filterNot { it.id == convId }
      state.copy(
        conversations = remaining,
        messagesByConversation = state.messagesByConversation - convId,
        activeConversationId = remaining.firstOrNull()?.id,
        showDetailsDrawer = false,
      )
    }
    persistWorkspaceAsync()
  }

  fun toggleMuteActiveConversation() {
    val convId = _uiState.value.activeConversationId ?: return
    _uiState.update { state ->
      state.copy(
        conversations = state.conversations.map {
          if (it.id == convId) it.copy(isMuted = !it.isMuted) else it
        }
      )
    }
    persistWorkspaceAsync()
  }

  fun clearActiveConversationMessages() {
    val convId = _uiState.value.activeConversationId ?: return
    _uiState.update { state ->
      state.copy(
        messagesByConversation = state.messagesByConversation + (convId to emptyList()),
        conversations = state.conversations.map {
          if (it.id == convId) {
            it.copy(lastMessagePreview = if (isEnglish()) "Messages cleared" else "تم مسح سجل الرسائل")
          } else it
        },
      )
    }
    persistWorkspaceAsync()
  }

  fun acceptPendingRequest(requestId: String) {
    val req = _uiState.value.pendingRequests.firstOrNull { it.id == requestId } ?: return
    upsertContactImmediateAndPersist(
      peer = DecentralizedPeer(
        peerId = req.fromPeerId,
        displayName = req.fromDisplayName,
        alias = req.fromAlias,
        publicKeyBase64 = req.fromPublicKey,
        isTrusted = true,
        presence = PresenceStatus.ONLINE,
      ),
      unblockIfBlocked = true,
      isAutoAdd = false,
    )
    if (req.fromPublicKey.isNotBlank()) {
      meshTargetPublicKeys[req.fromPeerId] = req.fromPublicKey
    }
    val swarmConv = req.conversationId.takeIf { it.isNotBlank() }?.let { cid ->
      _uiState.value.conversations.firstOrNull { it.id == cid && it.type == ConversationType.SWARM_GROUP }
    }
    val convId = swarmConv?.id ?: ensureDirectConversation(req.fromPeerId, req.fromDisplayName, PresenceStatus.ONLINE, req.fromAlias)
    _uiState.update { state ->
      val clearPrompt = if (state.incomingCallPrompt?.requestId == requestId) null else state.incomingCallPrompt
      if (clearPrompt == null && state.incomingCallPrompt?.requestId == requestId) {
        notificationAdapter.stopIncomingCallAlert()
      }
      state.copy(
        pendingRequests = state.pendingRequests.filterNot { it.id == requestId },
        activeConversationId = convId,
        incomingCallPrompt = clearPrompt,
      )
    }

    if (req.isCallRequest && req.offerSdp.isNotBlank()) {
      notificationAdapter.stopIncomingCallAlert()
      if (!_uiState.value.callState.isGroupCall) {
        resetPeerSessionQuietly()
      }
      pendingMeshTargetPeerId = req.fromPeerId
      pendingMeshTargetPublicKey = req.fromPublicKey
      peerOfferConversationMap[req.fromPeerId] = convId
      _uiState.update { state ->
        val existingParticipants = state.callState.participants
        val nextParticipants = if (existingParticipants.any { it.peerId == req.fromPeerId }) {
          existingParticipants
        } else {
          existingParticipants + CallParticipant(
            peerId = req.fromPeerId,
            displayName = req.fromDisplayName,
            connectionStatus = ConnectionStatus.CONNECTING,
          )
        }
        state.copy(
          connectionStatus = ConnectionStatus.CONNECTING,
          callState = state.callState.copy(
            remotePeerName = req.fromDisplayName,
            remotePeerId = req.fromPeerId,
            activeCallConversationId = convId,
            participants = nextParticipants,
          ),
          signaling = state.signaling.copy(
            activeRemotePeerId = req.fromPeerId,
            signalingFeedback = if (isEnglish()) "Accepted connection from ${req.fromDisplayName}" else "تم قبول طلب الاتصال من ${req.fromDisplayName}",
          ),
        )
      }
      webRtcEngine.handleRemoteOfferAndCreateAnswer(req.offerSdp, peerKey = req.fromPeerId)
    }
    persistWorkspaceAsync()
  }

  fun declinePendingRequest(requestId: String) {
    val req = _uiState.value.pendingRequests.firstOrNull { it.id == requestId } ?: return
    if (_uiState.value.incomingCallPrompt?.requestId == requestId ||
      _uiState.value.incomingCallPrompt?.peerId == req.fromPeerId
    ) {
      notificationAdapter.stopIncomingCallAlert()
    }
    if (req.isCallRequest) {
      meshSignaling.sendCallDeclined(req.fromPeerId, req.fromPublicKey)
    }
    _uiState.update { state ->
      val clearPrompt = state.incomingCallPrompt?.takeUnless {
        it.requestId == requestId || it.peerId == req.fromPeerId
      }
      state.copy(
        pendingRequests = state.pendingRequests.filterNot { it.id == requestId },
        incomingCallPrompt = clearPrompt,
      )
    }
    persistWorkspaceAsync()
  }

  fun blockPendingRequest(requestId: String) {
    val req = _uiState.value.pendingRequests.firstOrNull { it.id == requestId } ?: return
    if (_uiState.value.incomingCallPrompt?.requestId == requestId ||
      _uiState.value.incomingCallPrompt?.peerId == req.fromPeerId
    ) {
      notificationAdapter.stopIncomingCallAlert()
    }
    if (req.isCallRequest) {
      meshSignaling.sendCallDeclined(req.fromPeerId, req.fromPublicKey)
    }
    engineScope.launch {
      decentralizedRepo.blockPeer(req.fromPeerId, req.fromDisplayName)
    }
    _uiState.update { state ->
      val clearPrompt = state.incomingCallPrompt?.takeUnless {
        it.requestId == requestId || it.peerId == req.fromPeerId
      }
      state.copy(
        pendingRequests = state.pendingRequests.filterNot { it.id == requestId },
        incomingCallPrompt = clearPrompt,
      )
    }
    persistWorkspaceAsync()
  }

  // ✅ FIX #5: المستقبل لا يطلب تفاوضاً
  fun acceptIncomingCall() {
    val prompt = _uiState.value.incomingCallPrompt ?: return
    ringingTimeoutJob?.cancel()
    ringingTimeoutJob = null
    notificationAdapter.stopIncomingCallAlert()

    isCurrentCallInitiator = false

    val matchingPending = _uiState.value.pendingRequests.firstOrNull { it.id == prompt.requestId }
    if (matchingPending != null) {
      upsertContactImmediateAndPersist(
        peer = DecentralizedPeer(
          peerId = matchingPending.fromPeerId,
          displayName = matchingPending.fromDisplayName,
          alias = matchingPending.fromAlias,
          publicKeyBase64 = matchingPending.fromPublicKey,
          isTrusted = true,
          presence = PresenceStatus.ONLINE,
        ),
        unblockIfBlocked = true,
        isAutoAdd = false,
      )
      _uiState.update { state ->
        state.copy(pendingRequests = state.pendingRequests.filterNot { it.id == matchingPending.id })
      }
    }

    val convId = prompt.conversationId.ifBlank {
      _uiState.value.activeConversationId.orEmpty()
    }.ifBlank {
      ensureDirectConversation(prompt.peerId, prompt.callerName, PresenceStatus.ONLINE)
    }
    val conv = _uiState.value.conversations.firstOrNull { it.id == convId }
    if (convId.isNotBlank()) {
      _uiState.update { state ->
        val updatedConvs = state.conversations.map { item ->
          if (item.id == convId) item.copy(unreadCount = 0) else item
        }
        val nextBanner = if (state.activeMessageBanner?.conversationId == convId) null else state.activeMessageBanner
        state.copy(conversations = updatedConvs, activeMessageBanner = nextBanner)
      }
      markConversationIncomingMessagesAsRead(convId)
      persistWorkspaceAsync()
    }

    val effectivePeerId = prompt.peerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
    acceptedCallPeers[effectivePeerId] = prompt.callId.ifBlank { prompt.requestId }
    if (prompt.peerId.isNotBlank()) {
      peerOfferConversationMap[prompt.peerId] = convId
    }

    webRtcEngine.upnpPortMapper.ensurePortMappedAsync()

    val defaultSpeaker = prompt.isVideoCall

    val cachedRoster = pendingCallRosters[prompt.callId].orEmpty()
    val isGroup = conv?.type == ConversationType.SWARM_GROUP ||
      prompt.groupTitle.isNotBlank() ||
      cachedRoster.size > 2
    val resolvedGroupTitle = conv?.title?.takeIf { conv.type == ConversationType.SWARM_GROUP } ?: prompt.groupTitle
    val participants = mergeRosterIntoParticipants(
      base = buildInitialParticipants(
        conv = conv,
        peerId = prompt.peerId,
        title = resolvedGroupTitle.ifBlank { prompt.callerName },
        audioActive = true,
        videoActive = prompt.isVideoCall,
      ),
      roster = cachedRoster,
      callerPeerId = prompt.peerId,
      callerName = prompt.callerName,
      videoActive = prompt.isVideoCall,
    )
    val initialSpeaker = participants.firstOrNull { !it.isLocal }?.peerId ?: participants.firstOrNull()?.peerId.orEmpty()

    _uiState.update { state ->
      state.copy(
        incomingCallPrompt = null,
        currentVideoQuality = VideoQuality.AUTO,
        callState = state.callState.copy(
          lifecycleState = CallLifecycleState.CONNECTED,
          isInCall = true,
          isGroupCall = isGroup || participants.size > 2,
          groupTitle = resolvedGroupTitle,
          pendingCallId = prompt.callId,
          requestedVideoCall = prompt.isVideoCall,
          statusText = "",
          isMicMuted = false,
          isSpeakerOn = defaultSpeaker,
          isCameraEnabled = prompt.isVideoCall,
          videoQualityMode = VideoQualityMode.AUTO,
          remotePeerName = prompt.callerName.ifBlank { state.callState.remotePeerName },
          remotePeerId = prompt.peerId.ifBlank { state.callState.remotePeerId },
          activeCallConversationId = convId,
          participants = participants,
          activeSpeakerId = initialSpeaker,
        ),
      )
    }

    if (!prompt.isSimulatedTest) {
      sendCallAcceptSignals(
        callId = prompt.callId,
        conversationId = convId,
        targetPeerId = prompt.peerId,
        isVideoCall = prompt.isVideoCall,
      )
      if (isGroup || participants.size > 2) {
        val updatedRoster = buildRosterFromCurrentCall(includeLocalAsJoined = true)
        sendCallRosterSignals(
          callId = prompt.callId,
          conversationId = convId,
          groupTitle = resolvedGroupTitle,
          isVideoCall = prompt.isVideoCall,
          participants = updatedRoster,
          explicitTargets = updatedRoster.map { it.peerId },
        )
        connectToGroupCallPeers(updatedRoster, convId)
      }
      startIncomingCallConnectTimeout(
        callId = prompt.callId,
        conversationId = convId,
        remotePeerId = prompt.peerId,
      )
    }

    mediaActivationJob?.cancel()
    mediaActivationJob = engineScope.launch(mediaDispatcher) {
      webRtcEngine.setCallMediaAllowed(true)
      webRtcEngine.setVideoQualityMode(VideoQualityMode.AUTO)
      activateConnectedMedia(
        convId = convId,
        isVideo = prompt.isVideoCall,
        targetPeerId = prompt.peerId,
        conv = conv,
        isInitiator = false,
      )

      if (prompt.offerSdp.isNotBlank() &&
        _uiState.value.callState.lifecycleState == CallLifecycleState.CONNECTED
      ) {
        webRtcEngine.handleRemoteOfferAndCreateAnswer(prompt.offerSdp, peerKey = effectivePeerId)
      }
    }

    startCallTimerIfNeeded()
    if (convId.isNotBlank()) {
      val label = if (isEnglish()) {
        if (prompt.isVideoCall) "video call" else "voice call"
      } else {
        if (prompt.isVideoCall) "مكالمة الفيديو" else "المكالمة الصوتية"
      }
      appendSystemEvent(
        convId,
        if (isEnglish()) "Accepted $label and connected" else "تم قبول $label والاتصال بالطرف الآخر",
      )
    }
  }

  fun declineIncomingCall() {
    val prompt = _uiState.value.incomingCallPrompt ?: return
    ringingTimeoutJob?.cancel()
    ringingTimeoutJob = null
    notificationAdapter.stopIncomingCallAlert()

    val convId = prompt.conversationId.ifBlank {
      _uiState.value.callState.activeCallConversationId.ifBlank {
        _uiState.value.activeConversationId.orEmpty()
      }
    }

    if (!prompt.isSimulatedTest && (prompt.peerId.isNotBlank() || _uiState.value.isDataChannelOpen || _uiState.value.signaling.isWsConnected || wsTransport.isConnected)) {
      sendCallDeclineSignals(
        callId = prompt.callId,
        conversationId = convId,
        targetPeerId = prompt.peerId,
        reason = "declined",
      )
    }

    val matchingPending = _uiState.value.pendingRequests.firstOrNull { it.id == prompt.requestId }
    if (matchingPending != null) {
      _uiState.update { state ->
        state.copy(pendingRequests = state.pendingRequests.filterNot { it.id == matchingPending.id })
      }
      persistWorkspaceAsync()
    }

    resetCallStateToIdle()
    if (convId.isNotBlank()) {
      appendSystemEvent(
        convId,
        if (isEnglish()) "Declined incoming call from «${prompt.callerName}»" else "تم رفض المكالمة الواردة من «${prompt.callerName}»",
      )
    }
  }

  fun blockIncomingCall() {
    val prompt = _uiState.value.incomingCallPrompt ?: return
    declineIncomingCall()
    if (prompt.peerId.isNotBlank()) {
      engineScope.launch {
        decentralizedRepo.blockPeer(prompt.peerId, prompt.callerName)
      }
    }
  }

  fun blockPeer(peerId: String, displayName: String) {
    val normalized = peerId.trim()
    if (normalized.isEmpty()) return
    val safeName = displayName.trim().ifBlank { normalized }
    _uiState.update { state ->
      if (state.blockedPeers.any { it.peerId.equals(normalized, ignoreCase = true) }) {
        state
      } else {
        state.copy(
          blockedPeers = listOf(BlockedPeer(peerId = normalized, displayName = safeName)) + state.blockedPeers
        )
      }
    }
    engineScope.launch {
      decentralizedRepo.blockPeer(normalized, safeName)
    }
  }

  fun unblockPeer(peerId: String) {
    engineScope.launch { decentralizedRepo.unblockPeer(peerId) }
  }

  fun addSamplePendingRequestForTesting() {
    val sampleIdentity = DecentralizedIdentityCrypto.generateIdentity()
    val req = PendingRequest(
      id = UUID.randomUUID().toString(),
      fromPeerId = sampleIdentity.peerId,
      fromDisplayName = if (isEnglish()) "Tariq (Sample Request)" else "طارق (طلب تجربة)",
      fromAlias = "tariq.p2p",
      fromPublicKey = sampleIdentity.publicKeyBase64,
      isCallRequest = false,
    )
    _uiState.update { state ->
      state.copy(pendingRequests = listOf(req) + state.pendingRequests)
    }
    persistWorkspaceAsync()
  }

  fun updateDraftMessage(text: String) {
    _uiState.update { it.copy(draftMessage = text) }
    val state = _uiState.value
    val convId = state.activeConversationId
      ?: state.callState.activeCallConversationId.takeIf { state.callState.isInCall && it.isNotBlank() }
      ?: return
    if (text.isBlank()) {
      localTypingIdleJob?.cancel()
      localTypingIdleJob = null
      if (lastTypingSentAtMillis > 0L && lastTypingSentConvId.isNotBlank()) {
        sendTypingSignalForConversation(lastTypingSentConvId, isTyping = false)
        lastTypingSentAtMillis = 0L
        lastTypingSentConvId = ""
      }
      return
    }
    val now = System.currentTimeMillis()
    if (lastTypingSentConvId != convId || now - lastTypingSentAtMillis >= 2_000L) {
      lastTypingSentAtMillis = now
      lastTypingSentConvId = convId
      sendTypingSignalForConversation(convId, isTyping = true)
    }
    localTypingIdleJob?.cancel()
    localTypingIdleJob = engineScope.launch {
      delay(3_000L)
      if (lastTypingSentConvId == convId && lastTypingSentAtMillis > 0L) {
        sendTypingSignalForConversation(convId, isTyping = false)
        lastTypingSentAtMillis = 0L
        lastTypingSentConvId = ""
      }
    }
  }

  private fun sendTypingSignalForConversation(conversationId: String, isTyping: Boolean) {
    val state = _uiState.value
    val conv = state.conversations.firstOrNull { it.id == conversationId } ?: return
    val myPeerId = state.myPeerId
    if (conv.type == ConversationType.DIRECT) {
      val peerKey = conv.peerId.takeIf { it.isNotBlank() } ?: return
      webRtcEngine.sendTypingStatus(
        conversationId = conversationId,
        senderId = myPeerId,
        isTyping = isTyping,
        targetPeerKey = peerKey,
      )
    } else {
      conv.members
        .map { it.peerId }
        .filter { it.isNotBlank() && !it.equals(myPeerId, ignoreCase = true) }
        .forEach { memberId ->
          webRtcEngine.sendTypingStatus(
            conversationId = conversationId,
            senderId = myPeerId,
            isTyping = isTyping,
            targetPeerKey = memberId,
          )
        }
    }
  }

  private fun resolveExistingConversationId(
    suggestedConvId: String,
    senderKey: String,
    messageId: String? = null,
  ): String? {
    val state = _uiState.value
    if (suggestedConvId.isNotBlank() && state.conversations.any { it.id == suggestedConvId }) {
      return suggestedConvId
    }
    if (!messageId.isNullOrBlank()) {
      state.messagesByConversation.entries.firstOrNull { (_, list) ->
        list.any { it.id == messageId }
      }?.key?.let { return it }
    }
    val cleanSender = senderKey.trim().lowercase()
    if (cleanSender.isBlank()) return null
    val dmId = "dm_$cleanSender"
    return state.conversations.firstOrNull {
      it.id == dmId || (it.type == ConversationType.DIRECT && it.peerId.equals(cleanSender, ignoreCase = true))
    }?.id
  }

  private fun setRemoteTypingForPeer(conversationId: String, senderKey: String, displayName: String) {
    val key = "$conversationId:$senderKey"
    remoteTypingExpiryJobs.remove(key)?.cancel()
    _uiState.update { state ->
      val currentMap = state.typingPeersByConversation[conversationId].orEmpty()
      val updatedMap = currentMap + (senderKey to displayName)
      state.copy(typingPeersByConversation = state.typingPeersByConversation + (conversationId to updatedMap))
    }
    remoteTypingExpiryJobs[key] = engineScope.launch {
      delay(3_000L)
      clearRemoteTypingForPeer(conversationId, senderKey)
    }
  }

  private fun clearRemoteTypingForPeer(conversationId: String, senderKey: String) {
    val cleanSender = senderKey.trim().lowercase()
    if (cleanSender.isBlank()) return
    val key = "$conversationId:$cleanSender"
    remoteTypingExpiryJobs.remove(key)?.cancel()
    _uiState.update { state ->
      val currentMap = state.typingPeersByConversation[conversationId].orEmpty()
      if (!currentMap.containsKey(cleanSender)) return@update state
      val nextMap = currentMap - cleanSender
      val nextAll = if (nextMap.isEmpty()) {
        state.typingPeersByConversation - conversationId
      } else {
        state.typingPeersByConversation + (conversationId to nextMap)
      }
      state.copy(typingPeersByConversation = nextAll)
    }
  }

  fun togglePinMessage(conversationId: String, messageId: String) {
    val state = _uiState.value
    val conv = state.conversations.firstOrNull { it.id == conversationId } ?: return
    val newPinnedId = if (conv.pinnedMessageId == messageId) null else messageId
    val isPinned = newPinnedId != null
    _uiState.update { cur ->
      cur.copy(
        conversations = cur.conversations.map {
          if (it.id == conversationId) it.copy(pinnedMessageId = newPinnedId) else it
        }
      )
    }
    persistWorkspaceAsync()

    val myPeerId = state.myPeerId
    if (conv.type == ConversationType.DIRECT) {
      val peerKey = conv.peerId.takeIf { it.isNotBlank() }
      if (peerKey != null) {
        webRtcEngine.sendPinMessage(
          conversationId = conversationId,
          messageId = messageId,
          isPinned = isPinned,
          senderId = myPeerId,
          targetPeerKey = peerKey,
        )
      }
    } else {
      conv.members
        .map { it.peerId }
        .filter { it.isNotBlank() && !it.equals(myPeerId, ignoreCase = true) }
        .forEach { memberId ->
          webRtcEngine.sendPinMessage(
            conversationId = conversationId,
            messageId = messageId,
            isPinned = isPinned,
            senderId = myPeerId,
            targetPeerKey = memberId,
          )
        }
    }
  }

  fun editMessage(conversationId: String, messageId: String, rawNewText: String) {
    val newText = rawNewText.trim().take(4096)
    if (newText.isEmpty()) return
    val state = _uiState.value
    val conv = state.conversations.firstOrNull { it.id == conversationId } ?: return
    val list = state.messagesByConversation[conversationId].orEmpty()
    val target = list.firstOrNull { it.id == messageId } ?: return
    if (!target.isLocal || target.isSystem || target.text == newText) return

    val updatedList = list.map { m ->
      if (m.id == messageId) m.copy(text = newText, isEdited = true) else m
    }
    val latestMsgId = updatedList.lastOrNull()?.id
    _uiState.update { cur ->
      cur.copy(
        messagesByConversation = cur.messagesByConversation + (conversationId to updatedList),
        conversations = cur.conversations.map { c ->
          if (c.id == conversationId && latestMsgId == messageId) {
            c.copy(lastMessagePreview = newText)
          } else c
        },
      )
    }
    persistWorkspaceAsync()

    val myPeerId = state.myPeerId
    if (conv.type == ConversationType.DIRECT) {
      conv.peerId.takeIf { it.isNotBlank() }?.let { peerKey ->
        webRtcEngine.sendEditMessage(
          conversationId = conversationId,
          messageId = messageId,
          newText = newText,
          senderId = myPeerId,
          targetPeerKey = peerKey,
        )
      }
    } else {
      conv.members
        .map { it.peerId }
        .filter { it.isNotBlank() && !it.equals(myPeerId, ignoreCase = true) }
        .forEach { memberId ->
          webRtcEngine.sendEditMessage(
            conversationId = conversationId,
            messageId = messageId,
            newText = newText,
            senderId = myPeerId,
            targetPeerKey = memberId,
          )
        }
    }
  }

  fun deleteMessage(conversationId: String, messageId: String) {
    val state = _uiState.value
    val conv = state.conversations.firstOrNull { it.id == conversationId } ?: return
    val list = state.messagesByConversation[conversationId].orEmpty()
    val removed = list.firstOrNull { it.id == messageId } ?: return
    val remaining = list.filterNot { it.id == messageId }
    val nextPreview = computeLatestPreview(remaining)
    val nextTimestamp = remaining.lastOrNull()?.timestampMillis ?: conv.lastTimestampMillis

    _uiState.update { cur ->
      cur.copy(
        messagesByConversation = cur.messagesByConversation + (conversationId to remaining),
        conversations = cur.conversations.map { c ->
          if (c.id == conversationId) {
            c.copy(
              pinnedMessageId = if (c.pinnedMessageId == messageId) null else c.pinnedMessageId,
              lastMessagePreview = nextPreview,
              lastTimestampMillis = nextTimestamp,
            )
          } else c
        },
        replyingToMessage = if (cur.replyingToMessage?.id == messageId) null else cur.replyingToMessage,
      )
    }
    removed.attachment?.localPathOrUri?.takeIf { it.isNotBlank() }?.let { path ->
      deleteAttachmentFilesAsync(listOf(path))
    }
    persistWorkspaceAsync()

    val myPeerId = state.myPeerId
    if (conv.type == ConversationType.DIRECT) {
      conv.peerId.takeIf { it.isNotBlank() }?.let { peerKey ->
        webRtcEngine.sendDeleteMessage(
          conversationId = conversationId,
          messageId = messageId,
          senderId = myPeerId,
          targetPeerKey = peerKey,
        )
      }
    } else {
      conv.members
        .map { it.peerId }
        .filter { it.isNotBlank() && !it.equals(myPeerId, ignoreCase = true) }
        .forEach { memberId ->
          webRtcEngine.sendDeleteMessage(
            conversationId = conversationId,
            messageId = messageId,
            senderId = myPeerId,
            targetPeerKey = memberId,
          )
        }
    }
  }

  fun setDisappearingMessagesDuration(conversationId: String, durationMillis: Long) {
    val sanitized = durationMillis.coerceAtLeast(0L)
    val state = _uiState.value
    val conv = state.conversations.firstOrNull { it.id == conversationId } ?: return
    if (conv.disappearingDurationMillis == sanitized) return

    _uiState.update { cur ->
      cur.copy(
        conversations = cur.conversations.map { c ->
          if (c.id == conversationId) c.copy(disappearingDurationMillis = sanitized) else c
        }
      )
    }
    val label = formatDisappearingDurationLabel(sanitized)
    val sysText = if (sanitized == 0L) {
      if (isEnglish()) "Disappearing messages turned off" else "تم إيقاف الرسائل المتلاشية"
    } else {
      if (isEnglish()) "Disappearing messages enabled ($label)" else "تم تفعيل الرسائل المتلاشية ($label)"
    }
    appendSystemEvent(conversationId, sysText)

    val myPeerId = state.myPeerId
    if (conv.type == ConversationType.DIRECT) {
      conv.peerId.takeIf { it.isNotBlank() }?.let { peerKey ->
        webRtcEngine.sendDisappearingTimer(
          conversationId = conversationId,
          durationMillis = sanitized,
          senderId = myPeerId,
          targetPeerKey = peerKey,
        )
      }
    } else {
      conv.members
        .map { it.peerId }
        .filter { it.isNotBlank() && !it.equals(myPeerId, ignoreCase = true) }
        .forEach { memberId ->
          webRtcEngine.sendDisappearingTimer(
            conversationId = conversationId,
            durationMillis = sanitized,
            senderId = myPeerId,
            targetPeerKey = memberId,
          )
        }
    }
  }

  fun setAppLockEnabled(enabled: Boolean, pin: String? = null) {
    engineScope.launch {
      decentralizedRepo.saveAppLockSettings(enabled = enabled, newPin = pin)
    }
  }

  suspend fun verifyAppLockPin(pin: String): Boolean {
    return decentralizedRepo.verifyAppLockPin(pin)
  }

  private fun applyRemoteMessageEdit(
    conversationId: String,
    messageId: String,
    newText: String,
    senderId: String,
  ) {
    val targetConvId = resolveExistingConversationId(
      suggestedConvId = conversationId,
      senderKey = senderId,
      messageId = messageId,
    ) ?: return
    var changed = false
    _uiState.update { state ->
      val list = state.messagesByConversation[targetConvId].orEmpty()
      val updatedList = list.map { msg ->
        if (msg.id == messageId && !msg.isLocal && !msg.isSystem && msg.text != newText) {
          changed = true
          msg.copy(text = newText, isEdited = true)
        } else msg
      }
      if (!changed) return@update state
      val isLatest = updatedList.lastOrNull()?.id == messageId
      state.copy(
        messagesByConversation = state.messagesByConversation + (targetConvId to updatedList),
        conversations = state.conversations.map { conv ->
          if (conv.id == targetConvId && isLatest) conv.copy(lastMessagePreview = newText) else conv
        },
      )
    }
    if (changed) {
      persistWorkspaceAsync()
    }
  }

  private fun applyRemoteMessageDelete(
    conversationId: String,
    messageId: String,
    senderId: String,
  ) {
    val targetConvId = resolveExistingConversationId(
      suggestedConvId = conversationId,
      senderKey = senderId,
      messageId = messageId,
    ) ?: return
    var removedAttachmentPath: String? = null
    var changed = false
    _uiState.update { state ->
      val list = state.messagesByConversation[targetConvId].orEmpty()
      val target = list.firstOrNull { it.id == messageId } ?: return@update state
      changed = true
      removedAttachmentPath = target.attachment?.localPathOrUri?.takeIf { it.isNotBlank() }
      val remaining = list.filterNot { it.id == messageId }
      val conv = state.conversations.firstOrNull { it.id == targetConvId }
      val nextPreview = computeLatestPreview(remaining)
      val nextTimestamp = remaining.lastOrNull()?.timestampMillis ?: conv?.lastTimestampMillis ?: System.currentTimeMillis()
      state.copy(
        messagesByConversation = state.messagesByConversation + (targetConvId to remaining),
        conversations = state.conversations.map { c ->
          if (c.id == targetConvId) {
            c.copy(
              pinnedMessageId = if (c.pinnedMessageId == messageId) null else c.pinnedMessageId,
              lastMessagePreview = nextPreview,
              lastTimestampMillis = nextTimestamp,
            )
          } else c
        },
        replyingToMessage = if (state.replyingToMessage?.id == messageId) null else state.replyingToMessage,
      )
    }
    if (changed) {
      removedAttachmentPath?.let { path -> deleteAttachmentFilesAsync(listOf(path)) }
      persistWorkspaceAsync()
    }
  }

  private fun applyRemoteDisappearingTimer(
    conversationId: String,
    durationMillis: Long,
    senderId: String,
  ) {
    val targetConvId = resolveExistingConversationId(
      suggestedConvId = conversationId,
      senderKey = senderId,
    ) ?: return
    val sanitized = durationMillis.coerceAtLeast(0L)
    var changed = false
    _uiState.update { state ->
      val updatedConvs = state.conversations.map { c ->
        if (c.id == targetConvId && c.disappearingDurationMillis != sanitized) {
          changed = true
          c.copy(disappearingDurationMillis = sanitized)
        } else c
      }
      if (!changed) return@update state
      state.copy(conversations = updatedConvs)
    }
    if (changed) {
      val label = formatDisappearingDurationLabel(sanitized)
      val sysText = if (sanitized == 0L) {
        if (isEnglish()) "Disappearing messages turned off" else "تم إيقاف الرسائل المتلاشية"
      } else {
        if (isEnglish()) "Disappearing messages enabled ($label)" else "تم تفعيل الرسائل المتلاشية ($label)"
      }
      appendSystemEvent(targetConvId, sysText)
    }
  }

  private fun computeExpiryForConversation(conversationId: String, nowMillis: Long): Long? {
    val duration = _uiState.value.conversations
      .firstOrNull { it.id == conversationId }
      ?.disappearingDurationMillis ?: 0L
    return if (duration > 0L) nowMillis + duration else null
  }

  private fun formatDisappearingDurationLabel(durationMillis: Long): String = when {
    durationMillis <= 0L -> if (isEnglish()) "Off" else "متوقف"
    durationMillis <= 60_000L -> if (isEnglish()) "1 min" else "دقيقة واحدة"
    durationMillis <= 3_600_000L -> if (isEnglish()) "1 hour" else "ساعة واحدة"
    durationMillis <= 86_400_000L -> if (isEnglish()) "24 hours" else "24 ساعة"
    else -> if (isEnglish()) "7 days" else "7 أيام"
  }

  fun markViewOnceOpened(conversationId: String, messageId: String, attachmentId: String) {
    applyViewOnceOpened(
      conversationId = conversationId,
      messageId = messageId,
      fileId = attachmentId,
      senderId = _uiState.value.myPeerId,
      sendAckToPeers = true,
    )
  }

  private fun applyViewOnceOpened(
    conversationId: String,
    messageId: String,
    fileId: String,
    senderId: String,
    sendAckToPeers: Boolean,
  ) {
    val targetConvId = resolveExistingConversationId(
      suggestedConvId = conversationId,
      senderKey = senderId,
      messageId = messageId,
    ) ?: _uiState.value.messagesByConversation.entries.firstOrNull { (_, msgs) ->
      msgs.any { it.id == messageId || (fileId.isNotBlank() && it.attachment?.id == fileId) }
    }?.key ?: return

    var fileToDelete: String? = null
    var resolvedMessageId = messageId
    var resolvedFileId = fileId
    var changed = false

    _uiState.update { state ->
      val list = state.messagesByConversation[targetConvId].orEmpty()
      val updatedList = list.map { m ->
        val att = m.attachment
        val matches = m.id == messageId || (fileId.isNotBlank() && att?.id == fileId)
        if (matches && att != null) {
          resolvedMessageId = m.id
          resolvedFileId = att.id
          if (att.localPathOrUri.isNotBlank()) {
            fileToDelete = att.localPathOrUri
          }
          if (!att.isOpened || att.localPathOrUri.isNotBlank()) {
            changed = true
            m.copy(
              text = if (isEnglish()) "Opened" else "تم فتح الصورة",
              attachment = att.copy(
                isViewOnce = true,
                isOpened = true,
                isDownloaded = false,
                isDownloading = false,
                localPathOrUri = "",
              ),
            )
          } else m
        } else m
      }
      if (!changed) return@update state
      val nextPreview = computeLatestPreview(updatedList)
      state.copy(
        messagesByConversation = state.messagesByConversation + (targetConvId to updatedList),
        conversations = state.conversations.map { c ->
          if (c.id == targetConvId) c.copy(lastMessagePreview = nextPreview) else c
        },
      )
    }

    fileToDelete?.let { path ->
      deleteAttachmentFilesAsync(listOf(path))
    }
    if (changed) {
      persistWorkspaceAsync()
    }

    if (sendAckToPeers) {
      val state = _uiState.value
      val conv = state.conversations.firstOrNull { it.id == targetConvId } ?: return
      val myPeerId = state.myPeerId
      if (conv.type == ConversationType.DIRECT) {
        conv.peerId.takeIf { it.isNotBlank() }?.let { peerKey ->
          webRtcEngine.sendViewOnceOpened(
            conversationId = targetConvId,
            messageId = resolvedMessageId,
            fileId = resolvedFileId,
            senderId = myPeerId,
            targetPeerKey = peerKey,
          )
        }
      } else {
        conv.members
          .map { it.peerId }
          .filter { it.isNotBlank() && !it.equals(myPeerId, ignoreCase = true) }
          .forEach { memberId ->
            webRtcEngine.sendViewOnceOpened(
              conversationId = targetConvId,
              messageId = resolvedMessageId,
              fileId = resolvedFileId,
              senderId = myPeerId,
              targetPeerKey = memberId,
            )
          }
      }
    }
  }

  private fun computeLatestPreview(messages: List<ChatMessage>): String {
    val latest = messages.lastOrNull() ?: return ""
    val att = latest.attachment
    return when {
      att != null && att.isViewOnce && att.isOpened -> if (isEnglish()) "Opened" else "تم فتح الصورة"
      att != null && att.isViewOnce -> if (isEnglish()) "Photo (View once)" else "صورة (عرض لمرة واحدة)"
      att != null && att.isVoiceNote -> if (isEnglish()) "Voice message (${att.durationSeconds}s)" else "رسالة صوتية (${att.durationSeconds} ث)"
      att != null -> if (isEnglish()) "Attachment: ${att.fileName}" else "مرفق: ${att.fileName}"
      else -> latest.text
    }
  }

  private fun stripExpiredMessages(
    conversations: List<ConversationThread>,
    messagesByConversation: Map<String, List<ChatMessage>>,
    nowMillis: Long,
  ): Triple<List<ConversationThread>, Map<String, List<ChatMessage>>, List<String>> {
    val removedFiles = mutableListOf<String>()
    val updatedMessages = messagesByConversation.toMutableMap()
    val updatedPinnedByConv = mutableMapOf<String, Boolean>()
    val affectedConvs = mutableSetOf<String>()

    messagesByConversation.forEach { (convId, list) ->
      val expired = list.filter { it.expiryTimeMillis != null && it.expiryTimeMillis <= nowMillis }
      if (expired.isNotEmpty()) {
        affectedConvs.add(convId)
        expired.forEach { msg ->
          msg.attachment?.localPathOrUri?.takeIf { it.isNotBlank() }?.let(removedFiles::add)
        }
        val remaining = list.filterNot { it.expiryTimeMillis != null && it.expiryTimeMillis <= nowMillis }
        updatedMessages[convId] = remaining
        val conv = conversations.firstOrNull { it.id == convId }
        if (conv?.pinnedMessageId != null && expired.any { it.id == conv.pinnedMessageId }) {
          updatedPinnedByConv[convId] = true
        }
      }
    }

    if (affectedConvs.isEmpty()) {
      return Triple(conversations, messagesByConversation, emptyList())
    }

    val updatedConvs = conversations.map { conv ->
      if (conv.id in affectedConvs) {
        val remaining = updatedMessages[conv.id].orEmpty()
        conv.copy(
          pinnedMessageId = if (updatedPinnedByConv[conv.id] == true) null else conv.pinnedMessageId,
          lastMessagePreview = computeLatestPreview(remaining),
          lastTimestampMillis = remaining.lastOrNull()?.timestampMillis ?: conv.lastTimestampMillis,
        )
      } else conv
    }
    return Triple(updatedConvs, updatedMessages, removedFiles)
  }

  private fun startDisappearingMessagesCleanupJob() {
    disappearingCleanupJob?.cancel()
    disappearingCleanupJob = engineScope.launch(Dispatchers.Default) {
      while (isActive) {
        purgeExpiredMessagesNow()
        delay(10_000L)
      }
    }
  }

  private fun purgeExpiredMessagesNow(nowMillis: Long = System.currentTimeMillis()) {
    val removedFiles = mutableListOf<String>()
    var changed = false
    _uiState.update { state ->
      val (nextConvs, nextMsgs, files) = stripExpiredMessages(
        conversations = state.conversations,
        messagesByConversation = state.messagesByConversation,
        nowMillis = nowMillis,
      )
      if (files.isEmpty() && nextMsgs == state.messagesByConversation && nextConvs == state.conversations) {
        return@update state
      }
      changed = true
      removedFiles.addAll(files)
      val activeReply = state.replyingToMessage
      val clearReply = activeReply != null &&
        activeReply.expiryTimeMillis != null &&
        activeReply.expiryTimeMillis <= nowMillis
      state.copy(
        conversations = nextConvs,
        messagesByConversation = nextMsgs,
        replyingToMessage = if (clearReply) null else activeReply,
      )
    }
    if (changed) {
      if (removedFiles.isNotEmpty()) {
        deleteAttachmentFilesAsync(removedFiles)
      }
      persistWorkspaceAsync()
    }
  }

  private fun deleteAttachmentFilesAsync(paths: List<String>) {
    if (paths.isEmpty()) return
    engineScope.launch(Dispatchers.IO) {
      paths.forEach { raw ->
        if (!raw.startsWith("content://") && !raw.startsWith("file://")) {
          runCatching { File(raw).delete() }
        }
      }
    }
  }

  fun setReplyingTo(message: ChatMessage?) {
    _uiState.update { it.copy(replyingToMessage = message) }
  }

  fun onSwarmMentionSelected(
    conversationId: String,
    targetPeerId: String,
    targetDisplayName: String,
  ) {
    val cleanTargetId = targetPeerId.trim()
    val cleanName = targetDisplayName.trim()
    if (cleanTargetId.isEmpty() || cleanName.isEmpty()) return
    pendingDraftMentions[cleanName.lowercase()] = cleanTargetId
    val state = _uiState.value
    webRtcEngine.sendMentionSignal(
      conversationId = conversationId,
      targetPeerId = cleanTargetId,
      senderId = state.myPeerId,
      senderName = state.displayName,
      messageId = "",
    )
  }

  fun sendChatMessage() {
    sendChatMessageInternal(conversationIdOverride = null, textOverride = null)
  }

  fun sendChatMessage(conversationId: String, text: String) {
    sendChatMessageInternal(conversationIdOverride = conversationId, textOverride = text)
  }

  fun sendQuickReplyFromNotification(
    conversationId: String,
    replyText: String,
    notificationId: Int = 0,
    onFinished: (() -> Unit)? = null,
  ) {
    val cleanText = replyText.trim()
    val cleanConvId = conversationId.trim()
    if (cleanText.isEmpty() || cleanConvId.isEmpty()) {
      onFinished?.invoke()
      return
    }
    engineScope.launch {
      try {
        withTimeoutOrNull(5_000L) {
          _uiState.first { it.isPreferencesHydrated }
        }
        sendChatMessage(conversationId = cleanConvId, text = cleanText)
        val state = _uiState.value
        val convTitle = state.conversations.firstOrNull { it.id == cleanConvId }?.title.orEmpty()
        if (notificationId != 0) {
          notificationAdapter.markMessageNotificationReplied(
            notificationId = notificationId,
            conversationId = cleanConvId,
            senderOrChatTitle = convTitle,
            replyText = cleanText,
            language = state.appLanguage,
          )
        }
      } finally {
        onFinished?.invoke()
      }
    }
  }

  private fun sendChatMessageInternal(
    conversationIdOverride: String?,
    textOverride: String?,
  ) {
    val state = _uiState.value
    val isQuickReply = !conversationIdOverride.isNullOrBlank() && textOverride != null
    val text = (textOverride ?: state.draftMessage).trim()
    val convId = conversationIdOverride?.takeIf { it.isNotBlank() }
      ?: state.activeConversationId
      ?: state.callState.activeCallConversationId.takeIf { state.callState.isInCall && it.isNotBlank() }
      ?: return
    if (text.isEmpty()) return

    val id = UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val senderName = state.displayName
    val senderId = state.myPeerId
    val subId = state.currentSubscriberCode
    val reply = if (isQuickReply) null else state.replyingToMessage
    val conv = state.conversations.firstOrNull { it.id == convId }
    val groupTitle = if (conv?.type == ConversationType.SWARM_GROUP) conv.title else ""
    val replyPreview = reply?.let { it.text.ifBlank { it.attachment?.fileName.orEmpty() }.take(60) }

    val targetPeerKey = if (conv?.type == ConversationType.DIRECT) {
      conv.peerId.takeIf { it.isNotBlank() }
    } else null

    val mentionedIds = if (conv?.type == ConversationType.SWARM_GROUP) {
      resolveMentionedPeerIds(text = text, members = conv.members, myPeerId = senderId)
    } else emptyList()

    val sentOverDc = webRtcEngine.sendChatMessage(
      id = id,
      conversationId = convId,
      senderId = senderId,
      senderName = senderName,
      subscriberId = subId,
      text = text,
      timestampMillis = now,
      replyToId = reply?.id,
      replyToSender = reply?.senderName,
      replyToPreview = replyPreview,
      targetPeerKey = targetPeerKey,
      mentionedPeerIds = mentionedIds,
    )
    mentionedIds.forEach { targetMentionPeerId ->
      webRtcEngine.sendMentionSignal(
        conversationId = convId,
        targetPeerId = targetMentionPeerId,
        senderId = senderId,
        senderName = senderName,
        messageId = id,
      )
    }

    val sentOverLan = dispatchTextOverSignaling(
      id = id,
      conversationId = convId,
      groupTitle = groupTitle,
      senderId = senderId,
      senderName = senderName,
      subscriberId = subId,
      text = text,
      timestampMillis = now,
      replyToId = reply?.id,
      replyToSender = reply?.senderName,
      replyToPreview = replyPreview,
    )
    val sentImmediately = sentOverDc || sentOverLan

    val msg = ChatMessage(
      id = id,
      conversationId = convId,
      senderId = senderId,
      senderName = senderName,
      subscriberId = subId,
      text = text,
      timestampMillis = now,
      isLocal = true,
      deliveryState = if (sentImmediately) MessageDeliveryState.SENT else MessageDeliveryState.SENDING,
      replyToId = reply?.id,
      replyToSender = reply?.senderName,
      replyToPreview = replyPreview,
      mentionedPeerIds = mentionedIds,
      expiryTimeMillis = computeExpiryForConversation(convId, now),
    )
    if (!isQuickReply) {
      pendingDraftMentions.clear()
      localTypingIdleJob?.cancel()
      localTypingIdleJob = null
      if (lastTypingSentAtMillis > 0L && lastTypingSentConvId.isNotBlank()) {
        sendTypingSignalForConversation(lastTypingSentConvId, isTyping = false)
        lastTypingSentAtMillis = 0L
        lastTypingSentConvId = ""
      }
      _uiState.update { it.copy(draftMessage = "", replyingToMessage = null, unreadAnchorMessageId = null) }
    }
    appendMessageToConversation(convId, msg, previewOverride = text)

    if (!sentImmediately) {
      pendingOutgoingQueue.add(
        QueuedOutgoingPayload.TextMessage(
          messageId = id,
          conversationId = convId,
          senderId = senderId,
          senderName = senderName,
          subscriberId = subId,
          text = text,
          timestampMillis = now,
          replyToId = reply?.id,
          replyToSender = reply?.senderName,
          replyToPreview = replyPreview,
          mentionedPeerIds = mentionedIds,
        )
      )
    }
    if (!sentOverDc) {
      ensureAutoPairingForConversation(convId)
    }
  }

  private fun resolveMentionedPeerIds(
    text: String,
    members: List<SwarmMember>,
    myPeerId: String,
  ): List<String> {
    val lowered = text.lowercase()
    val ids = linkedSetOf<String>()
    pendingDraftMentions.forEach { (nameLower, peerId) ->
      if (lowered.contains("@$nameLower") && !peerId.equals(myPeerId, ignoreCase = true)) {
        ids.add(peerId)
      }
    }
    members.forEach { member ->
      val cleanName = member.displayName.trim()
      if (cleanName.isNotEmpty() && lowered.contains("@${cleanName.lowercase()}")) {
        ids.add(member.peerId)
      }
    }
    return ids.toList()
  }

  private fun dispatchTextOverSignaling(
    id: String,
    conversationId: String,
    groupTitle: String,
    senderId: String,
    senderName: String,
    subscriberId: String,
    text: String,
    timestampMillis: Long,
    replyToId: String?,
    replyToSender: String?,
    replyToPreview: String?,
  ): Boolean {
    val state = _uiState.value
    val conv = state.conversations.firstOrNull { it.id == conversationId }
    val targetPeers = buildList {
      if (conv?.type == ConversationType.DIRECT && conv.peerId.isNotBlank()) {
        add(conv.peerId)
      } else if (conv?.type == ConversationType.SWARM_GROUP) {
        conv.members.forEach { member ->
          if (member.peerId.isNotBlank() && !member.peerId.equals(senderId, ignoreCase = true)) {
            add(member.peerId)
          }
        }
      }
      if (isEmpty() && state.signaling.activeRemotePeerId.isNotBlank()) {
        add(state.signaling.activeRemotePeerId)
      }
    }.distinct()

    var deliveredViaAny = false
    if (wsTransport.isConnected) {
      if (conv?.type == ConversationType.SWARM_GROUP && targetPeers.size > 1) {
        targetPeers.forEach { peerId ->
          if (wsTransport.sendChatMessage(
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
              targetPeerId = peerId,
            )
          ) {
            deliveredViaAny = true
          }
        }
      } else if (wsTransport.sendChatMessage(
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
          targetPeerId = targetPeers.firstOrNull().orEmpty(),
        )
      ) {
        deliveredViaAny = true
      }
    }
    if (localWsServer.hasConnectedClients()) {
      if (conv?.type == ConversationType.SWARM_GROUP && targetPeers.size > 1) {
        targetPeers.forEach { peerId ->
          if (localWsServer.sendChatMessage(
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
              targetPeerId = peerId,
            )
          ) {
            deliveredViaAny = true
          }
        }
      } else if (localWsServer.sendChatMessage(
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
          targetPeerId = targetPeers.firstOrNull().orEmpty(),
        )
      ) {
        deliveredViaAny = true
      }
    }
    if (meshSignaling.hasAnyConnectedRelay() && targetPeers.isNotEmpty()) {
      targetPeers.forEach { peerId ->
        val pubKey = meshTargetPublicKeys[peerId]
          ?: state.contacts.firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }?.publicKeyBase64
          ?: ""
        if (meshSignaling.sendChatMessage(
            targetPeerId = peerId,
            targetPublicKey = pubKey,
            id = id,
            conversationId = conversationId,
            groupTitle = groupTitle,
            subscriberId = subscriberId,
            text = text,
            timestampMillis = timestampMillis,
            replyToId = replyToId,
            replyToSender = replyToSender,
            replyToPreview = replyToPreview,
          )
        ) {
          deliveredViaAny = true
        }
      }
    }
    return deliveredViaAny
  }

  private fun applyMessageAck(
    conversationId: String,
    messageId: String,
    isRead: Boolean,
  ) {
    val targetState = if (isRead) MessageDeliveryState.READ else MessageDeliveryState.DELIVERED
    var changed = false
    _uiState.update { state ->
      changed = false
      val convId = conversationId.takeIf { it.isNotBlank() && state.messagesByConversation.containsKey(it) }
        ?: state.messagesByConversation.entries.firstOrNull { (_, msgs) ->
          msgs.any { it.id == messageId }
        }?.key
        ?: return@update state
      val list = state.messagesByConversation[convId].orEmpty()
      if (list.isEmpty()) return@update state
      val updated = list.map { m ->
        if (m.id == messageId && targetState.rank > m.deliveryState.rank) {
          changed = true
          m.copy(deliveryState = targetState)
        } else m
      }
      if (!changed) state else state.copy(messagesByConversation = state.messagesByConversation + (convId to updated))
    }
    if (changed) persistWorkspaceAsync()
  }

  private fun sendMessageAckSignals(
    conversationId: String,
    messageId: String,
    targetPeerId: String,
    isRead: Boolean,
  ) {
    val state = _uiState.value
    val specificSlotKey = targetPeerId.takeIf { it.isNotBlank() && webRtcEngine.isPeerDataChannelOpen(it) }
    webRtcEngine.sendMessageAck(
      conversationId = conversationId,
      messageId = messageId,
      isRead = isRead,
      targetPeerKey = specificSlotKey,
    )
    if (wsTransport.isConnected || state.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
      wsTransport.sendMessageAck(
        conversationId = conversationId,
        messageId = messageId,
        isRead = isRead,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
      )
    }
    if (localWsServer.hasConnectedClients()) {
      localWsServer.sendMessageAck(
        conversationId = conversationId,
        messageId = messageId,
        isRead = isRead,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
      )
    }
    if (targetPeerId.isNotBlank() && meshSignaling.hasAnyConnectedRelay()) {
      val pubKey = meshTargetPublicKeys[targetPeerId]
        ?: state.contacts.firstOrNull { it.peerId.equals(targetPeerId, ignoreCase = true) }?.publicKeyBase64
        ?: ""
      meshSignaling.sendMessageAck(
        targetPeerId = targetPeerId,
        targetPublicKey = pubKey,
        conversationId = conversationId,
        messageId = messageId,
        isRead = isRead,
      )
    }
  }

  fun toggleReaction(messageId: String, emoji: String) {
    val state = _uiState.value
    val convId = state.activeConversationId
      ?: state.callState.activeCallConversationId.takeIf { state.callState.isInCall && it.isNotBlank() }
      ?: state.messagesByConversation.entries.firstOrNull { (_, msgs) -> msgs.any { it.id == messageId } }?.key
      ?: return
    val myId = state.myPeerId.ifBlank { "local" }
    val conv = state.conversations.firstOrNull { it.id == convId }
    val targetPeerKey = if (conv?.type == ConversationType.DIRECT) {
      conv.peerId.takeIf { it.isNotBlank() }
    } else null

    val isAdded = applyReactionLocally(convId, messageId, emoji, myId) ?: return
    val actionStr = if (isAdded) "add" else "remove"
    val eventId = UUID.randomUUID().toString()

    webRtcEngine.sendReaction(
      conversationId = convId,
      messageId = messageId,
      emoji = emoji,
      reactorId = myId,
      action = actionStr,
      eventId = eventId,
      targetPeerKey = targetPeerKey,
    )

    val targetPeers = buildList {
      if (conv?.type == ConversationType.DIRECT && conv.peerId.isNotBlank()) {
        add(conv.peerId)
      } else if (conv?.type == ConversationType.SWARM_GROUP) {
        conv.members.forEach { member ->
          if (member.peerId.isNotBlank() && !member.peerId.equals(myId, ignoreCase = true)) {
            add(member.peerId)
          }
        }
      }
      if (isEmpty() && state.signaling.activeRemotePeerId.isNotBlank()) {
        add(state.signaling.activeRemotePeerId)
      }
    }.distinct()

    if (wsTransport.isConnected) {
      if (conv?.type == ConversationType.SWARM_GROUP && targetPeers.size > 1) {
        targetPeers.forEach { peerId ->
          wsTransport.sendReaction(convId, messageId, emoji, myId, action = actionStr, eventId = eventId, targetPeerId = peerId)
        }
      } else {
        wsTransport.sendReaction(convId, messageId, emoji, myId, action = actionStr, eventId = eventId, targetPeerId = targetPeers.firstOrNull().orEmpty())
      }
    }
    if (localWsServer.hasConnectedClients()) {
      if (conv?.type == ConversationType.SWARM_GROUP && targetPeers.size > 1) {
        targetPeers.forEach { peerId ->
          localWsServer.sendReaction(convId, messageId, emoji, myId, action = actionStr, eventId = eventId, targetPeerId = peerId)
        }
      } else {
        localWsServer.sendReaction(convId, messageId, emoji, myId, action = actionStr, eventId = eventId, targetPeerId = targetPeers.firstOrNull().orEmpty())
      }
    }
    if (meshSignaling.hasAnyConnectedRelay() && targetPeers.isNotEmpty()) {
      targetPeers.forEach { peerId ->
        val pubKey = meshTargetPublicKeys[peerId]
          ?: state.contacts.firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }?.publicKeyBase64
          ?: ""
        meshSignaling.sendReaction(
          targetPeerId = peerId,
          targetPublicKey = pubKey,
          conversationId = convId,
          messageId = messageId,
          emoji = emoji,
          reactorId = myId,
          action = actionStr,
          eventId = eventId,
        )
      }
    }
  }

  private fun applyIncomingReaction(
    conversationId: String,
    messageId: String,
    emoji: String,
    reactorId: String,
    action: String,
    eventId: String,
  ) {
    if (messageId.isBlank() || emoji.isBlank()) return
    val normalizedReactorId = reactorId.ifBlank { "remote" }
    val now = System.currentTimeMillis()
    if (processedReactionEvents.size > 512) {
      processedReactionEvents.entries.removeIf { now - it.value > 60_000L }
      if (processedReactionEvents.size > 512) processedReactionEvents.clear()
    }
    if (eventId.isNotBlank()) {
      val prev = processedReactionEvents.putIfAbsent("ev:$eventId", now)
      if (prev != null) return
    } else {
      val burstKey = "legacy:$messageId|$emoji|$normalizedReactorId"
      val prevTs = processedReactionEvents.put(burstKey, now)
      if (prevTs != null && (now - prevTs) < 4_000L) {
        return
      }
    }
    val explicitAdd = when (action.lowercase()) {
      "add" -> true
      "remove" -> false
      else -> null
    }
    applyReactionLocally(
      conversationId = conversationId,
      messageId = messageId,
      emoji = emoji,
      reactorId = normalizedReactorId,
      explicitAdd = explicitAdd,
    )
  }

  private fun applyReactionLocally(
    conversationId: String,
    messageId: String,
    emoji: String,
    reactorId: String,
    explicitAdd: Boolean? = null,
  ): Boolean? {
    if (messageId.isBlank() || emoji.isBlank()) return null
    val normalizedReactorId = reactorId.ifBlank { "remote" }
    var changed = false
    var resultAdded: Boolean? = null
    _uiState.update { state ->
      changed = false
      resultAdded = null
      val targetConvId = conversationId
        .takeIf { id -> id.isNotBlank() && state.messagesByConversation[id]?.any { it.id == messageId } == true }
        ?: state.messagesByConversation.entries.firstOrNull { (_, msgs) ->
          msgs.any { it.id == messageId }
        }?.key
        ?: return@update state
      val list = state.messagesByConversation[targetConvId].orEmpty()
      val updated = list.map { msg ->
        if (msg.id == messageId) {
          val map = msg.reactions.toMutableMap()
          val current = map[emoji].orEmpty().toMutableList()
          val alreadyExists = normalizedReactorId in current
          val shouldAdd = explicitAdd ?: !alreadyExists
          resultAdded = shouldAdd
          if (shouldAdd && !alreadyExists) {
            current.add(normalizedReactorId)
            changed = true
          } else if (!shouldAdd && alreadyExists) {
            current.remove(normalizedReactorId)
            changed = true
          }
          if (current.isEmpty()) map.remove(emoji) else map[emoji] = current.toList()
          if (changed) msg.copy(reactions = map.toMap()) else msg
        } else msg
      }
      if (!changed) state else state.copy(messagesByConversation = state.messagesByConversation + (targetConvId to updated))
    }
    if (changed) {
      persistWorkspaceAsync()
    }
    return resultAdded
  }

  fun sendFileAttachment(uri: Uri, isViewOnce: Boolean = false) {
    val state = _uiState.value
    val convId = state.activeConversationId
      ?: state.callState.activeCallConversationId.takeIf { state.callState.isInCall && it.isNotBlank() }
      ?: return
    engineScope.launch(Dispatchers.IO) {
      val result = workspaceRepo.copyUriToLocalAttachment(uri) ?: run {
        setStatusBanner(
          if (isEnglish()) "Could not read selected file or it exceeds 20 MB limit"
          else "تعذر قراءة الملف المحدد أو يتجاوز الحد الأقصى (20 ميجابايت)"
        )
        return@launch
      }
      val (info, bytes) = result
      val effectiveViewOnce = isViewOnce && info.mimeType.startsWith("image/")
      val msgId = UUID.randomUUID().toString()
      val now = System.currentTimeMillis()
      val sentMetaOverDc = webRtcEngine.sendFileMetadataOffer(
        messageId = msgId,
        conversationId = convId,
        senderId = _uiState.value.myPeerId,
        senderName = _uiState.value.displayName,
        fileId = info.id,
        fileName = info.fileName,
        mimeType = info.mimeType,
        sizeBytes = info.sizeBytes,
        isVoiceNote = false,
        durationSeconds = 0L,
        timestampMillis = now,
        targetPeerKey = directTargetPeerKey(convId),
        isViewOnce = effectiveViewOnce,
      )
      val msg = ChatMessage(
        id = msgId,
        conversationId = convId,
        senderId = _uiState.value.myPeerId,
        senderName = _uiState.value.displayName,
        text = if (effectiveViewOnce) {
          if (isEnglish()) "View once photo" else "صورة تُعرض لمرة واحدة"
        } else info.fileName,
        timestampMillis = now,
        isLocal = true,
        deliveryState = if (sentMetaOverDc) MessageDeliveryState.SENT else MessageDeliveryState.SENDING,
        attachment = info.copy(
          isDownloaded = true,
          senderPeerId = _uiState.value.myPeerId,
          isViewOnce = effectiveViewOnce,
          isOpened = false,
        ),
        expiryTimeMillis = computeExpiryForConversation(convId, now),
      )
      appendMessageToConversation(
        convId,
        msg,
        previewOverride = if (effectiveViewOnce) {
          if (isEnglish()) "Photo (View once)" else "صورة (عرض لمرة واحدة)"
        } else {
          if (isEnglish()) "Attachment: ${info.fileName}" else "مرفق: ${info.fileName}"
        },
      )
      if (!sentMetaOverDc) {
        pendingOutgoingQueue.add(
          QueuedOutgoingPayload.AttachmentMessage(
            messageId = msgId,
            conversationId = convId,
            senderId = _uiState.value.myPeerId,
            senderName = _uiState.value.displayName,
            fileId = info.id,
            fileName = info.fileName,
            mimeType = info.mimeType,
            sizeBytes = info.sizeBytes,
            bytes = bytes,
            isVoiceNote = false,
            durationSeconds = 0L,
            timestampMillis = now,
            isViewOnce = effectiveViewOnce,
          )
        )
        ensureAutoPairingForConversation(convId)
      }
    }
  }

  fun downloadAttachment(conversationId: String, attachment: AttachmentInfo) {
    if (attachment.isOpened || attachment.isDownloaded || attachment.isDownloading) return
    _uiState.update { state ->
      val updatedMsgs = state.messagesByConversation[conversationId].orEmpty().map { m ->
        if (m.attachment?.id == attachment.id) {
          m.copy(attachment = m.attachment.copy(isDownloading = true))
        } else m
      }
      state.copy(messagesByConversation = state.messagesByConversation + (conversationId to updatedMsgs))
    }
    val requested = webRtcEngine.requestFileDownload(
      fileId = attachment.id,
      senderPeerId = attachment.senderPeerId,
    )
    if (!requested) {
      ensureAutoPairingForConversation(conversationId)
      _uiState.update { state ->
        val updatedMsgs = state.messagesByConversation[conversationId].orEmpty().map { m ->
          if (m.attachment?.id == attachment.id) {
            m.copy(attachment = m.attachment.copy(isDownloading = false))
          } else m
        }
        state.copy(messagesByConversation = state.messagesByConversation + (conversationId to updatedMsgs))
      }
      setStatusBanner(
        if (isEnglish()) "Peer is offline; reconnect to download ${attachment.fileName}"
        else "الطرف الآخر غير متصل حالياً لتنزيل ${attachment.fileName}"
      )
    }
  }

  fun startVoiceRecording() {
    refreshMediaPermissions()
    if (!_uiState.value.mediaAccess.hasAudioPermission) {
      _uiState.update { state ->
        state.copy(
          mediaAccess = state.mediaAccess.copy(
            mediaNoticeArabic = if (isEnglish()) {
              "Grant microphone permission to record voice notes."
            } else {
              "يرجى منح إذن الميكروفون لتسجيل الرسائل الصوتية. الدردشة النصية وإرسال الملفات متاحان."
            }
          )
        )
      }
      return
    }
    voicePlayer.stop()
    _uiState.update { it.copy(playingAttachmentId = null) }
    if (_uiState.value.callState.isInCall) {
      webRtcEngine.pauseCallAudioForVoiceNote(true)
    }
    voiceRecorder.start().onSuccess {
      _uiState.update { it.copy(voiceRecording = VoiceRecordingState(isRecording = true, elapsedSeconds = 0L)) }
      voiceRecTimerJob?.cancel()
      voiceRecTimerJob = engineScope.launch {
        while (isActive) {
          delay(1000L)
          _uiState.update { state ->
            state.copy(
              voiceRecording = state.voiceRecording.copy(
                elapsedSeconds = state.voiceRecording.elapsedSeconds + 1L
              )
            )
          }
        }
      }
    }.onFailure { err ->
      if (_uiState.value.callState.isInCall) {
        webRtcEngine.pauseCallAudioForVoiceNote(false)
      }
      setStatusBanner(
        if (isEnglish()) "Failed to start recording: ${err.localizedMessage ?: "Unsupported"}"
        else "تعذر بدء تسجيل الصوت: ${err.localizedMessage ?: "غير مدعوم"}"
      )
    }
  }

  fun cancelVoiceRecording() {
    voiceRecTimerJob?.cancel()
    voiceRecorder.stopAndDiscard()
    if (_uiState.value.callState.isInCall) {
      webRtcEngine.pauseCallAudioForVoiceNote(false)
    }
    _uiState.update { it.copy(voiceRecording = VoiceRecordingState()) }
  }

  fun stopAndSendVoiceNote() {
    voiceRecTimerJob?.cancel()
    val convId = _uiState.value.activeConversationId
    val recorded = voiceRecorder.stopAndGetFile()
    if (_uiState.value.callState.isInCall) {
      webRtcEngine.pauseCallAudioForVoiceNote(false)
    }
    _uiState.update { it.copy(voiceRecording = VoiceRecordingState()) }
    if (convId == null) return
    if (recorded == null) {
      setStatusBanner(if (isEnglish()) "Voice recording was empty or failed" else "تعذر حفظ الرسالة الصوتية أو كان الملف فارغاً")
      return
    }

    val (file, durationSec) = recorded
    engineScope.launch(Dispatchers.IO) {
      val bytes = runCatching {
        val data = file.readBytes()
        runCatching { file.delete() }
        data
      }.getOrDefault(ByteArray(0))
      if (bytes.isEmpty()) {
        setStatusBanner(if (isEnglish()) "Recorded audio file is empty" else "الملف الصوتي المسجل فارغ")
        return@launch
      }
      val fileId = UUID.randomUUID().toString()
      val savedInfo = workspaceRepo.saveReceivedAttachmentBytes(
        id = fileId,
        fileName = file.name,
        mimeType = "audio/mp4",
        bytes = bytes,
        isVoiceNote = true,
        durationSeconds = durationSec,
      )
      android.util.Log.d("VoiceTest", "Saved local voice note path=${savedInfo.localPathOrUri}, size=${bytes.size}")
      val msgId = UUID.randomUUID().toString()
      val now = System.currentTimeMillis()
      val sentOverDc = webRtcEngine.sendFileOverDataChannel(
        messageId = msgId,
        conversationId = convId,
        senderId = _uiState.value.myPeerId,
        senderName = _uiState.value.displayName,
        fileId = savedInfo.id,
        fileName = savedInfo.fileName,
        mimeType = savedInfo.mimeType,
        bytes = bytes,
        isVoiceNote = true,
        durationSeconds = durationSec,
        timestampMillis = now,
        targetPeerKey = directTargetPeerKey(convId),
      )
      val msg = ChatMessage(
        id = msgId,
        conversationId = convId,
        senderId = _uiState.value.myPeerId,
        senderName = _uiState.value.displayName,
        text = if (isEnglish()) "Voice message" else "رسالة صوتية",
        timestampMillis = now,
        isLocal = true,
        deliveryState = if (sentOverDc) MessageDeliveryState.SENT else MessageDeliveryState.SENDING,
        attachment = savedInfo,
        expiryTimeMillis = computeExpiryForConversation(convId, now),
      )
      appendMessageToConversation(
        convId,
        msg,
        previewOverride = if (isEnglish()) "Voice message (${durationSec}s)" else "رسالة صوتية (${durationSec} ث)",
      )
      if (!sentOverDc) {
        pendingOutgoingQueue.add(
          QueuedOutgoingPayload.AttachmentMessage(
            messageId = msgId,
            conversationId = convId,
            senderId = _uiState.value.myPeerId,
            senderName = _uiState.value.displayName,
            fileId = savedInfo.id,
            fileName = savedInfo.fileName,
            mimeType = savedInfo.mimeType,
            sizeBytes = bytes.size.toLong(),
            bytes = bytes,
            isVoiceNote = true,
            durationSeconds = durationSec,
            timestampMillis = now,
          )
        )
        ensureAutoPairingForConversation(convId)
      }
    }
  }

  fun togglePlayAttachment(attachment: AttachmentInfo) {
    if (_uiState.value.playingAttachmentId == attachment.id) {
      voicePlayer.stop()
      if (_uiState.value.callState.isInCall) {
        webRtcEngine.pauseCallAudioForVoiceNote(false)
      }
      _uiState.update { it.copy(playingAttachmentId = null) }
      return
    }
    val localPath = attachment.localPathOrUri.trim()
    android.util.Log.d("VoiceTest", "togglePlayAttachment id=${attachment.id} path=$localPath")
    if (localPath.isBlank()) {
      setStatusBanner(if (isEnglish()) "Voice file path is missing" else "مسار الملف الصوتي غير متاح بعد")
      return
    }
    if (_uiState.value.callState.isInCall) {
      webRtcEngine.pauseCallAudioForVoiceNote(true)
    }
    _uiState.update { it.copy(playingAttachmentId = attachment.id) }
    voicePlayer.play(
      path = localPath,
      onComplete = {
        if (_uiState.value.callState.isInCall) {
          webRtcEngine.pauseCallAudioForVoiceNote(false)
        }
        _uiState.update { it.copy(playingAttachmentId = null) }
      },
      onError = {
        if (_uiState.value.callState.isInCall) {
          webRtcEngine.pauseCallAudioForVoiceNote(false)
        }
        _uiState.update { it.copy(playingAttachmentId = null) }
        setStatusBanner(if (isEnglish()) "Could not play audio clip" else "تعذر تشغيل المقطع الصوتي")
      },
    )
  }

  private fun handleInboundSignalingChatMessage(
    id: String,
    conversationId: String,
    groupTitle: String,
    senderId: String,
    senderName: String,
    senderPublicKey: String,
    subscriberId: String,
    text: String,
    timestampMillis: Long,
    replyToId: String?,
    replyToSender: String?,
    replyToPreview: String?,
  ) {
    val state = _uiState.value
    if (senderId.isNotBlank() && senderId.equals(state.myPeerId, ignoreCase = true)) return
    val isBlocked = senderId.isNotBlank() && state.blockedPeers.any {
      it.peerId.equals(senderId, ignoreCase = true)
    }
    if (isBlocked) return

    val isAuthorized = senderId.isBlank() || state.contacts.any {
      it.peerId.equals(senderId, ignoreCase = true) && it.isTrusted
    }
    if (state.strictAuthorizedOnly && !isAuthorized) {
      setStatusBanner(
        if (isEnglish()) "Blocked message from unauthorized ID: ${DecentralizedIdentityCrypto.shortPeerId(senderId)}"
        else "تم حجب رسالة واردة من معرّف غير مصرح به: ${DecentralizedIdentityCrypto.shortPeerId(senderId)}"
      )
      return
    }

    if (senderId.isNotBlank() && senderPublicKey.isNotBlank()) {
      meshTargetPublicKeys[senderId] = senderPublicKey
    }
    if (senderId.isNotBlank()) {
      upsertContactImmediateAndPersist(
        peer = DecentralizedPeer(
          peerId = senderId,
          displayName = senderName.ifBlank { if (isEnglish()) "Connected Peer" else "طرف متصل" },
          publicKeyBase64 = senderPublicKey,
          isTrusted = true,
          presence = PresenceStatus.ONLINE,
        ),
        isAutoAdd = true,
      )
    }

    val targetConvId = resolveInboundConversation(
      suggestedConvId = conversationId,
      senderId = senderId,
      senderName = senderName,
      groupTitle = groupTitle,
    )
    val msg = ChatMessage(
      id = id,
      conversationId = targetConvId,
      senderId = senderId,
      senderName = senderName.ifBlank { if (isEnglish()) "Connected Peer" else "طرف متصل" },
      subscriberId = subscriberId,
      text = text,
      timestampMillis = timestampMillis,
      isLocal = false,
      deliveryState = MessageDeliveryState.DELIVERED,
      replyToId = replyToId,
      replyToSender = replyToSender,
      replyToPreview = replyToPreview,
      expiryTimeMillis = computeExpiryForConversation(targetConvId, System.currentTimeMillis()),
    )
    appendMessageToConversation(targetConvId, msg, previewOverride = text)
    if (senderId.isNotBlank() && !webRtcEngine.isPeerDataChannelOpen(senderId)) {
      ensureAutoPairingForConversation(targetConvId)
    }
  }

  private fun resolveInboundConversation(
    suggestedConvId: String,
    senderId: String,
    senderName: String,
    groupTitle: String = "",
  ): String {
    val existingSwarm = _uiState.value.conversations.firstOrNull {
      it.id == suggestedConvId && it.type == ConversationType.SWARM_GROUP
    }
    if (existingSwarm != null) {
      if (senderId.isNotBlank() && existingSwarm.members.none { it.peerId.equals(senderId, ignoreCase = true) }) {
        _uiState.update { state ->
          state.copy(
            conversations = state.conversations.map { conv ->
              if (conv.id == existingSwarm.id) {
                conv.copy(
                  members = conv.members + SwarmMember(
                    peerId = senderId,
                    displayName = senderName.ifBlank { "Swarm Member" },
                    presence = PresenceStatus.ONLINE,
                  )
                )
              } else conv
            }
          )
        }
      }
      return existingSwarm.id
    }
    if (suggestedConvId.startsWith("swarm_") || suggestedConvId.startsWith("cell_")) {
      val myId = _uiState.value.myPeerId
      val myName = _uiState.value.displayName.ifBlank { if (isEnglish()) "Me" else "أنا" }
      val members = buildList {
        if (myId.isNotBlank()) {
          add(SwarmMember(peerId = myId, displayName = myName, isAdmin = true, presence = _uiState.value.presence))
        }
        if (senderId.isNotBlank() && !senderId.equals(myId, ignoreCase = true)) {
          add(SwarmMember(peerId = senderId, displayName = senderName.ifBlank { "Member" }, presence = PresenceStatus.ONLINE))
        }
      }
      val newSwarm = ConversationThread(
        id = suggestedConvId,
        type = ConversationType.SWARM_GROUP,
        title = groupTitle.ifBlank {
          if (suggestedConvId.startsWith("cell_")) "خلية: ${suggestedConvId.removePrefix("cell_")}" else "مجموعة Swarm"
        },
        cellKey = if (suggestedConvId.startsWith("cell_")) suggestedConvId.removePrefix("cell_") else "",
        members = members,
        lastMessagePreview = "",
        lastTimestampMillis = System.currentTimeMillis(),
      )
      _uiState.update { state ->
        if (state.conversations.any { it.id == suggestedConvId }) state
        else state.copy(conversations = listOf(newSwarm) + state.conversations)
      }
      return suggestedConvId
    }
    val peerKey = senderId.ifBlank { "peer_${senderName.hashCode()}" }
    return ensureDirectConversation(peerKey, senderName.ifBlank { "Connected Peer" }, PresenceStatus.ONLINE)
  }

  private fun ensureDirectConversation(
    peerId: String,
    displayName: String,
    presence: PresenceStatus,
    alias: String = "",
    avatarBase64: String? = null,
  ): String {
    val normalized = peerId.trim().lowercase()
    val convId = "dm_$normalized"
    val existing = _uiState.value.conversations.firstOrNull { it.id == convId }
    if (existing == null) {
      val thread = ConversationThread(
        id = convId,
        type = ConversationType.DIRECT,
        title = displayName,
        peerId = normalized,
        alias = alias,
        presence = presence,
        lastMessagePreview = if (isEnglish()) "Encrypted P2P chat" else "محادثة مباشرة مشفرة P2P",
        lastTimestampMillis = System.currentTimeMillis(),
      )
      _uiState.update { state ->
        state.copy(conversations = listOf(thread) + state.conversations)
      }
    } else {
      _uiState.update { state ->
        state.copy(
          conversations = state.conversations.map {
            if (it.id == convId) {
              it.copy(
                title = displayName.ifBlank { it.title },
                presence = presence,
                alias = alias.ifBlank { it.alias },
              )
            } else it
          }
        )
      }
    }
    val curState = _uiState.value
    val isBlocked = curState.blockedPeers.any { it.peerId.equals(normalized, ignoreCase = true) }
    val isTrusted = curState.contacts.any { it.peerId.equals(normalized, ignoreCase = true) && it.isTrusted }
    if (!isBlocked && (!curState.strictAuthorizedOnly || isTrusted)) {
      upsertContactImmediateAndPersist(
        peer = DecentralizedPeer(
          peerId = normalized,
          displayName = displayName,
          alias = alias,
          isTrusted = true,
          presence = presence,
          avatarBase64 = avatarBase64,
        ),
        isAutoAdd = true,
      )
    }
    return convId
  }

  private fun updatePeerPresence(peerKeyOrId: String, presence: PresenceStatus) {
    val normalized = peerKeyOrId.trim().lowercase()
    if (normalized.isBlank() || normalized == WebRtcEngine.DEFAULT_PEER_KEY) return
    _uiState.update { state ->
      val updatedConversations = state.conversations.map { conv ->
        when {
          conv.type == ConversationType.DIRECT &&
            (conv.peerId.equals(normalized, ignoreCase = true) || conv.id == "dm_$normalized") -> {
            if (conv.presence != presence) conv.copy(presence = presence) else conv
          }
          conv.type == ConversationType.SWARM_GROUP &&
            conv.members.any { it.peerId.equals(normalized, ignoreCase = true) } -> {
            conv.copy(
              members = conv.members.map { m ->
                if (m.peerId.equals(normalized, ignoreCase = true) && m.presence != presence) {
                  m.copy(presence = presence)
                } else m
              }
            )
          }
          else -> conv
        }
      }
      val updatedContacts = state.contacts.map { c ->
        if (c.peerId.equals(normalized, ignoreCase = true) && c.presence != presence) {
          c.copy(presence = presence)
        } else c
      }
      state.copy(conversations = updatedConversations, contacts = updatedContacts)
    }
  }

  private fun appendMessageToConversation(
    conversationId: String,
    message: ChatMessage,
    previewOverride: String? = null,
  ) {
    var wasAdded = false
    var shouldAlertStatusBar = false
    var shouldShowInAppBanner = false
    var isVisibleInChatNow = false
    var targetConvTitle = ""
    var isGroupConv = false
    var isConvMuted = false
    val previewText = previewOverride ?: message.text
    val foregroundNow = isAppInForeground

    _uiState.update { state ->
      wasAdded = false
      val currentList = state.messagesByConversation[conversationId].orEmpty()
      if (currentList.any { it.id == message.id }) {
        return@update state
      }
      wasAdded = true
      val isVisibleInChat = foregroundNow &&
        state.activeConversationId == conversationId &&
        !state.callState.isInCall &&
        !state.showSettingsModal &&
        !state.showConnectionSheet
      isVisibleInChatNow = isVisibleInChat

      val storedMessage = if (!message.isLocal && !message.isSystem) {
        message.copy(
          deliveryState = if (isVisibleInChat) MessageDeliveryState.READ else MessageDeliveryState.DELIVERED
        )
      } else {
        message
      }
      val updatedList = currentList + storedMessage

      val targetConv = state.conversations.firstOrNull { it.id == conversationId }
      targetConvTitle = if (targetConv?.type == ConversationType.SWARM_GROUP) targetConv.title else message.senderName
      isGroupConv = targetConv?.type == ConversationType.SWARM_GROUP
      isConvMuted = targetConv?.isMuted == true
      val isNotifiable = state.isUnlocked && !message.isLocal && !message.isSystem && !isConvMuted
      shouldAlertStatusBar = isNotifiable && !isVisibleInChat
      shouldShowInAppBanner = isNotifiable && foregroundNow && !isVisibleInChat

      val updatedConvs = state.conversations.map { conv ->
        if (conv.id == conversationId) {
          conv.copy(
            lastMessagePreview = previewText,
            lastTimestampMillis = message.timestampMillis,
            unreadCount = when {
              message.isLocal -> 0
              isVisibleInChat -> conv.unreadCount
              else -> conv.unreadCount + 1
            },
          )
        } else conv
      }.sortedByDescending { it.lastTimestampMillis }

      val nextBanner = if (shouldShowInAppBanner) {
        InAppMessageBanner(
          id = message.id,
          conversationId = conversationId,
          title = targetConvTitle.ifBlank { message.senderName },
          senderName = message.senderName,
          preview = previewText,
          isGroup = isGroupConv,
          timestampMillis = message.timestampMillis,
        )
      } else state.activeMessageBanner

      state.copy(
        conversations = updatedConvs,
        messagesByConversation = state.messagesByConversation + (conversationId to updatedList),
        activeMessageBanner = nextBanner,
      )
    }

    if (!wasAdded) return

    if (!message.isLocal && !message.isSystem) {
      sendMessageAckSignals(
        conversationId = conversationId,
        messageId = message.id,
        targetPeerId = message.senderId,
        isRead = isVisibleInChatNow,
      )
    }

    if (shouldAlertStatusBar) {
      val stateSnapshot = _uiState.value
      notificationAdapter.notifyIncomingMessage(
        senderName = message.senderName,
        groupTitle = if (isGroupConv) targetConvTitle else null,
        preview = previewText,
        conversationId = conversationId,
        settings = stateSnapshot.notificationSettings,
        isAppInForeground = foregroundNow,
        language = stateSnapshot.appLanguage,
      )
    }
    if (shouldShowInAppBanner) {
      bannerDismissJob?.cancel()
      bannerDismissJob = engineScope.launch {
        delay(6000L)
        _uiState.update { state ->
          if (state.activeMessageBanner?.id == message.id) state.copy(activeMessageBanner = null) else state
        }
      }
    }
    persistWorkspaceAsync()
  }

  private fun appendSystemEvent(conversationId: String, text: String) {
    val msg = ChatMessage(
      id = UUID.randomUUID().toString(),
      conversationId = conversationId,
      senderId = _uiState.value.myPeerId,
      senderName = if (isEnglish()) "Swarm Log" else "سجل Swarm",
      text = text,
      timestampMillis = System.currentTimeMillis(),
      isLocal = false,
      isSystem = true,
    )
    appendMessageToConversation(conversationId, msg, previewOverride = text)
  }

  fun startAudioCallForActiveConversation() {
    initiateOutgoingCall(isVideo = false)
  }

  fun startVideoCallForActiveConversation() {
    initiateOutgoingCall(isVideo = true)
  }

  // ✅ FIX #6: المتصل هو المبادر
  private fun initiateOutgoingCall(isVideo: Boolean) {
    val state = _uiState.value
    if (state.callState.lifecycleState != CallLifecycleState.IDLE) {
      setStatusBanner(if (isEnglish()) "A call is already active" else "يوجد اتصال أو رنين جارٍ بالفعل")
      return
    }
    val convId = state.activeConversationId ?: return
    val conv = state.conversations.firstOrNull { it.id == convId }
    val isGroup = conv?.type == ConversationType.SWARM_GROUP
    val title = conv?.title.orEmpty().ifBlank { state.callState.remotePeerName.ifBlank { if (isEnglish()) "Peer" else "الطرف الآخر" } }
    val primaryPeerId = if (isGroup) "" else conv?.peerId.orEmpty().ifBlank { state.callState.remotePeerId }
    val callId = UUID.randomUUID().toString()

    isCurrentCallInitiator = true

    val hasExternalSignaling = meshSignaling.hasAnyConnectedRelay() ||
      wsTransport.isConnected ||
      localWsServer.hasConnectedClients() ||
      (primaryPeerId.isNotBlank() && (
        state.lanDiscoveredPeers.any { it.peerId.equals(primaryPeerId, ignoreCase = true) } ||
          !state.contacts.firstOrNull { it.peerId.equals(primaryPeerId, ignoreCase = true) }?.lastKnownLanIp.isNullOrBlank()
        ))
    val targetResetKey = if (isGroup) null else primaryPeerId.takeIf { it.isNotBlank() && it != WebRtcEngine.DEFAULT_PEER_KEY }
    val dcOpenForTarget = !isGroup && primaryPeerId.isNotBlank() && webRtcEngine.isPeerDataChannelOpen(primaryPeerId)
    if (hasExternalSignaling || !dcOpenForTarget) {
      if (targetResetKey != null) {
        autoPairingInFlight.remove(targetResetKey)
      } else {
        autoPairingInFlight.clear()
      }
    }
    webRtcEngine.upnpPortMapper.ensurePortMappedAsync()
    outgoingCallTargets.clear()
    acceptedCallPeers.clear()

    val defaultSpeaker = isVideo

    val participants = buildInitialParticipants(
      conv = conv,
      peerId = primaryPeerId,
      title = title,
      audioActive = false,
      videoActive = false,
    )

    _uiState.update { current ->
      current.copy(
        currentVideoQuality = VideoQuality.AUTO,
        callState = CallState(
          lifecycleState = CallLifecycleState.CALLING,
          isInCall = true,
          isGroupCall = isGroup,
          groupTitle = if (isGroup) title else "",
          pendingCallId = callId,
          requestedVideoCall = isVideo,
          statusText = if (isEnglish()) "Calling... waiting for answer" else "جاري الاتصال... في انتظار الرد",
          isAudioActive = false,
          isVideoActive = false,
          isMicMuted = false,
          isCameraEnabled = isVideo,
          isSpeakerOn = defaultSpeaker,
          videoQualityMode = VideoQualityMode.AUTO,
          remotePeerName = title,
          remotePeerId = primaryPeerId,
          activeCallConversationId = convId,
          callDurationSeconds = 0L,
          participants = participants,
          activeSpeakerId = participants.firstOrNull { !it.isLocal }?.peerId.orEmpty(),
        ),
        incomingCallPrompt = null,
      )
    }

    val myId = state.myPeerId
    val myName = state.displayName.ifBlank { "Kaiba Cell" }
    val groupTitle = if (isGroup) title else ""
    val initialRoster = buildRosterFromCurrentCall(includeLocalAsJoined = true)

    if (isGroup && conv != null) {
      val remoteMembers = conv.members.filter { it.peerId.isNotBlank() && !it.peerId.equals(myId, ignoreCase = true) }
      remoteMembers.forEach { member ->
        outgoingCallTargets[member.peerId] = isVideo
        peerOfferConversationMap[member.peerId] = convId
        val contact = state.contacts.firstOrNull { it.peerId.equals(member.peerId, ignoreCase = true) }
        contact?.publicKeyBase64?.takeIf { it.isNotBlank() }?.let { pubKey ->
          meshTargetPublicKeys[member.peerId] = pubKey
        }
      }
    } else if (primaryPeerId.isNotBlank()) {
      outgoingCallTargets[primaryPeerId] = isVideo
      peerOfferConversationMap[primaryPeerId] = convId
    }

    engineScope.launch(mediaDispatcher) {
      if (hasExternalSignaling || !dcOpenForTarget) {
        webRtcEngine.resetForNewCall(targetResetKey)
      } else {
        webRtcEngine.resetUnhealthyPeerSessions()
        webRtcEngine.stopVideo()
        webRtcEngine.stopAudio()
        webRtcEngine.setCallMediaAllowed(false)
      }
      webRtcEngine.setVideoQualityMode(VideoQualityMode.AUTO)
      // المتصل يقوم بتفعيل الفيديو قبل إنشاء الـ Offer لضمان تفاوض SDP صحيح مع الطرف الآخر
      if (isVideo) {
        refreshMediaPermissions()
        val media = _uiState.value.mediaAccess
        if (media.hasCameraPermission && media.hasCameraHardware) {
          val started = webRtcEngine.startVideo(
            renegotiate = false,
            quality = _uiState.value.currentVideoQuality,
          )
          if (started) {
            _uiState.update { current ->
              if (current.callState.pendingCallId != callId) current else {
                val updatedParticipants = current.callState.participants.map { p ->
                  if (p.isLocal) p.copy(isVideoActive = true) else p
                }
                current.copy(
                  callState = current.callState.copy(
                    isVideoActive = true,
                    isCameraEnabled = true,
                    participants = updatedParticipants,
                  )
                )
              }
            }
          }
        }
      }
      ensureAutoPairingForConversation(convId)
      if (isGroup && conv != null) {
        val remoteMembers = conv.members.filter { it.peerId.isNotBlank() && !it.peerId.equals(myId, ignoreCase = true) }
        remoteMembers.forEach { member ->
          sendCallInviteSignals(
            callId = callId,
            conversationId = convId,
            callerId = myId,
            callerName = myName,
            groupTitle = groupTitle,
            targetPeerId = member.peerId,
            isVideoCall = isVideo,
            isGroupCall = true,
            participants = initialRoster,
          )
        }
        if (remoteMembers.isEmpty() && (_uiState.value.isDataChannelOpen || _uiState.value.signaling.isWsConnected || wsTransport.isConnected)) {
          sendCallInviteSignals(
            callId = callId,
            conversationId = convId,
            callerId = myId,
            callerName = myName,
            groupTitle = groupTitle,
            targetPeerId = "",
            isVideoCall = isVideo,
            isGroupCall = true,
            participants = initialRoster,
          )
        }
      } else if (primaryPeerId.isNotBlank()) {
        sendCallInviteSignals(
          callId = callId,
          conversationId = convId,
          callerId = myId,
          callerName = myName,
          groupTitle = "",
          targetPeerId = primaryPeerId,
          isVideoCall = isVideo,
          isGroupCall = false,
        )
      }
    }

    appendSystemEvent(
      convId,
      if (isEnglish()) {
        if (isVideo) "Calling (video)... waiting for answer" else "Calling (voice)... waiting for answer"
      } else {
        if (isVideo) "جاري الاتصال (مكالمة فيديو)... في انتظار الرد" else "جاري الاتصال (مكالمة صوتية)... في انتظار الرد"
      },
    )
    startOutgoingCallTimeout(callId = callId, conversationId = convId)
  }

  private fun sendCallInviteSignals(
    callId: String,
    conversationId: String,
    callerId: String,
    callerName: String,
    groupTitle: String,
    targetPeerId: String,
    isVideoCall: Boolean,
    isGroupCall: Boolean = false,
    participants: List<CallRosterMember> = emptyList(),
  ) {
    val cleanTarget = targetPeerId.trim()
    if (!isGroupCall && cleanTarget.isBlank()) {
      return
    }
    if (cleanTarget.isNotBlank() && webRtcEngine.isPeerDataChannelOpen(cleanTarget)) {
      webRtcEngine.sendCallInvite(
        callId = callId,
        conversationId = conversationId,
        callerId = callerId,
        callerName = callerName,
        groupTitle = groupTitle,
        isVideoCall = isVideoCall,
        targetPeerKey = cleanTarget,
        participants = participants,
        allowBroadcast = false,
      )
    } else if (isGroupCall && cleanTarget.isBlank()) {
      webRtcEngine.sendCallInvite(
        callId = callId,
        conversationId = conversationId,
        callerId = callerId,
        callerName = callerName,
        groupTitle = groupTitle,
        isVideoCall = isVideoCall,
        targetPeerKey = null,
        participants = participants,
        allowBroadcast = true,
      )
    }
    if (!wsTransport.isConnected && cleanTarget.isNotBlank()) {
      val lanPeer = _uiState.value.lanDiscoveredPeers.firstOrNull {
        it.peerId.equals(cleanTarget, ignoreCase = true)
      } ?: _uiState.value.contacts.firstOrNull {
        it.peerId.equals(cleanTarget, ignoreCase = true) && !it.lastKnownLanIp.isNullOrBlank()
      }
      val ip = lanPeer?.lastKnownLanIp
      if (!ip.isNullOrBlank()) {
        wsTransport.connect("ws://$ip:${lanPeer.lanWsPort}")
      }
    }
    if (wsTransport.isConnected || _uiState.value.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
      wsTransport.sendCallControl(
        type = "call_invite",
        callId = callId,
        peerName = callerName,
        fromPeerId = callerId,
        targetPeerId = cleanTarget,
        conversationId = conversationId,
        groupTitle = groupTitle,
        isVideoCall = isVideoCall,
        participants = participants,
      )
    }
    if (localWsServer.hasConnectedClients()) {
      localWsServer.sendCallControl(
        type = "call_invite",
        callId = callId,
        peerName = callerName,
        fromPeerId = callerId,
        targetPeerId = cleanTarget,
        conversationId = conversationId,
        groupTitle = groupTitle,
        isVideoCall = isVideoCall,
        participants = participants,
      )
    }
    if (cleanTarget.isNotBlank() && meshSignaling.hasAnyConnectedRelay()) {
      val pubKey = meshTargetPublicKeys[cleanTarget].orEmpty()
      meshSignaling.sendCallInvite(
        targetPeerId = cleanTarget,
        targetPublicKey = pubKey,
        callId = callId,
        isVideoCall = isVideoCall,
        conversationId = conversationId,
        groupTitle = groupTitle,
        participants = participants,
      )
    }
  }

  private fun sendCallAcceptSignals(
    callId: String,
    conversationId: String,
    targetPeerId: String,
    isVideoCall: Boolean,
  ) {
    val state = _uiState.value
    val specificSlotKey = targetPeerId.takeIf { it.isNotBlank() && webRtcEngine.isPeerDataChannelOpen(it) }
    webRtcEngine.sendCallAccept(
      callId = callId,
      conversationId = conversationId,
      isVideoCall = isVideoCall,
      targetPeerKey = specificSlotKey,
    )
    if (wsTransport.isConnected || state.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
      wsTransport.sendCallControl(
        type = "call_accept",
        callId = callId,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
        isVideoCall = isVideoCall,
      )
    }
    if (localWsServer.hasConnectedClients()) {
      localWsServer.sendCallControl(
        type = "call_accept",
        callId = callId,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
        isVideoCall = isVideoCall,
      )
    }
    if (targetPeerId.isNotBlank() && meshSignaling.hasAnyConnectedRelay()) {
      meshSignaling.sendCallAccept(
        targetPeerId = targetPeerId,
        targetPublicKey = meshTargetPublicKeys[targetPeerId].orEmpty(),
        callId = callId,
        isVideoCall = isVideoCall,
        conversationId = conversationId,
      )
    }
  }

  private fun sendCallDeclineSignals(
    callId: String,
    conversationId: String,
    targetPeerId: String,
    reason: String,
  ) {
    val state = _uiState.value
    val specificSlotKey = targetPeerId.takeIf { it.isNotBlank() && webRtcEngine.isPeerDataChannelOpen(it) }
    webRtcEngine.sendCallDecline(
      callId = callId,
      conversationId = conversationId,
      reason = reason,
      targetPeerKey = specificSlotKey,
    )
    if (wsTransport.isConnected || state.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
      wsTransport.sendCallControl(
        type = "call_decline",
        callId = callId,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
        reason = reason,
      )
    }
    if (localWsServer.hasConnectedClients()) {
      localWsServer.sendCallControl(
        type = "call_decline",
        callId = callId,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
        reason = reason,
      )
    }
    if (targetPeerId.isNotBlank() && meshSignaling.hasAnyConnectedRelay()) {
      meshSignaling.sendCallDeclined(
        targetPeerId = targetPeerId,
        targetPublicKey = meshTargetPublicKeys[targetPeerId].orEmpty(),
        callId = callId,
        reason = reason,
        conversationId = conversationId,
      )
    }
  }

  private fun sendCallCancelSignals(
    callId: String,
    conversationId: String,
    targetPeerId: String,
    reason: String,
  ) {
    val state = _uiState.value
    val specificSlotKey = targetPeerId.takeIf { it.isNotBlank() && webRtcEngine.isPeerDataChannelOpen(it) }
    webRtcEngine.sendCallCancel(
      callId = callId,
      conversationId = conversationId,
      reason = reason,
      targetPeerKey = specificSlotKey,
    )
    if (wsTransport.isConnected || state.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
      wsTransport.sendCallControl(
        type = "call_cancel",
        callId = callId,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
        reason = reason,
      )
    }
    if (localWsServer.hasConnectedClients()) {
      localWsServer.sendCallControl(
        type = "call_cancel",
        callId = callId,
        peerName = state.displayName,
        fromPeerId = state.myPeerId,
        targetPeerId = targetPeerId,
        conversationId = conversationId,
        reason = reason,
      )
    }
    if (targetPeerId.isNotBlank() && meshSignaling.hasAnyConnectedRelay()) {
      meshSignaling.sendCallCancelled(
        targetPeerId = targetPeerId,
        targetPublicKey = meshTargetPublicKeys[targetPeerId].orEmpty(),
        callId = callId,
        reason = reason,
        conversationId = conversationId,
      )
    }
  }

  private fun sendCallRosterSignals(
    callId: String,
    conversationId: String,
    groupTitle: String,
    isVideoCall: Boolean,
    participants: List<CallRosterMember>,
    explicitTargets: List<String> = emptyList(),
  ) {
    if (participants.isEmpty()) return
    val state = _uiState.value
    val myId = state.myPeerId
    val targets = (explicitTargets + participants.map { it.peerId })
      .map { it.trim() }
      .filter { it.isNotBlank() && !it.equals(myId, ignoreCase = true) && it != WebRtcEngine.DEFAULT_PEER_KEY }
      .distinctBy { it.lowercase() }

    if (targets.isEmpty()) {
      if (webRtcEngine.activePeerCount() > 0) {
        webRtcEngine.sendCallRoster(
          callId = callId,
          conversationId = conversationId,
          fromPeerId = myId,
          peerName = state.displayName,
          groupTitle = groupTitle,
          isVideoCall = isVideoCall,
          participants = participants,
          targetPeerKey = null,
        )
      }
      return
    }

    targets.forEach { targetId ->
      if (webRtcEngine.isPeerDataChannelOpen(targetId)) {
        webRtcEngine.sendCallRoster(
          callId = callId,
          conversationId = conversationId,
          fromPeerId = myId,
          peerName = state.displayName,
          groupTitle = groupTitle,
          isVideoCall = isVideoCall,
          participants = participants,
          targetPeerKey = targetId,
        )
      }
      if (wsTransport.isConnected || state.signaling.isWsConnected || !wsTransport.currentEndpoint().isNullOrBlank()) {
        wsTransport.sendCallControl(
          type = "call_roster",
          callId = callId,
          peerName = state.displayName,
          fromPeerId = myId,
          targetPeerId = targetId,
          conversationId = conversationId,
          groupTitle = groupTitle,
          isVideoCall = isVideoCall,
          participants = participants,
        )
      }
      if (localWsServer.hasConnectedClients()) {
        localWsServer.sendCallControl(
          type = "call_roster",
          callId = callId,
          peerName = state.displayName,
          fromPeerId = myId,
          targetPeerId = targetId,
          conversationId = conversationId,
          groupTitle = groupTitle,
          isVideoCall = isVideoCall,
          participants = participants,
        )
      }
      if (meshSignaling.hasAnyConnectedRelay()) {
        val pubKey = meshTargetPublicKeys[targetId]
          ?: state.contacts.firstOrNull { it.peerId.equals(targetId, ignoreCase = true) }?.publicKeyBase64.orEmpty()
        meshSignaling.sendCallRoster(
          targetPeerId = targetId,
          targetPublicKey = pubKey,
          callId = callId,
          conversationId = conversationId,
          groupTitle = groupTitle,
          isVideoCall = isVideoCall,
          participants = participants,
        )
      }
    }
  }

  private fun handleIncomingCallInvite(
    callId: String,
    fromPeerId: String,
    callerName: String,
    fromPublicKey: String,
    conversationId: String,
    groupTitle: String,
    isVideoCall: Boolean,
    wasEncrypted: Boolean = false,
    targetPeerId: String = "",
    rosterParticipants: List<CallRosterMember> = emptyList(),
  ) {
    val state = _uiState.value
    val myId = state.myPeerId.trim()
    if (targetPeerId.isNotBlank() && myId.isNotBlank() && !targetPeerId.equals(myId, ignoreCase = true)) {
      return
    }
    if (fromPeerId.isNotBlank() && myId.isNotBlank() && fromPeerId.equals(myId, ignoreCase = true)) {
      return
    }

    val isBlocked = fromPeerId.isNotBlank() &&
      state.blockedPeers.any { it.peerId.equals(fromPeerId, ignoreCase = true) }
    if (isBlocked) {
      sendCallDeclineSignals(callId, conversationId, fromPeerId, reason = "blocked")
      return
    }
    val isAuthorized = fromPeerId.isBlank() ||
      fromPeerId == WebRtcEngine.DEFAULT_PEER_KEY ||
      state.contacts.any { it.peerId.equals(fromPeerId, ignoreCase = true) && it.isTrusted }
    if (state.strictAuthorizedOnly && !isAuthorized) {
      sendCallDeclineSignals(callId, conversationId, fromPeerId, reason = "unauthorized")
      setStatusBanner(
        if (isEnglish()) "Blocked call from unauthorized ID: ${DecentralizedIdentityCrypto.shortPeerId(fromPeerId)}"
        else "تم حجب مكالمة واردة من معرّف غير مصرح به: ${DecentralizedIdentityCrypto.shortPeerId(fromPeerId)}"
      )
      return
    }

    if (fromPublicKey.isNotBlank() && fromPeerId.isNotBlank()) {
      meshTargetPublicKeys[fromPeerId] = fromPublicKey
    }
    rosterParticipants.forEach { member ->
      if (member.publicKey.isNotBlank() && !member.peerId.equals(myId, ignoreCase = true)) {
        meshTargetPublicKeys[member.peerId] = member.publicKey
      }
    }
    if (fromPeerId.isNotBlank() && fromPeerId != WebRtcEngine.DEFAULT_PEER_KEY) {
      upsertContactImmediateAndPersist(
        peer = DecentralizedPeer(
          peerId = fromPeerId,
          displayName = callerName.ifBlank { if (isEnglish()) "Connected Peer" else "طرف متصل" },
          publicKeyBase64 = fromPublicKey,
          isTrusted = true,
          presence = PresenceStatus.ONLINE,
        ),
        isAutoAdd = true,
      )
    }

    val resolvedConvId = conversationId.takeIf { it.isNotBlank() }
      ?: if (fromPeerId.isNotBlank() && fromPeerId != WebRtcEngine.DEFAULT_PEER_KEY) {
        ensureDirectConversation(fromPeerId, callerName, PresenceStatus.ONLINE)
      } else {
        state.activeConversationId.orEmpty()
      }
    if (fromPeerId.isNotBlank() && resolvedConvId.isNotBlank()) {
      peerOfferConversationMap[fromPeerId] = resolvedConvId
    }

    val currentLifecycle = state.callState.lifecycleState
    if (callId.isNotBlank() &&
      (state.incomingCallPrompt?.callId == callId || state.callState.pendingCallId == callId)
    ) {
      return
    }

    if (currentLifecycle != CallLifecycleState.IDLE) {
      sendCallDeclineSignals(callId, resolvedConvId, fromPeerId, reason = "busy")
      if (resolvedConvId.isNotBlank()) {
        appendSystemEvent(
          resolvedConvId,
          if (isEnglish()) "Missed call while busy from «$callerName»" else "مكالمة فائتة أثناء الانشغال من «$callerName»",
        )
      }
      return
    }

    mediaActivationJob?.cancel()
    mediaActivationJob = null
    val hasExternalSignaling = meshSignaling.hasAnyConnectedRelay() ||
      wsTransport.isConnected ||
      localWsServer.hasConnectedClients() ||
      (fromPeerId.isNotBlank() && state.lanDiscoveredPeers.any { it.peerId.equals(fromPeerId, ignoreCase = true) })
    val dcOpenForCaller = fromPeerId.isNotBlank() && webRtcEngine.isPeerDataChannelOpen(fromPeerId)
    if (hasExternalSignaling || !dcOpenForCaller) {
      webRtcEngine.resetForNewCall(
        peerKey = fromPeerId.takeIf { it.isNotBlank() && it != WebRtcEngine.DEFAULT_PEER_KEY },
        forIncomingRing = true,
      )
    } else {
      webRtcEngine.resetUnhealthyPeerSessions()
      webRtcEngine.stopVideo()
      webRtcEngine.stopAudio(resetRouting = false)
      webRtcEngine.prepareAudioForRinging()
    }

    val conv = state.conversations.firstOrNull { it.id == resolvedConvId }
    val resolvedGroupTitle = groupTitle.ifBlank {
      if (conv?.type == ConversationType.SWARM_GROUP) conv.title else ""
    }
    val resolvedCallerName = callerName.ifBlank {
      state.contacts.firstOrNull { it.peerId.equals(fromPeerId, ignoreCase = true) }?.displayName
        ?: conv?.title?.takeIf { conv.type == ConversationType.DIRECT }
        ?: "Kaiba Cell"
    }
    val resolvedCallId = callId.ifBlank { UUID.randomUUID().toString() }
    if (rosterParticipants.isNotEmpty()) {
      pendingCallRosters[resolvedCallId] = rosterParticipants
    }
    val isGroup = resolvedGroupTitle.isNotBlank() ||
      conv?.type == ConversationType.SWARM_GROUP ||
      rosterParticipants.size > 2

    val prompt = IncomingCallPrompt(
      requestId = "call_$resolvedCallId",
      callId = resolvedCallId,
      peerId = fromPeerId,
      callerName = resolvedCallerName,
      groupTitle = resolvedGroupTitle,
      isVideoCall = isVideoCall,
      offerSdp = "",
      conversationId = resolvedConvId,
      isEncrypted = wasEncrypted,
    )

    _uiState.update { current ->
      current.copy(
        incomingCallPrompt = prompt,
        callState = current.callState.copy(
          lifecycleState = CallLifecycleState.RINGING,
          isInCall = false,
          pendingCallId = resolvedCallId,
          requestedVideoCall = isVideoCall,
          remotePeerId = fromPeerId,
          remotePeerName = resolvedCallerName,
          activeCallConversationId = resolvedConvId,
          isGroupCall = isGroup,
          groupTitle = resolvedGroupTitle,
        ),
      )
    }

    notificationAdapter.startIncomingCallAlert(
      callerName = resolvedCallerName,
      groupTitle = resolvedGroupTitle,
      isVideoCall = isVideoCall,
      settings = state.notificationSettings,
      conversationId = resolvedConvId,
      callId = resolvedCallId,
      launchFullScreenIfBackground = !isAppInForeground,
      language = state.appLanguage,
    )
    startIncomingRingingTimeout(
      callId = resolvedCallId,
      conversationId = resolvedConvId,
      callerName = resolvedCallerName,
    )
  }

  private fun handleRemoteCallRoster(
    callId: String,
    fromPeerId: String,
    fromName: String,
    conversationId: String,
    groupTitle: String,
    isVideoCall: Boolean,
    roster: List<CallRosterMember>,
  ) {
    if (roster.isEmpty()) return
    val state = _uiState.value
    val myId = state.myPeerId.trim()
    roster.forEach { member ->
      if (member.publicKey.isNotBlank() && !member.peerId.equals(myId, ignoreCase = true)) {
        meshTargetPublicKeys[member.peerId] = member.publicKey
      }
      if (!member.peerId.equals(myId, ignoreCase = true) && member.peerId != WebRtcEngine.DEFAULT_PEER_KEY) {
        val convRef = state.callState.activeCallConversationId.ifBlank { conversationId }
        if (convRef.isNotBlank()) {
          peerOfferConversationMap[member.peerId] = convRef
        }
      }
    }
    val call = state.callState
    if (callId.isNotBlank()) {
      pendingCallRosters[callId] = roster
    }
    val matchesPrompt = state.incomingCallPrompt != null &&
      (callId.isBlank() || state.incomingCallPrompt.callId == callId)
    val matchesActiveCall = call.lifecycleState != CallLifecycleState.IDLE &&
      (callId.isBlank() || call.pendingCallId.isBlank() || call.pendingCallId == callId)

    if (!matchesPrompt && !matchesActiveCall) return

    if (matchesActiveCall) {
      val resolvedGroupTitle = call.groupTitle.ifBlank { groupTitle }
      _uiState.update { current ->
        val merged = mergeRosterIntoParticipants(
          base = current.callState.participants,
          roster = roster,
          callerPeerId = fromPeerId,
          callerName = fromName,
          videoActive = isVideoCall || current.callState.requestedVideoCall || current.callState.isVideoActive,
        )
        current.copy(
          callState = current.callState.copy(
            isGroupCall = current.callState.isGroupCall || merged.size > 2 || resolvedGroupTitle.isNotBlank(),
            groupTitle = resolvedGroupTitle,
            participants = merged,
          )
        )
      }
      if (call.lifecycleState == CallLifecycleState.CONNECTED) {
        val fullRoster = buildRosterFromCurrentCall(includeLocalAsJoined = true)
        connectToGroupCallPeers(
          roster = fullRoster,
          conversationId = call.activeCallConversationId.ifBlank { conversationId },
        )
      }
    }
  }

  // ✅ FIX #4: المتصل يبدأ التفاوض
  private fun handleRemoteCallAccepted(
    callId: String,
    fromPeerId: String,
    fromName: String,
    conversationId: String,
    isVideoCall: Boolean,
  ) {
    val state = _uiState.value
    val call = state.callState
    if (call.lifecycleState != CallLifecycleState.CALLING && call.lifecycleState != CallLifecycleState.CONNECTED) {
      return
    }
    if (callId.isNotBlank() && call.pendingCallId.isNotBlank() && callId != call.pendingCallId) {
      return
    }

    callTimeoutJob?.cancel()
    callTimeoutJob = null

    val effectivePeerId = fromPeerId.ifBlank { call.remotePeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY } }
    acceptedCallPeers[effectivePeerId] = callId.ifBlank { call.pendingCallId }

    val convId = call.activeCallConversationId.ifBlank {
      conversationId.ifBlank { state.activeConversationId.orEmpty() }
    }
    val conv = state.conversations.firstOrNull { it.id == convId }
    val wantVideo = isVideoCall || call.requestedVideoCall || call.isVideoActive

    webRtcEngine.setCallMediaAllowed(true)

    val wasCalling = call.lifecycleState == CallLifecycleState.CALLING
    _uiState.update { current ->
      val hasTarget = current.callState.participants.any {
        it.peerId.equals(effectivePeerId, ignoreCase = true) || (!current.callState.isGroupCall && !it.isLocal)
      }
      val mapped = current.callState.participants.map { p ->
        if (p.peerId.equals(effectivePeerId, ignoreCase = true) || (!current.callState.isGroupCall && !p.isLocal)) {
          p.copy(
            peerId = if (p.peerId == WebRtcEngine.DEFAULT_PEER_KEY) effectivePeerId else p.peerId,
            displayName = fromName.ifBlank { p.displayName },
            isAudioActive = true,
            isVideoActive = wantVideo,
            connectionStatus = ConnectionStatus.CONNECTING,
          )
        } else p
      }
      val updatedParticipants = if (hasTarget || effectivePeerId == WebRtcEngine.DEFAULT_PEER_KEY) {
        mapped
      } else {
        mapped + CallParticipant(
          peerId = effectivePeerId,
          displayName = fromName.ifBlank { effectivePeerId.take(8) },
          isLocal = false,
          isAudioActive = true,
          isVideoActive = wantVideo,
          connectionStatus = ConnectionStatus.CONNECTING,
        )
      }
      current.copy(
        callState = current.callState.copy(
          lifecycleState = CallLifecycleState.CONNECTED,
          isInCall = true,
          isGroupCall = current.callState.isGroupCall || updatedParticipants.size > 2,
          statusText = "",
          remotePeerName = fromName.ifBlank { current.callState.remotePeerName },
          participants = updatedParticipants,
        )
      )
    }

    if (wasCalling) {
      isCurrentCallInitiator = true
      mediaActivationJob?.cancel()
      mediaActivationJob = engineScope.launch(mediaDispatcher) {
        activateConnectedMedia(
          convId = convId,
          isVideo = wantVideo,
          targetPeerId = effectivePeerId,
          conv = conv,
          isInitiator = true,
        )
      }
      startCallTimerIfNeeded()
      if (convId.isNotBlank()) {
        val peerLabel = fromName.ifBlank { call.remotePeerName }
        appendSystemEvent(
          convId,
          if (isEnglish()) "«$peerLabel» answered — starting media" else "قبل «$peerLabel» المكالمة — جاري فتح الوسائط",
        )
      }
    } else {
      if (isCurrentCallInitiator || !webRtcEngine.hasSessionForPeer(effectivePeerId)) {
        if (!webRtcEngine.isPeerDataChannelOpen(effectivePeerId)) {
          webRtcEngine.createOffer(isRenegotiation = false, peerKey = effectivePeerId)
        } else {
          webRtcEngine.triggerAutoRenegotiationIfReady()
        }
      }
    }

    val updatedCall = _uiState.value.callState
    if (updatedCall.isGroupCall || updatedCall.participants.size > 2) {
      val roster = buildRosterFromCurrentCall(includeLocalAsJoined = true)
      sendCallRosterSignals(
        callId = callId.ifBlank { updatedCall.pendingCallId },
        conversationId = convId,
        groupTitle = updatedCall.groupTitle,
        isVideoCall = wantVideo,
        participants = roster,
        explicitTargets = roster.map { it.peerId },
      )
    }
  }

  private fun handleRemoteCallDeclined(
    callId: String,
    fromPeerId: String,
    fromName: String,
    reason: String,
    conversationId: String,
  ) {
    val state = _uiState.value
    val call = state.callState
    if (callId.isNotBlank() && call.pendingCallId.isNotBlank() && callId != call.pendingCallId) {
      return
    }
    if (call.lifecycleState == CallLifecycleState.IDLE) return

    val convId = call.activeCallConversationId.ifBlank {
      conversationId.ifBlank { state.activeConversationId.orEmpty() }
    }
    outgoingCallTargets.remove(fromPeerId)
    val shouldReset = !call.isGroupCall || (call.lifecycleState == CallLifecycleState.CALLING && outgoingCallTargets.isEmpty())
    if (shouldReset) {
      resetCallStateToIdle()
    }
    val displayName = fromName.ifBlank { call.remotePeerName.ifBlank { if (isEnglish()) "Peer" else "الطرف الآخر" } }
    val notice = if (isEnglish()) {
      when (reason) {
        "busy" -> "«$displayName» is busy on another call"
        "unauthorized" -> "«$displayName» rejected the call (Authorized Only)"
        else -> "«$displayName» declined the call"
      }
    } else {
      when (reason) {
        "busy" -> "«$displayName» مشغول بمكالمة أخرى"
        "unauthorized" -> "رفض «$displayName» المكالمة (وضع المصرح لهم فقط)"
        else -> "رفض «$displayName» المكالمة"
      }
    }
    if (convId.isNotBlank()) {
      appendSystemEvent(convId, notice)
    }
    setStatusBanner(notice)
  }

  private fun handleRemoteCallCancelled(
    callId: String,
    fromPeerId: String,
    fromName: String,
    reason: String,
    conversationId: String,
  ) {
    val state = _uiState.value
    val prompt = state.incomingCallPrompt
    val matchesPrompt = prompt != null && (callId.isBlank() || prompt.callId.isBlank() || prompt.callId == callId)
    val matchesPendingCall = callId.isNotBlank() && state.callState.pendingCallId == callId

    if (!matchesPrompt && !matchesPendingCall && state.callState.lifecycleState != CallLifecycleState.CONNECTED) {
      return
    }

    if (state.callState.isGroupCall && state.callState.lifecycleState == CallLifecycleState.CONNECTED) {
      if (callId.isNotBlank() && state.callState.pendingCallId.isNotBlank() && callId != state.callState.pendingCallId) {
        return
      }
      if (fromPeerId.isNotBlank() && fromPeerId != WebRtcEngine.DEFAULT_PEER_KEY) {
        webRtcEngine.resetPeerSession(fromPeerId)
        handleRemotePeerLeftGroupCall(fromPeerId, fromName)
      }
      return
    }

    val convId = prompt?.conversationId?.ifBlank { null }
      ?: state.callState.activeCallConversationId.ifBlank {
        conversationId.ifBlank { state.activeConversationId.orEmpty() }
      }
    val callerName = prompt?.callerName ?: fromName.ifBlank { if (isEnglish()) "Peer" else "الطرف الآخر" }

    resetCallStateToIdle()
    if (convId.isNotBlank()) {
      val msg = if (isEnglish()) {
        when (reason) {
          "timeout" -> "Missed call from «$callerName»"
          "ended" -> "Call ended by «$callerName»"
          else -> "«$callerName» cancelled the call"
        }
      } else {
        when (reason) {
          "timeout" -> "مكالمة فائتة من «$callerName»"
          "ended" -> "أنهى «$callerName» المكالمة"
          else -> "ألغى «$callerName» المكالمة"
        }
      }
      appendSystemEvent(convId, msg)
    }
  }

  private fun startOutgoingCallTimeout(callId: String, conversationId: String) {
    callTimeoutJob?.cancel()
    callTimeoutJob = engineScope.launch {
      delay(CALL_RING_TIMEOUT_MS)
      val current = _uiState.value.callState
      if (current.lifecycleState == CallLifecycleState.CALLING && current.pendingCallId == callId) {
        val targets = outgoingCallTargets.keys.toList().ifEmpty {
          listOf(current.remotePeerId)
        }
        targets.forEach { peerId ->
          sendCallCancelSignals(
            callId = callId,
            conversationId = conversationId,
            targetPeerId = if (peerId == WebRtcEngine.DEFAULT_PEER_KEY) "" else peerId,
            reason = "timeout",
          )
        }
        resetCallStateToIdle()
        if (conversationId.isNotBlank()) {
          appendSystemEvent(
            conversationId,
            if (isEnglish()) "No answer (missed call)" else "لم يتم الرد على المكالمة (انتهت المهلة - مكالمة فائتة)",
          )
        }
        setStatusBanner(if (isEnglish()) "No answer within 30 seconds" else "لم يتم الرد على المكالمة خلال 30 ثانية")
      }
    }
  }

  private fun startIncomingRingingTimeout(callId: String, conversationId: String, callerName: String) {
    ringingTimeoutJob?.cancel()
    ringingTimeoutJob = engineScope.launch {
      delay(INCOMING_RING_BACKUP_TIMEOUT_MS)
      val current = _uiState.value
      if (current.callState.lifecycleState == CallLifecycleState.RINGING &&
        current.incomingCallPrompt?.callId == callId
      ) {
        resetCallStateToIdle()
        if (conversationId.isNotBlank()) {
          appendSystemEvent(
            conversationId,
            if (isEnglish()) "Missed call from «$callerName»" else "مكالمة فائتة من «$callerName»",
          )
        }
      }
    }
  }

  private fun startIncomingCallConnectTimeout(
    callId: String,
    conversationId: String,
    remotePeerId: String,
  ) {
    incomingConnectTimeoutJob?.cancel()
    incomingConnectTimeoutJob = engineScope.launch {
      delay(INCOMING_CONNECT_TIMEOUT_MS)
      val current = _uiState.value.callState
      if (current.lifecycleState == CallLifecycleState.CONNECTED &&
        (callId.isBlank() || current.pendingCallId == callId) &&
        !webRtcEngine.isAnyPeerIceConnected()
      ) {
        val cleanTarget = if (remotePeerId == WebRtcEngine.DEFAULT_PEER_KEY) "" else remotePeerId
        if (cleanTarget.isNotBlank()) {
          sendCallCancelSignals(
            callId = current.pendingCallId,
            conversationId = conversationId,
            targetPeerId = cleanTarget,
            reason = "timeout",
          )
        }
        resetCallStateToIdle()
        val msg = if (isEnglish()) {
          "Call connection timed out (15s)"
        } else {
          "انتهت مهلة الاتصال (15 ثانية) ولم يكتمل ربط المكالمة"
        }
        if (conversationId.isNotBlank()) {
          appendSystemEvent(conversationId, msg)
        }
        setStatusBanner(msg)
      }
    }
  }

  // ✅ FIX #7: المستقبل لا يطلب تفاوضاً
  private fun activateConnectedMedia(
    convId: String,
    isVideo: Boolean,
    targetPeerId: String,
    conv: ConversationThread?,
    isInitiator: Boolean,
  ) {
    if (_uiState.value.callState.lifecycleState != CallLifecycleState.CONNECTED) return
    refreshMediaPermissions()
    val media = _uiState.value.mediaAccess
    webRtcEngine.setCallMediaAllowed(true)

    val speakerOn = _uiState.value.callState.isSpeakerOn
    var audioOk = false
    if (media.hasAudioPermission) {
      audioOk = webRtcEngine.startAudio(
        speakerOn = speakerOn,
        renegotiate = false,
      )
    } else {
      webRtcEngine.setSpeakerphoneOn(speakerOn)
      _uiState.update { state ->
        state.copy(
          mediaAccess = state.mediaAccess.copy(
            mediaNoticeArabic = if (isEnglish()) {
              "Grant microphone permission to enable call audio."
            } else {
              "يرجى منح إذن الميكروفون لتفعيل الصوت في المكالمة."
            }
          )
        )
      }
    }

    if (_uiState.value.callState.lifecycleState != CallLifecycleState.CONNECTED) {
      webRtcEngine.stopAudio()
      return
    }

    var videoOk = false
    if (isVideo) {
      if (!media.hasCameraPermission) {
        _uiState.update { state ->
          state.copy(
            mediaAccess = state.mediaAccess.copy(
              mediaNoticeArabic = if (isEnglish()) {
                "Grant camera permission to enable video. Audio continues."
              } else {
                "يلزم منح إذن الكاميرا لتفعيل الفيديو. الصوت والدردشة مستمران."
              }
            )
          )
        }
      } else if (!media.hasCameraHardware) {
        _uiState.update { state ->
          state.copy(
            mediaAccess = state.mediaAccess.copy(
              mediaNoticeArabic = if (isEnglish()) "No camera hardware found." else "لم يتم العثور على كاميرا متصلة بهذا الجهاز."
            )
          )
        }
      } else {
        videoOk = webRtcEngine.startVideo(
          renegotiate = false,
          quality = _uiState.value.currentVideoQuality,
        )
      }
    }

    if (_uiState.value.callState.lifecycleState != CallLifecycleState.CONNECTED) {
      webRtcEngine.stopVideo()
      webRtcEngine.stopAudio()
      return
    }

    _uiState.update { state ->
      val updatedParticipants = state.callState.participants.map { p ->
        if (p.isLocal) {
          p.copy(isAudioActive = audioOk, isVideoActive = videoOk, isMicMuted = !audioOk)
        } else p
      }
      state.copy(
        callState = state.callState.copy(
          lifecycleState = CallLifecycleState.CONNECTED,
          isInCall = true,
          isAudioActive = audioOk,
          isVideoActive = videoOk,
          isCameraEnabled = videoOk,
          isMicMuted = !audioOk,
          participants = updatedParticipants,
        )
      )
    }

    webRtcEngine.sendCallStateNotice(audioActive = audioOk, videoActive = videoOk)

    if (isInitiator) {
      val peerKey = targetPeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
      if (webRtcEngine.isPeerDataChannelOpen(peerKey) || _uiState.value.isDataChannelOpen) {
        webRtcEngine.triggerAutoRenegotiationIfReady()
      } else if (meshSignaling.hasAnyConnectedRelay() ||
        _uiState.value.signaling.isWsConnected ||
        wsTransport.isConnected ||
        localWsServer.hasConnectedClients()
      ) {
        if (peerKey != WebRtcEngine.DEFAULT_PEER_KEY) {
          peerOfferConversationMap[peerKey] = convId
        }
        webRtcEngine.createOffer(isRenegotiation = false, peerKey = peerKey)
      }
    } else {
      android.util.Log.d("KaibaEngine", "Receiver ready. Waiting for offer from caller.")
    }
  }

  // ✅ FIX #1: المتصل فقط يطلب التفاوض
  private fun activatePendingMediaAfterPermission() {
    val call = _uiState.value.callState
    if (call.lifecycleState != CallLifecycleState.CONNECTED) return
    mediaActivationJob?.cancel()
    mediaActivationJob = engineScope.launch(mediaDispatcher) {
      val currentCall = _uiState.value.callState
      if (currentCall.lifecycleState != CallLifecycleState.CONNECTED) return@launch
      webRtcEngine.setCallMediaAllowed(true)
      val media = _uiState.value.mediaAccess
      var changed = false
      var audioOk = currentCall.isAudioActive
      var videoOk = currentCall.isVideoActive
      if (media.hasAudioPermission && !currentCall.isAudioActive) {
        if (webRtcEngine.startAudio(speakerOn = currentCall.isSpeakerOn, renegotiate = false)) {
          audioOk = true
          changed = true
        }
      }
      if (_uiState.value.callState.lifecycleState != CallLifecycleState.CONNECTED) {
        webRtcEngine.stopAudio()
        return@launch
      }
      if (currentCall.requestedVideoCall && media.hasCameraPermission && media.hasCameraHardware && !currentCall.isVideoActive) {
        if (webRtcEngine.startVideo(renegotiate = false, quality = _uiState.value.currentVideoQuality)) {
          videoOk = true
          changed = true
        }
      }
      if (_uiState.value.callState.lifecycleState != CallLifecycleState.CONNECTED) {
        webRtcEngine.stopVideo()
        webRtcEngine.stopAudio()
        return@launch
      }
      if (changed) {
        _uiState.update { state ->
          val updatedParticipants = state.callState.participants.map { p ->
            if (p.isLocal) p.copy(isAudioActive = audioOk, isVideoActive = videoOk, isMicMuted = !audioOk) else p
          }
          state.copy(
            callState = state.callState.copy(
              isAudioActive = audioOk,
              isVideoActive = videoOk,
              isCameraEnabled = videoOk,
              isMicMuted = !audioOk,
              participants = updatedParticipants,
            )
          )
        }
        if (isCurrentCallInitiator) {
          webRtcEngine.triggerAutoRenegotiationIfReady()
        }
        webRtcEngine.sendCallStateNotice(audioActive = audioOk, videoActive = videoOk)
      }
    }
  }

  // ✅ FIX #3: إعادة تصفير المتغير عند إنهاء المكالمة
  private fun resetCallStateToIdle() {
    mediaActivationJob?.cancel()
    mediaActivationJob = null
    callTimeoutJob?.cancel()
    callTimeoutJob = null
    ringingTimeoutJob?.cancel()
    ringingTimeoutJob = null
    incomingConnectTimeoutJob?.cancel()
    incomingConnectTimeoutJob = null
    groupCallNoticeJob?.cancel()
    groupCallNoticeJob = null
    notificationAdapter.stopIncomingCallAlert()
    stopCallTimer()
    acceptedCallPeers.clear()
    outgoingCallTargets.clear()
    pendingCallRosters.clear()
    isCurrentCallInitiator = false
    _uiState.update { state ->
      state.copy(
        currentVideoQuality = VideoQuality.AUTO,
        callState = CallState(
          lifecycleState = CallLifecycleState.IDLE,
          remotePeerName = state.callState.remotePeerName,
          remotePeerId = state.callState.remotePeerId,
          activeCallConversationId = state.callState.activeCallConversationId,
        ),
        incomingCallPrompt = null,
      )
    }
    engineScope.launch(mediaDispatcher) {
      webRtcEngine.stopVideo()
      webRtcEngine.stopAudio()
      webRtcEngine.setCallMediaAllowed(false)
      webRtcEngine.resetAudioRouting()
      webRtcEngine.resetConnection(restartAudioWatchdog = false)
      webRtcEngine.forceReleaseAudio()
      webRtcEngine.startAudioWatchdog()
    }
  }

  fun releaseAudioIfIdle() {
    val state = _uiState.value
    if (!state.callState.isInCall && state.incomingCallPrompt == null) {
      engineScope.launch(mediaDispatcher) {
        if (!webRtcEngine.isCallMediaActive()) {
          webRtcEngine.forceReleaseAudio()
        }
      }
    }
  }

  // ===================== In-Call Controls & Participant Actions =====================

  fun selectActiveSpeaker(peerId: String) {
    _uiState.update { state ->
      state.copy(callState = state.callState.copy(activeSpeakerId = peerId))
    }
  }

  fun endCall() {
    val state = _uiState.value
    val call = state.callState
    if (call.lifecycleState == CallLifecycleState.RINGING && state.incomingCallPrompt != null) {
      declineIncomingCall()
      return
    }
    val convId = call.activeCallConversationId.ifBlank { state.activeConversationId.orEmpty() }
    when (call.lifecycleState) {
      CallLifecycleState.CALLING -> {
        val targets = outgoingCallTargets.keys.toList().ifEmpty { listOf(call.remotePeerId) }
        targets.forEach { targetId ->
          sendCallCancelSignals(
            callId = call.pendingCallId,
            conversationId = convId,
            targetPeerId = if (targetId == WebRtcEngine.DEFAULT_PEER_KEY) "" else targetId,
            reason = "cancelled",
          )
        }
        resetCallStateToIdle()
        if (convId.isNotBlank()) {
          appendSystemEvent(convId, if (isEnglish()) "Call cancelled" else "تم إلغاء المكالمة")
        }
      }
      CallLifecycleState.CONNECTED -> {
        val duration = call.callDurationSeconds
        if (call.isGroupCall) {
          val targets = (
            call.participants
              .filter { !it.isLocal && it.peerId.isNotBlank() && it.peerId != WebRtcEngine.DEFAULT_PEER_KEY }
              .map { it.peerId } +
              webRtcEngine.openPeerKeys()
            ).distinctBy { it.lowercase() }
          targets.forEach { targetKey ->
            webRtcEngine.sendPeerLeftGroupCall(targetKey)
          }
          resetCallStateToIdle()
          if (convId.isNotBlank()) {
            appendSystemEvent(
              convId,
              if (isEnglish()) "Left group call (${duration}s)" else "غادرت المكالمة الجماعية (${duration} ث)",
            )
          }
        } else {
          webRtcEngine.sendCallStateNotice(audioActive = false, videoActive = false)
          val targets = call.participants
            .filter { !it.isLocal && it.peerId.isNotBlank() }
            .map { it.peerId }
            .ifEmpty { listOf(call.remotePeerId) }
          targets.distinct().forEach { targetId ->
            sendCallCancelSignals(
              callId = call.pendingCallId,
              conversationId = convId,
              targetPeerId = if (targetId == WebRtcEngine.DEFAULT_PEER_KEY) "" else targetId,
              reason = "ended",
            )
          }
          resetCallStateToIdle()
          if (convId.isNotBlank()) {
            appendSystemEvent(
              convId,
              if (isEnglish()) "Call ended (${duration}s)" else "انتهت المكالمة (${duration} ث)",
            )
          }
        }
      }
      else -> {
        resetCallStateToIdle()
      }
    }
  }

  private fun handleRemotePeerLeftGroupCall(peerKey: String, explicitName: String = "") {
    val cleanPeerKey = peerKey.trim()
    if (cleanPeerKey.isBlank()) return
    val currentState = _uiState.value
    val currentCall = currentState.callState
    if (currentCall.lifecycleState == CallLifecycleState.IDLE) return
    if (!currentCall.isGroupCall && currentCall.participants.size <= 2) return

    val leavingParticipant = currentCall.participants.firstOrNull {
      !it.isLocal && it.peerId.equals(cleanPeerKey, ignoreCase = true)
    }
    val peerName = explicitName.trim().ifBlank {
      leavingParticipant?.displayName?.trim().orEmpty().ifBlank {
        currentState.contacts.firstOrNull { it.peerId.equals(cleanPeerKey, ignoreCase = true) }?.displayName.orEmpty()
      }
    }.ifBlank {
      if (isEnglish()) "Participant" else "أحد المشاركين"
    }

    val noticeText = if (isEnglish()) {
      "$peerName left the call"
    } else {
      "غادر $peerName المكالمة"
    }

    acceptedCallPeers.keys
      .filter { it.equals(cleanPeerKey, ignoreCase = true) }
      .forEach { acceptedCallPeers.remove(it) }
    outgoingCallTargets.keys
      .filter { it.equals(cleanPeerKey, ignoreCase = true) }
      .forEach { outgoingCallTargets.remove(it) }
    val activeCallId = currentCall.pendingCallId
    if (activeCallId.isNotBlank()) {
      val roster = pendingCallRosters[activeCallId]
      if (roster != null) {
        pendingCallRosters[activeCallId] = roster.filterNot { it.peerId.equals(cleanPeerKey, ignoreCase = true) }
      }
    }

    _uiState.update { state ->
      val call = state.callState
      val remaining = call.participants.filterNot { !it.isLocal && it.peerId.equals(cleanPeerKey, ignoreCase = true) }
      val nextActiveSpeaker = if (call.activeSpeakerId.equals(cleanPeerKey, ignoreCase = true)) {
        remaining.firstOrNull { !it.isLocal }?.peerId ?: remaining.firstOrNull()?.peerId.orEmpty()
      } else {
        call.activeSpeakerId
      }
      val nextRemoteName = if (call.remotePeerId.equals(cleanPeerKey, ignoreCase = true)) {
        remaining.firstOrNull { !it.isLocal }?.displayName ?: call.groupTitle.ifBlank { call.remotePeerName }
      } else {
        call.remotePeerName
      }
      val nextRemoteId = if (call.remotePeerId.equals(cleanPeerKey, ignoreCase = true)) {
        remaining.firstOrNull { !it.isLocal }?.peerId.orEmpty()
      } else {
        call.remotePeerId
      }
      state.copy(
        callState = call.copy(
          participants = remaining,
          activeSpeakerId = nextActiveSpeaker,
          remotePeerName = nextRemoteName,
          remotePeerId = nextRemoteId,
          groupCallNotice = noticeText,
        )
      )
    }

    groupCallNoticeJob?.cancel()
    groupCallNoticeJob = engineScope.launch {
      delay(4500L)
      _uiState.update { state ->
        if (state.callState.groupCallNotice == noticeText) {
          state.copy(callState = state.callState.copy(groupCallNotice = null))
        } else {
          state
        }
      }
    }

    val convId = currentCall.activeCallConversationId.ifBlank { currentState.activeConversationId.orEmpty() }
    if (convId.isNotBlank()) {
      appendSystemEvent(convId, noticeText)
    }
  }

  fun toggleMicMute() {
    val state = _uiState.value
    val call = state.callState
    val nextMuted = !call.isMicMuted
    _uiState.update { current ->
      val updatedParticipants = current.callState.participants.map { p ->
        if (p.isLocal) {
          p.copy(isMicMuted = nextMuted, isAudioActive = !nextMuted && current.callState.isAudioActive)
        } else p
      }
      current.copy(
        callState = current.callState.copy(
          isMicMuted = nextMuted,
          participants = updatedParticipants,
        )
      )
    }
    engineScope.launch(mediaDispatcher) {
      val latestCallState = _uiState.value.callState
      var audioActiveNow = latestCallState.isAudioActive
      if (!nextMuted &&
        !audioActiveNow &&
        latestCallState.lifecycleState == CallLifecycleState.CONNECTED &&
        _uiState.value.mediaAccess.hasAudioPermission
      ) {
        audioActiveNow = webRtcEngine.startAudio(
          speakerOn = latestCallState.isSpeakerOn,
          renegotiate = true,
        )
      }
      webRtcEngine.setMicMuted(nextMuted)
      _uiState.update { current ->
        val updatedParticipants = current.callState.participants.map { p ->
          if (p.isLocal) {
            p.copy(isMicMuted = nextMuted, isAudioActive = !nextMuted && audioActiveNow)
          } else p
        }
        current.copy(
          callState = current.callState.copy(
            isMicMuted = nextMuted,
            isAudioActive = audioActiveNow,
            participants = updatedParticipants,
          )
        )
      }
      val latestCall = _uiState.value.callState
      webRtcEngine.sendCallStateNotice(
        audioActive = !nextMuted,
        videoActive = latestCall.isVideoActive && latestCall.isCameraEnabled,
      )
    }
  }

  fun toggleSpeakerphone() {
    val nextSpeaker = !_uiState.value.callState.isSpeakerOn
    _uiState.update { state ->
      state.copy(callState = state.callState.copy(isSpeakerOn = nextSpeaker))
    }
    if (_uiState.value.callState.lifecycleState == CallLifecycleState.CONNECTED) {
      engineScope.launch(mediaDispatcher) {
        webRtcEngine.setSpeakerphoneOn(nextSpeaker)
      }
    }
  }

  fun toggleCameraEnabled() {
    val call = _uiState.value.callState
    val wantEnable = !(call.isCameraEnabled && call.isVideoActive)
    if (wantEnable) {
      refreshMediaPermissions()
      val media = _uiState.value.mediaAccess
      if (!media.hasCameraPermission) {
        _uiState.update { state ->
          state.copy(
            callState = state.callState.copy(requestedVideoCall = true),
            mediaAccess = state.mediaAccess.copy(
              mediaNoticeArabic = if (isEnglish()) {
                "Grant camera permission to enable video."
              } else {
                "يرجى منح إذن الكاميرا لتشغيل الفيديو أثناء المكالمة."
              }
            ),
          )
        }
        return
      }
      if (!media.hasCameraHardware) {
        _uiState.update { state ->
          state.copy(
            mediaAccess = state.mediaAccess.copy(
              mediaNoticeArabic = if (isEnglish()) "No camera hardware found." else "لم يتم العثور على كاميرا متصلة بهذا الجهاز."
            )
          )
        }
        return
      }
      engineScope.launch(mediaDispatcher) {
        val videoStarted = webRtcEngine.startVideo(
          renegotiate = true,
          quality = _uiState.value.currentVideoQuality,
        )
        webRtcEngine.setCameraEnabled(videoStarted)
        _uiState.update { state ->
          val updatedParticipants = state.callState.participants.map { p ->
            if (p.isLocal) p.copy(isVideoActive = videoStarted) else p
          }
          state.copy(
            callState = state.callState.copy(
              requestedVideoCall = true,
              isVideoActive = videoStarted,
              isCameraEnabled = videoStarted,
              participants = updatedParticipants,
            )
          )
        }
        webRtcEngine.sendCallStateNotice(
          audioActive = !_uiState.value.callState.isMicMuted,
          videoActive = videoStarted,
        )
      }
    } else {
      _uiState.update { state ->
        val updatedParticipants = state.callState.participants.map { p ->
          if (p.isLocal) p.copy(isVideoActive = false) else p
        }
        state.copy(
          callState = state.callState.copy(
            isVideoActive = false,
            isCameraEnabled = false,
            participants = updatedParticipants,
          )
        )
      }
      engineScope.launch(mediaDispatcher) {
        webRtcEngine.setCameraEnabled(false)
        webRtcEngine.sendCallStateNotice(
          audioActive = !_uiState.value.callState.isMicMuted,
          videoActive = false,
        )
      }
    }
  }

  fun setVideoQuality(quality: VideoQuality) {
    _uiState.update { state ->
      state.copy(
        currentVideoQuality = quality,
        callState = state.callState.copy(
          videoQualityMode = if (quality == VideoQuality.AUTO) VideoQualityMode.AUTO else VideoQualityMode.P360
        ),
      )
    }
    webRtcEngine.updateVideoQuality(quality)
  }

  fun switchCamera() {
    webRtcEngine.switchCamera { isFront ->
      _uiState.update { state ->
        state.copy(callState = state.callState.copy(isFrontCamera = isFront))
      }
    }
  }

  fun toggleScreenShare() {
    val next = !_uiState.value.callState.isScreenSharing
    val notice = if (next) {
      if (isEnglish()) {
        "Screen capture preview enabled in session state (system MediaProjection requires user prompt)."
      } else {
        "تم تفعيل وضع مشاركة الشاشة في الجلسة (يتطلب البث الفعلي إذن التقاط الشاشة من النظام)."
      }
    } else {
      null
    }
    _uiState.update { state ->
      state.copy(
        callState = state.callState.copy(
          isScreenSharing = next,
          screenShareNotice = notice,
        )
      )
    }
  }

  fun toggleInCallChat() {
    _uiState.update { state ->
      state.copy(callState = state.callState.copy(showInCallChat = !state.callState.showInCallChat))
    }
  }

  fun setShowAddParticipantInCall(show: Boolean) {
    _uiState.update { state ->
      state.copy(callState = state.callState.copy(showAddParticipantSheet = show))
    }
  }

  fun inviteParticipantToCall(peer: DecentralizedPeer) {
    val state = _uiState.value
    val call = state.callState
    if (peer.peerId.isBlank() || peer.peerId.equals(state.myPeerId, ignoreCase = true)) {
      setShowAddParticipantInCall(false)
      return
    }
    if (peer.publicKeyBase64.isNotBlank()) {
      meshTargetPublicKeys[peer.peerId] = peer.publicKeyBase64
    }
    val convId = call.activeCallConversationId.ifBlank { state.activeConversationId.orEmpty() }
    val callId = call.pendingCallId.ifBlank { UUID.randomUUID().toString() }
    val wantVideo = call.isVideoActive || call.requestedVideoCall
    outgoingCallTargets[peer.peerId] = wantVideo
    if (convId.isNotBlank()) {
      peerOfferConversationMap[peer.peerId] = convId
    }

    _uiState.update { current ->
      val exists = current.callState.participants.any { it.peerId.equals(peer.peerId, ignoreCase = true) }
      val nextParticipants = if (exists) {
        current.callState.participants
      } else {
        current.callState.participants + CallParticipant(
          peerId = peer.peerId,
          displayName = peer.displayName,
          isLocal = false,
          isAudioActive = true,
          isVideoActive = wantVideo,
          connectionStatus = ConnectionStatus.CONNECTING,
        )
      }
      current.copy(
        callState = current.callState.copy(
          isGroupCall = true,
          pendingCallId = callId,
          showAddParticipantSheet = false,
          participants = nextParticipants,
        )
      )
    }

    val fullRoster = buildRosterFromCurrentCall(includeLocalAsJoined = true)
    pendingCallRosters[callId] = fullRoster

    sendCallInviteSignals(
      callId = callId,
      conversationId = convId,
      callerId = state.myPeerId,
      callerName = state.displayName.ifBlank { "Kaiba Cell" },
      groupTitle = call.groupTitle,
      targetPeerId = peer.peerId,
      isVideoCall = wantVideo,
      isGroupCall = true,
      participants = fullRoster,
    )
    // Broadcast updated roster to existing participants so everyone sees each other and links P2P
    val existingTargets = fullRoster
      .map { it.peerId }
      .filterNot { it.equals(peer.peerId, ignoreCase = true) || it.equals(state.myPeerId, ignoreCase = true) }
    if (existingTargets.isNotEmpty()) {
      sendCallRosterSignals(
        callId = callId,
        conversationId = convId,
        groupTitle = call.groupTitle,
        isVideoCall = wantVideo,
        participants = fullRoster,
        explicitTargets = existingTargets,
      )
    }
    if (!webRtcEngine.isPeerDataChannelOpen(peer.peerId)) {
      if (meshSignaling.hasAnyConnectedRelay() || wsTransport.isConnected || localWsServer.hasConnectedClients()) {
        webRtcEngine.createOffer(isRenegotiation = false, peerKey = peer.peerId)
      } else if (!peer.lastKnownLanIp.isNullOrBlank()) {
        pendingAutoOfferPeers.add(peer.peerId)
        wsTransport.connect("ws://${peer.lastKnownLanIp}:${peer.lanWsPort}")
      }
    }
    if (convId.isNotBlank()) {
      appendSystemEvent(
        convId,
        if (isEnglish()) "Invited «${peer.displayName}» to the call" else "تمت دعوة «${peer.displayName}» إلى المكالمة",
      )
    }
  }

  // ===================== Signaling, LAN & Mesh Controls =====================

  fun callDecentralizedPeer(peer: DecentralizedPeer) {
    if (peer.peerId.equals(_uiState.value.myPeerId, ignoreCase = true)) {
      setSignalingFeedback(if (isEnglish()) "Cannot call your own Peer ID" else "لا يمكنك الاتصال بمعرّفك الشخصي")
      return
    }
    if (peer.publicKeyBase64.isNotBlank()) {
      meshTargetPublicKeys[peer.peerId] = peer.publicKeyBase64
      pendingMeshTargetPublicKey = peer.publicKeyBase64
    }
    pendingMeshTargetPeerId = peer.peerId
    upsertContactImmediateAndPersist(peer.copy(isTrusted = true), isAutoAdd = false)
    val convId = ensureDirectConversation(peer.peerId, peer.displayName, peer.presence, peer.alias)
    _uiState.update { state ->
      state.copy(
        activeConversationId = convId,
        showConnectionSheet = false,
        signaling = state.signaling.copy(activeRemotePeerId = peer.peerId),
      )
    }
    startAudioCallForActiveConversation()
  }

  fun callLanPeerDirectly(peer: DecentralizedPeer) {
    if (peer.peerId.equals(_uiState.value.myPeerId, ignoreCase = true)) return
    if (peer.publicKeyBase64.isNotBlank()) {
      meshTargetPublicKeys[peer.peerId] = peer.publicKeyBase64
      pendingMeshTargetPublicKey = peer.publicKeyBase64
    }
    pendingMeshTargetPeerId = peer.peerId
    val convId = ensureDirectConversation(peer.peerId, peer.displayName, PresenceStatus.ONLINE, peer.alias)
    peerOfferConversationMap[peer.peerId] = convId

    val ip = peer.lastKnownLanIp.orEmpty()
    val endpoint = if (ip.isNotBlank()) "ws://$ip:${peer.lanWsPort}" else ""
    _uiState.update { state ->
      state.copy(
        activeConversationId = convId,
        showConnectionSheet = false,
        signaling = state.signaling.copy(
          activeRemotePeerId = peer.peerId,
          wsServerUrlInput = endpoint.ifBlank { state.signaling.wsServerUrlInput },
          signalingFeedback = if (isEnglish()) {
            "Pairing over LAN with ${peer.displayName}..."
          } else {
            "جاري الاقتران عبر الشبكة المحلية مع ${peer.displayName}..."
          },
        ),
      )
    }
    if (endpoint.isNotBlank()) {
      if (wsTransport.isConnected && wsTransport.currentEndpoint() == endpoint) {
        if (!webRtcEngine.isPeerDataChannelOpen(peer.peerId)) {
          webRtcEngine.createOffer(isRenegotiation = false, peerKey = peer.peerId)
        }
      } else {
        if (peer.peerId !in pendingAutoOfferPeers) {
          pendingAutoOfferPeers.add(peer.peerId)
        }
        wsTransport.connect(endpoint)
      }
    } else {
      ensureAutoPairingForConversation(convId)
    }
  }

  fun setSignalingTransportMode(mode: SignalingTransportMode) {
    _uiState.update { state ->
      state.copy(signaling = state.signaling.copy(transportMode = mode))
    }
  }

  fun updateTargetPeerIdInput(value: String) {
    _uiState.update { state ->
      state.copy(signaling = state.signaling.copy(targetPeerIdInput = value))
    }
  }

  fun callDecentralizedPeerByInput() {
    val raw = _uiState.value.signaling.targetPeerIdInput.trim()
    val decoded = DecentralizedIdentityCrypto.decodePeerCard(raw)
    decoded.onFailure { err ->
      setSignalingFeedback(err.message ?: if (isEnglish()) "Invalid Peer ID" else "تعذر قراءة المعرّف")
      return
    }
    val card = decoded.getOrThrow()
    if (card.peerId.equals(_uiState.value.myPeerId, ignoreCase = true)) {
      setSignalingFeedback(if (isEnglish()) "Cannot connect to your own Peer ID" else "لا يمكنك الاتصال بمعرّفك الشخصي")
      return
    }
    val peer = DecentralizedPeer(
      peerId = card.peerId,
      displayName = card.displayName,
      alias = card.alias,
      publicKeyBase64 = card.publicKeyBase64,
      isTrusted = true,
      presence = PresenceStatus.ONLINE,
    )
    _uiState.update { state ->
      state.copy(signaling = state.signaling.copy(targetPeerIdInput = ""))
    }
    callDecentralizedPeer(peer)
  }

  fun triggerAutomaticPairingNow() {
    val convId = _uiState.value.activeConversationId
    if (convId != null) {
      autoPairingInFlight.clear()
      ensureAutoPairingForConversation(convId)
    }
    val peerKey = _uiState.value.signaling.activeRemotePeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
    if (wsTransport.isConnected || localWsServer.hasConnectedClients() || meshSignaling.hasAnyConnectedRelay()) {
      webRtcEngine.createOffer(isRenegotiation = false, peerKey = peerKey)
      setSignalingFeedback(if (isEnglish()) "Sent automatic pairing offer" else "تم إرسال عرض الاقتران التلقائي")
    } else {
      pendingAutoOfferForWs = true
      connectWebSocket()
    }
  }

  fun resetPeerSession() {
    resetPeerSessionQuietly()
    setSignalingFeedback(if (isEnglish()) "Peer session reset" else "تمت إعادة تهيئة جلسة WebRTC بنجاح")
  }

  private fun resetPeerSessionQuietly() {
    webRtcEngine.resetConnection()
    autoPairingInFlight.clear()
    _uiState.update { state ->
      state.copy(
        isDataChannelOpen = false,
        connectionStatus = if (state.isUnlocked) ConnectionStatus.DISCONNECTED else ConnectionStatus.LOCKED,
        signaling = state.signaling.copy(
          activePeerSessionCount = 0,
          networkPathType = NetworkPathType.UNKNOWN,
        ),
      )
    }
  }

  fun updateWsUrlInput(url: String) {
    _uiState.update { state ->
      state.copy(signaling = state.signaling.copy(wsServerUrlInput = url))
    }
  }

  fun toggleLocalLanServer() {
    if (localWsServer.isRunning) {
      localWsServer.stop()
      _uiState.update { state ->
        state.copy(
          signaling = state.signaling.copy(
            isLocalServerRunning = false,
            signalingFeedback = if (isEnglish()) "Local signaling server stopped" else "تم إيقاف خادم الإشارة المحلي",
          )
        )
      }
      updateListenerDiagnostics()
    } else {
      startLocalLanServerInternal(quiet = false)
    }
  }

  private fun startLocalLanServerInternal(quiet: Boolean = false) {
    val port = _uiState.value.signaling.localServerPort
    localWsServer.start(port) { err ->
      _uiState.update { state ->
        state.copy(
          signaling = state.signaling.copy(
            isLocalServerRunning = false,
            signalingFeedback = if (!quiet) err else state.signaling.signalingFeedback,
          )
        )
      }
      updateListenerDiagnostics()
    }
    _uiState.update { state ->
      state.copy(
        signaling = state.signaling.copy(
          isLocalServerRunning = true,
          signalingFeedback = if (!quiet) {
            if (isEnglish()) "Local LAN server active on port $port" else "خادم الإشارة المحلي يعمل على المنفذ $port"
          } else state.signaling.signalingFeedback,
        )
      )
    }
    updateListenerDiagnostics()
  }

  fun connectWebSocket() {
    val url = _uiState.value.signaling.wsServerUrlInput.trim()
    if (url.isEmpty()) {
      setSignalingFeedback(if (isEnglish()) "Enter a valid ws:// address" else "يرجى إدخال عنوان ws:// صحيح")
      return
    }
    _uiState.update { state ->
      state.copy(
        signaling = state.signaling.copy(
          wsStatusText = if (isEnglish()) "Connecting to $url..." else "جاري الاتصال بـ $url...",
        )
      )
    }
    wsTransport.connect(url)
    updateListenerDiagnostics()
  }

  fun disconnectWebSocket() {
    wsTransport.disconnect()
    _uiState.update { state ->
      state.copy(
        signaling = state.signaling.copy(
          isWsConnected = false,
          isWsReconnecting = false,
          wsStatusText = if (isEnglish()) "Signaling disconnected" else "تم قطع الاتصال بخادم الإشارة",
        )
      )
    }
    updateListenerDiagnostics()
  }

  fun refreshLanIp() {
    engineScope.launch(Dispatchers.IO) {
      val ip = SignalingCodec.getLocalWifiIpAddress()
      _uiState.update { state ->
        state.copy(signaling = state.signaling.copy(localLanIp = ip))
      }
    }
  }

  fun reconnectSignalingNow(quiet: Boolean = false) {
    refreshLanIp()
    val state = _uiState.value
    if (!state.isUnlocked) {
      updateListenerDiagnostics()
      return
    }
    engineScope.launch(Dispatchers.IO) {
      val identity = localIdentity
      if (identity != null) {
        val enabledRelayUrls = state.signaling.relayNodes.filter { it.isEnabled }.map { it.url }
        meshSignaling.start(identity, state.displayName, enabledRelayUrls)
        lanDiscovery.start(
          myPeerId = identity.peerId,
          displayName = state.displayName,
          publicKeyBase64 = identity.publicKeyBase64,
          wsPort = state.signaling.localServerPort,
        )
      }
      if (!localWsServer.isRunning) {
        startLocalLanServerInternal(quiet = true)
      }
      NativeBackgroundBridge.startKeepAlive(appContext, state.displayName)
      val lastEndpoint = wsTransport.currentEndpoint()
      if (!lastEndpoint.isNullOrBlank() && !wsTransport.isConnected) {
        wsTransport.connect(lastEndpoint)
      }
      if (!quiet) {
        setSignalingFeedback(if (isEnglish()) "Reconnecting signaling channels..." else "جاري تحديث وإعادة ربط قنوات الإشارة...")
      }
      updateListenerDiagnostics()
    }
  }

  fun addRelayNode(url: String, label: String, onDone: (Boolean) -> Unit) {
    engineScope.launch {
      val ok = decentralizedRepo.addRelayNode(url, label)
      if (!ok) {
        setSignalingFeedback(if (isEnglish()) "Invalid relay URL (must start with ws:// or wss://)" else "رابط العقدة غير صالح (يجب أن يبدأ بـ wss:// أو ws://)")
      } else {
        setSignalingFeedback(if (isEnglish()) "Relay node added" else "تمت إضافة عقدة الترحيل بنجاح")
      }
      onDone(ok)
    }
  }

  fun toggleRelayNode(url: String) {
    engineScope.launch { decentralizedRepo.toggleRelayNode(url) }
  }

  fun removeRelayNode(url: String) {
    engineScope.launch { decentralizedRepo.removeRelayNode(url) }
  }

  fun saveIceSettings(settings: IceServerSettings) {
    webRtcEngine.updateIceSettings(settings)
    engineScope.launch { decentralizedRepo.saveIceSettings(settings) }
    setSignalingFeedback(if (isEnglish()) "Saved STUN / TURN settings" else "تم حفظ إعدادات STUN / TURN")
  }

  // ===================== Subscribers & Backup =====================

  fun addSubscriberCode(code: String, label: String, isVip: Boolean, onResult: (Boolean) -> Unit) {
    engineScope.launch {
      val added = subscriberRepo.addSubscriber(code, label, isVip)
      onResult(added)
    }
  }

  fun toggleSubscriberEnabled(code: String) {
    engineScope.launch { subscriberRepo.toggleSubscriberEnabled(code) }
  }

  fun removeSubscriberCode(code: String) {
    engineScope.launch { subscriberRepo.removeSubscriber(code) }
  }

  fun resetDefaultSubscribers() {
    engineScope.launch { subscriberRepo.resetDefaults() }
  }

  suspend fun exportFullBackupJson(): String = withContext(Dispatchers.IO) {
    val state = _uiState.value
    val profileObj = decentralizedRepo.exportProfileSnapshotJson(state.displayName)
    val workspaceObj = workspaceRepo.encodeWorkspace(
      WorkspaceSnapshot(
        conversations = state.conversations,
        messagesByConversation = state.messagesByConversation,
        pendingRequests = state.pendingRequests,
      )
    )
    val subsArr = JSONArray().apply {
      state.authorizedSubscribers.forEach { sub ->
        put(
          JSONObject().apply {
            put("code", sub.code)
            put("label", sub.label)
            put("isVip", sub.isVip)
            put("isEnabled", sub.isEnabled)
            if (sub.cellKey.isNotBlank()) put("cellKey", sub.cellKey)
          }
        )
      }
    }
    JSONObject().apply {
      put("app", "Kaiba Cell")
      put("version", 1)
      put("exportedAtMillis", System.currentTimeMillis())
      put("profile", profileObj)
      put("workspace", workspaceObj)
      put("subscribers", subsArr)
    }.toString(2)
  }

  fun importFullBackupJson(rawJson: String, onComplete: (Boolean, String) -> Unit) {
    engineScope.launch(Dispatchers.IO) {
      if (rawJson.length > 25 * 1024 * 1024) {
        val msg = if (isEnglish()) "Backup file exceeds maximum supported size" else "حجم ملف النسخ الاحتياطي يتجاوز الحد المسموح"
        setStatusBanner(msg)
        withContext(Dispatchers.Main.immediate) { onComplete(false, msg) }
        return@launch
      }
      val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
      if (parsed == null) {
        val msg = if (isEnglish()) "Invalid JSON backup file" else "ملف النسخ الاحتياطي غير صالح"
        setStatusBanner(msg)
        withContext(Dispatchers.Main.immediate) { onComplete(false, msg) }
        return@launch
      }
      val profileObj = parsed.optJSONObject("profile") ?: parsed
      val importedIdentity = decentralizedRepo.importProfileSnapshotJson(profileObj)
      if (importedIdentity == null) {
        val msg = if (isEnglish()) "Backup is missing identity keys" else "النسخة الاحتياطية لا تحتوي على مفاتيح الهوية"
        setStatusBanner(msg)
        withContext(Dispatchers.Main.immediate) { onComplete(false, msg) }
        return@launch
      }
      localIdentity = importedIdentity
      val restoredName = profileObj.safeString("displayName", _uiState.value.displayName).ifBlank { "Kaiba Cell" }
      val restoredAlias = profileObj.safeString("alias", "")
      updateShareableCard(importedIdentity, restoredName, restoredAlias)

      parsed.optJSONArray("subscribers")?.let { arr ->
        val limit = minOf(arr.length(), 1000)
        for (i in 0 until limit) {
          val o = arr.optJSONObject(i) ?: continue
          val code = o.safeString("code", "")
          if (code.isNotBlank()) {
            subscriberRepo.addSubscriber(
              codeInput = code,
              labelInput = o.safeString("label", ""),
              isVip = o.safeBoolean("isVip", false),
              cellKeyInput = o.safeString("cellKey", ""),
            )
          }
        }
      }

      val workspaceObj = parsed.optJSONObject("workspace")
      val restoredWorkspace = if (workspaceObj != null) {
        workspaceRepo.decodeWorkspace(workspaceObj).also { snap ->
          workspaceRepo.saveWorkspace(snap)
        }
      } else null

      _uiState.update { state ->
        state.copy(
          displayName = restoredName,
          alias = restoredAlias,
          conversations = restoredWorkspace?.conversations ?: state.conversations,
          messagesByConversation = restoredWorkspace?.messagesByConversation ?: state.messagesByConversation,
          pendingRequests = restoredWorkspace?.pendingRequests ?: state.pendingRequests,
        )
      }
      if (_uiState.value.isUnlocked) {
        reconnectSignalingNow(quiet = true)
      }
      val successMsg = if (isEnglish()) "Backup imported successfully" else "تم استيراد النسخة الاحتياطية بنجاح"
      setStatusBanner(successMsg)
      withContext(Dispatchers.Main.immediate) { onComplete(true, successMsg) }
    }
  }

  // ===================== Media, Permissions & Notifications =====================

  fun refreshMediaDevices() {
    engineScope.launch(Dispatchers.IO) {
      val current = _uiState.value.mediaDevices
      val enumerated = MediaDeviceEnumerator.enumerate(
        context = appContext,
        selectedAudioInputId = current.selectedAudioInputId,
        selectedAudioOutputId = current.selectedAudioOutputId,
        selectedVideoInputId = current.selectedVideoInputId,
      )
      _uiState.update { it.copy(mediaDevices = enumerated) }
    }
  }

  fun selectAudioInputDevice(id: String) {
    _uiState.update { state ->
      state.copy(mediaDevices = state.mediaDevices.copy(selectedAudioInputId = id))
    }
  }

  fun selectAudioOutputDevice(id: String) {
    _uiState.update { state ->
      state.copy(mediaDevices = state.mediaDevices.copy(selectedAudioOutputId = id))
    }
    val selectedItem = _uiState.value.mediaDevices.audioOutputs.firstOrNull { it.id == id }
    if (selectedItem != null) {
      val useSpeaker = selectedItem.id == "speaker" ||
        selectedItem.kindLabel.contains("مكبر") ||
        selectedItem.name.contains("Speaker", ignoreCase = true)
      webRtcEngine.setSpeakerphoneOn(useSpeaker)
      if (_uiState.value.callState.isInCall) {
        _uiState.update { state ->
          state.copy(callState = state.callState.copy(isSpeakerOn = useSpeaker))
        }
      }
    }
  }

  fun selectVideoInputDevice(id: String) {
    webRtcEngine.setPreferredCameraDevice(id)
    _uiState.update { state ->
      state.copy(mediaDevices = state.mediaDevices.copy(selectedVideoInputId = id))
    }
  }

  fun refreshMediaPermissions() {
    val hasAudio = ContextCompat.checkSelfPermission(
      appContext,
      Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
    val hasCamera = ContextCompat.checkSelfPermission(
      appContext,
      Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED
    val hasCamHw = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
      webRtcEngine.hasCameraHardware()
    _uiState.update { state ->
      state.copy(
        mediaAccess = state.mediaAccess.copy(
          hasAudioPermission = hasAudio,
          hasCameraPermission = hasCamera,
          hasCameraHardware = hasCamHw,
        )
      )
    }
  }

  fun onPermissionsResult(results: Map<String, Boolean>) {
    refreshMediaPermissions()
    refreshMediaDevices()
    activatePendingMediaAfterPermission()
    val media = _uiState.value.mediaAccess
    if (media.hasAudioPermission && (!_uiState.value.callState.requestedVideoCall || media.hasCameraPermission)) {
      dismissMediaNotice()
    } else if (results.values.any { !it }) {
      _uiState.update { state ->
        state.copy(
          mediaAccess = state.mediaAccess.copy(
            mediaNoticeArabic = if (isEnglish()) {
              "Some media permissions were denied. Text chat remains available."
            } else {
              "بعض أذونات الوسائط غير ممنوحة؛ يمكنك مواصلة الدردشة النصية أو منح الإذن من الإعدادات."
            }
          )
        )
      }
    }
  }

  fun dismissMediaNotice() {
    _uiState.update { state ->
      state.copy(mediaAccess = state.mediaAccess.copy(mediaNoticeArabic = null))
    }
  }

  fun refreshNotificationPermission() {
    val granted = notificationAdapter.hasNotificationPermission()
    val overlayGranted = notificationAdapter.hasOverlayPermission()
    val fullScreenGranted = notificationAdapter.hasFullScreenIntentPermission()
    _uiState.update { state ->
      state.copy(
        notificationSettings = state.notificationSettings.copy(
          hasNotificationPermission = granted,
          hasOverlayPermission = overlayGranted,
          hasFullScreenIntentPermission = fullScreenGranted,
        )
      )
    }
  }

  fun onNotificationPermissionResult(granted: Boolean) {
    refreshNotificationPermission()
    if (!granted) {
      setStatusBanner(
        if (isEnglish()) "Notification permission denied. Enable alerts in system settings."
        else "تم رفض إذن الإشعارات. فعّله من إعدادات النظام لاستقبال التنبيهات."
      )
    }
  }

  fun updateNotificationSettings(
    messageAlerts: Boolean,
    callAlerts: Boolean,
    vibration: Boolean,
  ) {
    _uiState.update { state ->
      state.copy(
        notificationSettings = state.notificationSettings.copy(
          messageAlertsEnabled = messageAlerts,
          callAlertsEnabled = callAlerts,
          vibrationEnabled = vibration,
        )
      )
    }
    engineScope.launch {
      decentralizedRepo.saveNotificationSettings(messageAlerts, callAlerts, vibration)
    }
  }

  fun openSystemNotificationSettings() {
    notificationAdapter.openSystemNotificationSettings()
  }

  fun openOverlayPermissionSettings() {
    notificationAdapter.openOverlayPermissionSettings()
  }

  fun openFullScreenIntentSettings() {
    notificationAdapter.openFullScreenIntentSettings()
  }

  fun sendTestNotification() {
    val snapshot = _uiState.value
    val posted = notificationAdapter.notifyTestAlert(
      displayName = snapshot.displayName,
      settings = snapshot.notificationSettings,
      language = snapshot.appLanguage,
    )
    setStatusBanner(
      if (posted) {
        if (isEnglish()) "Test notification sent" else "تم إرسال إشعار تجريبي إلى شريط الحالة"
      } else {
        if (isEnglish()) "Grant notification permission to display system alerts"
        else "يرجى منح إذن الإشعارات لعرض تنبيهات النظام"
      }
    )
  }

  // ===================== Modal & Drawer Visibility Controls =====================

  fun setShowDetailsDrawer(show: Boolean) {
    _uiState.update { it.copy(showDetailsDrawer = show) }
  }

  fun setShowSettingsModal(show: Boolean, tab: SettingsTab = _uiState.value.activeSettingsTab) {
    _uiState.update { it.copy(showSettingsModal = show, activeSettingsTab = tab) }
  }

  fun setActiveSettingsTab(tab: SettingsTab) {
    _uiState.update { it.copy(activeSettingsTab = tab) }
  }

  fun setShowQrModal(show: Boolean) {
    _uiState.update { it.copy(showQrModal = show) }
  }

  fun setShowAddContactModal(show: Boolean) {
    _uiState.update { it.copy(showAddContactModal = show) }
  }

  fun setShowCreateSwarmModal(show: Boolean) {
    _uiState.update { it.copy(showCreateSwarmModal = show) }
  }

  fun setShowSubscribersModal(show: Boolean) {
    _uiState.update { it.copy(showSubscribersModal = show) }
  }

  fun setShowConnectionSheet(show: Boolean) {
    _uiState.update { it.copy(showConnectionSheet = show) }
  }

  fun setShowContactsSheet(show: Boolean) {
    _uiState.update { it.copy(showContactsSheet = show) }
  }

  fun dismissStatusBanner() {
    statusBannerDismissJob?.cancel()
    _uiState.update { it.copy(statusBannerMessage = null) }
  }

  // ===================== Internal Helpers =====================

  private fun buildInitialParticipants(
    conv: ConversationThread?,
    peerId: String,
    title: String,
    audioActive: Boolean,
    videoActive: Boolean,
  ): List<CallParticipant> {
    val state = _uiState.value
    val myId = state.myPeerId.ifBlank { "local" }
    val myName = state.displayName.ifBlank { if (isEnglish()) "Me" else "أنا" }
    val localParticipant = CallParticipant(
      peerId = myId,
      displayName = myName,
      isLocal = true,
      isAudioActive = audioActive,
      isVideoActive = videoActive,
      isMicMuted = !audioActive,
      connectionStatus = ConnectionStatus.CONNECTED_LAN,
    )
    if (conv != null && conv.type == ConversationType.SWARM_GROUP) {
      val remotes = conv.members
        .filter { it.peerId.isNotBlank() && !it.peerId.equals(state.myPeerId, ignoreCase = true) }
        .map { member ->
          CallParticipant(
            peerId = member.peerId,
            displayName = member.displayName,
            isLocal = false,
            isAudioActive = audioActive,
            isVideoActive = videoActive,
            connectionStatus = if (webRtcEngine.isPeerDataChannelOpen(member.peerId)) {
              connectedStatusForPath(state.signaling.networkPathType)
            } else {
              ConnectionStatus.WAITING_FOR_PEER
            },
          )
        }
      return listOf(localParticipant) + remotes
    }
    val remotePeerKey = peerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
    val remoteParticipant = CallParticipant(
      peerId = remotePeerKey,
      displayName = title.ifBlank { if (isEnglish()) "Peer" else "الطرف الآخر" },
      isLocal = false,
      isAudioActive = audioActive,
      isVideoActive = videoActive,
      connectionStatus = if (webRtcEngine.isPeerDataChannelOpen(remotePeerKey)) {
        connectedStatusForPath(state.signaling.networkPathType)
      } else {
        ConnectionStatus.CONNECTING
      },
    )
    return listOf(localParticipant, remoteParticipant)
  }

  private fun buildRosterFromCurrentCall(includeLocalAsJoined: Boolean = true): List<CallRosterMember> {
    val state = _uiState.value
    val myId = state.myPeerId.trim()
    val result = mutableListOf<CallRosterMember>()
    val seen = HashSet<String>()

    if (myId.isNotBlank()) {
      seen.add(myId.lowercase())
      result += CallRosterMember(
        peerId = myId,
        displayName = state.displayName.ifBlank { "Kaiba Cell" },
        publicKey = state.myPublicKeyBase64,
        isJoined = includeLocalAsJoined,
      )
    }

    state.callState.participants.forEach { p ->
      val cleanId = p.peerId.trim()
      if (cleanId.isBlank() || cleanId == WebRtcEngine.DEFAULT_PEER_KEY) return@forEach
      val key = cleanId.lowercase()
      if (!seen.add(key)) return@forEach
      val pubKey = meshTargetPublicKeys[cleanId]
        ?: state.contacts.firstOrNull { it.peerId.equals(cleanId, ignoreCase = true) }?.publicKeyBase64.orEmpty()
      val isJoined = p.isLocal ||
        acceptedCallPeers.keys.any { it.equals(cleanId, ignoreCase = true) } ||
        webRtcEngine.isPeerDataChannelOpen(cleanId) ||
        isConnectedStatus(p.connectionStatus)
      result += CallRosterMember(
        peerId = cleanId,
        displayName = p.displayName,
        publicKey = pubKey,
        isJoined = isJoined,
      )
    }
    return result
  }

  private fun mergeRosterIntoParticipants(
    base: List<CallParticipant>,
    roster: List<CallRosterMember>,
    callerPeerId: String,
    callerName: String,
    videoActive: Boolean,
  ): List<CallParticipant> {
    val state = _uiState.value
    val myId = state.myPeerId.trim()
    val mutable = base.toMutableList()

    if (callerPeerId.isNotBlank() && callerPeerId != WebRtcEngine.DEFAULT_PEER_KEY) {
      val idx = mutable.indexOfFirst { it.peerId.equals(callerPeerId, ignoreCase = true) }
      if (idx >= 0) {
        val existing = mutable[idx]
        if (existing.displayName.isBlank() && callerName.isNotBlank()) {
          mutable[idx] = existing.copy(displayName = callerName)
        }
      } else {
        mutable += CallParticipant(
          peerId = callerPeerId,
          displayName = callerName.ifBlank { callerPeerId.take(8) },
          isLocal = false,
          isAudioActive = true,
          isVideoActive = videoActive,
          connectionStatus = if (webRtcEngine.isPeerDataChannelOpen(callerPeerId)) {
            connectedStatusForPath(state.signaling.networkPathType)
          } else {
            ConnectionStatus.CONNECTING
          },
        )
      }
    }

    roster.forEach { member ->
      val cleanId = member.peerId.trim()
      if (cleanId.isBlank() || cleanId.equals(myId, ignoreCase = true)) return@forEach
      val idx = mutable.indexOfFirst { it.peerId.equals(cleanId, ignoreCase = true) }
      if (idx >= 0) {
        val existing = mutable[idx]
        mutable[idx] = existing.copy(
          displayName = existing.displayName.ifBlank { member.displayName },
          connectionStatus = when {
            webRtcEngine.isPeerDataChannelOpen(cleanId) -> connectedStatusForPath(state.signaling.networkPathType)
            member.isJoined && existing.connectionStatus == ConnectionStatus.WAITING_FOR_PEER -> ConnectionStatus.CONNECTING
            else -> existing.connectionStatus
          },
        )
      } else {
        mutable += CallParticipant(
          peerId = cleanId,
          displayName = member.displayName.ifBlank { cleanId.take(8) },
          isLocal = false,
          isAudioActive = member.isJoined,
          isVideoActive = member.isJoined && videoActive,
          connectionStatus = when {
            webRtcEngine.isPeerDataChannelOpen(cleanId) -> connectedStatusForPath(state.signaling.networkPathType)
            member.isJoined -> ConnectionStatus.CONNECTING
            else -> ConnectionStatus.WAITING_FOR_PEER
          },
        )
      }
    }
    return mutable
  }

  private fun connectToGroupCallPeers(roster: List<CallRosterMember>, conversationId: String) {
    val state = _uiState.value
    val myId = state.myPeerId.trim()
    if (myId.isBlank()) return
    val hasSignaling = meshSignaling.hasAnyConnectedRelay() ||
      wsTransport.isConnected ||
      localWsServer.hasConnectedClients()

    roster.forEach { member ->
      val otherId = member.peerId.trim()
      if (otherId.isBlank() ||
        otherId.equals(myId, ignoreCase = true) ||
        otherId == WebRtcEngine.DEFAULT_PEER_KEY
      ) {
        return@forEach
      }
      if (member.publicKey.isNotBlank()) {
        meshTargetPublicKeys[otherId] = member.publicKey
      }
      if (conversationId.isNotBlank()) {
        peerOfferConversationMap[otherId] = conversationId
      }
      if (webRtcEngine.hasSessionForPeer(otherId) || webRtcEngine.isPeerDataChannelOpen(otherId)) {
        return@forEach
      }
      // Deterministic offerer selection prevents glare between two peers in a group mesh
      if (myId.lowercase() < otherId.lowercase()) {
        if (hasSignaling) {
          webRtcEngine.createOffer(isRenegotiation = false, peerKey = otherId)
        } else {
          val lanPeer = state.lanDiscoveredPeers.firstOrNull { it.peerId.equals(otherId, ignoreCase = true) }
            ?: state.contacts.firstOrNull { it.peerId.equals(otherId, ignoreCase = true) && !it.lastKnownLanIp.isNullOrBlank() }
          val ip = lanPeer?.lastKnownLanIp
          if (!ip.isNullOrBlank()) {
            if (otherId !in pendingAutoOfferPeers) {
              pendingAutoOfferPeers.add(otherId)
            }
            wsTransport.connect("ws://$ip:${lanPeer.lanWsPort}")
          }
        }
      }
    }
  }

  private fun startCallTimerIfNeeded() {
    if (callTimerJob?.isActive == true) return
    callTimerJob = engineScope.launch {
      while (isActive && _uiState.value.callState.lifecycleState == CallLifecycleState.CONNECTED) {
        delay(1000L)
        _uiState.update { state ->
          if (state.callState.lifecycleState == CallLifecycleState.CONNECTED) {
            state.copy(
              callState = state.callState.copy(
                callDurationSeconds = state.callState.callDurationSeconds + 1L
              )
            )
          } else state
        }
      }
    }
  }

  private fun stopCallTimer() {
    callTimerJob?.cancel()
    callTimerJob = null
  }

  private fun updateListenerDiagnostics() {
    val state = _uiState.value
    val relayConnected = meshSignaling.hasAnyConnectedRelay()
    val relayReconnecting = meshSignaling.isAnyRelayReconnecting()
    val wsConnected = wsTransport.isConnected
    val wsReconnecting = wsTransport.isReconnecting
    val localRunning = localWsServer.isRunning
    val bgActive = NativeBackgroundBridge.isKeepAliveActive.value

    val status = when {
      !state.isUnlocked -> SignalingListenerStatus.DISCONNECTED
      relayConnected || wsConnected || localRunning -> SignalingListenerStatus.CONNECTED
      relayReconnecting || wsReconnecting -> SignalingListenerStatus.RECONNECTING
      else -> SignalingListenerStatus.DISCONNECTED
    }

    val relayCount = state.signaling.relayNodes.count { it.isConnected }
    val enabledRelays = state.signaling.relayNodes.count { it.isEnabled }
    val detail = if (isEnglish()) {
      when {
        !state.isUnlocked -> "Session locked — unlock to activate signaling"
        status == SignalingListenerStatus.CONNECTED ->
          "Relays: $relayCount/$enabledRelays • LAN server: ${if (localRunning) "On" else "Off"} • Background: ${if (bgActive) "Active" else "Idle"}"
        status == SignalingListenerStatus.RECONNECTING ->
          "Reconnecting to relays ($relayCount/$enabledRelays) / WebSocket..."
        else ->
          "Signaling offline — tap reconnect to re-establish relays and LAN listener"
      }
    } else {
      when {
        !state.isUnlocked -> "الجلسة مقفلة — افتح الغرفة لتفعيل مستمع الإشارة"
        status == SignalingListenerStatus.CONNECTED ->
          "العُقد: $relayCount/$enabledRelays • خادم LAN: ${if (localRunning) "يعمل" else "متوقف"} • الخلفية: ${if (bgActive) "نشط" else "خامل"}"
        status == SignalingListenerStatus.RECONNECTING ->
          "جاري إعادة الاتصال بالعُقد ($relayCount/$enabledRelays) وخادم الإشارة..."
        else ->
          "مستمع الإشارة غير متصل — اضغط إعادة الربط لإحياء الاتصال"
      }
    }

    _uiState.update { current ->
      current.copy(
        signaling = current.signaling.copy(
          isLocalServerRunning = localRunning,
          isWsConnected = wsConnected,
          isWsReconnecting = wsReconnecting,
          isNativeBridgeActive = bgActive,
          listenerStatus = status,
          listenerDetailText = detail,
        )
      )
    }
  }

  private fun handleAutoLanPeerDiscovery(peers: List<DecentralizedPeer>) {
    val state = _uiState.value
    peers.forEach { lanPeer ->
      if (lanPeer.publicKeyBase64.isNotBlank()) {
        meshTargetPublicKeys[lanPeer.peerId] = lanPeer.publicKeyBase64
      }
      updatePeerPresence(lanPeer.peerId, PresenceStatus.ONLINE)
      val knownContact = state.contacts.firstOrNull { it.peerId.equals(lanPeer.peerId, ignoreCase = true) }
      if (knownContact != null &&
        (knownContact.lastKnownLanIp != lanPeer.lastKnownLanIp ||
          knownContact.lanWsPort != lanPeer.lanWsPort ||
          knownContact.presence != PresenceStatus.ONLINE)
      ) {
        engineScope.launch {
          decentralizedRepo.upsertContact(
            knownContact.copy(
              lastKnownLanIp = lanPeer.lastKnownLanIp,
              lanWsPort = lanPeer.lanWsPort,
              presence = PresenceStatus.ONLINE,
              isOnlineOnLan = true,
            )
          )
        }
      }
    }
    val queuedConvIds = pendingOutgoingQueue.map { it.conversationId }.distinct()
    val convIdsToPair = buildSet {
      state.activeConversationId?.takeIf { it.isNotBlank() }?.let(::add)
      addAll(queuedConvIds)
    }
    convIdsToPair.forEach { convId ->
      ensureAutoPairingForConversation(convId)
    }
    if (pendingOutgoingQueue.isNotEmpty()) {
      flushPendingOutgoingMessages()
    }
  }

  private fun setSignalingFeedback(message: String?) {
    _uiState.update { state ->
      state.copy(signaling = state.signaling.copy(signalingFeedback = message))
    }
  }

  private fun setStatusBanner(message: String) {
    _uiState.update { it.copy(statusBannerMessage = message) }
    statusBannerDismissJob?.cancel()
    statusBannerDismissJob = engineScope.launch {
      delay(5000L)
      _uiState.update { current ->
        if (current.statusBannerMessage == message) current.copy(statusBannerMessage = null) else current
      }
    }
  }

  private suspend fun hydratePendingOutgoingQueue(messagesByConversation: Map<String, List<ChatMessage>>) {
    val existingIds = pendingOutgoingQueue.mapTo(mutableSetOf()) { it.messageId }
    val pendingMsgs = messagesByConversation.values
      .asSequence()
      .flatten()
      .filter { it.isLocal && !it.isSystem && it.deliveryState == MessageDeliveryState.SENDING }
      .sortedBy { it.timestampMillis }
      .toList()
    if (pendingMsgs.isEmpty()) return

    val itemsToAdd = withContext(Dispatchers.IO) {
      pendingMsgs.mapNotNull { msg ->
        if (msg.messageIdOrFallback() in existingIds) return@mapNotNull null
        existingIds.add(msg.id)
        val att = msg.attachment
        if (att == null) {
          QueuedOutgoingPayload.TextMessage(
            messageId = msg.id,
            conversationId = msg.conversationId,
            senderId = msg.senderId,
            senderName = msg.senderName,
            subscriberId = msg.subscriberId,
            text = msg.text,
            timestampMillis = msg.timestampMillis,
            replyToId = msg.replyToId,
            replyToSender = msg.replyToSender,
            replyToPreview = msg.replyToPreview,
          )
        } else {
          val fileBytes = att.localPathOrUri
            .takeIf { it.isNotBlank() }
            ?.let { path -> runCatching { File(path).takeIf { it.exists() }?.readBytes() }.getOrNull() }
            ?: ByteArray(0)
          if (att.isVoiceNote && fileBytes.isEmpty()) {
            return@mapNotNull null
          }
          QueuedOutgoingPayload.AttachmentMessage(
            messageId = msg.id,
            conversationId = msg.conversationId,
            senderId = msg.senderId,
            senderName = msg.senderName,
            fileId = att.id,
            fileName = att.fileName,
            mimeType = att.mimeType,
            sizeBytes = att.sizeBytes,
            bytes = fileBytes,
            isVoiceNote = att.isVoiceNote,
            durationSeconds = att.durationSeconds,
            timestampMillis = msg.timestampMillis,
          )
        }
      }
    }
    if (itemsToAdd.isNotEmpty()) {
      pendingOutgoingQueue.addAll(itemsToAdd)
    }
  }

  private fun ChatMessage.messageIdOrFallback(): String = id

  private fun triggerPendingQueuePairing() {
    if (!_uiState.value.isUnlocked || pendingOutgoingQueue.isEmpty()) return
    pendingOutgoingQueue
      .map { it.conversationId }
      .distinct()
      .forEach { convId ->
        ensureAutoPairingForConversation(convId)
      }
  }

  private fun registerNetworkConnectivityObserver() {
    if (connectivityCallbackRegistered) return
    val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
    val callback = object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) {
        onSystemNetworkRestored()
      }

      override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
          onSystemNetworkRestored()
        }
      }
    }
    runCatching {
      cm.registerDefaultNetworkCallback(callback)
      networkCallback = callback
      connectivityCallbackRegistered = true
    }.onFailure {
      networkCallback = null
      connectivityCallbackRegistered = false
    }
  }

  private fun unregisterNetworkConnectivityObserver() {
    val cb = networkCallback ?: return
    val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    runCatching { cm?.unregisterNetworkCallback(cb) }
    networkCallback = null
    connectivityCallbackRegistered = false
  }

  private fun onSystemNetworkRestored() {
    engineScope.launch {
      if (!_uiState.value.isUnlocked) return@launch
      ensureStartedInBackground()
      if (pendingOutgoingQueue.isNotEmpty()) {
        delay(1200L)
        if (_uiState.value.isUnlocked && pendingOutgoingQueue.isNotEmpty()) {
          flushPendingOutgoingMessages()
        }
      }
    }
  }

  private fun flushPendingOutgoingMessages() {
    if (!_uiState.value.isUnlocked || pendingOutgoingQueue.isEmpty()) return
    if (!isFlushingOutgoing.compareAndSet(false, true)) {
      pendingFlushRequested.set(true)
      return
    }
    engineScope.launch(Dispatchers.IO) {
      try {
        val deliveredIds = mutableSetOf<String>()
        val items = pendingOutgoingQueue.toList()

        items.forEach { item ->
          val dispatched = when (item) {
            is QueuedOutgoingPayload.TextMessage -> {
              val conv = _uiState.value.conversations.firstOrNull { it.id == item.conversationId }
              val groupTitle = if (conv?.type == ConversationType.SWARM_GROUP) conv.title else ""
              val targetPeerKey = if (conv?.type == ConversationType.DIRECT) conv.peerId.takeIf { it.isNotBlank() } else null
              val sentDc = webRtcEngine.sendChatMessage(
                id = item.messageId,
                conversationId = item.conversationId,
                senderId = item.senderId,
                senderName = item.senderName,
                subscriberId = item.subscriberId,
                text = item.text,
                timestampMillis = item.timestampMillis,
                replyToId = item.replyToId,
                replyToSender = item.replyToSender,
                replyToPreview = item.replyToPreview,
                targetPeerKey = targetPeerKey,
                mentionedPeerIds = item.mentionedPeerIds,
              )
              val sentSig = dispatchTextOverSignaling(
                id = item.messageId,
                conversationId = item.conversationId,
                groupTitle = groupTitle,
                senderId = item.senderId,
                senderName = item.senderName,
                subscriberId = item.subscriberId,
                text = item.text,
                timestampMillis = item.timestampMillis,
                replyToId = item.replyToId,
                replyToSender = item.replyToSender,
                replyToPreview = item.replyToPreview,
              )
              sentDc || sentSig
            }
            is QueuedOutgoingPayload.AttachmentMessage -> {
              val targetPeerKey = directTargetPeerKey(item.conversationId)
              if (item.isVoiceNote) {
                webRtcEngine.sendFileOverDataChannel(
                  messageId = item.messageId,
                  conversationId = item.conversationId,
                  senderId = item.senderId,
                  senderName = item.senderName,
                  fileId = item.fileId,
                  fileName = item.fileName,
                  mimeType = item.mimeType,
                  bytes = item.bytes,
                  isVoiceNote = true,
                  durationSeconds = item.durationSeconds,
                  timestampMillis = item.timestampMillis,
                  targetPeerKey = targetPeerKey,
                )
              } else {
                webRtcEngine.sendFileMetadataOffer(
                  messageId = item.messageId,
                  conversationId = item.conversationId,
                  senderId = item.senderId,
                  senderName = item.senderName,
                  fileId = item.fileId,
                  fileName = item.fileName,
                  mimeType = item.mimeType,
                  sizeBytes = item.sizeBytes,
                  isVoiceNote = false,
                  durationSeconds = item.durationSeconds,
                  timestampMillis = item.timestampMillis,
                  targetPeerKey = targetPeerKey,
                  isViewOnce = item.isViewOnce,
                )
              }
            }
          }
          if (dispatched) {
            deliveredIds += item.messageId
          }
        }

        if (deliveredIds.isNotEmpty()) {
          pendingOutgoingQueue.removeAll { it.messageId in deliveredIds }
          _uiState.update { state ->
            val updatedMap = state.messagesByConversation.mapValues { (_, list) ->
              list.map { msg ->
                if (msg.id in deliveredIds && msg.deliveryState == MessageDeliveryState.SENDING) {
                  msg.copy(deliveryState = MessageDeliveryState.SENT)
                } else msg
              }
            }
            state.copy(messagesByConversation = updatedMap)
          }
          persistWorkspaceAsync()
        }
      } finally {
        isFlushingOutgoing.set(false)
        if (pendingFlushRequested.getAndSet(false) && _uiState.value.isUnlocked && pendingOutgoingQueue.isNotEmpty()) {
          flushPendingOutgoingMessages()
        }
      }
    }
  }

  private fun ensureAutoPairingForConversation(conversationId: String) {
    val state = _uiState.value
    if (!state.isUnlocked) return
    val conv = state.conversations.firstOrNull { it.id == conversationId } ?: return
    val targetPeers = when (conv.type) {
      ConversationType.DIRECT -> listOfNotNull(conv.peerId.takeIf { it.isNotBlank() })
      ConversationType.SWARM_GROUP -> conv.members
        .map { it.peerId }
        .filter { it.isNotBlank() && !it.equals(state.myPeerId, ignoreCase = true) }
    }
    if (targetPeers.isEmpty()) return

    val now = System.currentTimeMillis()
    targetPeers.forEach { peerId ->
      if (webRtcEngine.isPeerDataChannelOpen(peerId)) return@forEach
      val lastAttempt = autoPairingInFlight[peerId] ?: 0L
      if (now - lastAttempt < AUTO_PAIR_COOLDOWN_MS) return@forEach

      autoPairingInFlight[peerId] = now
      peerOfferConversationMap[peerId] = conversationId
      pendingMeshTargetPeerId = peerId

      val contact = state.contacts.firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }
      contact?.publicKeyBase64?.takeIf { it.isNotBlank() }?.let { pubKey ->
        meshTargetPublicKeys[peerId] = pubKey
        pendingMeshTargetPublicKey = pubKey
      }

      val lanPeer = state.lanDiscoveredPeers.firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }
        ?: contact?.takeIf { !it.lastKnownLanIp.isNullOrBlank() }
      val lanIp = lanPeer?.lastKnownLanIp
      val hasSignalingReady = meshSignaling.hasAnyConnectedRelay() ||
        wsTransport.isConnected ||
        localWsServer.hasConnectedClients()

      if (!lanIp.isNullOrBlank() && !wsTransport.isConnected) {
        if (peerId !in pendingAutoOfferPeers) {
          pendingAutoOfferPeers.add(peerId)
        }
        webRtcEngine.upnpPortMapper.ensurePortMappedAsync()
        wsTransport.connect("ws://$lanIp:${lanPeer.lanWsPort}")
      } else if (hasSignalingReady) {
        webRtcEngine.upnpPortMapper.ensurePortMappedAsync()
        webRtcEngine.createOffer(isRenegotiation = false, peerKey = peerId)
      }
    }
  }

  fun closeUpnpMapping() {
    webRtcEngine.upnpPortMapper.closePortMapping()
  }

  fun cleanupTransientUiOnDestroy() {
    bannerDismissJob?.cancel()
    bannerDismissJob = null
    statusBannerDismissJob?.cancel()
    statusBannerDismissJob = null
    localTypingIdleJob?.cancel()
    localTypingIdleJob = null
    if (_uiState.value.voiceRecording.isRecording) {
      cancelVoiceRecording()
    }
    voiceRecTimerJob?.cancel()
    voiceRecTimerJob = null
    val state = _uiState.value
    if (!state.callState.isInCall && state.incomingCallPrompt == null) {
      callTimeoutJob?.cancel()
      callTimeoutJob = null
      ringingTimeoutJob?.cancel()
      ringingTimeoutJob = null
      incomingConnectTimeoutJob?.cancel()
      incomingConnectTimeoutJob = null
      mediaActivationJob?.cancel()
      mediaActivationJob = null
      groupCallNoticeJob?.cancel()
      groupCallNoticeJob = null
      webRtcEngine.stopAudioWatchdog()
      webRtcEngine.forceReleaseAudio()
      notificationAdapter.stopIncomingCallAlert()
      com.example.notifications.IncomingCallFloatingOverlay.dismiss(appContext)
    }
  }

  fun shutdown() {
    unregisterNetworkConnectivityObserver()
    callTimerJob?.cancel()
    callTimeoutJob?.cancel()
    ringingTimeoutJob?.cancel()
    incomingConnectTimeoutJob?.cancel()
    mediaActivationJob?.cancel()
    voiceRecTimerJob?.cancel()
    bannerDismissJob?.cancel()
    statusBannerDismissJob?.cancel()
    groupCallNoticeJob?.cancel()
    localTypingIdleJob?.cancel()
    disappearingCleanupJob?.cancel()
    disappearingCleanupJob = null
    remoteTypingExpiryJobs.values.forEach { it.cancel() }
    remoteTypingExpiryJobs.clear()
    voiceRecorder.stopAndDiscard()
    voicePlayer.stop()
    notificationAdapter.stopAllAlerts()
    lanDiscovery.dispose()
    wsTransport.dispose()
    localWsServer.dispose()
    meshSignaling.dispose()
    webRtcEngine.dispose()
    runCatching { engineScope.cancel() }
    synchronized(Companion) {
      if (instance === this) {
        instance = null
      }
    }
  }
}

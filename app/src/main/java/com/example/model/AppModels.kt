package com.example.model

enum class PresenceStatus(val arabicLabel: String) {
  ONLINE("متصل"),
  BUSY("مشغول"),
  OFFLINE("غير متصل"),
}

data class SubscriberCode(
  val code: String,
  val label: String,
  val isVip: Boolean = false,
  val isEnabled: Boolean = true,
  val cellKey: String = "",
)

enum class ConnectionStatus(val arabicLabel: String) {
  LOCKED("مقفل"),
  DISCONNECTED("غير متصل"),
  WAITING_FOR_PEER("بانتظار الطرف الآخر"),
  SIGNALING("جاري تبادل الإشارة..."),
  CONNECTING("جاري الاتصال..."),
  CONNECTED_LAN("متصل - شبكة محلية (LAN)"),
  CONNECTED_WAN("متصل - P2P عبر الإنترنت"),
  FAILED("تعذر الاتصال"),
}

enum class NetworkPathType(val arabicLabel: String) {
  UNKNOWN("لم يُحدد بعد"),
  LAN_HOST("مباشر محلي (Host LAN)"),
  WAN_DIRECT("مباشر P2P (STUN)"),
  TURN_RELAY("مرحّل مشفر (TURN)"),
}

enum class SignalingTransportMode(val arabicLabel: String) {
  DECENTRALIZED_MESH("الشبكة اللامركزية (تلقائي عبر الإنترنت)"),
  LAN_DIRECT("الشبكة المحلية (تلقائي LAN)"),
}

enum class ConversationType {
  DIRECT,
  SWARM_GROUP,
}

enum class AppLanguage(val code: String, val nativeLabel: String) {
  ARABIC("ar", "العربية"),
  ENGLISH("en", "English"),
}

enum class AppThemeMode(val arabicLabel: String, val englishLabel: String) {
  DARK("الوضع الليلي", "Dark"),
  LIGHT("الوضع النهاري", "Light"),
}

enum class MessageDeliveryState(val symbol: String, val rank: Int) {
  SENDING("…", 0),
  SENT("✓", 1),
  DELIVERED("✓✓", 2),
  READ("✓✓✓", 3),
}

data class DecentralizedPeer(
  val peerId: String,
  val displayName: String,
  val alias: String = "",
  val publicKeyBase64: String = "",
  val isTrusted: Boolean = true,
  val presence: PresenceStatus = PresenceStatus.OFFLINE,
  val lastKnownLanIp: String? = null,
  val lanWsPort: Int = 8765,
  val isOnlineOnLan: Boolean = false,
)

data class SwarmMember(
  val peerId: String,
  val displayName: String,
  val isAdmin: Boolean = false,
  val presence: PresenceStatus = PresenceStatus.OFFLINE,
)

data class ConversationThread(
  val id: String,
  val type: ConversationType,
  val title: String,
  val peerId: String = "",
  val alias: String = "",
  val cellKey: String = "",
  val presence: PresenceStatus = PresenceStatus.OFFLINE,
  val members: List<SwarmMember> = emptyList(),
  val lastMessagePreview: String = "",
  val lastTimestampMillis: Long = System.currentTimeMillis(),
  val unreadCount: Int = 0,
  val isMuted: Boolean = false,
)

data class AttachmentInfo(
  val id: String,
  val fileName: String,
  val mimeType: String,
  val sizeBytes: Long,
  val localPathOrUri: String,
  val isVoiceNote: Boolean = false,
  val durationSeconds: Long = 0L,
  val isDownloaded: Boolean = true,
  val isDownloading: Boolean = false,
  val senderPeerId: String = "",
)

data class ChatMessage(
  val id: String,
  val conversationId: String,
  val senderId: String,
  val senderName: String,
  val subscriberId: String = "",
  val text: String,
  val timestampMillis: Long,
  val isLocal: Boolean,
  val isSystem: Boolean = false,
  val deliveryState: MessageDeliveryState = MessageDeliveryState.SENT,
  val replyToId: String? = null,
  val replyToSender: String? = null,
  val replyToPreview: String? = null,
  val reactions: Map<String, List<String>> = emptyMap(),
  val attachment: AttachmentInfo? = null,
)

data class PendingRequest(
  val id: String,
  val fromPeerId: String,
  val fromDisplayName: String,
  val fromAlias: String = "",
  val fromPublicKey: String = "",
  val isCallRequest: Boolean = false,
  val isVideoCall: Boolean = false,
  val offerSdp: String = "",
  val conversationId: String = "",
  val isEncrypted: Boolean = false,
  val timestampMillis: Long = System.currentTimeMillis(),
)

data class BlockedPeer(
  val peerId: String,
  val displayName: String,
  val blockedAtMillis: Long = System.currentTimeMillis(),
)

data class DecentralizedRelayNode(
  val url: String,
  val label: String,
  val isEnabled: Boolean = true,
  val isConnected: Boolean = false,
)

data class IceServerSettings(
  val enablePublicStun: Boolean = true,
  val customStunUrl: String = "",
  val customTurnUrl: String = "",
  val customTurnUsername: String = "",
  val customTurnCredential: String = "",
)

data class MediaDeviceItem(
  val id: String,
  val name: String,
  val kindLabel: String,
)

data class MediaDevicesState(
  val audioInputs: List<MediaDeviceItem> = emptyList(),
  val audioOutputs: List<MediaDeviceItem> = emptyList(),
  val videoInputs: List<MediaDeviceItem> = emptyList(),
  val selectedAudioInputId: String = "",
  val selectedAudioOutputId: String = "",
  val selectedVideoInputId: String = "",
)

data class CallParticipant(
  val peerId: String,
  val displayName: String,
  val isLocal: Boolean = false,
  val isAudioActive: Boolean = true,
  val isVideoActive: Boolean = false,
  val isMicMuted: Boolean = false,
  val isSpeaking: Boolean = false,
  val connectionStatus: ConnectionStatus = ConnectionStatus.WAITING_FOR_PEER,
)

enum class CallLifecycleState {
  IDLE,
  CALLING,
  RINGING,
  CONNECTED,
}

data class CallState(
  val lifecycleState: CallLifecycleState = CallLifecycleState.IDLE,
  val isInCall: Boolean = false,
  val isGroupCall: Boolean = false,
  val groupTitle: String = "",
  val pendingCallId: String = "",
  val requestedVideoCall: Boolean = false,
  val statusText: String = "",
  val isAudioActive: Boolean = false,
  val isVideoActive: Boolean = false,
  val isMicMuted: Boolean = false,
  val isCameraEnabled: Boolean = true,
  val isSpeakerOn: Boolean = true,
  val isFrontCamera: Boolean = true,
  val isScreenSharing: Boolean = false,
  val screenShareNotice: String? = null,
  val showInCallChat: Boolean = false,
  val showAddParticipantSheet: Boolean = false,
  val hasRemoteAudio: Boolean = false,
  val hasRemoteVideo: Boolean = false,
  val remotePeerName: String = "",
  val remotePeerId: String = "",
  val activeCallConversationId: String = "",
  val callDurationSeconds: Long = 0L,
  val participants: List<CallParticipant> = emptyList(),
  val activeSpeakerId: String = "",
)

data class MediaAccessState(
  val hasAudioPermission: Boolean = false,
  val hasCameraPermission: Boolean = false,
  val hasCameraHardware: Boolean = true,
  val mediaNoticeArabic: String? = null,
)

data class VoiceRecordingState(
  val isRecording: Boolean = false,
  val elapsedSeconds: Long = 0L,
)

enum class SignalingListenerStatus(val arabicLabel: String) {
  CONNECTED("متصل — مستمع الإشارة نشط"),
  RECONNECTING("جاري إعادة الاتصال..."),
  DISCONNECTED("غير متصل"),
}

data class SignalingUiState(
  val transportMode: SignalingTransportMode = SignalingTransportMode.DECENTRALIZED_MESH,
  val localLanIp: String = "127.0.0.1",
  val localServerPort: Int = 8765,
  val isLocalServerRunning: Boolean = false,
  val wsServerUrlInput: String = "ws://192.168.1.100:8765",
  val wsStatusText: String = "اقتران تلقائي جاهز في الخلفية",
  val isWsConnected: Boolean = false,
  val isWsReconnecting: Boolean = false,
  val listenerStatus: SignalingListenerStatus = SignalingListenerStatus.DISCONNECTED,
  val listenerDetailText: String = "في انتظار تهيئة الاتصال",
  val isNativeBridgeActive: Boolean = false,
  val signalingFeedback: String? = null,
  val isGatheringIce: Boolean = false,
  val networkPathType: NetworkPathType = NetworkPathType.UNKNOWN,
  val relayNodes: List<DecentralizedRelayNode> = emptyList(),
  val connectedRelayCount: Int = 0,
  val targetPeerIdInput: String = "",
  val activeRemotePeerId: String = "",
  val activePeerSessionCount: Int = 0,
  val iceSettings: IceServerSettings = IceServerSettings(),
)

enum class SettingsTab(val arabicLabel: String) {
  ACCOUNT("الحساب"),
  NOTIFICATIONS("الإشعارات"),
  MEDIA("أجهزة الوسائط"),
  NETWORK_PRIVACY("الشبكة والخصوصية"),
}

data class NotificationSettingsState(
  val messageAlertsEnabled: Boolean = true,
  val callAlertsEnabled: Boolean = true,
  val vibrationEnabled: Boolean = true,
  val hasNotificationPermission: Boolean = true,
)

data class InAppMessageBanner(
  val id: String,
  val conversationId: String,
  val title: String,
  val senderName: String,
  val preview: String,
  val isGroup: Boolean = false,
  val timestampMillis: Long = System.currentTimeMillis(),
)

data class IncomingCallPrompt(
  val requestId: String,
  val callId: String = "",
  val peerId: String,
  val callerName: String,
  val groupTitle: String = "",
  val isVideoCall: Boolean = false,
  val offerSdp: String = "",
  val conversationId: String = "",
  val isEncrypted: Boolean = false,
  val isSimulatedTest: Boolean = false,
)

data class MirsalUiState(
  val isUnlocked: Boolean = false,
  val currentSubscriberCode: String = "",
  val cellKey: String = "",
  val displayName: String = "",
  val alias: String = "",
  val presence: PresenceStatus = PresenceStatus.ONLINE,
  val myPeerId: String = "",
  val myPublicKeyBase64: String = "",
  val myShareableCard: String = "",
  val strictAuthorizedOnly: Boolean = false,
  val gateError: String? = null,
  val authorizedSubscribers: List<SubscriberCode> = emptyList(),
  val contacts: List<DecentralizedPeer> = emptyList(),
  val blockedPeers: List<BlockedPeer> = emptyList(),
  val pendingRequests: List<PendingRequest> = emptyList(),
  val lanDiscoveredPeers: List<DecentralizedPeer> = emptyList(),
  val conversations: List<ConversationThread> = emptyList(),
  val activeConversationId: String? = null,
  val messagesByConversation: Map<String, List<ChatMessage>> = emptyMap(),
  val searchQuery: String = "",
  val draftMessage: String = "",
  val replyingToMessage: ChatMessage? = null,
  val voiceRecording: VoiceRecordingState = VoiceRecordingState(),
  val playingAttachmentId: String? = null,
  val connectionStatus: ConnectionStatus = ConnectionStatus.LOCKED,
  val callState: CallState = CallState(),
  val mediaAccess: MediaAccessState = MediaAccessState(),
  val mediaDevices: MediaDevicesState = MediaDevicesState(),
  val signaling: SignalingUiState = SignalingUiState(),
  val isDataChannelOpen: Boolean = false,
  val showDetailsDrawer: Boolean = false,
  val showSettingsModal: Boolean = false,
  val activeSettingsTab: SettingsTab = SettingsTab.ACCOUNT,
  val showQrModal: Boolean = false,
  val showAddContactModal: Boolean = false,
  val showCreateSwarmModal: Boolean = false,
  val showSubscribersModal: Boolean = false,
  val showConnectionSheet: Boolean = false,
  val statusBannerMessage: String? = null,
  val appLanguage: AppLanguage = AppLanguage.ARABIC,
  val themeMode: AppThemeMode = AppThemeMode.DARK,
  val notificationSettings: NotificationSettingsState = NotificationSettingsState(),
  val activeMessageBanner: InAppMessageBanner? = null,
  val incomingCallPrompt: IncomingCallPrompt? = null,
)

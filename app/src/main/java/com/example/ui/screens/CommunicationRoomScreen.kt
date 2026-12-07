package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.model.AttachmentInfo
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.model.DecentralizedPeer
import com.example.model.IceServerSettings
import com.example.model.MirsalUiState
import com.example.model.SettingsTab
import com.example.model.SignalingTransportMode
import com.example.model.VideoQuality
import com.example.ui.components.ChatWorkspacePanel
import com.example.ui.components.DetailsDrawerPanel
import com.example.ui.components.InCallOverlay
import com.example.ui.components.IncomingCallOverlay
import com.example.ui.components.LocalConnectionPanel
import com.example.ui.components.MediaNoticeBanner
import com.example.ui.components.TopMessageToastBanner
import com.example.ui.components.WorkspaceSidebar
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.webrtc.WebRtcEngine

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunicationRoomScreen(
  uiState: MirsalUiState,
  webRtcEngine: WebRtcEngine,
  onCyclePresence: () -> Unit,
  onOpenAddContact: () -> Unit,
  onOpenContacts: () -> Unit = {},
  onOpenQr: () -> Unit,
  onOpenCreateSwarm: () -> Unit,
  onOpenSettings: (SettingsTab) -> Unit,
  onToggleThemeMode: () -> Unit,
  onToggleLanguage: () -> Unit,
  onSearchQueryChange: (String) -> Unit,
  onAddPeerOrStartChat: (String, (String?) -> Unit) -> Unit,
  onSelectConversation: (String) -> Unit,
  onClearActiveConversation: () -> Unit,
  onAcceptPendingRequest: (String) -> Unit,
  onDeclinePendingRequest: (String) -> Unit,
  onBlockPendingRequest: (String) -> Unit,
  onSimulatePendingRequest: () -> Unit,
  onStartAudioCall: () -> Unit,
  onStartVideoCall: () -> Unit,
  onOpenConnectionSheet: (Boolean) -> Unit,
  onToggleDetailsDrawer: (Boolean) -> Unit,
  onDraftChange: (String) -> Unit,
  onSendMessage: () -> Unit,
  onAttachFileClick: () -> Unit,
  onStartVoiceRecording: () -> Unit,
  onStopAndSendVoiceNote: () -> Unit,
  onCancelVoiceRecording: () -> Unit,
  onReplyToMessage: (ChatMessage) -> Unit,
  onCancelReply: () -> Unit,
  onToggleReaction: (String, String) -> Unit,
  onTogglePinMessage: (String) -> Unit = {},
  onEditMessage: (String, String) -> Unit = { _, _ -> },
  onDeleteMessage: (String) -> Unit = {},
  onSetDisappearingDuration: (Long) -> Unit = {},
  onSavePeerToContacts: () -> Unit = {},
  onBlockPeer: (String, String) -> Unit = { _, _ -> },
  onUnblockPeer: (String) -> Unit = {},
  onTogglePlayAttachment: (AttachmentInfo) -> Unit,
  onAddMemberToSwarm: (String, (String?) -> Unit) -> Unit,
  onToggleMemberAdmin: (String) -> Unit,
  onRemoveMemberFromSwarm: (String) -> Unit,
  onToggleMuteConversation: () -> Unit,
  onClearMessages: () -> Unit,
  onLeaveOrDeleteConversation: () -> Unit,
  onToggleMute: () -> Unit,
  onToggleSpeakerphone: () -> Unit,
  onToggleCamera: () -> Unit,
  onSelectVideoQuality: (VideoQuality) -> Unit = {},
  onSwitchCamera: () -> Unit,
  onToggleScreenShare: () -> Unit,
  onToggleInCallChat: () -> Unit,
  onSetShowAddParticipant: (Boolean) -> Unit,
  onInviteParticipant: (DecentralizedPeer) -> Unit,
  onSelectActiveSpeaker: (String) -> Unit,
  onEndCall: () -> Unit,
  onRequestMediaPermissions: () -> Unit,
  onDismissMediaNotice: () -> Unit,
  onDismissStatusBanner: () -> Unit,
  onSelectTransport: (SignalingTransportMode) -> Unit,
  onTargetPeerInputChange: (String) -> Unit,
  onCallDecentralizedByInput: () -> Unit,
  onCallLanPeer: (DecentralizedPeer) -> Unit,
  onAddRelayNode: (String, String, (Boolean) -> Unit) -> Unit,
  onToggleRelayNode: (String) -> Unit,
  onRemoveRelayNode: (String) -> Unit,
  onSaveIceSettings: (IceServerSettings) -> Unit,
  onTriggerAutoPair: () -> Unit,
  onWsUrlChange: (String) -> Unit,
  onToggleLocalServer: () -> Unit,
  onConnectWs: () -> Unit,
  onDisconnectWs: () -> Unit,
  onReconnectSignaling: () -> Unit,
  onResetSession: () -> Unit,
  onOpenBannerConversation: (String) -> Unit,
  onDismissMessageBanner: () -> Unit,
  onAcceptIncomingCall: () -> Unit,
  onDeclineIncomingCall: () -> Unit,
  onBlockIncomingCall: () -> Unit,
  isInPipMode: Boolean = false,
  onEnterPipMode: () -> Boolean = { false },
  onDownloadAttachment: (AttachmentInfo) -> Unit = {},
  onMarkViewOnceOpened: (String, String) -> Unit = { _, _ -> },
  onUpdateSwarmGroupAvatar: (Uri) -> Unit = {},
  onBuildSwarmInviteLink: (ConversationThread) -> String = { "kaibacell://join?id=${it.id}" },
  onMentionMemberSelected: (peerId: String, displayName: String) -> Unit = { _, _ -> },
) {
  val activeConv = remember(uiState.conversations, uiState.activeConversationId) {
    uiState.conversations.firstOrNull { it.id == uiState.activeConversationId }
  }
  val activeMessages = remember(uiState.messagesByConversation, activeConv?.id) {
    activeConv?.let { uiState.messagesByConversation[it.id] }.orEmpty()
  }
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(colors.canvas),
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .imePadding(),
    ) {
      // Transient status & media permission banners
      AnimatedVisibility(visible = !uiState.statusBannerMessage.isNullOrBlank()) {
        Surface(
          color = colors.accentSkySurface,
          border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
          shape = MaterialTheme.shapes.small,
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = uiState.statusBannerMessage.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = colors.accentSky,
              modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismissStatusBanner, modifier = Modifier.size(30.dp)) {
              Icon(Icons.Rounded.Close, contentDescription = strings.dismissAlertDesc, tint = colors.accentSky, modifier = Modifier.size(16.dp))
            }
          }
        }
      }

      AnimatedVisibility(visible = !uiState.mediaAccess.mediaNoticeArabic.isNullOrBlank()) {
        MediaNoticeBanner(
          message = uiState.mediaAccess.mediaNoticeArabic.orEmpty(),
          showGrantButton = !uiState.mediaAccess.hasAudioPermission || !uiState.mediaAccess.hasCameraPermission,
          onGrantPermissions = onRequestMediaPermissions,
          onDismiss = onDismissMediaNotice,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
      }

      BoxWithConstraints(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
      ) {
        val isSplitPane = maxWidth >= 840.dp

        if (isSplitPane) {
          Row(modifier = Modifier.fillMaxSize()) {
            WorkspaceSidebar(
              uiState = uiState,
              onCyclePresence = onCyclePresence,
              onOpenAddContact = onOpenAddContact,
              onOpenContacts = onOpenContacts,
              onOpenQr = onOpenQr,
              onOpenCreateSwarm = onOpenCreateSwarm,
              onOpenSettings = { onOpenSettings(SettingsTab.ACCOUNT) },
              onToggleThemeMode = onToggleThemeMode,
              onToggleLanguage = onToggleLanguage,
              onSearchQueryChange = onSearchQueryChange,
              onAddPeerOrStartChat = onAddPeerOrStartChat,
              onSelectConversation = onSelectConversation,
              onAcceptPendingRequest = onAcceptPendingRequest,
              onDeclinePendingRequest = onDeclinePendingRequest,
              onBlockPendingRequest = onBlockPendingRequest,
              onCallLanPeer = onCallLanPeer,
              modifier = Modifier.width(340.dp),
            )
            VerticalDivider(color = colors.divider)
            ChatWorkspacePanel(
              uiState = uiState,
              activeConversation = activeConv,
              messages = activeMessages,
              showBackButton = false,
              onBackToSidebar = onClearActiveConversation,
              onStartAudioCall = onStartAudioCall,
              onStartVideoCall = onStartVideoCall,
              onOpenConnectionSheet = { onOpenConnectionSheet(!uiState.showConnectionSheet) },
              onToggleDetailsDrawer = { onToggleDetailsDrawer(!uiState.showDetailsDrawer) },
              onDraftChange = onDraftChange,
              onSendMessage = onSendMessage,
              onAttachFileClick = onAttachFileClick,
              onStartVoiceRecording = onStartVoiceRecording,
              onStopAndSendVoiceNote = onStopAndSendVoiceNote,
              onCancelVoiceRecording = onCancelVoiceRecording,
              onReplyToMessage = onReplyToMessage,
              onCancelReply = onCancelReply,
              onToggleReaction = onToggleReaction,
              onTogglePinMessage = onTogglePinMessage,
              onEditMessage = onEditMessage,
              onDeleteMessage = onDeleteMessage,
              onSetDisappearingDuration = onSetDisappearingDuration,
              onSavePeerToContacts = onSavePeerToContacts,
              onBlockPeer = onBlockPeer,
              onUnblockPeer = onUnblockPeer,
              onTogglePlayAttachment = onTogglePlayAttachment,
              onDownloadAttachment = onDownloadAttachment,
              onMarkViewOnceOpened = onMarkViewOnceOpened,
              onMentionMemberSelected = onMentionMemberSelected,
              modifier = Modifier.weight(1f),
            )
            if (uiState.showDetailsDrawer && activeConv != null) {
              VerticalDivider(color = colors.divider)
              DetailsDrawerPanel(
                conversation = activeConv,
                messages = activeMessages,
                contacts = uiState.contacts,
                myPeerId = uiState.myPeerId,
                onAddMemberToSwarm = onAddMemberToSwarm,
                onToggleMemberAdmin = onToggleMemberAdmin,
                onRemoveMemberFromSwarm = onRemoveMemberFromSwarm,
                onUpdateGroupAvatar = onUpdateSwarmGroupAvatar,
                onBuildSwarmInviteLink = onBuildSwarmInviteLink,
                onToggleMute = onToggleMuteConversation,
                onClearMessages = onClearMessages,
                onLeaveOrDeleteConversation = onLeaveOrDeleteConversation,
                onSaveToContacts = onSavePeerToContacts,
                onOpenQr = onOpenQr,
                onClose = { onToggleDetailsDrawer(false) },
                modifier = Modifier.width(310.dp),
              )
            }
          }
        } else {
          // Compact handheld adaptive navigation with smooth transition
          AnimatedContent(
            targetState = activeConv?.id,
            transitionSpec = {
              if (targetState != null) {
                (slideInHorizontally(tween(240)) { it / 5 } + fadeIn(tween(220))) togetherWith
                  (slideOutHorizontally(tween(200)) { -it / 6 } + fadeOut(tween(180)))
              } else {
                (slideInHorizontally(tween(240)) { -it / 5 } + fadeIn(tween(220))) togetherWith
                  (slideOutHorizontally(tween(200)) { it / 6 } + fadeOut(tween(180)))
              }
            },
            label = "compact_sidebar_chat_transition",
          ) { convId ->
            val conv = remember(convId, uiState.conversations) {
              if (convId == null) null else uiState.conversations.firstOrNull { it.id == convId }
            }
            if (conv == null) {
              WorkspaceSidebar(
                uiState = uiState,
                onCyclePresence = onCyclePresence,
                onOpenAddContact = onOpenAddContact,
                onOpenContacts = onOpenContacts,
                onOpenQr = onOpenQr,
                onOpenCreateSwarm = onOpenCreateSwarm,
                onOpenSettings = { onOpenSettings(SettingsTab.ACCOUNT) },
                onToggleThemeMode = onToggleThemeMode,
                onToggleLanguage = onToggleLanguage,
                onSearchQueryChange = onSearchQueryChange,
                onAddPeerOrStartChat = onAddPeerOrStartChat,
                onSelectConversation = onSelectConversation,
                onAcceptPendingRequest = onAcceptPendingRequest,
                onDeclinePendingRequest = onDeclinePendingRequest,
                onBlockPendingRequest = onBlockPendingRequest,
                onCallLanPeer = onCallLanPeer,
                modifier = Modifier.fillMaxSize(),
              )
            } else {
              BackHandler(enabled = !uiState.callState.isInCall) {
                if (uiState.showDetailsDrawer) {
                  onToggleDetailsDrawer(false)
                } else {
                  onClearActiveConversation()
                }
              }
              val convMessages = remember(uiState.messagesByConversation, conv.id) {
                uiState.messagesByConversation[conv.id].orEmpty()
              }
              ChatWorkspacePanel(
                uiState = uiState,
                activeConversation = conv,
                messages = convMessages,
                showBackButton = true,
                onBackToSidebar = onClearActiveConversation,
                onStartAudioCall = onStartAudioCall,
                onStartVideoCall = onStartVideoCall,
                onOpenConnectionSheet = { onOpenConnectionSheet(true) },
                onToggleDetailsDrawer = { onToggleDetailsDrawer(true) },
                onDraftChange = onDraftChange,
                onSendMessage = onSendMessage,
                onAttachFileClick = onAttachFileClick,
                onStartVoiceRecording = onStartVoiceRecording,
                onStopAndSendVoiceNote = onStopAndSendVoiceNote,
                onCancelVoiceRecording = onCancelVoiceRecording,
                onReplyToMessage = onReplyToMessage,
                onCancelReply = onCancelReply,
                onToggleReaction = onToggleReaction,
                onTogglePinMessage = onTogglePinMessage,
                onEditMessage = onEditMessage,
                onDeleteMessage = onDeleteMessage,
                onSetDisappearingDuration = onSetDisappearingDuration,
                onSavePeerToContacts = onSavePeerToContacts,
                onBlockPeer = onBlockPeer,
                onUnblockPeer = onUnblockPeer,
                onTogglePlayAttachment = onTogglePlayAttachment,
                onDownloadAttachment = onDownloadAttachment,
                onMarkViewOnceOpened = onMarkViewOnceOpened,
                onMentionMemberSelected = onMentionMemberSelected,
                modifier = Modifier.fillMaxSize(),
              )
            }
          }

          if (uiState.showDetailsDrawer && activeConv != null) {
            ModalBottomSheet(
              onDismissRequest = { onToggleDetailsDrawer(false) },
              sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
              containerColor = colors.surface,
            ) {
              DetailsDrawerPanel(
                conversation = activeConv,
                messages = activeMessages,
                contacts = uiState.contacts,
                myPeerId = uiState.myPeerId,
                onAddMemberToSwarm = onAddMemberToSwarm,
                onToggleMemberAdmin = onToggleMemberAdmin,
                onRemoveMemberFromSwarm = onRemoveMemberFromSwarm,
                onUpdateGroupAvatar = onUpdateSwarmGroupAvatar,
                onBuildSwarmInviteLink = onBuildSwarmInviteLink,
                onToggleMute = onToggleMuteConversation,
                onClearMessages = onClearMessages,
                onLeaveOrDeleteConversation = onLeaveOrDeleteConversation,
                onSaveToContacts = onSavePeerToContacts,
                onOpenQr = onOpenQr,
                onClose = { onToggleDetailsDrawer(false) },
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f),
              )
            }
          }
        }
      }
    }

    // Signaling & Connection Bottom Sheet
    if (uiState.showConnectionSheet && !isInPipMode) {
      ModalBottomSheet(
        onDismissRequest = { onOpenConnectionSheet(false) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
      ) {
        LocalConnectionPanel(
          signaling = uiState.signaling,
          connectionStatus = uiState.connectionStatus,
          myPeerId = uiState.myPeerId,
          lanDiscoveredPeers = uiState.lanDiscoveredPeers,
          appLanguage = uiState.appLanguage,
          onSelectTransport = onSelectTransport,
          onTargetPeerInputChange = onTargetPeerInputChange,
          onCallDecentralizedByInput = onCallDecentralizedByInput,
          onCallLanPeer = onCallLanPeer,
          onAddRelayNode = onAddRelayNode,
          onToggleRelayNode = onToggleRelayNode,
          onRemoveRelayNode = onRemoveRelayNode,
          onSaveIceSettings = onSaveIceSettings,
          onTriggerAutoPair = onTriggerAutoPair,
          onWsUrlChange = onWsUrlChange,
          onToggleLocalServer = onToggleLocalServer,
          onConnectWs = onConnectWs,
          onDisconnectWs = onDisconnectWs,
          onReconnectSignaling = onReconnectSignaling,
          onResetSession = onResetSession,
          modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f),
        )
      }
    }

    // Full-screen In-Call Overlay with Draggable PiP & System Picture-in-Picture support
    if (uiState.callState.isInCall) {
      BackHandler(enabled = !isInPipMode) {
        if (!onEnterPipMode()) {
          onEndCall()
        }
      }
      val callConvMessages = remember(
        uiState.messagesByConversation,
        uiState.callState.activeCallConversationId,
        uiState.activeConversationId,
      ) {
        uiState.messagesByConversation[
          uiState.callState.activeCallConversationId.ifBlank { uiState.activeConversationId.orEmpty() }
        ].orEmpty()
      }

      InCallOverlay(
        callState = uiState.callState,
        webRtcEngine = webRtcEngine,
        inCallMessages = callConvMessages,
        draftMessage = uiState.draftMessage,
        contacts = uiState.contacts,
        myAvatarUri = uiState.profileImageUri,
        onDraftChange = onDraftChange,
        onSendInCallMessage = onSendMessage,
        onSelectActiveSpeaker = onSelectActiveSpeaker,
        onToggleMute = onToggleMute,
        onToggleSpeakerphone = onToggleSpeakerphone,
        onToggleCamera = onToggleCamera,
        currentVideoQuality = uiState.currentVideoQuality,
        onSelectVideoQuality = onSelectVideoQuality,
        onSwitchCamera = onSwitchCamera,
        onToggleScreenShare = onToggleScreenShare,
        onToggleInCallChat = onToggleInCallChat,
        onSetShowAddParticipant = onSetShowAddParticipant,
        onInviteParticipant = onInviteParticipant,
        onEndCall = onEndCall,
        isInPipMode = isInPipMode,
        onEnterPipMode = { onEnterPipMode() },
      )
    }

    // Incoming Call Full-Screen Overlay
    val incomingPrompt = uiState.incomingCallPrompt
    if (incomingPrompt != null && !uiState.callState.isInCall && !isInPipMode) {
      BackHandler {
        onDeclineIncomingCall()
      }
      IncomingCallOverlay(
        prompt = incomingPrompt,
        vibrationEnabled = uiState.notificationSettings.vibrationEnabled,
        onAccept = onAcceptIncomingCall,
        onDecline = onDeclineIncomingCall,
        onBlock = onBlockIncomingCall,
      )
    }

    // Floating Top In-App Message Toast Banner
    AnimatedVisibility(
      visible = uiState.activeMessageBanner != null && !isInPipMode,
      enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
      exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
      modifier = Modifier
        .align(Alignment.TopCenter)
        .statusBarsPadding()
        .padding(horizontal = 12.dp, vertical = 8.dp)
        .widthIn(max = 520.dp),
    ) {
      uiState.activeMessageBanner?.let { banner ->
        TopMessageToastBanner(
          banner = banner,
          onOpen = onOpenBannerConversation,
          onDismiss = onDismissMessageBanner,
        )
      }
    }
  }
}

package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.model.AttachmentInfo
import com.example.model.ChatMessage
import com.example.model.ConversationThread
import com.example.model.DecentralizedPeer
import com.example.model.IceServerSettings
import com.example.model.MirsalUiState
import com.example.model.SettingsTab
import com.example.model.SignalingTransportMode
import com.example.model.VideoQuality
import com.example.service.KaibaCellEngine
import com.example.webrtc.WebRtcEngine
import kotlinx.coroutines.flow.StateFlow

/**
 * UI ViewModel bridge delegating to the process-scoped [KaibaCellEngine] so closing or swiping
 * the UI Activity never tears down signaling listeners, message notifications, or call reception.
 */
class MirsalViewModel(application: Application) : AndroidViewModel(application) {
  private val engine = KaibaCellEngine.getInstance(application)

  val webRtcEngine: WebRtcEngine
    get() = engine.webRtcEngine

  val uiState: StateFlow<MirsalUiState>
    get() = engine.uiState

  fun setAppLanguage(language: AppLanguage) = engine.setAppLanguage(language)

  fun setThemeMode(mode: AppThemeMode) = engine.setThemeMode(mode)

  fun updateGateInputs(
    displayName: String? = null,
    alias: String? = null,
    subscriberCode: String? = null,
    cellKey: String? = null,
  ) = engine.updateGateInputs(displayName, alias, subscriberCode, cellKey)

  fun unlockRoom() = engine.unlockRoom()

  fun lockRoom() = engine.lockRoom()

  fun cyclePresence() = engine.cyclePresence()

  fun updateProfileDetails(displayName: String, alias: String) =
    engine.updateProfileDetails(displayName, alias)

  fun updateProfilePicture(uri: Uri) = engine.updateProfilePicture(uri)

  fun saveConversationPeerAsContact(conversationId: String) =
    engine.saveConversationPeerAsContact(conversationId)

  fun setStrictAuthorizedOnly(enabled: Boolean) = engine.setStrictAuthorizedOnly(enabled)

  fun regenerateDecentralizedIdentity() = engine.regenerateDecentralizedIdentity()

  fun updateSearchQuery(query: String) = engine.updateSearchQuery(query)

  fun setAppForeground(inForeground: Boolean) = engine.setAppForeground(inForeground)

  fun handleNotificationIntent(conversationId: String?, isIncomingCallWake: Boolean) =
    engine.handleNotificationIntent(conversationId, isIncomingCallWake)

  fun handleInviteDeepLink(rawUri: String) = engine.handleInviteDeepLink(rawUri)

  fun selectConversation(conversationId: String) = engine.selectConversation(conversationId)

  fun openDirectChatWithContact(peer: DecentralizedPeer) = engine.openDirectChatWithContact(peer)

  fun openConversationFromBanner(conversationId: String) =
    engine.openConversationFromBanner(conversationId)

  fun dismissMessageBanner() = engine.dismissMessageBanner()

  fun clearActiveConversationSelection() = engine.clearActiveConversationSelection()

  fun addPeerOrStartDirectChat(
    rawInput: String,
    customName: String = "",
    onResult: (String?) -> Unit,
  ) = engine.addPeerOrStartDirectChat(rawInput, customName, onResult)

  fun createSwarmGroup(
    title: String,
    memberInputs: List<String>,
    avatarUri: Uri? = null,
    onResult: (String?) -> Unit,
  ) = engine.createSwarmGroup(title, memberInputs, avatarUri, onResult)

  fun updateSwarmGroupAvatar(conversationId: String, uri: Uri) =
    engine.updateSwarmGroupAvatar(conversationId, uri)

  fun buildSwarmInviteLink(conversation: ConversationThread): String =
    engine.buildSwarmInviteLink(conversation)

  fun addMemberToActiveSwarm(rawPeerInput: String, onResult: (String?) -> Unit) =
    engine.addMemberToActiveSwarm(rawPeerInput, onResult)

  fun toggleMemberAdmin(peerId: String) = engine.toggleMemberAdmin(peerId)

  fun removeMemberFromSwarm(peerId: String) = engine.removeMemberFromSwarm(peerId)

  fun leaveOrDeleteActiveConversation() = engine.leaveOrDeleteActiveConversation()

  fun toggleMuteActiveConversation() = engine.toggleMuteActiveConversation()

  fun clearActiveConversationMessages() = engine.clearActiveConversationMessages()

  fun acceptPendingRequest(requestId: String) = engine.acceptPendingRequest(requestId)

  fun declinePendingRequest(requestId: String) = engine.declinePendingRequest(requestId)

  fun blockPendingRequest(requestId: String) = engine.blockPendingRequest(requestId)

  fun acceptIncomingCall() = engine.acceptIncomingCall()

  fun declineIncomingCall() = engine.declineIncomingCall()

  fun blockIncomingCall() = engine.blockIncomingCall()

  fun blockPeer(peerId: String, displayName: String) = engine.blockPeer(peerId, displayName)

  fun unblockPeer(peerId: String) = engine.unblockPeer(peerId)

  fun addSamplePendingRequestForTesting() = engine.addSamplePendingRequestForTesting()

  fun updateDraftMessage(text: String) = engine.updateDraftMessage(text)

  fun setReplyingTo(message: ChatMessage?) = engine.setReplyingTo(message)

  fun onSwarmMentionSelected(
    conversationId: String,
    targetPeerId: String,
    targetDisplayName: String,
  ) = engine.onSwarmMentionSelected(conversationId, targetPeerId, targetDisplayName)

  fun sendChatMessage() = engine.sendChatMessage()

  fun toggleReaction(messageId: String, emoji: String) = engine.toggleReaction(messageId, emoji)

  fun togglePinMessage(conversationId: String, messageId: String) =
    engine.togglePinMessage(conversationId, messageId)

  fun editMessage(conversationId: String, messageId: String, newText: String) =
    engine.editMessage(conversationId, messageId, newText)

  fun deleteMessage(conversationId: String, messageId: String) =
    engine.deleteMessage(conversationId, messageId)

  fun setDisappearingMessagesDuration(conversationId: String, durationMillis: Long) =
    engine.setDisappearingMessagesDuration(conversationId, durationMillis)

  fun setAppLockEnabled(enabled: Boolean, pin: String? = null) =
    engine.setAppLockEnabled(enabled, pin)

  suspend fun verifyAppLockPin(pin: String): Boolean =
    engine.verifyAppLockPin(pin)

  fun sendFileAttachment(uri: Uri, isViewOnce: Boolean = false) =
    engine.sendFileAttachment(uri, isViewOnce)

  fun markViewOnceOpened(conversationId: String, messageId: String, attachmentId: String) =
    engine.markViewOnceOpened(conversationId, messageId, attachmentId)

  fun downloadAttachment(conversationId: String, attachment: AttachmentInfo) =
    engine.downloadAttachment(conversationId, attachment)

  fun startVoiceRecording() = engine.startVoiceRecording()

  fun cancelVoiceRecording() = engine.cancelVoiceRecording()

  fun stopAndSendVoiceNote() = engine.stopAndSendVoiceNote()

  fun togglePlayAttachment(attachment: AttachmentInfo) = engine.togglePlayAttachment(attachment)

  fun startAudioCallForActiveConversation() = engine.startAudioCallForActiveConversation()

  fun startVideoCallForActiveConversation() = engine.startVideoCallForActiveConversation()

  fun selectActiveSpeaker(peerId: String) = engine.selectActiveSpeaker(peerId)

  fun endCall() = engine.endCall()

  fun releaseAudioIfIdle() = engine.releaseAudioIfIdle()

  fun toggleMicMute() = engine.toggleMicMute()

  fun toggleSpeakerphone() = engine.toggleSpeakerphone()

  fun toggleCameraEnabled() = engine.toggleCameraEnabled()

  fun onSelectVideoQuality(quality: VideoQuality) = engine.setVideoQuality(quality)

  fun switchCamera() = engine.switchCamera()

  fun toggleScreenShare() = engine.toggleScreenShare()

  fun toggleInCallChat() = engine.toggleInCallChat()

  fun setShowAddParticipantInCall(show: Boolean) = engine.setShowAddParticipantInCall(show)

  fun inviteParticipantToCall(peer: DecentralizedPeer) = engine.inviteParticipantToCall(peer)

  fun callDecentralizedPeer(peer: DecentralizedPeer) = engine.callDecentralizedPeer(peer)

  fun callLanPeerDirectly(peer: DecentralizedPeer) = engine.callLanPeerDirectly(peer)

  fun setSignalingTransportMode(mode: SignalingTransportMode) = engine.setSignalingTransportMode(mode)

  fun updateTargetPeerIdInput(value: String) = engine.updateTargetPeerIdInput(value)

  fun callDecentralizedPeerByInput() = engine.callDecentralizedPeerByInput()

  fun triggerAutomaticPairingNow() = engine.triggerAutomaticPairingNow()

  fun resetPeerSession() = engine.resetPeerSession()

  fun updateWsUrlInput(url: String) = engine.updateWsUrlInput(url)

  fun toggleLocalLanServer() = engine.toggleLocalLanServer()

  fun connectWebSocket() = engine.connectWebSocket()

  fun disconnectWebSocket() = engine.disconnectWebSocket()

  fun refreshLanIp() = engine.refreshLanIp()

  fun reconnectSignalingNow() = engine.reconnectSignalingNow(quiet = false)

  fun addRelayNode(url: String, label: String, onDone: (Boolean) -> Unit) =
    engine.addRelayNode(url, label, onDone)

  fun toggleRelayNode(url: String) = engine.toggleRelayNode(url)

  fun removeRelayNode(url: String) = engine.removeRelayNode(url)

  fun saveIceSettings(settings: IceServerSettings) = engine.saveIceSettings(settings)

  fun addSubscriberCode(code: String, label: String, isVip: Boolean, onResult: (Boolean) -> Unit) =
    engine.addSubscriberCode(code, label, isVip, onResult)

  fun toggleSubscriberEnabled(code: String) = engine.toggleSubscriberEnabled(code)

  fun removeSubscriberCode(code: String) = engine.removeSubscriberCode(code)

  fun resetDefaultSubscribers() = engine.resetDefaultSubscribers()

  suspend fun exportFullBackupJson(): String = engine.exportFullBackupJson()

  fun importFullBackupJson(rawJson: String, onComplete: (Boolean, String) -> Unit) =
    engine.importFullBackupJson(rawJson, onComplete)

  fun refreshMediaDevices() = engine.refreshMediaDevices()

  fun selectAudioInputDevice(id: String) = engine.selectAudioInputDevice(id)

  fun selectAudioOutputDevice(id: String) = engine.selectAudioOutputDevice(id)

  fun selectVideoInputDevice(id: String) = engine.selectVideoInputDevice(id)

  fun refreshMediaPermissions() = engine.refreshMediaPermissions()

  fun onPermissionsResult(results: Map<String, Boolean>) = engine.onPermissionsResult(results)

  fun dismissMediaNotice() = engine.dismissMediaNotice()

  fun refreshNotificationPermission() = engine.refreshNotificationPermission()

  fun onNotificationPermissionResult(granted: Boolean) = engine.onNotificationPermissionResult(granted)

  fun updateNotificationSettings(
    messageAlerts: Boolean = uiState.value.notificationSettings.messageAlertsEnabled,
    callAlerts: Boolean = uiState.value.notificationSettings.callAlertsEnabled,
    vibration: Boolean = uiState.value.notificationSettings.vibrationEnabled,
  ) = engine.updateNotificationSettings(messageAlerts, callAlerts, vibration)

  fun openSystemNotificationSettings() = engine.openSystemNotificationSettings()

  fun openOverlayPermissionSettings() = engine.openOverlayPermissionSettings()

  fun openFullScreenIntentSettings() = engine.openFullScreenIntentSettings()

  fun sendTestNotification() = engine.sendTestNotification()

  fun setShowDetailsDrawer(show: Boolean) = engine.setShowDetailsDrawer(show)

  fun setShowSettingsModal(show: Boolean, tab: SettingsTab = uiState.value.activeSettingsTab) =
    engine.setShowSettingsModal(show, tab)

  fun setActiveSettingsTab(tab: SettingsTab) = engine.setActiveSettingsTab(tab)

  fun setShowQrModal(show: Boolean) = engine.setShowQrModal(show)

  fun setShowAddContactModal(show: Boolean) = engine.setShowAddContactModal(show)

  fun setShowCreateSwarmModal(show: Boolean) = engine.setShowCreateSwarmModal(show)

  fun setShowSubscribersModal(show: Boolean) = engine.setShowSubscribersModal(show)

  fun setShowConnectionSheet(show: Boolean) = engine.setShowConnectionSheet(show)

  fun setShowContactsSheet(show: Boolean) = engine.setShowContactsSheet(show)

  fun dismissStatusBanner() = engine.dismissStatusBanner()

  fun cleanupTransientUiOnDestroy() = engine.cleanupTransientUiOnDestroy()

  fun ensurePreferencesHydrated() = engine.ensurePreferencesHydrated()
}

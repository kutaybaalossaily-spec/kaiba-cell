package com.example

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppLanguage
import com.example.model.AppThemeMode
import com.example.notifications.DeviceNotificationAdapter
import com.example.ui.components.AddContactModal
import com.example.ui.components.CreateSwarmModal
import com.example.ui.components.QrCodeModal
import com.example.ui.components.SettingsModal
import com.example.ui.components.SubscribersModal
import com.example.ui.screens.CommunicationRoomScreen
import com.example.ui.screens.SubscriberGateScreen
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.stringsFor
import com.example.viewmodel.MirsalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class NotificationLaunchPayload(
  val conversationId: String? = null,
  val isIncomingCallWake: Boolean = false,
  val inviteUri: String? = null,
  val nonce: Long = System.nanoTime(),
)

class MainActivity : ComponentActivity() {
  private var latestLaunchPayload by mutableStateOf<NotificationLaunchPayload?>(null)
  private var isInPipMode by mutableStateOf(false)
  private var isCallActiveForPip = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    applyIncomingCallWindowWakeFlags()
    enableEdgeToEdge()
    val launchViewModel = ViewModelProvider(this)[MirsalViewModel::class.java]
    if (savedInstanceState == null &&
      !launchViewModel.uiState.value.callState.isInCall &&
      launchViewModel.uiState.value.incomingCallPrompt == null
    ) {
      launchViewModel.clearActiveConversationSelection()
    }
    captureLaunchIntent(intent)
    setContent {
      MirsalAppRoot(
        launchPayload = latestLaunchPayload,
        onLaunchPayloadConsumed = { latestLaunchPayload = null },
        isInPipMode = isInPipMode,
        onEnterPipMode = { enterCallPictureInPictureMode() },
        onCallActiveChanged = { active ->
          isCallActiveForPip = active
          updateAutoEnterPipParams(active)
        },
      )
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    captureLaunchIntent(intent)
  }

  override fun onUserLeaveHint() {
    super.onUserLeaveHint()
    if (isCallActiveForPip && !isInPipMode) {
      enterCallPictureInPictureMode()
    }
  }

  override fun onPictureInPictureModeChanged(
    isInPictureInPictureMode: Boolean,
    newConfig: Configuration,
  ) {
    super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    isInPipMode = isInPictureInPictureMode
  }

  private fun updateAutoEnterPipParams(active: Boolean) {
    if (isFinishing || isDestroyed) return
    val hasPipFeature = runCatching {
      packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }.getOrDefault(false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasPipFeature) {
      runCatching {
        val params = PictureInPictureParams.Builder()
          .setAspectRatio(Rational(9, 16))
          .setAutoEnterEnabled(active)
          .build()
        setPictureInPictureParams(params)
      }
    }
  }

  private fun enterCallPictureInPictureMode(): Boolean {
    if (!isCallActiveForPip) return false
    if (isFinishing || isDestroyed) return false
    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return false
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    val hasPipFeature = runCatching {
      packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }.getOrDefault(false)
    if (!hasPipFeature) return false
    if (isInPipMode) return true
    return runCatching {
      val builder = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(9, 16))
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setAutoEnterEnabled(true)
      }
      enterPictureInPictureMode(builder.build())
    }.getOrDefault(false)
  }

  @Suppress("DEPRECATION")
  private fun applyIncomingCallWindowWakeFlags() {
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
      } else {
        window?.addFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
      }
    }
  }

  private fun captureLaunchIntent(incomingIntent: Intent?) {
    val safeIntent = incomingIntent ?: return
    val fromHistory = runCatching {
      (safeIntent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
    }.getOrDefault(false)
    if (fromHistory) return

    val extras = runCatching { safeIntent.extras }.getOrNull()
    val convId = extras?.let { bundle ->
      runCatching { bundle.getString(DeviceNotificationAdapter.EXTRA_CONVERSATION_ID) }.getOrNull()
    }
    val isWake = extras?.let { bundle ->
      runCatching {
        bundle.getBoolean(DeviceNotificationAdapter.EXTRA_INCOMING_CALL_WAKE, false) ||
          bundle.getBoolean(DeviceNotificationAdapter.EXTRA_IS_INCOMING_CALL, false)
      }.getOrDefault(false)
    } == true

    if (isWake) {
      applyIncomingCallWindowWakeFlags()
    }
    val dataUri = if (safeIntent.action == Intent.ACTION_VIEW) {
      runCatching { safeIntent.data?.toString() }.getOrNull()
    } else {
      null
    }
    if (!convId.isNullOrBlank() || isWake || !dataUri.isNullOrBlank()) {
      latestLaunchPayload = NotificationLaunchPayload(
        conversationId = convId,
        isIncomingCallWake = isWake,
        inviteUri = dataUri,
      )
    }
  }
}

@Composable
fun MirsalAppRoot(
  launchPayload: NotificationLaunchPayload? = null,
  onLaunchPayloadConsumed: () -> Unit = {},
  isInPipMode: Boolean = false,
  onEnterPipMode: () -> Boolean = { false },
  onCallActiveChanged: (Boolean) -> Unit = {},
  viewModel: MirsalViewModel = viewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val view = LocalView.current
  val scope = rememberCoroutineScope()
  val lifecycleOwner = LocalLifecycleOwner.current

  val isDarkTheme = uiState.themeMode == AppThemeMode.DARK
  val layoutDirection = if (uiState.appLanguage == AppLanguage.ARABIC) LayoutDirection.Rtl else LayoutDirection.Ltr
  val strings = stringsFor(uiState.appLanguage)

  var pendingCallAccept by rememberSaveable { mutableStateOf(false) }

  LaunchedEffect(uiState.callState.isInCall) {
    onCallActiveChanged(uiState.callState.isInCall)
  }

  SideEffect {
    val activity = (context as? Activity)
    val window = activity?.window
    if (window != null) {
      val keepScreenActive = uiState.callState.isInCall || uiState.incomingCallPrompt != null
      if (keepScreenActive) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      }
      val controller = WindowCompat.getInsetsController(window, view)
      val forceDarkStatusBar = uiState.callState.isInCall || uiState.incomingCallPrompt != null
      val useLightSystemBars = !isDarkTheme && !forceDarkStatusBar
      controller.isAppearanceLightStatusBars = useLightSystemBars
      controller.isAppearanceLightNavigationBars = useLightSystemBars
    }
  }

  LaunchedEffect(launchPayload?.nonce) {
    val payload = launchPayload ?: return@LaunchedEffect
    if (!payload.inviteUri.isNullOrBlank()) {
      viewModel.handleInviteDeepLink(payload.inviteUri)
    } else {
      viewModel.handleNotificationIntent(
        conversationId = payload.conversationId,
        isIncomingCallWake = payload.isIncomingCallWake,
      )
    }
    onLaunchPayloadConsumed()
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> viewModel.setAppForeground(true)
        Lifecycle.Event.ON_STOP -> viewModel.setAppForeground(false)
        Lifecycle.Event.ON_RESUME -> {
          viewModel.setAppForeground(true)
          viewModel.refreshNotificationPermission()
          viewModel.refreshMediaPermissions()
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val permissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
  ) { results ->
    viewModel.onPermissionsResult(results)
    if (pendingCallAccept) {
      pendingCallAccept = false
      viewModel.acceptIncomingCall()
    }
  }

  val notificationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    viewModel.onNotificationPermissionResult(granted)
  }

  val attachmentPicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      viewModel.sendFileAttachment(uri)
    }
  }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        val json = viewModel.exportFullBackupJson()
        withContext(Dispatchers.IO) {
          context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(json.toByteArray(Charsets.UTF_8))
          }
        }
      }
    }
  }

  val importBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        val raw = withContext(Dispatchers.IO) {
          context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }
        if (!raw.isNullOrBlank()) {
          viewModel.importFullBackupJson(raw) { _, _ -> }
        }
      }
    }
  }

  val requestAudioAndVideo: () -> Unit = {
    permissionLauncher.launch(
      arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.CAMERA,
      )
    )
  }

  val requestNotificationPermission: () -> Unit = {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      viewModel.openSystemNotificationSettings()
    }
  }

  var askedNotifPermissionOnUnlock by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(uiState.isUnlocked) {
    if (uiState.isUnlocked &&
      !askedNotifPermissionOnUnlock &&
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    ) {
      viewModel.refreshNotificationPermission()
      if (!viewModel.uiState.value.notificationSettings.hasNotificationPermission) {
        askedNotifPermissionOnUnlock = true
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  CompositionLocalProvider(
    LocalLayoutDirection provides layoutDirection,
    LocalStrings provides strings,
  ) {
    MirsalTheme(darkTheme = isDarkTheme) {
      AnimatedContent(
        targetState = uiState.isUnlocked,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "gate_room_transition",
      ) { unlocked ->
        if (!unlocked) {
          SubscriberGateScreen(
            displayName = uiState.displayName,
            alias = uiState.alias,
            subscriberCode = uiState.currentSubscriberCode,
            cellKey = uiState.cellKey,
            myPeerId = uiState.myPeerId,
            gateError = uiState.gateError,
            localLanIp = uiState.signaling.localLanIp,
            authorizedSubscribers = uiState.authorizedSubscribers,
            appLanguage = uiState.appLanguage,
            themeMode = uiState.themeMode,
            onDisplayNameChange = { viewModel.updateGateInputs(displayName = it) },
            onAliasChange = { viewModel.updateGateInputs(alias = it) },
            onSubscriberCodeChange = { viewModel.updateGateInputs(subscriberCode = it) },
            onCellKeyChange = { viewModel.updateGateInputs(cellKey = it) },
            onUnlockClick = { viewModel.unlockRoom() },
            onOpenSubscribersModal = { viewModel.setShowSubscribersModal(true) },
            onOpenQrModal = { viewModel.setShowQrModal(true) },
            onImportBackupClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
            onSetAppLanguage = viewModel::setAppLanguage,
            onSetThemeMode = viewModel::setThemeMode,
          )
        } else {
          CommunicationRoomScreen(
            uiState = uiState,
            webRtcEngine = viewModel.webRtcEngine,
            onCyclePresence = viewModel::cyclePresence,
            onOpenAddContact = { viewModel.setShowAddContactModal(true) },
            onOpenQr = { viewModel.setShowQrModal(true) },
            onOpenCreateSwarm = { viewModel.setShowCreateSwarmModal(true) },
            onOpenSettings = { tab -> viewModel.setShowSettingsModal(true, tab) },
            onToggleThemeMode = {
              val next = if (uiState.themeMode == AppThemeMode.DARK) AppThemeMode.LIGHT else AppThemeMode.DARK
              viewModel.setThemeMode(next)
            },
            onToggleLanguage = {
              val next = if (uiState.appLanguage == AppLanguage.ARABIC) AppLanguage.ENGLISH else AppLanguage.ARABIC
              viewModel.setAppLanguage(next)
            },
            onSearchQueryChange = viewModel::updateSearchQuery,
            onAddPeerOrStartChat = { input, cb -> viewModel.addPeerOrStartDirectChat(input, "", cb) },
            onSelectConversation = viewModel::selectConversation,
            onClearActiveConversation = viewModel::clearActiveConversationSelection,
            onAcceptPendingRequest = viewModel::acceptPendingRequest,
            onDeclinePendingRequest = viewModel::declinePendingRequest,
            onBlockPendingRequest = viewModel::blockPendingRequest,
            onSimulatePendingRequest = viewModel::addSamplePendingRequestForTesting,
            onStartAudioCall = {
              viewModel.startAudioCallForActiveConversation()
              if (!uiState.mediaAccess.hasAudioPermission) {
                requestAudioAndVideo()
              }
            },
            onStartVideoCall = {
              viewModel.startVideoCallForActiveConversation()
              if (!uiState.mediaAccess.hasAudioPermission || !uiState.mediaAccess.hasCameraPermission) {
                requestAudioAndVideo()
              }
            },
            onOpenConnectionSheet = viewModel::setShowConnectionSheet,
            onToggleDetailsDrawer = viewModel::setShowDetailsDrawer,
            onDraftChange = viewModel::updateDraftMessage,
            onSendMessage = viewModel::sendChatMessage,
            onAttachFileClick = { attachmentPicker.launch(arrayOf("*/*")) },
            onStartVoiceRecording = {
              if (uiState.mediaAccess.hasAudioPermission) {
                viewModel.startVoiceRecording()
              } else {
                requestAudioAndVideo()
              }
            },
            onStopAndSendVoiceNote = viewModel::stopAndSendVoiceNote,
            onCancelVoiceRecording = viewModel::cancelVoiceRecording,
            onReplyToMessage = { viewModel.setReplyingTo(it) },
            onCancelReply = { viewModel.setReplyingTo(null) },
            onToggleReaction = viewModel::toggleReaction,
            onTogglePlayAttachment = viewModel::togglePlayAttachment,
            onAddMemberToSwarm = viewModel::addMemberToActiveSwarm,
            onToggleMemberAdmin = viewModel::toggleMemberAdmin,
            onRemoveMemberFromSwarm = viewModel::removeMemberFromSwarm,
            onToggleMuteConversation = viewModel::toggleMuteActiveConversation,
            onClearMessages = viewModel::clearActiveConversationMessages,
            onLeaveOrDeleteConversation = viewModel::leaveOrDeleteActiveConversation,
            onToggleMute = viewModel::toggleMicMute,
            onToggleSpeakerphone = viewModel::toggleSpeakerphone,
            onToggleCamera = viewModel::toggleCameraEnabled,
            onSwitchCamera = viewModel::switchCamera,
            onToggleScreenShare = viewModel::toggleScreenShare,
            onToggleInCallChat = viewModel::toggleInCallChat,
            onSetShowAddParticipant = viewModel::setShowAddParticipantInCall,
            onInviteParticipant = viewModel::inviteParticipantToCall,
            onSelectActiveSpeaker = viewModel::selectActiveSpeaker,
            onEndCall = viewModel::endCall,
            onRequestMediaPermissions = requestAudioAndVideo,
            onDismissMediaNotice = viewModel::dismissMediaNotice,
            onDismissStatusBanner = viewModel::dismissStatusBanner,
            onSelectTransport = viewModel::setSignalingTransportMode,
            onTargetPeerInputChange = viewModel::updateTargetPeerIdInput,
            onCallDecentralizedByInput = viewModel::callDecentralizedPeerByInput,
            onCallLanPeer = viewModel::callLanPeerDirectly,
            onAddRelayNode = viewModel::addRelayNode,
            onToggleRelayNode = viewModel::toggleRelayNode,
            onRemoveRelayNode = viewModel::removeRelayNode,
            onSaveIceSettings = viewModel::saveIceSettings,
            onTriggerAutoPair = viewModel::triggerAutomaticPairingNow,
            onWsUrlChange = viewModel::updateWsUrlInput,
            onToggleLocalServer = viewModel::toggleLocalLanServer,
            onConnectWs = viewModel::connectWebSocket,
            onDisconnectWs = viewModel::disconnectWebSocket,
            onReconnectSignaling = viewModel::reconnectSignalingNow,
            onResetSession = viewModel::resetPeerSession,
            onOpenBannerConversation = viewModel::openConversationFromBanner,
            onDismissMessageBanner = viewModel::dismissMessageBanner,
            onAcceptIncomingCall = {
              val prompt = uiState.incomingCallPrompt
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                  val activity = context as? Activity
                  val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                  if (activity != null && km?.isKeyguardLocked == true) {
                    km.requestDismissKeyguard(activity, null)
                  }
                }
              }
              val needsMic = !uiState.mediaAccess.hasAudioPermission
              val needsCam = (prompt?.isVideoCall == true) && !uiState.mediaAccess.hasCameraPermission
              if (needsMic || needsCam) {
                pendingCallAccept = true
                permissionLauncher.launch(
                  arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                )
              } else {
                viewModel.acceptIncomingCall()
              }
            },
            onDeclineIncomingCall = viewModel::declineIncomingCall,
            onBlockIncomingCall = viewModel::blockIncomingCall,
            isInPipMode = isInPipMode,
            onEnterPipMode = onEnterPipMode,
            onDownloadAttachment = { attachment ->
              uiState.activeConversationId?.let { convId ->
                viewModel.downloadAttachment(convId, attachment)
              }
            },
          )
        }
      }

      val suppressModalsForCallOverlay =
        (isInPipMode && uiState.callState.isInCall) || uiState.incomingCallPrompt != null
      if (uiState.showSettingsModal && !suppressModalsForCallOverlay) {
        SettingsModal(
          uiState = uiState,
          onSelectTab = viewModel::setActiveSettingsTab,
          onSaveProfile = viewModel::updateProfileDetails,
          onSetAppLanguage = viewModel::setAppLanguage,
          onSetThemeMode = viewModel::setThemeMode,
          onOpenQr = { viewModel.setShowQrModal(true) },
          onExportBackup = { exportBackupLauncher.launch("kaiba-cell-backup.json") },
          onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
          onRegenerateIdentity = viewModel::regenerateDecentralizedIdentity,
          onLockRoom = viewModel::lockRoom,
          onRefreshMediaDevices = viewModel::refreshMediaDevices,
          onSelectAudioInput = viewModel::selectAudioInputDevice,
          onSelectAudioOutput = viewModel::selectAudioOutputDevice,
          onSelectVideoInput = viewModel::selectVideoInputDevice,
          onToggleStrictAuthorizedOnly = viewModel::setStrictAuthorizedOnly,
          onOpenSubscribersModal = { viewModel.setShowSubscribersModal(true) },
          onUnblockPeer = viewModel::unblockPeer,
          onOpenConnectionPanel = { viewModel.setShowConnectionSheet(true) },
          onToggleMessageAlerts = { enabled ->
            viewModel.updateNotificationSettings(messageAlerts = enabled)
          },
          onToggleCallAlerts = { enabled ->
            viewModel.updateNotificationSettings(callAlerts = enabled)
          },
          onToggleVibration = { enabled ->
            viewModel.updateNotificationSettings(vibration = enabled)
          },
          onRequestNotificationPermission = requestNotificationPermission,
          onOpenSystemNotificationSettings = viewModel::openSystemNotificationSettings,
          onTestNotification = viewModel::sendTestNotification,
          onReconnectSignaling = viewModel::reconnectSignalingNow,
          onSimulatePendingRequest = viewModel::addSamplePendingRequestForTesting,
          onDismiss = { viewModel.setShowSettingsModal(false) },
        )
      }

      if (uiState.showAddContactModal && !suppressModalsForCallOverlay) {
        AddContactModal(
          displayName = uiState.displayName,
          alias = uiState.alias,
          myPeerId = uiState.myPeerId,
          onAddPeer = { rawInput, customName, cb ->
            viewModel.addPeerOrStartDirectChat(rawInput, customName, cb)
          },
          onDismiss = { viewModel.setShowAddContactModal(false) },
        )
      }

      if (uiState.showQrModal && !suppressModalsForCallOverlay) {
        QrCodeModal(
          displayName = uiState.displayName,
          myPeerId = uiState.myPeerId,
          myShareableCard = uiState.myShareableCard,
          onDismiss = { viewModel.setShowQrModal(false) },
        )
      }

      if (uiState.showCreateSwarmModal && !suppressModalsForCallOverlay) {
        CreateSwarmModal(
          contacts = uiState.contacts,
          onCreateSwarm = viewModel::createSwarmGroup,
          onDismiss = { viewModel.setShowCreateSwarmModal(false) },
        )
      }

      if (uiState.showSubscribersModal && !suppressModalsForCallOverlay) {
        SubscribersModal(
          subscribers = uiState.authorizedSubscribers,
          onAddSubscriber = viewModel::addSubscriberCode,
          onToggleEnabled = viewModel::toggleSubscriberEnabled,
          onRemoveSubscriber = viewModel::removeSubscriberCode,
          onResetDefaults = viewModel::resetDefaultSubscribers,
          onDismiss = { viewModel.setShowSubscribersModal(false) },
        )
      }
    }
  }
}

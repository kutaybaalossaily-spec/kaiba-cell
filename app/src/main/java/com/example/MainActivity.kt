package com.example

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.LooksOne
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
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
import com.example.ui.components.AppLockScreen
import com.example.ui.components.CreateSwarmModal
import com.example.ui.components.QrCodeModal
import com.example.ui.components.SettingsModal
import com.example.ui.components.SubscribersModal
import com.example.ui.screens.CommunicationRoomScreen
import com.example.ui.screens.ContactsModalSheet
import com.example.ui.screens.SubscriberGateScreen
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.stringsFor
import com.example.viewmodel.MirsalViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class NotificationLaunchPayload(
  val conversationId: String? = null,
  val isIncomingCallWake: Boolean = false,
  val autoAcceptCall: Boolean = false,
  val inviteUri: String? = null,
  val nonce: Long = System.nanoTime(),
)

class MainActivity : ComponentActivity() {
  private var latestLaunchPayload by mutableStateOf<NotificationLaunchPayload?>(null)
  private var isInPipMode by mutableStateOf(false)
  private var isCallActiveForPip = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    clearSecureWindowFlag()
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

  override fun onResume() {
    super.onResume()
    clearSecureWindowFlag()
  }

  override fun onPause() {
    clearSecureWindowFlag()
    super.onPause()
  }

  override fun onDestroy() {
    clearSecureWindowFlag()
    super.onDestroy()
  }

  private fun clearSecureWindowFlag() {
    runCatching {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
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
    val autoAccept = extras?.let { bundle ->
      runCatching {
        bundle.getBoolean(DeviceNotificationAdapter.EXTRA_ACCEPT_CALL_ACTION, false)
      }.getOrDefault(false)
    } == true

    if (isWake || autoAccept) {
      applyIncomingCallWindowWakeFlags()
    }
    val dataUri = if (safeIntent.action == Intent.ACTION_VIEW) {
      runCatching { safeIntent.data?.toString() }.getOrNull()
    } else {
      null
    }
    if (!convId.isNullOrBlank() || isWake || autoAccept || !dataUri.isNullOrBlank()) {
      latestLaunchPayload = NotificationLaunchPayload(
        conversationId = convId,
        isIncomingCallWake = isWake || autoAccept,
        autoAcceptCall = autoAccept,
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
  val strings = remember(uiState.appLanguage) { stringsFor(uiState.appLanguage) }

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

  val permissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
  ) { results ->
    viewModel.onPermissionsResult(results)
    if (pendingCallAccept) {
      pendingCallAccept = false
      viewModel.acceptIncomingCall()
    }
  }

  val acceptCallFlow: () -> Unit = remember(context, permissionLauncher, viewModel) {
    {
      val prompt = viewModel.uiState.value.incomingCallPrompt
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        runCatching {
          val activity = context as? Activity
          val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
          if (activity != null && km?.isKeyguardLocked == true) {
            km.requestDismissKeyguard(activity, null)
          }
        }
      }
      val mediaAccess = viewModel.uiState.value.mediaAccess
      val needsMic = !mediaAccess.hasAudioPermission
      val needsCam = (prompt?.isVideoCall == true) && !mediaAccess.hasCameraPermission
      if (needsMic || needsCam) {
        pendingCallAccept = true
        permissionLauncher.launch(
          arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        )
      } else {
        viewModel.acceptIncomingCall()
      }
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
      if (payload.autoAcceptCall && viewModel.uiState.value.incomingCallPrompt != null) {
        acceptCallFlow()
      }
    }
    onLaunchPayloadConsumed()
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> viewModel.setAppForeground(true)
        Lifecycle.Event.ON_STOP -> {
          viewModel.setAppForeground(false)
          viewModel.releaseAudioIfIdle()
        }
        Lifecycle.Event.ON_DESTROY -> {
          viewModel.releaseAudioIfIdle()
          if ((context as? Activity)?.isChangingConfigurations != true) {
            viewModel.cleanupTransientUiOnDestroy()
          }
        }
        Lifecycle.Event.ON_RESUME -> {
          viewModel.setAppForeground(true)
          viewModel.refreshNotificationPermission()
          viewModel.refreshMediaPermissions()
        }
        else -> Unit
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
      viewModel.releaseAudioIfIdle()
    }
  }

  val notificationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    viewModel.onNotificationPermissionResult(granted)
  }

  var pendingImagePreviewUri by remember { mutableStateOf<Uri?>(null) }
  var pendingImageViewOnce by remember { mutableStateOf(false) }

  val attachmentPicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      val mime = context.contentResolver.getType(uri).orEmpty()
      val isImage = mime.startsWith("image/") ||
        uri.toString().lowercase().let {
          it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") ||
            it.endsWith(".webp") || it.endsWith(".gif")
        }
      if (isImage) {
        pendingImagePreviewUri = uri
        pendingImageViewOnce = false
      } else {
        viewModel.sendFileAttachment(uri, isViewOnce = false)
      }
    }
  }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching {
          val json = viewModel.exportFullBackupJson()
          withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
              out.write(json.toByteArray(Charsets.UTF_8))
            }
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
        val raw = runCatching {
          withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { input ->
              val buffer = java.io.ByteArrayOutputStream()
              val chunk = ByteArray(8192)
              var total = 0
              val maxBytes = 10 * 1024 * 1024
              while (true) {
                val read = input.read(chunk)
                if (read <= 0) break
                total += read
                if (total > maxBytes) return@withContext null
                buffer.write(chunk, 0, read)
              }
              buffer.toString(Charsets.UTF_8.name())
            }
          }
        }.getOrNull()
        if (!raw.isNullOrBlank()) {
          runCatching { viewModel.importFullBackupJson(raw) { _, _ -> } }
        }
      }
    }
  }

  val requestAudioAndVideo: () -> Unit = remember(permissionLauncher) {
    {
      permissionLauncher.launch(
        arrayOf(
          Manifest.permission.RECORD_AUDIO,
          Manifest.permission.CAMERA,
        )
      )
    }
  }

  val requestNotificationPermission: () -> Unit = remember(notificationPermissionLauncher, viewModel) {
    {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      } else {
        viewModel.openSystemNotificationSettings()
      }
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

  var isAppLockVerified by rememberSaveable { mutableStateOf(false) }
  var prevAppLockEnabled by remember { mutableStateOf<Boolean?>(null) }
  LaunchedEffect(uiState.isPreferencesHydrated, uiState.appLockEnabled) {
    if (!uiState.isPreferencesHydrated) return@LaunchedEffect
    val previous = prevAppLockEnabled
    if (previous == null) {
      if (!uiState.appLockEnabled) {
        isAppLockVerified = true
      }
    } else if (!previous && uiState.appLockEnabled) {
      // User just enabled App Lock in Settings during an already-unlocked session
      isAppLockVerified = true
    } else if (!uiState.appLockEnabled) {
      isAppLockVerified = true
    }
    prevAppLockEnabled = uiState.appLockEnabled
  }

  CompositionLocalProvider(
    LocalLayoutDirection provides layoutDirection,
    LocalStrings provides strings,
  ) {
    MirsalTheme(darkTheme = isDarkTheme) {
      val needsAppLockGate = uiState.isPreferencesHydrated &&
        uiState.appLockEnabled &&
        !isAppLockVerified &&
        uiState.incomingCallPrompt == null &&
        !uiState.callState.isInCall

      LaunchedEffect(uiState.isPreferencesHydrated) {
        if (!uiState.isPreferencesHydrated) {
          delay(2_000L)
          viewModel.ensurePreferencesHydrated()
        }
      }

      if (!uiState.isPreferencesHydrated) {
        Box(
          modifier = androidx.compose.ui.Modifier
            .fillMaxSize()
            .background(MirsalTheme.colors.canvas),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator(
            color = MirsalTheme.colors.accentTeal,
          )
        }
      } else if (needsAppLockGate) {
        AppLockScreen(
          hasPinConfigured = uiState.hasAppLockPin,
          onVerifyPin = viewModel::verifyAppLockPin,
          onUnlocked = { isAppLockVerified = true },
        )
      } else {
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
            isUnlocking = uiState.isUnlocking,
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
            onOpenContacts = { viewModel.setShowContactsSheet(true) },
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
            onTogglePinMessage = { msgId ->
              uiState.activeConversationId?.let { convId ->
                viewModel.togglePinMessage(convId, msgId)
              }
            },
            onEditMessage = { msgId, newText ->
              uiState.activeConversationId?.let { convId ->
                viewModel.editMessage(convId, msgId, newText)
              }
            },
            onDeleteMessage = { msgId ->
              uiState.activeConversationId?.let { convId ->
                viewModel.deleteMessage(convId, msgId)
              }
            },
            onSetDisappearingDuration = { durationMillis ->
              uiState.activeConversationId?.let { convId ->
                viewModel.setDisappearingMessagesDuration(convId, durationMillis)
              }
            },
            onSavePeerToContacts = {
              uiState.activeConversationId?.let { convId ->
                viewModel.saveConversationPeerAsContact(convId)
              }
            },
            onBlockPeer = viewModel::blockPeer,
            onUnblockPeer = viewModel::unblockPeer,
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
            onSelectVideoQuality = viewModel::onSelectVideoQuality,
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
            onAcceptIncomingCall = acceptCallFlow,
            onDeclineIncomingCall = viewModel::declineIncomingCall,
            onBlockIncomingCall = viewModel::blockIncomingCall,
            isInPipMode = isInPipMode,
            onEnterPipMode = onEnterPipMode,
            onDownloadAttachment = { attachment ->
              uiState.activeConversationId?.let { convId ->
                viewModel.downloadAttachment(convId, attachment)
              }
            },
            onMarkViewOnceOpened = { messageId, attachmentId ->
              uiState.activeConversationId?.let { convId ->
                viewModel.markViewOnceOpened(convId, messageId, attachmentId)
              }
            },
            onUpdateSwarmGroupAvatar = { uri ->
              uiState.activeConversationId?.let { convId ->
                viewModel.updateSwarmGroupAvatar(convId, uri)
              }
            },
            onBuildSwarmInviteLink = viewModel::buildSwarmInviteLink,
            onMentionMemberSelected = { targetPeerId, targetDisplayName ->
              uiState.activeConversationId?.let { convId ->
                viewModel.onSwarmMentionSelected(convId, targetPeerId, targetDisplayName)
              }
            },
          )
        }
      }

      val suppressModalsForCallOverlay by remember(
        isInPipMode,
        uiState.callState.isInCall,
        uiState.incomingCallPrompt,
      ) {
        derivedStateOf {
          (isInPipMode && uiState.callState.isInCall) || uiState.incomingCallPrompt != null
        }
      }
      if (uiState.showSettingsModal && !suppressModalsForCallOverlay) {
        SettingsModal(
          uiState = uiState,
          onSelectTab = viewModel::setActiveSettingsTab,
          onSaveProfile = viewModel::updateProfileDetails,
          onUpdateProfilePicture = viewModel::updateProfilePicture,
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
          onConfigureAppLock = viewModel::setAppLockEnabled,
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
          onOpenOverlayPermissionSettings = viewModel::openOverlayPermissionSettings,
          onOpenFullScreenIntentSettings = viewModel::openFullScreenIntentSettings,
          onTestNotification = viewModel::sendTestNotification,
          onReconnectSignaling = viewModel::reconnectSignalingNow,
          onSimulatePendingRequest = viewModel::addSamplePendingRequestForTesting,
          onDismiss = { viewModel.setShowSettingsModal(false) },
        )
      }

      if (uiState.showContactsSheet && !suppressModalsForCallOverlay) {
        ContactsModalSheet(
          contacts = uiState.contacts,
          conversations = uiState.conversations,
          lanPeers = uiState.lanDiscoveredPeers,
          language = uiState.appLanguage,
          onSelectContact = viewModel::openDirectChatWithContact,
          onOpenAddContact = { viewModel.setShowAddContactModal(true) },
          onDismiss = { viewModel.setShowContactsSheet(false) },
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

      val previewImageUri = pendingImagePreviewUri
      if (previewImageUri != null && !suppressModalsForCallOverlay) {
        val modalColors = MirsalTheme.colors
        AlertDialog(
          onDismissRequest = { pendingImagePreviewUri = null },
          containerColor = modalColors.surface,
          titleContentColor = modalColors.textPrimary,
          textContentColor = modalColors.textPrimary,
          title = {
            Text(
              text = strings.extra.viewOnceSendPreviewTitle,
              fontWeight = FontWeight.Bold,
            )
          },
          text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
              AsyncImage(
                model = previewImageUri,
                contentDescription = strings.extra.viewOnceSendPreviewTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(210.dp)
                  .clip(RoundedCornerShape(14.dp)),
              )
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (pendingImageViewOnce) modalColors.accentTealSurface else modalColors.card,
                border = BorderStroke(
                  1.dp,
                  if (pendingImageViewOnce) modalColors.accentTeal else modalColors.border,
                ),
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable { pendingImageViewOnce = !pendingImageViewOnce }
                  .testTag("view_once_toggle"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                  ) {
                    Surface(
                      shape = CircleShape,
                      color = if (pendingImageViewOnce) modalColors.accentTeal else modalColors.accentSkySurface,
                      modifier = Modifier.size(34.dp),
                    ) {
                      Box(contentAlignment = Alignment.Center) {
                        Icon(
                          imageVector = Icons.Rounded.LooksOne,
                          contentDescription = strings.extra.viewOnceLabel,
                          tint = if (pendingImageViewOnce) modalColors.onAccent else modalColors.accentSky,
                          modifier = Modifier.size(20.dp),
                        )
                      }
                    }
                    Text(
                      text = strings.extra.viewOnceLabel,
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.Bold,
                      color = modalColors.textPrimary,
                    )
                  }
                  Switch(
                    checked = pendingImageViewOnce,
                    onCheckedChange = { pendingImageViewOnce = it },
                  )
                }
              }
            }
          },
          confirmButton = {
            Button(
              onClick = {
                viewModel.sendFileAttachment(previewImageUri, isViewOnce = pendingImageViewOnce)
                pendingImagePreviewUri = null
              },
              colors = ButtonDefaults.buttonColors(
                containerColor = modalColors.accentTeal,
                contentColor = modalColors.onAccent,
              ),
              modifier = Modifier.testTag("send_preview_image_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Text("  ${strings.sendDesc}")
            }
          },
          dismissButton = {
            TextButton(onClick = { pendingImagePreviewUri = null }) {
              Text(strings.cancelBtn, color = modalColors.textSecondary)
            }
          },
        )
      }
      }
    }
  }
}

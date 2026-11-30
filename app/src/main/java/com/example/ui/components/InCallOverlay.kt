package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PresentToAll
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.CallLifecycleState
import com.example.model.CallParticipant
import com.example.model.CallState
import com.example.model.ChatMessage
import com.example.model.ConnectionStatus
import com.example.model.DecentralizedPeer
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LavenderVip
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.SkySignal
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateCard
import com.example.ui.theme.SlateCardElevated
import com.example.ui.theme.SlateNight
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningBg
import com.example.ui.theme.TealGlow
import com.example.ui.theme.TealSurface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.webrtc.WebRtcEngine
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InCallOverlay(
  callState: CallState,
  webRtcEngine: WebRtcEngine,
  inCallMessages: List<ChatMessage>,
  draftMessage: String,
  contacts: List<DecentralizedPeer>,
  onDraftChange: (String) -> Unit,
  onSendInCallMessage: () -> Unit,
  onSelectActiveSpeaker: (String) -> Unit,
  onToggleMute: () -> Unit,
  onToggleSpeakerphone: () -> Unit,
  onToggleCamera: () -> Unit,
  onSwitchCamera: () -> Unit,
  onToggleScreenShare: () -> Unit,
  onToggleInCallChat: () -> Unit,
  onSetShowAddParticipant: (Boolean) -> Unit,
  onInviteParticipant: (DecentralizedPeer) -> Unit,
  onEndCall: () -> Unit,
  isInPipMode: Boolean = false,
  onEnterPipMode: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val strings = LocalStrings.current
  val themeColors = MirsalTheme.colors

  if (callState.lifecycleState == CallLifecycleState.CALLING) {
    OutgoingCallingOverlay(
      callState = callState,
      isInPipMode = isInPipMode,
      onCancelCall = onEndCall,
      modifier = modifier,
    )
    return
  }

  val context = LocalContext.current
  val localRenderer = remember {
    SurfaceViewRenderer(context).apply {
      setZOrderMediaOverlay(true)
    }
  }
  var isLocalRendererInitialized by remember(localRenderer) { mutableStateOf(false) }

  LaunchedEffect(webRtcEngine, localRenderer) {
    val ctx = webRtcEngine.eglContext
    if (ctx != null) {
      val ok = runCatching {
        if (!isLocalRendererInitialized) {
          localRenderer.init(ctx, null)
          isLocalRendererInitialized = true
        }
        localRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        localRenderer.setEnableHardwareScaler(true)
        localRenderer.setZOrderMediaOverlay(true)
      }.isSuccess
      if (ok && isLocalRendererInitialized) {
        webRtcEngine.attachLocalRenderer(localRenderer)
      }
    }
  }

  DisposableEffect(webRtcEngine, localRenderer) {
    onDispose {
      webRtcEngine.attachLocalRenderer(null)
      if (isLocalRendererInitialized) {
        runCatching { localRenderer.clearImage() }
        runCatching { localRenderer.release() }
        isLocalRendererInitialized = false
      }
    }
  }

  var pipOffsetX by remember { mutableFloatStateOf(0f) }
  var pipOffsetY by remember { mutableFloatStateOf(0f) }
  val showGroupGrid = callState.isGroupCall || callState.participants.size > 2

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .background(SlateNight)
      .then(if (isInPipMode) Modifier else Modifier.statusBarsPadding().navigationBarsPadding()),
  ) {
    val compactPipLayout = isInPipMode || maxWidth < 260.dp || maxHeight < 280.dp
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val maxDragX = with(density) { (maxWidth - 140.dp).toPx().coerceAtLeast(0f) }
    val minDragX = if (isRtl) -maxDragX else 0f
    val upperDragX = if (isRtl) 0f else maxDragX
    val maxDragY = with(density) { (maxHeight - 310.dp).toPx().coerceAtLeast(0f) }

    if (showGroupGrid) {
      val gridParticipants = callState.participants.ifEmpty {
        listOf(
          CallParticipant(
            peerId = WebRtcEngine.DEFAULT_PEER_KEY,
            displayName = callState.groupTitle.ifBlank { callState.remotePeerName.ifBlank { strings.swarmCallTitle } },
            isLocal = false,
            isAudioActive = callState.isAudioActive,
            isVideoActive = callState.hasRemoteVideo,
          )
        )
      }
      val columns = when {
        gridParticipants.size <= 2 -> 1
        maxWidth >= 720.dp && gridParticipants.size >= 5 -> 3
        else -> 2
      }

      LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        contentPadding = if (compactPipLayout) {
          PaddingValues(6.dp)
        } else {
          PaddingValues(top = 74.dp, bottom = 112.dp, start = 12.dp, end = 12.dp)
        },
        horizontalArrangement = Arrangement.spacedBy(if (compactPipLayout) 4.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (compactPipLayout) 4.dp else 10.dp),
        modifier = Modifier
          .fillMaxSize()
          .testTag("group_call_participants_grid"),
      ) {
        items(gridParticipants, key = { it.peerId }) { participant ->
          ParticipantGridTile(
            participant = participant,
            isActiveSpeaker = participant.peerId == callState.activeSpeakerId || participant.isSpeaking,
            webRtcEngine = webRtcEngine,
            onClick = { onSelectActiveSpeaker(participant.peerId) },
          )
        }
      }
    } else {
      // 1:1 Direct Call View
      val primaryPeerKey = callState.remotePeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }
      val remoteRenderer = remember { SurfaceViewRenderer(context) }
      var isRemoteRendererInitialized by remember(remoteRenderer) { mutableStateOf(false) }

      LaunchedEffect(webRtcEngine, remoteRenderer) {
        val ctx = webRtcEngine.eglContext
        if (ctx != null) {
          runCatching {
            if (!isRemoteRendererInitialized) {
              remoteRenderer.init(ctx, null)
              isRemoteRendererInitialized = true
            }
            remoteRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
            remoteRenderer.setEnableHardwareScaler(true)
            remoteRenderer.setZOrderMediaOverlay(false)
          }
        }
      }

      LaunchedEffect(webRtcEngine, primaryPeerKey, remoteRenderer, isRemoteRendererInitialized) {
        if (isRemoteRendererInitialized) {
          webRtcEngine.attachRemoteRenderer(remoteRenderer, primaryPeerKey)
        }
      }

      DisposableEffect(webRtcEngine, remoteRenderer) {
        onDispose {
          webRtcEngine.detachRemoteRenderer(remoteRenderer)
          if (isRemoteRendererInitialized) {
            runCatching { remoteRenderer.clearImage() }
            runCatching { remoteRenderer.release() }
            isRemoteRendererInitialized = false
          }
        }
      }

      AndroidView(
        factory = { remoteRenderer },
        modifier = Modifier.fillMaxSize(),
      )

      if (!callState.hasRemoteVideo) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.verticalGradient(
                colors = listOf(SlateNight, SlateSurface, SlateCard)
              )
            ),
          contentAlignment = Alignment.Center,
        ) {
          if (compactPipLayout) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.padding(8.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = TealSurface,
                border = BorderStroke(1.5.dp, TealGlow),
                modifier = Modifier.size(48.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = callState.remotePeerName.take(1).ifBlank { "K" },
                    style = MaterialTheme.typography.titleLarge,
                    color = TealGlow,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
              Text(
                text = callState.remotePeerName.ifBlank { strings.directP2pCallFallback },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = formatCallDuration(callState.callDurationSeconds),
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelSmall,
                color = StatusConnected,
              )
            }
          } else {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(12.dp),
              modifier = Modifier.padding(24.dp),
            ) {
              Surface(
                shape = CircleShape,
                color = TealSurface,
                border = BorderStroke(2.dp, TealGlow),
                modifier = Modifier.size(104.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = callState.remotePeerName.take(1).ifBlank { "K" },
                    style = MaterialTheme.typography.headlineLarge,
                    color = TealGlow,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
              Text(
                text = callState.remotePeerName.ifBlank { strings.directP2pCallFallback },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
              )
              Text(
                text = if (callState.isVideoActive) strings.waitingRemoteVideo else strings.encryptedVoiceCall,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
              )
              Text(
                text = formatCallDuration(callState.callDurationSeconds),
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.titleLarge,
                color = StatusConnected,
              )
            }
          }
        }
      }
    }

    if (!compactPipLayout) {
    // Top Status, Audio Route Quick Pill, PiP Button & Screen Share Notice
    Column(
      modifier = Modifier
        .align(Alignment.TopCenter)
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(50),
          color = SlateNight.copy(alpha = 0.85f),
          border = BorderStroke(1.dp, SlateBorder),
          modifier = Modifier.weight(1f, fill = false),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(StatusConnected))
            val headerTitle = if (showGroupGrid) {
              val gName = callState.groupTitle.ifBlank { strings.swarmCallTitle }
              "$gName ${strings.participantsSuffix(callState.participants.size)}"
            } else {
              callState.remotePeerName.ifBlank { strings.directCallFallback }
            }
            Text(
              text = "$headerTitle • ${formatCallDuration(callState.callDurationSeconds)}",
              fontFamily = JetBrainsMonoFamily,
              style = MaterialTheme.typography.labelMedium,
              color = TextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Quick Earpiece / Speaker route chip
          Surface(
            shape = RoundedCornerShape(50),
            color = if (callState.isSpeakerOn) TealSurface else SlateCard,
            border = BorderStroke(1.dp, if (callState.isSpeakerOn) TealGlow.copy(alpha = 0.65f) else SlateBorder),
            modifier = Modifier
              .clip(RoundedCornerShape(50))
              .clickable(onClick = onToggleSpeakerphone)
              .testTag("incall_audio_route_badge"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = if (callState.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.PhoneInTalk,
                contentDescription = strings.speakerToggleDesc(callState.isSpeakerOn),
                tint = if (callState.isSpeakerOn) TealGlow else SkySignal,
                modifier = Modifier.size(15.dp),
              )
              Text(
                text = if (callState.isSpeakerOn) strings.speakerOnLabel else strings.earpieceOnLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (callState.isSpeakerOn) TealGlow else SkySignal,
                fontWeight = FontWeight.SemiBold,
              )
            }
          }

          if (showGroupGrid) {
            Surface(
              shape = RoundedCornerShape(50),
              color = TealSurface,
              border = BorderStroke(1.dp, TealGlow.copy(alpha = 0.45f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(Icons.Rounded.Groups, contentDescription = null, tint = TealGlow, modifier = Modifier.size(15.dp))
                Text(
                  text = if (callState.isVideoActive) strings.groupVideoBadge else strings.groupAudioBadge,
                  style = MaterialTheme.typography.labelSmall,
                  color = TealGlow,
                )
              }
            }
          }

          // Minimize to Picture-in-Picture mode button
          Surface(
            shape = CircleShape,
            color = SlateNight.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, SlateBorder),
            modifier = Modifier.size(48.dp),
          ) {
            IconButton(
              onClick = onEnterPipMode,
              modifier = Modifier.fillMaxSize().testTag("incall_pip_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.PictureInPictureAlt,
                contentDescription = strings.extra.minimizePipDesc,
                tint = TextPrimary,
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }
      }

      AnimatedVisibility(visible = !callState.screenShareNotice.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = StatusWarningBg.copy(alpha = 0.92f),
          border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = callState.screenShareNotice.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = TextPrimary,
            modifier = Modifier.padding(10.dp),
          )
        }
      }
    }

    // Draggable PiP Local Camera Preview
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = SlateCardElevated,
      border = BorderStroke(1.5.dp, TealGlow.copy(alpha = 0.65f)),
      shadowElevation = 8.dp,
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(top = 68.dp, start = 14.dp)
        .offset { IntOffset(pipOffsetX.roundToInt(), pipOffsetY.roundToInt()) }
        .size(width = 112.dp, height = 152.dp)
        .pointerInput(minDragX, upperDragX, maxDragY) {
          detectDragGestures { change, dragAmount ->
            change.consume()
            pipOffsetX = (pipOffsetX + dragAmount.x).coerceIn(minDragX, upperDragX)
            pipOffsetY = (pipOffsetY + dragAmount.y).coerceIn(0f, maxDragY)
          }
        }
        .testTag("in_call_pip_preview"),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
          factory = { localRenderer },
          modifier = Modifier.fillMaxSize(),
        )
        if (!callState.isVideoActive || !callState.isCameraEnabled) {
          Box(
            modifier = Modifier.fillMaxSize().background(SlateCardElevated),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.VideocamOff,
              contentDescription = strings.cameraOffDesc,
              tint = TextSecondary,
              modifier = Modifier.size(28.dp),
            )
          }
        }
      }
    }

    // Optional In-Call Chat Sheet Overlay
    if (callState.showInCallChat) {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = SlateSurface.copy(alpha = 0.95f),
        border = BorderStroke(1.dp, SlateBorder),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(start = 14.dp, end = 14.dp, bottom = 176.dp)
          .fillMaxWidth()
          .height(250.dp),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = if (showGroupGrid) strings.inCallGroupChatTitle else strings.inCallChatTitle,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = TextPrimary,
            )
            IconButton(onClick = onToggleInCallChat, modifier = Modifier.size(32.dp)) {
              Icon(Icons.Rounded.Close, contentDescription = strings.closeDesc, tint = TextPrimary, modifier = Modifier.size(16.dp))
            }
          }
          LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
          ) {
            items(inCallMessages.takeLast(20), key = { it.id }) { m ->
              Text(
                text = "${if (m.isLocal) strings.youLabel else m.senderName}: ${m.text}",
                style = MaterialTheme.typography.bodySmall,
                color = if (m.isLocal) TealGlow else TextPrimary,
              )
            }
          }
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            OutlinedTextField(
              value = draftMessage,
              onValueChange = onDraftChange,
              placeholder = { Text(strings.quickMessagePlaceholder, color = TextSecondary) },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            IconButton(
              onClick = onSendInCallMessage,
              colors = IconButtonDefaults.iconButtonColors(containerColor = TealGlow, contentColor = SlateNight),
            ) {
              Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = strings.sendDesc)
            }
          }
        }
      }
    }

    // Floating Ergonomic One-Hand Call Control Dock (All buttons >= 48dp)
    Surface(
      shape = RoundedCornerShape(28.dp),
      color = SlateNight.copy(alpha = 0.94f),
      border = BorderStroke(1.dp, SlateBorder),
      shadowElevation = 10.dp,
      modifier = Modifier
        .align(Alignment.BottomCenter)
        .padding(horizontal = 12.dp, vertical = 14.dp)
        .fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // Secondary Quick Actions Row
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          SecondaryDockChip(
            icon = Icons.Rounded.PresentToAll,
            label = strings.screenShareDesc,
            active = callState.isScreenSharing,
            activeTint = LavenderVip,
            onClick = onToggleScreenShare,
            tag = "incall_screen_share_button",
            modifier = Modifier.weight(1f),
          )
          SecondaryDockChip(
            icon = Icons.AutoMirrored.Rounded.Chat,
            label = strings.chatDesc,
            active = callState.showInCallChat,
            activeTint = TealGlow,
            onClick = onToggleInCallChat,
            tag = "incall_chat_button",
            modifier = Modifier.weight(1f),
          )
          SecondaryDockChip(
            icon = Icons.Rounded.PersonAdd,
            label = strings.addParticipantDesc,
            active = false,
            activeTint = SkySignal,
            onClick = { onSetShowAddParticipant(true) },
            tag = "incall_add_participant_button",
            modifier = Modifier.weight(1f),
          )
        }

        // Primary Large One-Thumb Call Controls
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.Top,
        ) {
          DockControlButton(
            icon = if (callState.isMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
            label = strings.extra.micShortLabel,
            desc = if (callState.isMicMuted) strings.unmuteDesc else strings.muteDesc,
            active = !callState.isMicMuted,
            activeTint = TealGlow,
            onClick = onToggleMute,
            tag = "incall_mute_button",
          )
          DockControlButton(
            icon = if (callState.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.PhoneInTalk,
            label = if (callState.isSpeakerOn) strings.speakerOnLabel else strings.earpieceOnLabel,
            desc = strings.speakerToggleDesc(callState.isSpeakerOn),
            active = callState.isSpeakerOn,
            activeTint = TealGlow,
            onClick = onToggleSpeakerphone,
            tag = "incall_speaker_button",
          )
          DockControlButton(
            icon = if (callState.isVideoActive && callState.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
            label = strings.extra.camShortLabel,
            desc = strings.cameraDesc,
            active = callState.isVideoActive && callState.isCameraEnabled,
            activeTint = SkySignal,
            onClick = onToggleCamera,
            tag = "incall_camera_button",
          )
          DockControlButton(
            icon = Icons.Rounded.Cameraswitch,
            label = strings.extra.flipShortLabel,
            desc = strings.switchCamDesc,
            active = true,
            activeTint = SkySignal,
            onClick = onSwitchCamera,
            tag = "incall_switch_cam_button",
          )
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            IconButton(
              onClick = onEndCall,
              colors = IconButtonDefaults.iconButtonColors(containerColor = StatusError, contentColor = Color.White),
              modifier = Modifier.size(56.dp).testTag("incall_end_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.CallEnd,
                contentDescription = if (showGroupGrid) strings.leaveCallDesc else strings.endCallDesc,
                modifier = Modifier.size(26.dp),
              )
            }
            Text(
              text = strings.extra.endShortLabel,
              style = MaterialTheme.typography.labelSmall,
              color = StatusError,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
            )
          }
        }
      }
    }
    }
  }

  if (!isInPipMode && callState.showAddParticipantSheet) {
    ModalBottomSheet(
      onDismissRequest = { onSetShowAddParticipant(false) },
      containerColor = themeColors.surface,
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(strings.addParticipantTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (contacts.isEmpty()) {
          Text(
            text = strings.noContactsForCall,
            style = MaterialTheme.typography.bodySmall,
            color = themeColors.textSecondary,
          )
        } else {
          contacts.forEach { peer ->
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(themeColors.card)
                .clickable { onInviteParticipant(peer) }
                .padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(peer.displayName, style = MaterialTheme.typography.labelLarge, color = themeColors.textPrimary)
              Text(strings.inviteToCallLabel, style = MaterialTheme.typography.labelSmall, color = themeColors.accentTeal)
            }
          }
        }
        Spacer(modifier = Modifier.height(12.dp))
      }
    }
  }
}

@Composable
private fun ParticipantGridTile(
  participant: CallParticipant,
  isActiveSpeaker: Boolean,
  webRtcEngine: WebRtcEngine,
  onClick: () -> Unit,
) {
  val context = LocalContext.current
  val strings = LocalStrings.current
  val borderColor = if (isActiveSpeaker) TealGlow else SlateBorder
  val borderWidth = if (isActiveSpeaker) 2.5.dp else 1.dp

  Surface(
    shape = RoundedCornerShape(18.dp),
    color = SlateCard,
    border = BorderStroke(borderWidth, borderColor),
    modifier = Modifier
      .fillMaxWidth()
      .aspectRatio(0.95f)
      .clip(RoundedCornerShape(18.dp))
      .clickable(onClick = onClick)
      .testTag("participant_tile_${participant.peerId}"),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      if (!participant.isLocal) {
        val tileRenderer = remember { SurfaceViewRenderer(context) }
        var isTileRendererInitialized by remember(tileRenderer) { mutableStateOf(false) }
        LaunchedEffect(webRtcEngine, tileRenderer) {
          val ctx = webRtcEngine.eglContext
          if (ctx != null) {
            runCatching {
              if (!isTileRendererInitialized) {
                tileRenderer.init(ctx, null)
                isTileRendererInitialized = true
              }
              tileRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
              tileRenderer.setEnableHardwareScaler(true)
            }
          }
        }
        LaunchedEffect(webRtcEngine, participant.peerId, tileRenderer, isTileRendererInitialized) {
          if (isTileRendererInitialized) {
            webRtcEngine.attachRemoteRenderer(tileRenderer, participant.peerId)
          }
        }
        DisposableEffect(webRtcEngine, tileRenderer) {
          onDispose {
            webRtcEngine.detachRemoteRenderer(tileRenderer)
            if (isTileRendererInitialized) {
              runCatching { tileRenderer.clearImage() }
              runCatching { tileRenderer.release() }
              isTileRendererInitialized = false
            }
          }
        }
        AndroidView(
          factory = { tileRenderer },
          modifier = Modifier.fillMaxSize(),
        )
      }

      if (!participant.isVideoActive || participant.isLocal) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.verticalGradient(
                colors = listOf(SlateCardElevated, SlateSurface)
              )
            ),
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = if (isActiveSpeaker) TealSurface else SlateNight,
              border = BorderStroke(2.dp, if (isActiveSpeaker) TealGlow else SkySignal.copy(alpha = 0.5f)),
              modifier = Modifier.size(64.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Text(
                  text = participant.displayName.take(1).ifBlank { "K" },
                  style = MaterialTheme.typography.headlineSmall,
                  color = if (isActiveSpeaker) TealGlow else SkySignal,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
            Text(
              text = if (participant.isLocal) "${participant.displayName} (${strings.youLabel})" else participant.displayName,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = TextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = if (participant.isLocal) {
                if (participant.isVideoActive) strings.localCameraPreviewHint else strings.localAudioActiveHint
              } else {
                when (participant.connectionStatus) {
                  ConnectionStatus.CONNECTED_LAN, ConnectionStatus.CONNECTED_WAN -> strings.connectedP2pLabel
                  ConnectionStatus.CONNECTING, ConnectionStatus.SIGNALING -> strings.connectingPeerLabel
                  else -> strings.waitingStreamLabel
                }
              },
              style = MaterialTheme.typography.labelSmall,
              color = TextSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }

      Row(
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .fillMaxWidth()
          .background(SlateNight.copy(alpha = 0.72f))
          .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.weight(1f),
        ) {
          if (isActiveSpeaker) {
            Icon(Icons.Rounded.GraphicEq, contentDescription = strings.speakingNowDesc, tint = TealGlow, modifier = Modifier.size(14.dp))
          }
          Text(
            text = if (participant.isLocal) strings.youLabel else participant.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = if (isActiveSpeaker) TealGlow else TextPrimary,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Icon(
          imageVector = if (participant.isMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
          contentDescription = if (participant.isMicMuted) strings.muteDesc else strings.localAudioActiveHint,
          tint = if (participant.isMicMuted) StatusError else StatusConnected,
          modifier = Modifier.size(15.dp),
        )
      }
    }
  }
}

@Composable
private fun DockControlButton(
  icon: ImageVector,
  label: String,
  desc: String,
  active: Boolean,
  activeTint: Color,
  onClick: () -> Unit,
  tag: String,
) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    IconButton(
      onClick = onClick,
      colors = IconButtonDefaults.iconButtonColors(
        containerColor = if (active) activeTint.copy(alpha = 0.24f) else SlateCard,
        contentColor = if (active) activeTint else TextSecondary,
      ),
      modifier = Modifier.size(52.dp).testTag(tag),
    ) {
      Icon(imageVector = icon, contentDescription = desc, modifier = Modifier.size(24.dp))
    }
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = if (active) TextPrimary else TextSecondary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun SecondaryDockChip(
  icon: ImageVector,
  label: String,
  active: Boolean,
  activeTint: Color,
  onClick: () -> Unit,
  tag: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = if (active) activeTint.copy(alpha = 0.22f) else SlateCard.copy(alpha = 0.85f),
    border = BorderStroke(1.dp, if (active) activeTint.copy(alpha = 0.65f) else SlateBorder),
    modifier = modifier
      .height(48.dp)
      .clip(RoundedCornerShape(14.dp))
      .clickable(onClick = onClick)
      .testTag(tag),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = if (active) activeTint else TextSecondary,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(5.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = if (active) activeTint else TextPrimary,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun OutgoingCallingOverlay(
  callState: CallState,
  isInPipMode: Boolean = false,
  onCancelCall: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalStrings.current
  val displayTarget = if (callState.isGroupCall && callState.groupTitle.isNotBlank()) {
    callState.groupTitle
  } else {
    callState.remotePeerName.ifBlank { strings.outgoingDefaultTarget }
  }

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .background(
        Brush.verticalGradient(
          colors = listOf(SlateNight, SlateSurface, SlateCard)
        )
      )
      .then(if (isInPipMode) Modifier else Modifier.statusBarsPadding().navigationBarsPadding())
      .padding(if (isInPipMode) 10.dp else 24.dp)
      .testTag("outgoing_calling_overlay"),
  ) {
    val compactPipLayout = isInPipMode || maxWidth < 260.dp || maxHeight < 280.dp

    if (compactPipLayout) {
      Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Surface(
          shape = CircleShape,
          color = TealSurface,
          border = BorderStroke(1.5.dp, TealGlow),
          modifier = Modifier.size(48.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = displayTarget.take(1).ifBlank { "K" },
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = TealGlow,
            )
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = displayTarget,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          color = TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = callState.statusText.ifBlank { strings.outgoingWaitingDefault },
          style = MaterialTheme.typography.labelSmall,
          color = StatusWarning,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.testTag("outgoing_calling_status_text"),
        )
      }
    } else {
      Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = SlateCard,
          border = BorderStroke(1.dp, SlateBorder),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = if (callState.requestedVideoCall) Icons.Rounded.Videocam else Icons.Rounded.GraphicEq,
              contentDescription = null,
              tint = TealGlow,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = if (callState.requestedVideoCall) strings.outgoingVideoBadge else strings.outgoingAudioBadge,
              style = MaterialTheme.typography.labelMedium,
              color = TealGlow,
              fontWeight = FontWeight.Bold,
            )
          }
        }

        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = TealSurface,
            border = BorderStroke(2.5.dp, TealGlow),
            modifier = Modifier.size(108.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              if (callState.isGroupCall) {
                Icon(
                  imageVector = Icons.Rounded.Groups,
                  contentDescription = null,
                  tint = TealGlow,
                  modifier = Modifier.size(46.dp),
                )
              } else {
                Text(
                  text = displayTarget.take(1).ifBlank { "K" },
                  style = MaterialTheme.typography.displaySmall,
                  fontWeight = FontWeight.Bold,
                  color = TealGlow,
                )
              }
            }
          }

          Text(
            text = displayTarget,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            textAlign = TextAlign.Center,
          )

          Surface(
            shape = RoundedCornerShape(999.dp),
            color = StatusWarningBg,
            border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f)),
          ) {
            Text(
              text = callState.statusText.ifBlank { strings.outgoingWaitingDefault },
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = StatusWarning,
              modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .testTag("outgoing_calling_status_text"),
            )
          }

          Text(
            text = strings.outgoingPrivacyHint,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center,
          )
        }

        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(
            onClick = onCancelCall,
            colors = IconButtonDefaults.iconButtonColors(containerColor = StatusError, contentColor = Color.White),
            modifier = Modifier
              .size(64.dp)
              .testTag("cancel_outgoing_call_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.CallEnd,
              contentDescription = strings.cancelCallDesc,
              modifier = Modifier.size(28.dp),
            )
          }
          Text(
            text = strings.cancelLabel,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = StatusError,
          )
        }
      }
    }
  }
}

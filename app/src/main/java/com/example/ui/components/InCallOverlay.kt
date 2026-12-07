package com.example.ui.components

import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PresentToAll
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.CallLifecycleState
import com.example.model.CallParticipant
import com.example.model.CallState
import com.example.model.ChatMessage
import com.example.model.ConnectionStatus
import com.example.model.DecentralizedPeer
import com.example.model.VideoQuality
import com.example.ui.theme.BrandAccept
import com.example.ui.theme.BrandBackground
import com.example.ui.theme.BrandCard
import com.example.ui.theme.BrandDecline
import com.example.ui.theme.BrandPrimary
import com.example.ui.theme.BrandTextPrimary
import com.example.ui.theme.BrandTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LavenderVip
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningBg
import com.example.ui.theme.TealSurface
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
  myAvatarUri: String = "",
  onDraftChange: (String) -> Unit,
  onSendInCallMessage: () -> Unit,
  onSelectActiveSpeaker: (String) -> Unit,
  onToggleMute: () -> Unit,
  onToggleSpeakerphone: () -> Unit,
  onToggleCamera: () -> Unit,
  currentVideoQuality: VideoQuality = VideoQuality.AUTO,
  onSelectVideoQuality: (VideoQuality) -> Unit = {},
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

  DisposableEffect(webRtcEngine) {
    onDispose {
      if (!webRtcEngine.isCallMediaActive()) {
        webRtcEngine.forceReleaseAudio()
      }
    }
  }

  val context = LocalContext.current
  val localRenderer = remember(context) {
    SurfaceViewRenderer(context).apply {
      runCatching { setZOrderMediaOverlay(true) }
    }
  }
  var isLocalRendererInitialized by remember(localRenderer) { mutableStateOf(false) }

  val remoteRenderer = remember(context) { SurfaceViewRenderer(context) }
  var isRemoteRendererInitialized by remember(remoteRenderer) { mutableStateOf(false) }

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

  DisposableEffect(localRenderer) {
    onDispose {
      webRtcEngine.attachLocalRenderer(null)
      if (isLocalRendererInitialized) {
        runCatching { localRenderer.clearImage() }
        runCatching { localRenderer.release() }
        isLocalRendererInitialized = false
      }
    }
  }

  DisposableEffect(remoteRenderer) {
    onDispose {
      webRtcEngine.detachRemoteRenderer(remoteRenderer)
      if (isRemoteRendererInitialized) {
        runCatching { remoteRenderer.clearImage() }
        runCatching { remoteRenderer.release() }
        isRemoteRendererInitialized = false
      }
    }
  }

  if (callState.lifecycleState == CallLifecycleState.CALLING) {
    OutgoingCallingOverlay(
      callState = callState,
      isInPipMode = isInPipMode,
      onCancelCall = onEndCall,
      modifier = modifier,
    )
    return
  }

  var pipOffsetX by remember { mutableFloatStateOf(0f) }
  var pipOffsetY by remember { mutableFloatStateOf(0f) }
  val showGroupGrid = callState.isGroupCall || callState.participants.size > 2

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .background(BrandBackground)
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
      val gridParticipants = remember(
        callState.participants,
        callState.groupTitle,
        callState.remotePeerName,
        callState.isAudioActive,
        callState.hasRemoteVideo,
        strings.swarmCallTitle,
      ) {
        callState.participants.ifEmpty {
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
      }
      val avatarByPeerId = remember(contacts) {
        contacts.associate { it.peerId.lowercase() to it.avatarBase64 }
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
        items(
          items = gridParticipants,
          key = { it.peerId },
          contentType = { "participant_tile" },
        ) { participant ->
          val remoteTileAvatar = if (participant.isLocal) null else {
            avatarByPeerId[participant.peerId.lowercase()]
          }
          ParticipantGridTile(
            participant = participant,
            isActiveSpeaker = participant.peerId == callState.activeSpeakerId || participant.isSpeaking,
            myAvatarUri = if (participant.isLocal) myAvatarUri else "",
            remoteAvatarBase64 = remoteTileAvatar,
            webRtcEngine = webRtcEngine,
            onClick = { onSelectActiveSpeaker(participant.peerId) },
          )
        }
      }
    } else {
      // 1:1 Direct Call View
      val primaryPeerKey = callState.remotePeerId.ifBlank { WebRtcEngine.DEFAULT_PEER_KEY }

      LaunchedEffect(webRtcEngine, primaryPeerKey, remoteRenderer, isRemoteRendererInitialized) {
        if (isRemoteRendererInitialized) {
          webRtcEngine.attachRemoteRenderer(remoteRenderer, primaryPeerKey)
        }
      }

      AndroidView(
        factory = { remoteRenderer },
        modifier = Modifier.fillMaxSize(),
      )

      if (!callState.hasRemoteVideo) {
        val remotePeerAvatarBase64 = remember(callState.remotePeerId, contacts) {
          if (callState.remotePeerId.isBlank()) null
          else contacts.firstOrNull { it.peerId.equals(callState.remotePeerId, ignoreCase = true) }?.avatarBase64
        }
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.verticalGradient(
                colors = listOf(BrandBackground, Color(0xFF0E1520), BrandCard)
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
              if (!remotePeerAvatarBase64.isNullOrBlank()) {
                PeerAvatar(
                  title = callState.remotePeerName.ifBlank { "K" },
                  seed = callState.remotePeerId.ifBlank { callState.remotePeerName },
                  avatarBase64 = remotePeerAvatarBase64,
                  presence = null,
                  size = 48.dp,
                  showPresenceDot = false,
                  borderColor = BrandBackground,
                )
              } else {
                Surface(
                  shape = CircleShape,
                  color = TealSurface,
                  border = BorderStroke(1.5.dp, BrandPrimary),
                  modifier = Modifier.size(48.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Text(
                      text = callState.remotePeerName.take(1).ifBlank { "K" },
                      style = MaterialTheme.typography.titleLarge,
                      color = BrandPrimary,
                      fontWeight = FontWeight.Bold,
                    )
                  }
                }
              }
              Text(
                text = callState.remotePeerName.ifBlank { strings.directP2pCallFallback },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = BrandTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                  text = formatCallDuration(callState.callDurationSeconds),
                  fontFamily = JetBrainsMonoFamily,
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.Bold,
                  color = BrandAccept,
                )
              }
            }
          } else {
            Surface(
              shape = RoundedCornerShape(24.dp),
              color = BrandCard.copy(alpha = 0.88f),
              border = BorderStroke(1.dp, SlateBorder),
              modifier = Modifier.padding(horizontal = 24.dp),
            ) {
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
              ) {
                if (!remotePeerAvatarBase64.isNullOrBlank()) {
                  PeerAvatar(
                    title = callState.remotePeerName.ifBlank { "K" },
                    seed = callState.remotePeerId.ifBlank { callState.remotePeerName },
                    avatarBase64 = remotePeerAvatarBase64,
                    presence = null,
                    size = 96.dp,
                    showPresenceDot = false,
                    borderColor = BrandCard,
                  )
                } else {
                  Surface(
                    shape = CircleShape,
                    color = TealSurface,
                    border = BorderStroke(2.dp, BrandPrimary),
                    modifier = Modifier.size(96.dp),
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Text(
                        text = callState.remotePeerName.take(1).ifBlank { "K" },
                        style = MaterialTheme.typography.displaySmall,
                        color = BrandPrimary,
                        fontWeight = FontWeight.Bold,
                      )
                    }
                  }
                }
                Text(
                  text = callState.remotePeerName.ifBlank { strings.directP2pCallFallback },
                  style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = 24.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                  ),
                  color = BrandTextPrimary,
                  textAlign = TextAlign.Center,
                )
                Text(
                  text = if (callState.isVideoActive) strings.waitingRemoteVideo else strings.encryptedVoiceCall,
                  style = MaterialTheme.typography.bodyMedium,
                  color = BrandTextSecondary,
                  textAlign = TextAlign.Center,
                )
                Surface(
                  shape = RoundedCornerShape(16.dp),
                  color = BrandBackground,
                  border = BorderStroke(1.dp, BrandAccept.copy(alpha = 0.45f)),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(BrandAccept))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                      Text(
                        text = formatCallDuration(callState.callDurationSeconds),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.titleLarge.copy(
                          fontSize = 20.sp,
                          fontWeight = FontWeight.Bold,
                        ),
                        color = BrandAccept,
                        modifier = Modifier.testTag("active_call_duration_timer"),
                      )
                    }
                  }
                }
              }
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
          shape = RoundedCornerShape(20.dp),
          color = BrandCard.copy(alpha = 0.92f),
          border = BorderStroke(1.dp, SlateBorder),
          modifier = Modifier.weight(1f, fill = false),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(BrandAccept))
            val headerTitle = remember(
              showGroupGrid,
              callState.groupTitle,
              callState.participants.size,
              callState.remotePeerName,
              strings,
            ) {
              if (showGroupGrid) {
                val gName = callState.groupTitle.ifBlank { strings.swarmCallTitle }
                "$gName ${strings.participantsSuffix(callState.participants.size)}"
              } else {
                callState.remotePeerName.ifBlank { strings.directCallFallback }
              }
            }
            Text(
              text = headerTitle,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              color = BrandTextPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false),
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
              Text(
                text = formatCallDuration(callState.callDurationSeconds),
                fontFamily = JetBrainsMonoFamily,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = BrandAccept,
                modifier = Modifier.testTag("incall_header_duration_timer"),
              )
            }
          }
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          // Quick Earpiece / Speaker route chip
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (callState.isSpeakerOn) TealSurface else BrandCard,
            border = BorderStroke(1.dp, if (callState.isSpeakerOn) BrandPrimary.copy(alpha = 0.65f) else SlateBorder),
            modifier = Modifier
              .clip(RoundedCornerShape(18.dp))
              .clickable(onClick = onToggleSpeakerphone)
              .testTag("incall_audio_route_badge"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Icon(
                  imageVector = if (callState.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.PhoneInTalk,
                  contentDescription = strings.speakerToggleDesc(callState.isSpeakerOn),
                  tint = if (callState.isSpeakerOn) BrandPrimary else BrandTextSecondary,
                  modifier = Modifier.size(15.dp),
                )
              }
              Text(
                text = if (callState.isSpeakerOn) strings.speakerOnLabel else strings.earpieceOnLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (callState.isSpeakerOn) BrandPrimary else BrandTextSecondary,
                fontWeight = FontWeight.SemiBold,
              )
            }
          }

          if (showGroupGrid) {
            Surface(
              shape = RoundedCornerShape(18.dp),
              color = TealSurface,
              border = BorderStroke(1.dp, BrandPrimary.copy(alpha = 0.45f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(Icons.Rounded.Groups, contentDescription = null, tint = BrandPrimary, modifier = Modifier.size(15.dp))
                Text(
                  text = if (callState.isVideoActive) strings.groupVideoBadge else strings.groupAudioBadge,
                  style = MaterialTheme.typography.labelSmall,
                  color = BrandPrimary,
                )
              }
            }
          }

          // Minimize to Picture-in-Picture mode button
          Surface(
            shape = CircleShape,
            color = BrandCard.copy(alpha = 0.92f),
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
                tint = BrandTextPrimary,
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
            color = BrandTextPrimary,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      AnimatedVisibility(visible = !callState.groupCallNotice.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = BrandCard.copy(alpha = 0.94f),
          border = BorderStroke(1.dp, BrandPrimary.copy(alpha = 0.55f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("group_call_notice_banner"),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Groups,
              contentDescription = null,
              tint = BrandPrimary,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = callState.groupCallNotice.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = BrandTextPrimary,
            )
          }
        }
      }
    }

    // Draggable PiP Local Camera Preview (1:1 calls only — group calls show local video directly in the grid)
    if (!showGroupGrid) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = BrandCard,
        border = BorderStroke(1.5.dp, BrandPrimary.copy(alpha = 0.65f)),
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
              modifier = Modifier.fillMaxSize().background(BrandCard),
              contentAlignment = Alignment.Center,
            ) {
              if (myAvatarUri.isNotBlank()) {
                PeerAvatar(
                  title = strings.youLabel,
                  seed = "local_avatar",
                  imageUri = myAvatarUri,
                  presence = null,
                  size = 58.dp,
                  showPresenceDot = false,
                  borderColor = BrandCard,
                )
              } else {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Icon(
                    imageVector = Icons.Rounded.VideocamOff,
                    contentDescription = strings.cameraOffDesc,
                    tint = BrandTextSecondary,
                    modifier = Modifier.size(28.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    // Optional In-Call Chat Sheet Overlay
    if (callState.showInCallChat) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = BrandCard.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, SlateBorder),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(start = 14.dp, end = 14.dp, bottom = 184.dp)
          .fillMaxWidth()
          .height(250.dp),
      ) {
        Column(modifier = Modifier.padding(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = if (showGroupGrid) strings.inCallGroupChatTitle else strings.inCallChatTitle,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = BrandTextPrimary,
            )
            IconButton(onClick = onToggleInCallChat, modifier = Modifier.size(32.dp)) {
              Icon(Icons.Rounded.Close, contentDescription = strings.closeDesc, tint = BrandTextPrimary, modifier = Modifier.size(16.dp))
            }
          }
          val recentInCallMessages = remember(inCallMessages) { inCallMessages.takeLast(20) }
          LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
          ) {
            items(
              items = recentInCallMessages,
              key = { it.id },
              contentType = { "incall_msg" },
            ) { m ->
              Text(
                text = "${if (m.isLocal) strings.youLabel else m.senderName}: ${m.text}",
                style = MaterialTheme.typography.bodySmall,
                color = if (m.isLocal) BrandPrimary else BrandTextPrimary,
              )
            }
          }
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            val inCallInputFocus = remember { FocusRequester() }
            val inCallKeyboard = LocalSoftwareKeyboardController.current
            OutlinedTextField(
              value = draftMessage,
              onValueChange = onDraftChange,
              placeholder = { Text(strings.quickMessagePlaceholder, color = BrandTextSecondary) },
              singleLine = false,
              maxLines = 3,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
              modifier = Modifier
                .weight(1f)
                .focusRequester(inCallInputFocus),
            )
            IconButton(
              onClick = {
                onSendInCallMessage()
                inCallInputFocus.requestFocus()
                inCallKeyboard?.show()
              },
              colors = IconButtonDefaults.iconButtonColors(containerColor = BrandPrimary, contentColor = BrandBackground),
            ) {
              Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = strings.sendDesc)
            }
          }
        }
      }
    }

    // Floating Ergonomic One-Hand Call Control Dock (All buttons >= 48dp)
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = BrandCard.copy(alpha = 0.95f),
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
            activeTint = BrandPrimary,
            onClick = onToggleInCallChat,
            tag = "incall_chat_button",
            modifier = Modifier.weight(1f),
          )
          SecondaryDockChip(
            icon = Icons.Rounded.PersonAdd,
            label = strings.addParticipantDesc,
            active = false,
            activeTint = BrandPrimary,
            onClick = { onSetShowAddParticipant(true) },
            tag = "incall_add_participant_button",
            modifier = Modifier.weight(1f),
          )
          if (callState.isVideoActive || callState.requestedVideoCall) {
            var showQualityMenu by remember { mutableStateOf(false) }
            val activeLabel = if (currentVideoQuality == VideoQuality.AUTO) {
              strings.extra.videoQualityAutoChip
            } else {
              currentVideoQuality.arabicLabel
            }
            Box(modifier = Modifier.weight(1f)) {
              SecondaryDockChip(
                icon = Icons.Rounded.HighQuality,
                label = activeLabel,
                active = currentVideoQuality != VideoQuality.AUTO,
                activeTint = BrandPrimary,
                onClick = { showQualityMenu = true },
                tag = "incall_video_quality_button",
                contentDesc = strings.extra.videoQualityToggleDesc,
                modifier = Modifier.fillMaxWidth(),
              )
              DropdownMenu(
                expanded = showQualityMenu,
                onDismissRequest = { showQualityMenu = false },
                containerColor = BrandCard,
              ) {
                VideoQuality.entries.forEach { quality ->
                  val optionLabel = if (quality == VideoQuality.AUTO) {
                    strings.extra.videoQualityAutoChip
                  } else {
                    quality.arabicLabel
                  }
                  val isSelected = currentVideoQuality == quality
                  DropdownMenuItem(
                    text = {
                      Text(
                        text = optionLabel,
                        color = if (isSelected) BrandPrimary else BrandTextPrimary,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                      )
                    },
                    trailingIcon = if (isSelected) {
                      {
                        Icon(
                          imageVector = Icons.Rounded.Check,
                          contentDescription = null,
                          tint = BrandPrimary,
                          modifier = Modifier.size(18.dp),
                        )
                      }
                    } else null,
                    onClick = {
                      showQualityMenu = false
                      onSelectVideoQuality(quality)
                      val toastMsg = if (strings.extra.videoQualityAutoChip == "Auto") {
                        "Video quality set to $optionLabel"
                      } else {
                        "تم تغيير جودة الفيديو إلى ${quality.arabicLabel}"
                      }
                      Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.testTag("video_quality_option_${quality.name.lowercase()}"),
                  )
                }
              }
            }
          }
        }

        // Primary Large One-Thumb Circular Call Controls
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
            activeTint = BrandPrimary,
            inactiveTint = BrandDecline,
            onClick = onToggleMute,
            tag = "incall_mute_button",
          )
          DockControlButton(
            icon = if (callState.isSpeakerOn) Icons.AutoMirrored.Rounded.VolumeUp else Icons.Rounded.PhoneInTalk,
            label = if (callState.isSpeakerOn) strings.speakerOnLabel else strings.earpieceOnLabel,
            desc = strings.speakerToggleDesc(callState.isSpeakerOn),
            active = callState.isSpeakerOn,
            activeTint = BrandPrimary,
            onClick = onToggleSpeakerphone,
            tag = "incall_speaker_button",
          )
          DockControlButton(
            icon = if (callState.isVideoActive && callState.isCameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
            label = strings.extra.camShortLabel,
            desc = strings.cameraDesc,
            active = callState.isVideoActive && callState.isCameraEnabled,
            activeTint = BrandPrimary,
            onClick = onToggleCamera,
            tag = "incall_camera_button",
          )
          DockControlButton(
            icon = Icons.Rounded.Cameraswitch,
            label = strings.extra.flipShortLabel,
            desc = strings.switchCamDesc,
            active = true,
            activeTint = BrandPrimary,
            onClick = onSwitchCamera,
            tag = "incall_switch_cam_button",
          )
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = BrandDecline,
              shadowElevation = 6.dp,
              modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .clickable(onClick = onEndCall)
                .testTag("incall_end_button"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Icon(
                    imageVector = Icons.Rounded.CallEnd,
                    contentDescription = if (showGroupGrid) strings.leaveCallDesc else strings.endCallDesc,
                    tint = BrandTextPrimary,
                    modifier = Modifier.size(26.dp),
                  )
                }
              }
            }
            Text(
              text = strings.extra.endShortLabel,
              style = MaterialTheme.typography.labelSmall,
              color = BrandDecline,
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
          LazyColumn(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            items(
              items = contacts,
              key = { it.peerId },
              contentType = { "invite_contact" },
            ) { peer ->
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
  myAvatarUri: String = "",
  remoteAvatarBase64: String? = null,
  webRtcEngine: WebRtcEngine,
  onClick: () -> Unit,
) {
  val context = LocalContext.current
  val strings = LocalStrings.current
  val borderColor = if (isActiveSpeaker) BrandPrimary else SlateBorder
  val borderWidth = if (isActiveSpeaker) 2.5.dp else 1.dp

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = BrandCard,
    border = BorderStroke(borderWidth, borderColor),
    modifier = Modifier
      .fillMaxWidth()
      .aspectRatio(0.95f)
      .clip(RoundedCornerShape(20.dp))
      .clickable(onClick = onClick)
      .testTag("participant_tile_${participant.peerId}"),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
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
      DisposableEffect(webRtcEngine, participant.peerId, participant.isLocal, tileRenderer, isTileRendererInitialized) {
        if (isTileRendererInitialized) {
          if (participant.isLocal) {
            webRtcEngine.attachLocalTileRenderer(tileRenderer)
          } else {
            webRtcEngine.attachRemoteRenderer(tileRenderer, participant.peerId)
          }
        }
        onDispose {
          if (participant.isLocal) {
            webRtcEngine.detachLocalTileRenderer(tileRenderer)
          } else {
            webRtcEngine.detachRemoteRenderer(tileRenderer)
          }
        }
      }
      DisposableEffect(tileRenderer) {
        onDispose {
          webRtcEngine.detachLocalTileRenderer(tileRenderer)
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

      if (!participant.isVideoActive) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.verticalGradient(
                colors = listOf(BrandCard, BrandBackground)
              )
            ),
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp),
          ) {
            if ((participant.isLocal && myAvatarUri.isNotBlank()) || (!participant.isLocal && !remoteAvatarBase64.isNullOrBlank())) {
              PeerAvatar(
                title = participant.displayName,
                seed = participant.peerId,
                imageUri = if (participant.isLocal) myAvatarUri else null,
                avatarBase64 = if (participant.isLocal) null else remoteAvatarBase64,
                presence = null,
                size = 64.dp,
                showPresenceDot = false,
                borderColor = BrandBackground,
              )
            } else {
              Surface(
                shape = CircleShape,
                color = if (isActiveSpeaker) TealSurface else BrandBackground,
                border = BorderStroke(2.dp, if (isActiveSpeaker) BrandPrimary else BrandPrimary.copy(alpha = 0.5f)),
                modifier = Modifier.size(64.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Text(
                    text = participant.displayName.take(1).ifBlank { "K" },
                    style = MaterialTheme.typography.headlineSmall,
                    color = BrandPrimary,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
            }
            Text(
              text = if (participant.isLocal) "${participant.displayName} (${strings.youLabel})" else participant.displayName,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = BrandTextPrimary,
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
              color = BrandTextSecondary,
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
          .background(BrandBackground.copy(alpha = 0.78f))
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
            Icon(Icons.Rounded.GraphicEq, contentDescription = strings.speakingNowDesc, tint = BrandPrimary, modifier = Modifier.size(14.dp))
          }
          Text(
            text = if (participant.isLocal) strings.youLabel else participant.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = if (isActiveSpeaker) BrandPrimary else BrandTextPrimary,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
          Icon(
            imageVector = if (participant.isMicMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
            contentDescription = if (participant.isMicMuted) strings.muteDesc else strings.localAudioActiveHint,
            tint = if (participant.isMicMuted) BrandDecline else BrandAccept,
            modifier = Modifier.size(15.dp),
          )
        }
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
  inactiveTint: Color? = null,
  onClick: () -> Unit,
  tag: String,
) {
  val containerBg = when {
    active -> activeTint.copy(alpha = 0.22f)
    inactiveTint != null -> inactiveTint.copy(alpha = 0.18f)
    else -> BrandBackground
  }
  val borderTint = when {
    active -> activeTint.copy(alpha = 0.65f)
    inactiveTint != null -> inactiveTint.copy(alpha = 0.5f)
    else -> SlateBorder
  }
  val iconTint = when {
    active -> activeTint
    inactiveTint != null -> inactiveTint
    else -> BrandTextSecondary
  }
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Surface(
      shape = CircleShape,
      color = containerBg,
      border = BorderStroke(1.dp, borderTint),
      modifier = Modifier
        .size(56.dp)
        .clip(CircleShape)
        .clickable(onClick = onClick)
        .testTag(tag),
    ) {
      Box(contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
          Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
          )
        }
      }
    }
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = if (active) BrandTextPrimary else (inactiveTint ?: BrandTextSecondary),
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
  contentDesc: String = label,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = if (active) activeTint.copy(alpha = 0.22f) else BrandBackground.copy(alpha = 0.85f),
    border = BorderStroke(1.dp, if (active) activeTint.copy(alpha = 0.65f) else SlateBorder),
    modifier = modifier
      .height(48.dp)
      .clip(RoundedCornerShape(16.dp))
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
        contentDescription = contentDesc,
        tint = if (active) activeTint else BrandTextSecondary,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(5.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = if (active) activeTint else BrandTextPrimary,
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
          colors = listOf(BrandBackground, Color(0xFF0E1520), BrandCard)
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
          border = BorderStroke(1.5.dp, BrandPrimary),
          modifier = Modifier.size(48.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Text(
              text = displayTarget.take(1).ifBlank { "K" },
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = BrandPrimary,
            )
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = displayTarget,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          color = BrandTextPrimary,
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
          shape = RoundedCornerShape(20.dp),
          color = BrandCard,
          border = BorderStroke(1.dp, SlateBorder),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
              Icon(
                imageVector = if (callState.requestedVideoCall) Icons.Rounded.Videocam else Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = BrandPrimary,
                modifier = Modifier.size(16.dp),
              )
            }
            Text(
              text = if (callState.requestedVideoCall) strings.outgoingVideoBadge else strings.outgoingAudioBadge,
              style = MaterialTheme.typography.labelMedium,
              color = BrandPrimary,
              fontWeight = FontWeight.Bold,
            )
          }
        }

        Surface(
          shape = RoundedCornerShape(24.dp),
          color = BrandCard.copy(alpha = 0.88f),
          border = BorderStroke(1.dp, SlateBorder),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = TealSurface,
              border = BorderStroke(2.5.dp, BrandPrimary),
              modifier = Modifier.size(96.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                if (callState.isGroupCall) {
                  Icon(
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = BrandPrimary,
                    modifier = Modifier.size(42.dp),
                  )
                } else {
                  Text(
                    text = displayTarget.take(1).ifBlank { "K" },
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = BrandPrimary,
                  )
                }
              }
            }

            Text(
              text = displayTarget,
              style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 24.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Bold,
              ),
              color = BrandTextPrimary,
              textAlign = TextAlign.Center,
            )

            Surface(
              shape = RoundedCornerShape(18.dp),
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
              color = BrandTextSecondary,
              textAlign = TextAlign.Center,
            )
          }
        }

        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            shape = CircleShape,
            color = BrandDecline,
            shadowElevation = 8.dp,
            modifier = Modifier
              .size(64.dp)
              .clip(CircleShape)
              .clickable(onClick = onCancelCall)
              .testTag("cancel_outgoing_call_button"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Icon(
                  imageVector = Icons.Rounded.CallEnd,
                  contentDescription = strings.cancelCallDesc,
                  tint = BrandTextPrimary,
                  modifier = Modifier.size(28.dp),
                )
              }
            }
          }
          Text(
            text = strings.cancelLabel,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = BrandDecline,
          )
        }
      }
    }
  }
}

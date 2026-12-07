package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.model.InAppMessageBanner
import com.example.model.IncomingCallPrompt
import com.example.ui.theme.BrandAccept
import com.example.ui.theme.BrandBackground
import com.example.ui.theme.BrandCard
import com.example.ui.theme.BrandDecline
import com.example.ui.theme.BrandPrimary
import com.example.ui.theme.BrandTextPrimary
import com.example.ui.theme.BrandTextSecondary
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LavenderSurface
import com.example.ui.theme.LavenderVip
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.TealSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TopMessageToastBanner(
  banner: InAppMessageBanner,
  onOpen: (String) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val formattedTime = remember(banner.timestampMillis) {
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(banner.timestampMillis))
  }

  Surface(
    shape = RoundedCornerShape(16.dp),
    color = colors.cardElevated,
    border = BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.5f)),
    shadowElevation = 10.dp,
    modifier = modifier
      .fillMaxWidth()
      .clickable { onOpen(banner.conversationId) }
      .testTag("in_app_message_banner"),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = if (banner.isGroup) colors.accentLavenderSurface else colors.accentTealSurface,
        border = BorderStroke(1.dp, if (banner.isGroup) colors.accentLavender else colors.accentTeal),
        modifier = Modifier.size(42.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          if (banner.isGroup) {
            Icon(
              imageVector = Icons.Rounded.Groups,
              contentDescription = null,
              tint = colors.accentLavender,
              modifier = Modifier.size(22.dp),
            )
          } else {
            Text(
              text = banner.title.take(1).ifBlank { "K" },
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = colors.accentTeal,
            )
          }
        }
      }

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = banner.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Text(
            text = formattedTime,
            style = MaterialTheme.typography.labelSmall,
            color = colors.accentTeal,
          )
        }
        val subtitle = if (banner.isGroup && banner.senderName.isNotBlank()) {
          "${banner.senderName}: ${banner.preview}"
        } else {
          banner.preview
        }
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      IconButton(
        onClick = onDismiss,
        modifier = Modifier
          .size(48.dp)
          .testTag("dismiss_message_banner_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = strings.dismissAlertDesc,
          tint = colors.textSecondary,
          modifier = Modifier.size(18.dp),
        )
      }
    }
  }
}

@Composable
fun IncomingCallOverlay(
  prompt: IncomingCallPrompt,
  vibrationEnabled: Boolean,
  onAccept: () -> Unit,
  onDecline: () -> Unit,
  onBlock: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val strings = LocalStrings.current
  val infiniteTransition = rememberInfiniteTransition(label = "incoming_call_pulse")
  val pulseScale by infiniteTransition.animateFloat(
    initialValue = 1f,
    targetValue = 1.14f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "pulse_scale",
  )

  Box(
    modifier = modifier
      .fillMaxSize()
      .background(BrandBackground)
      .drawBehind {
        drawCircle(
          brush = Brush.radialGradient(
            colors = listOf(BrandPrimary.copy(alpha = 0.22f), Color.Transparent),
            center = Offset(size.width * 0.5f, size.height * 0.34f),
            radius = size.minDimension * 0.65f,
          )
        )
      }
      .statusBarsPadding()
      .navigationBarsPadding()
      .padding(24.dp)
      .testTag("incoming_call_overlay"),
  ) {
    Column(
      modifier = Modifier
        .align(Alignment.Center)
        .widthIn(max = 420.dp)
        .fillMaxSize(),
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
          Icon(
            imageVector = Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = BrandPrimary,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = if (vibrationEnabled) strings.incomingRingtoneVibration else strings.incomingRingtoneDefault,
            style = MaterialTheme.typography.labelMedium,
            color = BrandTextSecondary,
          )
          if (vibrationEnabled) {
            Icon(
              imageVector = Icons.Rounded.Vibration,
              contentDescription = null,
              tint = BrandPrimary,
              modifier = Modifier.size(16.dp),
            )
          }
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
          Box(contentAlignment = Alignment.Center) {
            Surface(
              shape = CircleShape,
              color = BrandPrimary.copy(alpha = 0.14f),
              modifier = Modifier
                .size(124.dp)
                .scale(pulseScale),
            ) {}
            Surface(
              shape = CircleShape,
              color = if (prompt.groupTitle.isNotBlank()) LavenderSurface else TealSurface,
              border = BorderStroke(2.5.dp, if (prompt.groupTitle.isNotBlank()) LavenderVip else BrandPrimary),
              modifier = Modifier.size(96.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                if (prompt.groupTitle.isNotBlank()) {
                  Icon(
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = LavenderVip,
                    modifier = Modifier.size(42.dp),
                  )
                } else {
                  Text(
                    text = prompt.callerName.take(1).ifBlank { "K" },
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = BrandPrimary,
                  )
                }
              }
            }
          }

          if (prompt.groupTitle.isNotBlank()) {
            Surface(
              shape = RoundedCornerShape(16.dp),
              color = LavenderSurface,
              border = BorderStroke(1.dp, LavenderVip.copy(alpha = 0.45f)),
            ) {
              Text(
                text = strings.incomingSwarmPrefix(prompt.groupTitle),
                style = MaterialTheme.typography.labelMedium,
                color = LavenderVip,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
              )
            }
          }

          Text(
            text = prompt.callerName.ifBlank { strings.defaultUserName },
            style = MaterialTheme.typography.headlineMedium.copy(
              fontSize = 24.sp,
              lineHeight = 32.sp,
              fontWeight = FontWeight.Bold,
            ),
            color = BrandTextPrimary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )

          if (prompt.peerId.isNotBlank()) {
            Text(
              text = DecentralizedIdentityCrypto.shortPeerId(prompt.peerId),
              fontFamily = JetBrainsMonoFamily,
              style = MaterialTheme.typography.labelMedium,
              color = BrandTextSecondary,
            )
          }

          Surface(
            shape = RoundedCornerShape(18.dp),
            color = BrandPrimary.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, BrandPrimary.copy(alpha = 0.45f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Icon(
                  imageVector = if (prompt.isVideoCall) Icons.Rounded.Videocam else Icons.Rounded.Call,
                  contentDescription = null,
                  tint = BrandPrimary,
                  modifier = Modifier.size(18.dp),
                )
              }
              Text(
                text = if (prompt.isVideoCall) strings.incomingVideoCallLabel else strings.incomingAudioCallLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = BrandPrimary,
              )
            }
          }
        }
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterHorizontally),
          verticalAlignment = Alignment.CenterVertically,
        ) {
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
                .clickable(onClick = onDecline)
                .testTag("decline_incoming_call_button"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Icon(
                    imageVector = Icons.Rounded.CallEnd,
                    contentDescription = strings.declineCallBtn,
                    tint = BrandTextPrimary,
                    modifier = Modifier.size(28.dp),
                  )
                }
              }
            }
            Text(
              text = strings.declineCallBtn,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = BrandDecline,
            )
          }

          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = BrandAccept,
              shadowElevation = 8.dp,
              modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .clickable(onClick = onAccept)
                .testTag("accept_incoming_call_button"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Icon(
                    imageVector = if (prompt.isVideoCall) Icons.Rounded.Videocam else Icons.Rounded.Call,
                    contentDescription = strings.acceptCallBtn,
                    tint = BrandTextPrimary,
                    modifier = Modifier.size(28.dp),
                  )
                }
              }
            }
            Text(
              text = strings.acceptCallBtn,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = BrandAccept,
            )
          }
        }

        if (prompt.peerId.isNotBlank() && !prompt.isSimulatedTest) {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = BrandCard,
            border = BorderStroke(1.dp, SlateBorder),
          ) {
            TextButton(
              onClick = onBlock,
              modifier = Modifier.testTag("block_incoming_call_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.Block,
                contentDescription = null,
                tint = BrandTextSecondary,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.size(6.dp))
              Text(
                text = strings.declineAndBlockBtn,
                style = MaterialTheme.typography.labelMedium,
                color = BrandTextSecondary,
              )
            }
          }
        } else {
          Spacer(modifier = Modifier.height(12.dp))
        }
      }
    }
  }
}

package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.model.ConnectionStatus
import com.example.model.NetworkPathType
import com.example.model.PresenceStatus
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.example.ui.theme.connectionStatusLabel
import com.example.ui.theme.networkPathLabel
import com.example.ui.theme.presenceLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PresenceDot(
  presence: PresenceStatus,
  size: Dp = 11.dp,
  borderColor: Color = MirsalTheme.colors.canvas,
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  var visible by remember { mutableStateOf(false) }
  LaunchedEffect(Unit) {
    visible = true
  }
  val fadeAlpha by animateFloatAsState(
    targetValue = if (visible) 1f else 0f,
    animationSpec = tween(durationMillis = 320),
    label = "presence_dot_fade_in",
  )
  val targetColor = when (presence) {
    PresenceStatus.ONLINE -> colors.statusConnected
    PresenceStatus.BUSY -> colors.statusWarning
    PresenceStatus.OFFLINE -> colors.textMuted
  }
  val animatedColor by animateColorAsState(
    targetValue = targetColor,
    animationSpec = tween(durationMillis = 280),
    label = "presence_dot_color",
  )
  Box(
    modifier = modifier
      .size(size)
      .alpha(fadeAlpha)
      .clip(CircleShape)
      .background(animatedColor)
      .border(1.5.dp, borderColor, CircleShape)
  )
}

@Composable
fun PresenceChip(
  presence: PresenceStatus,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  language: AppLanguage = if (LocalStrings.current.isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH,
) {
  val colors = MirsalTheme.colors
  val fg = when (presence) {
    PresenceStatus.ONLINE -> colors.statusConnected
    PresenceStatus.BUSY -> colors.statusWarning
    PresenceStatus.OFFLINE -> colors.textSecondary
  }
  Surface(
    shape = RoundedCornerShape(50),
    color = colors.card,
    border = BorderStroke(1.dp, fg.copy(alpha = 0.4f)),
    modifier = modifier
      .clip(RoundedCornerShape(50))
      .clickable(onClick = onClick)
      .testTag("presence_cycle_chip"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      PresenceDot(presence = presence, size = 8.dp, borderColor = colors.card)
      Text(
        text = presenceLabel(presence, language),
        style = MaterialTheme.typography.labelSmall,
        color = fg,
        fontWeight = FontWeight.Medium,
      )
    }
  }
}

@Composable
fun ConnectionStatusBadge(
  status: ConnectionStatus,
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val lang = if (strings.isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
  val label = connectionStatusLabel(status, lang)

  val (fg, bg) = when (status) {
    ConnectionStatus.CONNECTED_LAN -> colors.statusConnected to colors.statusConnectedBg
    ConnectionStatus.CONNECTED_WAN -> colors.accentSky to colors.accentSkySurface
    ConnectionStatus.CONNECTING, ConnectionStatus.SIGNALING -> colors.accentSky to colors.accentSkySurface
    ConnectionStatus.WAITING_FOR_PEER -> colors.statusWarning to colors.statusWarningBg
    ConnectionStatus.LOCKED, ConnectionStatus.FAILED -> colors.statusError to colors.statusErrorBg
    ConnectionStatus.DISCONNECTED -> colors.textSecondary to colors.card
  }

  val animatedBg by animateColorAsState(targetValue = bg, label = "status_bg")
  val animatedFg by animateColorAsState(targetValue = fg, label = "status_fg")

  val shouldPulse = status == ConnectionStatus.CONNECTED_LAN ||
    status == ConnectionStatus.CONNECTED_WAN ||
    status == ConnectionStatus.CONNECTING ||
    status == ConnectionStatus.SIGNALING
  val infiniteTransition = rememberInfiniteTransition(label = "pulse")
  val pulseAlpha by infiniteTransition.animateFloat(
    initialValue = 0.45f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(900),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "pulse_alpha",
  )

  Surface(
    modifier = modifier.testTag("connection_status_badge"),
    shape = RoundedCornerShape(50),
    color = animatedBg,
    border = BorderStroke(1.dp, animatedFg.copy(alpha = 0.35f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      when (status) {
        ConnectionStatus.LOCKED -> Icon(
          imageVector = Icons.Rounded.Lock,
          contentDescription = label,
          tint = animatedFg,
          modifier = Modifier.size(13.dp),
        )
        ConnectionStatus.CONNECTED_WAN -> Icon(
          imageVector = Icons.Rounded.Public,
          contentDescription = label,
          tint = animatedFg,
          modifier = Modifier.size(13.dp),
        )
        else -> Box(
          modifier = Modifier
            .size(8.dp)
            .alpha(if (shouldPulse) pulseAlpha else 1f)
            .clip(CircleShape)
            .background(animatedFg)
        )
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = animatedFg,
        fontWeight = FontWeight.SemiBold,
      )
    }
  }
}

@Composable
fun NetworkPathChip(
  pathType: NetworkPathType,
  modifier: Modifier = Modifier,
) {
  if (pathType == NetworkPathType.UNKNOWN) return
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val lang = if (strings.isArabic) AppLanguage.ARABIC else AppLanguage.ENGLISH
  val tint = when (pathType) {
    NetworkPathType.LAN_HOST -> colors.statusConnected
    NetworkPathType.WAN_DIRECT -> colors.accentSky
    NetworkPathType.TURN_RELAY -> colors.statusWarning
    NetworkPathType.UNKNOWN -> colors.textSecondary
  }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(50),
    color = colors.card,
    border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
  ) {
    Text(
      text = networkPathLabel(pathType, lang),
      style = MaterialTheme.typography.labelSmall,
      color = tint,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

@Composable
fun LanIpChip(
  ipAddress: String,
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(50),
    color = colors.card,
    border = BorderStroke(1.dp, colors.border),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
        imageVector = Icons.Rounded.Wifi,
        contentDescription = strings.lanIpDesc,
        tint = colors.accentSky,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = ipAddress,
        fontFamily = JetBrainsMonoFamily,
        style = MaterialTheme.typography.labelSmall,
        color = colors.textSecondary,
      )
    }
  }
}

@Composable
fun MediaNoticeBanner(
  message: String,
  showGrantButton: Boolean,
  onGrantPermissions: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  Surface(
    modifier = modifier
      .fillMaxWidth()
      .testTag("media_notice_banner"),
    shape = MaterialTheme.shapes.medium,
    color = colors.statusWarningBg.copy(alpha = 0.9f),
    border = BorderStroke(1.dp, colors.statusWarning.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Info,
          contentDescription = strings.grantMediaAlertDesc,
          tint = colors.statusWarning,
          modifier = Modifier
            .padding(top = 2.dp)
            .size(18.dp),
        )
        Text(
          text = message,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textPrimary,
          modifier = Modifier.weight(1f),
        )
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.size(32.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = strings.dismissAlertDesc,
            tint = colors.textSecondary,
            modifier = Modifier.size(16.dp),
          )
        }
      }

      if (showGrantButton) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(
            onClick = onGrantPermissions,
            colors = ButtonDefaults.textButtonColors(contentColor = colors.statusWarning),
            modifier = Modifier.testTag("grant_media_permissions_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Security,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = strings.grantMediaPermsBtn,
              style = MaterialTheme.typography.labelMedium,
            )
          }
        }
      }
    }
  }
}

fun formatCallDuration(totalSeconds: Long): String {
  val minutes = totalSeconds / 60
  val seconds = totalSeconds % 60
  return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

fun formatArabicTime(timestampMillis: Long): String {
  val sdf = SimpleDateFormat("hh:mm a", Locale("ar"))
  return sdf.format(Date(timestampMillis))
}

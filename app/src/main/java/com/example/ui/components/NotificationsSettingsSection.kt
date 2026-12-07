package com.example.ui.components

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.NotificationSettingsState
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme

@Composable
fun NotificationsSettingsSection(
  settings: NotificationSettingsState,
  onToggleMessageAlerts: (Boolean) -> Unit,
  onToggleCallAlerts: (Boolean) -> Unit,
  onToggleVibration: (Boolean) -> Unit,
  onRequestNotificationPermission: () -> Unit,
  onOpenSystemNotificationSettings: () -> Unit,
  onOpenOverlayPermissionSettings: () -> Unit = {},
  onOpenFullScreenIntentSettings: () -> Unit = {},
  onTestNotification: () -> Unit,
  statusNotice: String? = null,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Surface(
      shape = MaterialTheme.shapes.medium,
      color = colors.card,
      border = BorderStroke(
        width = 1.dp,
        color = if (settings.hasNotificationPermission) colors.statusConnected.copy(alpha = 0.45f) else colors.statusWarning.copy(alpha = 0.6f),
      ),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = if (settings.hasNotificationPermission) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsOff,
            contentDescription = null,
            tint = if (settings.hasNotificationPermission) colors.statusConnected else colors.statusWarning,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = if (settings.hasNotificationPermission) strings.notifPermGranted else strings.notifPermDenied,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = if (settings.hasNotificationPermission) colors.statusConnected else colors.statusWarning,
          )
        }
        Text(
          text = if (settings.hasNotificationPermission) strings.notifPermGrantedDesc else strings.notifPermDeniedDesc,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (!settings.hasNotificationPermission) {
            Button(
              onClick = onRequestNotificationPermission,
              colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("request_notification_permission_button"),
            ) {
              Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(strings.requestPermBtn, fontWeight = FontWeight.Bold)
            }
          }
          OutlinedButton(
            onClick = onOpenSystemNotificationSettings,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("open_system_notification_settings_button"),
          ) {
            Icon(Icons.Rounded.Settings, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(strings.systemSettingsBtn)
          }
        }
        Button(
          onClick = onTestNotification,
          colors = ButtonDefaults.buttonColors(containerColor = colors.accentSky, contentColor = colors.onAccent),
          modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("test_notification_button"),
        ) {
          Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(strings.testNotifFullBtn, fontWeight = FontWeight.Bold)
        }
        if (!statusNotice.isNullOrBlank()) {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = colors.accentSkySurface,
            border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              text = statusNotice,
              style = MaterialTheme.typography.bodySmall,
              color = colors.accentSky,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
          }
        }
      }
    }

    Surface(
      shape = MaterialTheme.shapes.medium,
      color = colors.card,
      border = BorderStroke(1.dp, colors.border),
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
        NotificationToggleRow(
          icon = Icons.Rounded.ChatBubble,
          title = strings.msgAlertsTitle,
          subtitle = strings.msgAlertsSubtitle,
          checked = settings.messageAlertsEnabled,
          onCheckedChange = onToggleMessageAlerts,
          testTag = "notif_messages_switch",
        )
        HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 8.dp))
        NotificationToggleRow(
          icon = Icons.Rounded.Call,
          title = strings.callAlertsTitle,
          subtitle = strings.callAlertsSubtitle,
          checked = settings.callAlertsEnabled,
          onCheckedChange = onToggleCallAlerts,
          testTag = "notif_calls_switch",
        )
        HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 8.dp))
        NotificationToggleRow(
          icon = Icons.Rounded.Vibration,
          title = strings.vibrationTitle,
          subtitle = strings.vibrationSubtitle,
          checked = settings.vibrationEnabled,
          onCheckedChange = onToggleVibration,
          testTag = "notif_vibration_switch",
        )
      }
    }

    Surface(
      shape = MaterialTheme.shapes.medium,
      color = colors.card,
      border = BorderStroke(
        width = 1.dp,
        color = if (settings.hasOverlayPermission) colors.statusConnected.copy(alpha = 0.45f) else colors.accentTeal.copy(alpha = 0.55f),
      ),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = if (settings.hasOverlayPermission) Icons.Rounded.CheckCircle else Icons.Rounded.Layers,
            contentDescription = null,
            tint = if (settings.hasOverlayPermission) colors.statusConnected else colors.accentTeal,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = strings.extra.overlayPermTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
          )
        }
        Text(
          text = if (settings.hasOverlayPermission) strings.extra.overlayPermGrantedDesc else strings.extra.overlayPermDeniedDesc,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = onOpenOverlayPermissionSettings,
            colors = ButtonDefaults.buttonColors(
              containerColor = if (settings.hasOverlayPermission) colors.cardElevated else colors.accentTeal,
              contentColor = if (settings.hasOverlayPermission) colors.textPrimary else colors.onAccent,
            ),
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("grant_overlay_permission_button"),
          ) {
            Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(strings.extra.grantOverlayBtn, fontWeight = FontWeight.Bold)
          }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !settings.hasFullScreenIntentPermission) {
            OutlinedButton(
              onClick = onOpenFullScreenIntentSettings,
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("grant_fullscreen_call_button"),
            ) {
              androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr
              ) {
                Icon(Icons.Rounded.Call, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(16.dp))
              }
              Spacer(modifier = Modifier.width(6.dp))
              Text(strings.extra.fullScreenCallPermBtn)
            }
          }
        }
      }
    }

    Surface(
      shape = MaterialTheme.shapes.medium,
      color = colors.accentSkySurface,
      border = BorderStroke(1.dp, colors.accentSky.copy(alpha = 0.35f)),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
      ) {
        Icon(
          imageVector = Icons.Rounded.NotificationsActive,
          contentDescription = null,
          tint = colors.accentSky,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = strings.deviceDefaultAudioNote,
          style = MaterialTheme.typography.bodySmall,
          color = colors.accentSky,
        )
      }
    }
  }
}

@Composable
private fun NotificationToggleRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  val colors = MirsalTheme.colors
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier = Modifier.weight(1f).padding(end = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if (checked) colors.accentTeal else colors.textSecondary,
        modifier = Modifier.size(20.dp),
      )
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = colors.textPrimary,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )
      }
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      colors = SwitchDefaults.colors(checkedThumbColor = colors.onAccent, checkedTrackColor = colors.accentTeal),
      modifier = Modifier.testTag(testTag),
    )
  }
}

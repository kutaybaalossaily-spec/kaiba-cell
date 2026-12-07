package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.SubscriberCode
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscribersModal(
  subscribers: List<SubscriberCode>,
  onAddSubscriber: (code: String, label: String, isVip: Boolean, onDone: (Boolean) -> Unit) -> Unit,
  onToggleEnabled: (String) -> Unit,
  onRemoveSubscriber: (String) -> Unit,
  onResetDefaults: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var newCode by remember { mutableStateOf("") }
  var newLabel by remember { mutableStateOf("") }
  var isVip by remember { mutableStateOf(false) }
  var feedback by remember { mutableStateOf<String?>(null) }

  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.surface,
    contentColor = colors.textPrimary,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = strings.subscribersModalTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
          )
          Text(
            text = strings.subscribersModalSubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
          )
        }
        TextButton(
          onClick = onResetDefaults,
          modifier = Modifier.testTag("reset_subscribers_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.RestartAlt,
            contentDescription = null,
            tint = colors.accentSky,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(strings.resetDefaultsBtn, color = colors.accentSky, style = MaterialTheme.typography.labelMedium)
        }
      }

      Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedTextField(
              value = newCode,
              onValueChange = {
                newCode = it
                feedback = null
              },
              label = { Text(strings.newCodeLabel) },
              singleLine = true,
              textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentTeal,
                unfocusedBorderColor = colors.border,
              ),
              modifier = Modifier
                .weight(1f)
                .testTag("new_subscriber_code_input"),
            )
            OutlinedTextField(
              value = newLabel,
              onValueChange = { newLabel = it },
              label = { Text(strings.codeDescriptionLabel) },
              singleLine = true,
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.accentSky,
                unfocusedBorderColor = colors.border,
              ),
              modifier = Modifier
                .weight(1f)
                .testTag("new_subscriber_label_input"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Switch(
                checked = isVip,
                onCheckedChange = { isVip = it },
                colors = SwitchDefaults.colors(
                  checkedThumbColor = colors.onAccent,
                  checkedTrackColor = colors.accentLavender,
                ),
              )
              Text(
                text = strings.vipBadgeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (isVip) colors.accentLavender else colors.textSecondary,
              )
            }

            Button(
              onClick = {
                onAddSubscriber(newCode, newLabel, isVip) { added ->
                  if (added) {
                    newCode = ""
                    newLabel = ""
                    isVip = false
                    feedback = strings.subscriberAddedMsg
                  } else {
                    feedback = strings.subscriberInvalidMsg
                  }
                }
              },
              colors = ButtonDefaults.buttonColors(
                containerColor = colors.accentTeal,
                contentColor = colors.onAccent,
              ),
              modifier = Modifier
                .height(48.dp)
                .testTag("add_subscriber_button"),
            ) {
              Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text(strings.addBtn, fontWeight = FontWeight.Bold)
            }
          }

          if (!feedback.isNullOrBlank()) {
            Text(
              text = feedback.orEmpty(),
              style = MaterialTheme.typography.bodySmall,
              color = colors.accentTeal,
            )
          }
        }
      }

      HorizontalDivider(color = colors.divider)

      LazyColumn(
        modifier = Modifier
          .fillMaxWidth()
          .height(260.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(
          items = subscribers,
          key = { it.code },
          contentType = { "subscriber" },
        ) { item ->
          Surface(
            shape = MaterialTheme.shapes.medium,
            color = if (item.isEnabled) colors.card else colors.card.copy(alpha = 0.5f),
            border = BorderStroke(
              1.dp,
              if (item.isVip && item.isEnabled) colors.accentLavender.copy(alpha = 0.4f) else colors.border,
            ),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (item.isVip) colors.accentLavenderSurface else colors.accentTealSurface,
              ) {
                Icon(
                  imageVector = if (item.isVip) Icons.Rounded.Star else Icons.Rounded.Badge,
                  contentDescription = null,
                  tint = if (item.isVip) colors.accentLavender else colors.accentTeal,
                  modifier = Modifier
                    .padding(8.dp)
                    .size(18.dp),
                )
              }

              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.code,
                  fontFamily = JetBrainsMonoFamily,
                  style = MaterialTheme.typography.titleMedium,
                  color = colors.textPrimary,
                )
                Text(
                  text = if (item.cellKey.isNotBlank()) "${item.label} • ${strings.cellPrefix(item.cellKey)}" else item.label,
                  style = MaterialTheme.typography.bodySmall,
                  color = colors.textSecondary,
                )
              }

              Switch(
                checked = item.isEnabled,
                onCheckedChange = { onToggleEnabled(item.code) },
                colors = SwitchDefaults.colors(
                  checkedThumbColor = colors.onAccent,
                  checkedTrackColor = colors.accentTeal,
                ),
              )

              IconButton(
                onClick = { onRemoveSubscriber(item.code) },
                enabled = subscribers.size > 1,
                modifier = Modifier.size(48.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.DeleteOutline,
                  contentDescription = item.code,
                  tint = if (subscribers.size > 1) colors.statusError else colors.textMuted,
                )
              }
            }
          }
        }
      }
    }
  }
}

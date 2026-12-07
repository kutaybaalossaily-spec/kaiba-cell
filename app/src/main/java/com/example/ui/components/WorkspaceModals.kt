package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.media.QrMatrixHelper
import com.example.model.DecentralizedPeer
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme

@Composable
fun QrCodeModal(
  displayName: String,
  myPeerId: String,
  myShareableCard: String,
  onDismiss: () -> Unit,
) {
  val clipboard = LocalClipboardManager.current
  val matrix = remember(myShareableCard, myPeerId) {
    QrMatrixHelper.encodeMatrix(myShareableCard.ifBlank { myPeerId }, size = 44)
  }
  var copiedId by remember { mutableStateOf(false) }

  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = colors.surface,
    title = {
      Text(strings.qrModalTitle, fontWeight = FontWeight.Bold, color = colors.textPrimary)
    },
    text = {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = displayName.ifBlank { strings.defaultUserName },
          style = MaterialTheme.typography.titleMedium,
          color = colors.accentTeal,
        )
        if (matrix != null) {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            modifier = Modifier.padding(4.dp),
          ) {
            Canvas(modifier = Modifier.size(196.dp).padding(12.dp)) {
              val rows = matrix.size
              val cols = if (rows > 0) matrix[0].size else 0
              if (rows > 0 && cols > 0) {
                val cellW = size.width / cols
                val cellH = size.height / rows
                for (y in 0 until rows) {
                  for (x in 0 until cols) {
                    if (matrix[y][x]) {
                      drawRect(
                        color = Color(0xFF0B111E),
                        topLeft = Offset(x * cellW, y * cellH),
                        size = Size(cellW + 0.5f, cellH + 0.5f),
                      )
                    }
                  }
                }
              }
            }
          }
        }
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = colors.card,
          border = BorderStroke(1.dp, colors.border),
        ) {
          Text(
            text = myPeerId,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textPrimary,
            modifier = Modifier.padding(10.dp),
          )
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              clipboard.setText(AnnotatedString(myPeerId))
              copiedId = true
            },
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = if (copiedId) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
              contentDescription = null,
              tint = if (copiedId) colors.statusConnected else colors.accentTeal,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(if (copiedId) strings.copiedShort else strings.copyIdShort)
          }
          Button(
            onClick = { clipboard.setText(AnnotatedString(myShareableCard)) },
            colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
            modifier = Modifier.weight(1f),
          ) {
            Text(strings.copyCardBtn, fontWeight = FontWeight.Bold)
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text(strings.closeBtn, color = colors.accentSky)
      }
    },
  )
}

@Composable
fun CreateSwarmModal(
  contacts: List<DecentralizedPeer>,
  onCreateSwarm: (title: String, memberInputs: List<String>, avatarUri: Uri?, onResult: (String?) -> Unit) -> Unit,
  onDismiss: () -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var manualPeerIds by remember { mutableStateOf("") }
  var selectedAvatarUri by remember { mutableStateOf<Uri?>(null) }
  val selectedContactIds = remember { mutableStateListOf<String>() }
  var error by remember { mutableStateOf<String?>(null) }

  val avatarPicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
  ) { uri ->
    if (uri != null) {
      selectedAvatarUri = uri
    }
  }

  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = colors.surface,
    title = { Text(strings.createSwarmTitle, fontWeight = FontWeight.Bold, color = colors.textPrimary) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          PeerAvatar(
            title = title.ifBlank { strings.swarmShort },
            seed = title.ifBlank { "swarm_new" },
            imageUri = selectedAvatarUri?.toString(),
            isGroup = true,
            size = 60.dp,
            borderColor = colors.surface,
            modifier = Modifier
              .clip(CircleShape)
              .clickable {
                avatarPicker.launch(
                  PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
              }
              .testTag("create_swarm_avatar_picker"),
          )
          OutlinedButton(
            onClick = {
              avatarPicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, colors.accentLavender.copy(alpha = 0.55f)),
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp)
              .testTag("create_swarm_avatar_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.AddAPhoto,
              contentDescription = null,
              tint = colors.accentLavender,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = if (selectedAvatarUri == null) strings.extra.chooseGroupPhotoBtn else strings.extra.changeGroupPhotoBtn,
              style = MaterialTheme.typography.labelLarge,
              color = colors.accentLavender,
            )
          }
        }

        OutlinedTextField(
          value = title,
          onValueChange = { title = it; error = null },
          label = { Text(strings.groupNameLabel) },
          placeholder = { Text(strings.groupNamePlaceholder) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("create_swarm_title_input"),
        )
        OutlinedTextField(
          value = manualPeerIds,
          onValueChange = { manualPeerIds = it },
          label = { Text(strings.extraPeerIdsLabel) },
          maxLines = 3,
          modifier = Modifier.fillMaxWidth(),
        )
        if (contacts.isNotEmpty()) {
          Text(strings.selectFromContacts, style = MaterialTheme.typography.labelMedium, color = colors.accentTeal)
          contacts.take(5).forEach { contact ->
            val checked = contact.peerId in selectedContactIds
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                  if (checked) selectedContactIds.remove(contact.peerId) else selectedContactIds.add(contact.peerId)
                }
                .padding(vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Checkbox(
                checked = checked,
                onCheckedChange = {
                  if (it) selectedContactIds.add(contact.peerId) else selectedContactIds.remove(contact.peerId)
                },
              )
              Text(contact.displayName, style = MaterialTheme.typography.bodySmall, color = colors.textPrimary)
            }
          }
        }
        if (!error.isNullOrBlank()) {
          Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = colors.statusError)
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val manualList = manualPeerIds.lines().map { it.trim() }.filter { it.isNotEmpty() }
          onCreateSwarm(title, selectedContactIds.toList() + manualList, selectedAvatarUri) { err ->
            error = err
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
        modifier = Modifier.testTag("confirm_create_swarm_button"),
      ) {
        Text(strings.createSwarmBtn, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(strings.cancelBtn, color = colors.accentSky) }
    },
  )
}

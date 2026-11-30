package com.example.ui.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.crypto.DecentralizedIdentityCrypto
import com.example.media.QrMatrixHelper
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddContactModal(
  displayName: String,
  alias: String,
  myPeerId: String,
  onAddPeer: (rawInput: String, customName: String, onResult: (String?) -> Unit) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var selectedTab by rememberSaveable { mutableIntStateOf(1) } // Default to effortless Share Link, or 0 for QR
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = colors.surface,
    contentColor = colors.textPrimary,
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 20.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = strings.extra.addContactTitle,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = colors.textPrimary,
        )
        Text(
          text = strings.extra.addContactSubtitle,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
        )
      }

      // 3-Tab Pill Selector
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(4.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          AddContactTabPill(
            icon = Icons.Rounded.QrCodeScanner,
            label = strings.extra.addContactTabScanQr,
            selected = selectedTab == 0,
            onClick = { selectedTab = 0 },
            modifier = Modifier.weight(1f).testTag("add_contact_tab_scan"),
          )
          AddContactTabPill(
            icon = Icons.Rounded.Share,
            label = strings.extra.addContactTabShareLink,
            selected = selectedTab == 1,
            onClick = { selectedTab = 1 },
            modifier = Modifier.weight(1f).testTag("add_contact_tab_share"),
          )
          AddContactTabPill(
            icon = Icons.Rounded.EditNote,
            label = strings.extra.addContactTabManual,
            selected = selectedTab == 2,
            onClick = { selectedTab = 2 },
            modifier = Modifier.weight(1f).testTag("add_contact_tab_manual"),
          )
        }
      }

      AnimatedContent(
        targetState = selectedTab,
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
        label = "add_contact_tab_content",
      ) { tab ->
        when (tab) {
          0 -> ScanQrTabContent(
            onQrDecoded = { payload ->
              onAddPeer(payload, "") { err ->
                if (err == null) onDismiss()
              }
            },
          )
          1 -> ShareInviteTabContent(
            displayName = displayName,
            alias = alias,
            myPeerId = myPeerId,
          )
          else -> ManualEntryTabContent(
            onSubmit = { rawInput, customName, onErr ->
              onAddPeer(rawInput, customName) { err ->
                if (err == null) onDismiss() else onErr(err)
              }
            },
          )
        }
      }
    }
  }
}

@Composable
private fun AddContactTabPill(
  icon: ImageVector,
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = MirsalTheme.colors
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = if (selected) colors.accentTealSurface else Color.Transparent,
    border = if (selected) BorderStroke(1.dp, colors.accentTeal.copy(alpha = 0.6f)) else null,
    modifier = modifier
      .height(48.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        tint = if (selected) colors.accentTeal else colors.textSecondary,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(5.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = if (selected) colors.accentTeal else colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun ScanQrTabContent(
  onQrDecoded: (String) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    )
  }
  var scanError by remember { mutableStateOf<String?>(null) }
  var handledScan by remember { mutableStateOf(false) }

  val cameraPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasCameraPermission = granted
  }

  Column(
    modifier = Modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (!hasCameraPermission) {
      Surface(
        shape = RoundedCornerShape(22.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = colors.accentTealSurface,
            modifier = Modifier.size(64.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.Rounded.CameraAlt,
                contentDescription = null,
                tint = colors.accentTeal,
                modifier = Modifier.size(32.dp),
              )
            }
          }
          Text(
            text = strings.extra.cameraPermissionRequiredTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
          )
          Text(
            text = strings.extra.cameraPermissionRequiredDesc,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
          )
          Button(
            onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
            colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(50.dp)
              .testTag("grant_qr_camera_button"),
          ) {
            Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(strings.extra.grantCameraBtn, fontWeight = FontWeight.Bold)
          }
        }
      }
    } else {
      val previewView = remember { PreviewView(context) }
      val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

      DisposableEffect(lifecycleOwner, hasCameraPermission) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
          val provider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@Runnable
          val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
          }
          val reader = MultiFormatReader().apply {
            setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
          }
          val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
          analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
            try {
              if (!handledScan && imageProxy.planes.isNotEmpty()) {
                val yPlane = imageProxy.planes[0]
                val yBuffer = yPlane.buffer
                val rowStride = yPlane.rowStride
                val width = imageProxy.width
                val height = imageProxy.height
                val data = ByteArray(width * height)
                if (rowStride == width) {
                  yBuffer.get(data)
                } else {
                  for (row in 0 until height) {
                    yBuffer.position(row * rowStride)
                    yBuffer.get(data, row * width, width)
                  }
                }
                val source = PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false)
                val bitmap = BinaryBitmap(HybridBinarizer(source))
                val decoded = runCatching { reader.decodeWithState(bitmap).text }.getOrNull()
                if (!decoded.isNullOrBlank()) {
                  val cardCheck = DecentralizedIdentityCrypto.decodePeerCard(decoded)
                  if (cardCheck.isSuccess) {
                    handledScan = true
                    ContextCompat.getMainExecutor(context).execute {
                      onQrDecoded(decoded)
                    }
                  } else {
                    ContextCompat.getMainExecutor(context).execute {
                      scanError = cardCheck.exceptionOrNull()?.message
                    }
                  }
                }
              }
            } finally {
              reader.reset()
              imageProxy.close()
            }
          }

          runCatching {
            provider.unbindAll()
            provider.bindToLifecycle(
              lifecycleOwner,
              CameraSelector.DEFAULT_BACK_CAMERA,
              preview,
              analysis,
            )
          }.onFailure { err ->
            scanError = err.localizedMessage
          }
        }

        cameraProviderFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
          runCatching {
            cameraProviderFuture.get().unbindAll()
          }
          analyzerExecutor.shutdown()
        }
      }

      val infiniteTransition = rememberInfiniteTransition(label = "qr_reticle")
      val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(900), repeatMode = RepeatMode.Reverse),
        label = "qr_reticle_alpha",
      )

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(1.1f)
          .clip(RoundedCornerShape(22.dp))
          .background(Color.Black),
        contentAlignment = Alignment.Center,
      ) {
        AndroidView(
          factory = { previewView },
          modifier = Modifier.fillMaxSize(),
        )
        Canvas(modifier = Modifier.size(190.dp)) {
          val strokePx = 4.dp.toPx()
          drawRoundRect(
            color = colors.accentTeal.copy(alpha = pulseAlpha),
            cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx()),
            style = Stroke(width = strokePx),
          )
        }
      }

      Text(
        text = strings.extra.scanQrHint,
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
        textAlign = TextAlign.Center,
      )

      AnimatedVisibility(visible = !scanError.isNullOrBlank()) {
        Text(
          text = scanError.orEmpty(),
          style = MaterialTheme.typography.labelSmall,
          color = colors.statusError,
          textAlign = TextAlign.Center,
        )
      }
    }
  }
}

@Composable
private fun ShareInviteTabContent(
  displayName: String,
  alias: String,
  myPeerId: String,
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  val inviteLink = remember(myPeerId, displayName, alias) {
    DecentralizedIdentityCrypto.buildInviteLink(
      peerId = myPeerId,
      displayName = displayName,
      alias = alias,
    )
  }
  val matrix = remember(inviteLink) {
    QrMatrixHelper.encodeMatrix(inviteLink, size = 44)
  }
  var copiedLink by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState()),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = colors.card,
      border = BorderStroke(1.dp, colors.border),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = strings.extra.shareLinkHeadline,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = colors.textPrimary,
          textAlign = TextAlign.Center,
        )
        Text(
          text = strings.extra.shareLinkSubtitle,
          style = MaterialTheme.typography.bodySmall,
          color = colors.textSecondary,
          textAlign = TextAlign.Center,
        )

        if (matrix != null) {
          Text(
            text = strings.extra.orScanMyQrLabel,
            style = MaterialTheme.typography.labelSmall,
            color = colors.accentTeal,
          )
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            shadowElevation = 2.dp,
          ) {
            Canvas(modifier = Modifier.size(164.dp).padding(12.dp)) {
              val rows = matrix.size
              val cols = if (rows > 0) matrix[0].size else 0
              if (rows > 0 && cols > 0) {
                val cellW = size.width / cols
                val cellH = size.height / rows
                for (y in 0 until rows) {
                  for (x in 0 until cols) {
                    if (matrix[y][x]) {
                      drawRect(
                        color = Color(0xFF090E1A),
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
          shape = RoundedCornerShape(12.dp),
          color = colors.cardElevated,
          border = BorderStroke(1.dp, colors.border),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = inviteLink,
            fontFamily = JetBrainsMonoFamily,
            style = MaterialTheme.typography.labelSmall,
            color = colors.accentSky,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(12.dp),
          )
        }
      }
    }

    Button(
      onClick = {
        clipboard.setText(AnnotatedString(inviteLink))
        copiedLink = true
      },
      colors = ButtonDefaults.buttonColors(
        containerColor = if (copiedLink) colors.statusConnected else colors.accentTeal,
        contentColor = colors.onAccent,
      ),
      shape = RoundedCornerShape(16.dp),
      modifier = Modifier
        .fillMaxWidth()
        .height(52.dp)
        .testTag("copy_invite_link_button"),
    ) {
      Icon(
        imageVector = if (copiedLink) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
        contentDescription = null,
        modifier = Modifier.size(19.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = if (copiedLink) strings.extra.inviteLinkCopied else strings.extra.copyInviteLinkBtn,
        fontWeight = FontWeight.Bold,
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      OutlinedButton(
        onClick = {
          val shareText = strings.extra.shareInviteMessage(inviteLink)
          val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
          }
          context.startActivity(Intent.createChooser(sendIntent, strings.extra.shareViaAppsBtn))
        },
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
          .weight(1f)
          .height(50.dp)
          .testTag("share_invite_link_button"),
      ) {
        Icon(Icons.Rounded.Share, contentDescription = null, tint = colors.accentSky, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(strings.extra.shareViaAppsBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }

      OutlinedButton(
        onClick = {
          val shareText = strings.extra.shareInviteMessage(inviteLink)
          val waIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
            setPackage("com.whatsapp")
          }
          val launchIntent = if (waIntent.resolveActivity(context.packageManager) != null) {
            waIntent
          } else {
            Intent.createChooser(
              Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shareText)
              },
              strings.extra.shareViaWhatsAppBtn,
            )
          }
          context.startActivity(launchIntent)
        },
        border = BorderStroke(1.dp, colors.statusConnected.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
          .weight(1f)
          .height(50.dp)
          .testTag("share_whatsapp_button"),
      ) {
        Icon(Icons.Rounded.Share, contentDescription = null, tint = colors.statusConnected, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(strings.extra.shareViaWhatsAppBtn, color = colors.statusConnected, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

@Composable
private fun ManualEntryTabContent(
  onSubmit: (rawInput: String, customName: String, onError: (String) -> Unit) -> Unit,
) {
  val clipboard = LocalClipboardManager.current
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current

  var rawInput by remember { mutableStateOf("") }
  var customName by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
      text = strings.extra.manualEntrySubtitle,
      style = MaterialTheme.typography.bodySmall,
      color = colors.textSecondary,
    )

    OutlinedTextField(
      value = rawInput,
      onValueChange = {
        rawInput = it
        errorText = null
      },
      label = { Text(strings.extra.manualInputLabel) },
      placeholder = { Text(strings.extra.manualInputPlaceholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
      trailingIcon = {
        IconButton(
          onClick = {
            clipboard.getText()?.text?.let {
              rawInput = it
              errorText = null
            }
          },
          modifier = Modifier.size(48.dp),
        ) {
          Icon(Icons.Rounded.ContentPaste, contentDescription = strings.pasteBtn, tint = colors.accentSky)
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(16.dp),
      colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.accentTeal,
        unfocusedBorderColor = colors.border,
        focusedContainerColor = colors.cardElevated,
        unfocusedContainerColor = colors.cardElevated,
      ),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("manual_peer_input"),
    )

    OutlinedTextField(
      value = customName,
      onValueChange = { customName = it },
      label = { Text(strings.extra.manualNameOptionalLabel) },
      singleLine = true,
      shape = RoundedCornerShape(16.dp),
      colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.accentTeal,
        unfocusedBorderColor = colors.border,
        focusedContainerColor = colors.cardElevated,
        unfocusedContainerColor = colors.cardElevated,
      ),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("manual_peer_name_input"),
    )

    AnimatedVisibility(visible = !errorText.isNullOrBlank()) {
      Text(
        text = errorText.orEmpty(),
        style = MaterialTheme.typography.labelSmall,
        color = colors.statusError,
      )
    }

    Button(
      onClick = {
        onSubmit(rawInput, customName) { err -> errorText = err }
      },
      enabled = rawInput.isNotBlank(),
      colors = ButtonDefaults.buttonColors(containerColor = colors.accentTeal, contentColor = colors.onAccent),
      shape = RoundedCornerShape(16.dp),
      modifier = Modifier
        .fillMaxWidth()
        .height(52.dp)
        .testTag("manual_add_contact_submit"),
    ) {
      Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(19.dp))
      Spacer(modifier = Modifier.width(8.dp))
      Text(strings.extra.addAndChatBtn, fontWeight = FontWeight.Bold)
    }
  }
}

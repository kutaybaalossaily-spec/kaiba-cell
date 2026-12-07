package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.model.AttachmentInfo
import com.example.ui.theme.LocalStrings
import com.example.ui.theme.MirsalTheme
import java.io.File
import java.util.Locale

@Composable
fun FullScreenImageViewerDialog(
  attachment: AttachmentInfo,
  onDismiss: () -> Unit,
) {
  val colors = MirsalTheme.colors
  val strings = LocalStrings.current
  val localPath = attachment.localPathOrUri.trim()
  val imageModel = remember(localPath) {
    if (localPath.startsWith("content://") || localPath.startsWith("file://")) {
      Uri.parse(localPath)
    } else {
      File(localPath)
    }
  }

  var scale by remember(attachment.id) { mutableFloatStateOf(1f) }
  var offset by remember(attachment.id) { mutableStateOf(Offset.Zero) }
  var containerSize by remember { mutableStateOf(IntSize.Zero) }
  var showOverlayChrome by remember { mutableStateOf(true) }

  fun clampOffset(candidate: Offset, currentScale: Float): Offset {
    if (currentScale <= 1f || containerSize == IntSize.Zero) return Offset.Zero
    val maxX = ((containerSize.width * (currentScale - 1f)) / 2f).coerceAtLeast(0f)
    val maxY = ((containerSize.height * (currentScale - 1f)) / 2f).coerceAtLeast(0f)
    return Offset(
      x = candidate.x.coerceIn(-maxX, maxX),
      y = candidate.y.coerceIn(-maxY, maxY),
    )
  }

  val transformState = rememberTransformableState { zoomChange, panChange, _ ->
    val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
    val nextOffset = if (nextScale <= 1.01f) {
      Offset.Zero
    } else {
      clampOffset(offset + panChange, nextScale)
    }
    scale = nextScale
    offset = nextOffset
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
    ),
  ) {
    BackHandler { onDismiss() }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color.Black)
        .onSizeChanged { containerSize = it }
        .testTag("zoom_image_dialog"),
    ) {
      AsyncImage(
        model = imageModel,
        contentDescription = attachment.fileName.ifBlank { strings.extra.imageViewerTitle },
        contentScale = ContentScale.Fit,
        modifier = Modifier
          .fillMaxSize()
          .graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = offset.x
            translationY = offset.y
          }
          .transformable(state = transformState)
          .pointerInput(Unit) {
            detectTapGestures(
              onTap = { showOverlayChrome = !showOverlayChrome },
              onDoubleTap = {
                if (scale > 1.2f) {
                  scale = 1f
                  offset = Offset.Zero
                } else {
                  scale = 2.5f
                  offset = Offset.Zero
                }
              },
            )
          },
      )

      AnimatedVisibility(
        visible = showOverlayChrome,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.6f))
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = attachment.fileName.ifBlank { strings.extra.imageViewerTitle },
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = Color.White,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = strings.kbSize((attachment.sizeBytes / 1024L).coerceAtLeast(1L)),
              style = MaterialTheme.typography.labelSmall,
              color = Color.White.copy(alpha = 0.78f),
            )
          }

          if (scale > 1.05f) {
            Surface(
              shape = RoundedCornerShape(50),
              color = colors.accentTeal.copy(alpha = 0.25f),
            ) {
              Text(
                text = String.format(Locale.US, "%.1fx", scale),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = colors.accentTeal,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              )
            }
            IconButton(
              onClick = {
                scale = 1f
                offset = Offset.Zero
              },
              modifier = Modifier
                .size(48.dp)
                .testTag("zoom_image_reset_button"),
            ) {
              Icon(
                imageVector = Icons.Rounded.ZoomOutMap,
                contentDescription = strings.extra.resetZoomDesc,
                tint = Color.White,
              )
            }
          }

          IconButton(
            onClick = onDismiss,
            modifier = Modifier
              .size(48.dp)
              .testTag("zoom_image_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = strings.closeBtn,
              tint = Color.White,
            )
          }
        }
      }

      AnimatedVisibility(
        visible = showOverlayChrome && scale <= 1.05f,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .navigationBarsPadding()
          .padding(bottom = 16.dp),
      ) {
        Surface(
          shape = RoundedCornerShape(50),
          color = Color.Black.copy(alpha = 0.55f),
        ) {
          Text(
            text = strings.extra.imageViewerTitle,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
          )
        }
      }
    }
  }
}

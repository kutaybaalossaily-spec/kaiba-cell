package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.PresenceStatus
import com.example.ui.theme.MirsalTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

private val AVATAR_PALETTE = listOf(
  Color(0xFF0D9488) to Color(0xFF134E4A),
  Color(0xFF0284C7) to Color(0xFF0C4A6E),
  Color(0xFF7C3AED) to Color(0xFF4C1D95),
  Color(0xFFDB2777) to Color(0xFF831843),
  Color(0xFFD97706) to Color(0xFF78350F),
  Color(0xFF059669) to Color(0xFF064E3B),
)

@Composable
fun PeerAvatar(
  title: String,
  seed: String,
  presence: PresenceStatus? = null,
  isGroup: Boolean = false,
  size: Dp = 48.dp,
  showPresenceDot: Boolean = true,
  borderColor: Color = MirsalTheme.colors.card,
  presenceDotTestTag: String? = null,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val colors = MirsalTheme.colors
  val initial = title.trim().take(1).uppercase().ifBlank { "K" }
  val pairIndex = abs((seed.ifBlank { title }).hashCode()) % AVATAR_PALETTE.size
  val (primaryBg, secondaryBg) = AVATAR_PALETTE[pairIndex]

  val avatarFile by produceState<File?>(initialValue = null, initial, seed, isGroup, colors.isDark) {
    value = if (isGroup) null else withContext(Dispatchers.IO) {
      ensureMonogramAvatarFile(
        context = context,
        seed = seed.ifBlank { title },
        initial = initial,
        bgTop = primaryBg.toArgb(),
        bgBottom = secondaryBg.toArgb(),
      )
    }
  }

  Box(modifier = modifier.size(size)) {
    Surface(
      shape = CircleShape,
      color = if (isGroup) colors.accentLavenderSurface else primaryBg.copy(alpha = 0.22f),
      border = BorderStroke(
        width = 1.5.dp,
        color = when {
          isGroup -> colors.accentLavender.copy(alpha = 0.55f)
          presence == PresenceStatus.ONLINE -> colors.statusConnected.copy(alpha = 0.75f)
          else -> primaryBg.copy(alpha = 0.45f)
        },
      ),
      modifier = Modifier.fillMaxSize(),
    ) {
      Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
        if (isGroup) {
          Icon(
            imageVector = Icons.Rounded.Groups,
            contentDescription = title,
            tint = colors.accentLavender,
            modifier = Modifier.size(size * 0.5f),
          )
        } else {
          // Immediate fallback while Coil caches the monogram PNG
          Box(
            modifier = Modifier
              .fillMaxSize()
              .clip(CircleShape)
              .background(primaryBg.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
          ) {
            Text(
              text = initial,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = colors.textPrimary,
            )
          }
          if (avatarFile != null) {
            AsyncImage(
              model = ImageRequest.Builder(context)
                .data(avatarFile)
                .crossfade(true)
                .build(),
              contentDescription = title,
              contentScale = ContentScale.Crop,
              modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape),
            )
          }
        }
      }
    }

    if (showPresenceDot && !isGroup && presence != null) {
      val dotModifier = Modifier.align(Alignment.BottomEnd).let { base ->
        if (!presenceDotTestTag.isNullOrBlank()) base.testTag(presenceDotTestTag) else base
      }
      PresenceDot(
        presence = presence,
        size = (size * 0.28f).coerceIn(11.dp, 15.dp),
        borderColor = borderColor,
        modifier = dotModifier,
      )
    }
  }
}

private fun ensureMonogramAvatarFile(
  context: Context,
  seed: String,
  initial: String,
  bgTop: Int,
  bgBottom: Int,
): File? {
  return runCatching {
    val dir = File(context.cacheDir, "avatars").apply { mkdirs() }
    val safeKey = "${seed.hashCode()}_${initial.hashCode()}_$bgTop".replace('-', 'n')
    val outFile = File(dir, "$safeKey.png")
    if (outFile.exists() && outFile.length() > 0L) {
      return outFile
    }
    val px = 144
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      shader = android.graphics.LinearGradient(
        0f,
        0f,
        px.toFloat(),
        px.toFloat(),
        bgTop,
        bgBottom,
        android.graphics.Shader.TileMode.CLAMP,
      )
    }
    canvas.drawCircle(px / 2f, px / 2f, px / 2f, bgPaint)

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = android.graphics.Color.WHITE
      textSize = px * 0.46f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
      textAlign = Paint.Align.CENTER
    }
    val fontMetrics = textPaint.fontMetrics
    val baseline = px / 2f - (fontMetrics.ascent + fontMetrics.descent) / 2f
    canvas.drawText(initial, px / 2f, baseline, textPaint)

    FileOutputStream(outFile).use { fos ->
      bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
    }
    bitmap.recycle()
    outFile
  }.getOrNull()
}

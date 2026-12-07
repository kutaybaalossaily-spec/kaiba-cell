package com.example.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.MediaDeviceItem
import com.example.model.MediaDevicesState
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.webrtc.Camera2Enumerator
import java.io.File
import java.io.FileInputStream
import java.util.UUID

class VoiceNoteRecorder(private val context: Context) {
  companion object {
    private const val TAG = "VoiceNoteRecorder"
  }

  private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
  private var recorder: MediaRecorder? = null
  private var outputFile: File? = null
  private var startTimeMillis: Long = 0L
  private var audioFocusRequest: AudioFocusRequest? = null
  private var hasRecordingFocus: Boolean = false

  private fun requestRecordingFocus() {
    if (hasRecordingFocus) return
    val am = audioManager ?: return
    runCatching {
      am.mode = AudioManager.MODE_NORMAL
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching { am.clearCommunicationDevice() }
      }
      am.isMicrophoneMute = false
      val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val attrs = AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_MEDIA)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
          .setAudioAttributes(attrs)
          .build()
        audioFocusRequest = req
        am.requestAudioFocus(req)
      } else {
        @Suppress("DEPRECATION")
        am.requestAudioFocus(
          null,
          AudioManager.STREAM_MUSIC,
          AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE,
        )
      }
      hasRecordingFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED || audioFocusRequest != null
    }.onFailure { err ->
      Log.w(TAG, "Failed to acquire recording audio focus: ${err.message}", err)
    }
  }

  private fun releaseRecordingFocus() {
    if (!hasRecordingFocus && audioFocusRequest == null) return
    val am = audioManager
    runCatching {
      if (am != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
          audioFocusRequest = null
        } else if (hasRecordingFocus) {
          @Suppress("DEPRECATION")
          am.abandonAudioFocus(null)
        }
      }
    }
    audioFocusRequest = null
    hasRecordingFocus = false
  }

  fun start(): Result<Unit> = runCatching {
    stopAndDiscard()
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
      throw SecurityException("Microphone permission not granted")
    }
    requestRecordingFocus()
    val dir = File(context.filesDir, "voice_notes").apply { mkdirs() }
    val file = File(dir, "voice_${UUID.randomUUID()}.m4a")
    @Suppress("DEPRECATION")
    val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      MediaRecorder(context)
    } else {
      MediaRecorder()
    }
    try {
      mr.setAudioSource(MediaRecorder.AudioSource.MIC)
      mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
      mr.setAudioChannels(1)
      mr.setAudioSamplingRate(44100)
      mr.setAudioEncodingBitRate(96000)
      mr.setOutputFile(file.absolutePath)
      mr.prepare()
      mr.start()
      recorder = mr
      outputFile = file
      startTimeMillis = System.currentTimeMillis()
      Log.d(TAG, "Recording started to ${file.absolutePath}")
    } catch (t: Throwable) {
      Log.e(TAG, "MediaRecorder prepare()/start() failed: ${t.message}", t)
      runCatching { mr.release() }
      runCatching { file.delete() }
      releaseRecordingFocus()
      throw t
    }
  }

  fun stopAndGetFile(): Pair<File, Long>? {
    val file = outputFile ?: run {
      releaseRecordingFocus()
      return null
    }
    val durationSec = ((System.currentTimeMillis() - startTimeMillis) / 1000L).coerceAtLeast(1L)
    var stoppedCleanly = false
    runCatching {
      recorder?.stop()
      stoppedCleanly = true
      Log.d("VoiceTest", "Recorded File Size: ${file.length()}")
    }.onFailure { err ->
      Log.e(TAG, "MediaRecorder.stop() failed: ${err.message}", err)
      Log.e("VoiceTest", "MediaRecorder.stop() failed: ${err.message} (size=${file.length()})")
    }
    runCatching {
      recorder?.release()
    }.onFailure { err ->
      Log.e(TAG, "MediaRecorder.release() failed: ${err.message}", err)
    }
    recorder = null
    outputFile = null
    releaseRecordingFocus()
    val valid = stoppedCleanly && file.exists() && file.length() > 0L
    if (!valid) {
      Log.e(TAG, "Recorded voice file invalid or empty: ${file.absolutePath} (stopped=$stoppedCleanly, size=${file.length()})")
      runCatching { file.delete() }
    } else {
      Log.d(TAG, "Recorded voice note saved: ${file.absolutePath} (${file.length()} bytes, ${durationSec}s)")
    }
    return if (valid) file to durationSec else null
  }

  fun stopAndDiscard() {
    runCatching { recorder?.stop() }
    runCatching { recorder?.release() }
    recorder = null
    outputFile?.delete()
    outputFile = null
    releaseRecordingFocus()
  }
}

class VoiceNotePlayer(private val context: Context) {
  companion object {
    private const val TAG = "VoiceNotePlayer"
  }

  private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
  private val playerLock = Any()
  private var player: MediaPlayer? = null
  private var audioFocusRequest: AudioFocusRequest? = null
  private var hasPlaybackFocus: Boolean = false
  private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
    when (change) {
      AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
        Log.d(TAG, "AudioFocus lost ($change); stopping voice note playback")
        stop()
      }
      AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
        synchronized(playerLock) { runCatching { player?.setVolume(0.2f, 0.2f) } }
      }
      AudioManager.AUDIOFOCUS_GAIN -> {
        synchronized(playerLock) { runCatching { player?.setVolume(1.0f, 1.0f) } }
      }
    }
  }

  private fun requestPlaybackFocus(): Boolean {
    if (hasPlaybackFocus) return true
    val am = audioManager ?: return false
    return runCatching {
      val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
      val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
          .setAudioAttributes(attrs)
          .setOnAudioFocusChangeListener(focusListener)
          .build()
        audioFocusRequest = req
        am.requestAudioFocus(req)
      } else {
        @Suppress("DEPRECATION")
        am.requestAudioFocus(
          focusListener,
          AudioManager.STREAM_MUSIC,
          AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
        )
      }
      val ok = granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
      hasPlaybackFocus = ok
      if (!ok && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        audioFocusRequest = null
      }
      ok
    }.onFailure { err ->
      Log.e(TAG, "Failed to request playback audio focus: ${err.message}", err)
    }.getOrDefault(false)
  }

  private fun abandonPlaybackFocus() {
    val am = audioManager ?: run {
      audioFocusRequest = null
      hasPlaybackFocus = false
      return
    }
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
      }
      @Suppress("DEPRECATION")
      am.abandonAudioFocus(focusListener)
      @Suppress("DEPRECATION")
      am.abandonAudioFocus(null)
    }
    audioFocusRequest = null
    hasPlaybackFocus = false
  }

  fun play(path: String, onComplete: () -> Unit, onError: () -> Unit) {
    stop()
    if (path.isBlank()) {
      Log.e(TAG, "Cannot play voice note: path is blank")
      Log.e("VoiceTest", "Cannot play voice note: path is blank")
      onError()
      return
    }
    val isUriPath = path.startsWith("content://") || path.startsWith("file://")
    val targetFile = if (!isUriPath) File(path) else null
    if (targetFile != null && (!targetFile.exists() || targetFile.length() <= 0L)) {
      Log.e(TAG, "Voice file missing or empty at ${targetFile.absolutePath} (exists=${targetFile.exists()}, size=${targetFile.length()})")
      Log.e("VoiceTest", "Voice file missing or empty at ${targetFile.absolutePath} (size=${targetFile.length()})")
      onError()
      return
    }
    var localMp: MediaPlayer? = null
    runCatching {
      // Ensure audio stays in MODE_NORMAL for media playback without holding communication mode
      runCatching {
        audioManager?.let { am ->
          if (am.mode != AudioManager.MODE_NORMAL) {
            am.mode = AudioManager.MODE_NORMAL
          }
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { am.clearCommunicationDevice() }
          } else {
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
          }
        }
      }

      val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

      val mp = MediaPlayer()
      localMp = mp
      synchronized(playerLock) {
        player = mp
      }
      mp.setAudioAttributes(attrs)
      if (isUriPath) {
        mp.setDataSource(context, Uri.parse(path))
      } else if (targetFile != null) {
        Log.d("VoiceTest", "Playing voice file: ${targetFile.absolutePath} (size=${targetFile.length()})")
        FileInputStream(targetFile).use { fis ->
          mp.setDataSource(fis.fd)
        }
      }
      mp.setVolume(1.0f, 1.0f)
      mp.setOnCompletionListener {
        Log.d(TAG, "Voice note playback completed: $path")
        stop()
        onComplete()
      }
      mp.setOnErrorListener { _, what, extra ->
        Log.e(TAG, "MediaPlayer error during playback (what=$what, extra=$extra) for $path")
        Log.e("VoiceTest", "MediaPlayer OnErrorListener (what=$what, extra=$extra) for $path")
        stop()
        onError()
        true
      }
      mp.prepare()
      requestPlaybackFocus()
      mp.start()
      Log.d(TAG, "MediaPlayer started playing $path")
    }.onFailure { err ->
      Log.e(TAG, "VoiceNotePlayer failed for $path: ${err.message}", err)
      Log.e("VoiceTest", "VoiceNotePlayer exception for $path: ${err.message}", err)
      runCatching { localMp?.release() }
      stop()
      onError()
    }
  }

  fun stop() {
    val current = synchronized(playerLock) {
      player.also { player = null }
    }
    runCatching { current?.stop() }
    runCatching { current?.release() }
    abandonPlaybackFocus()
  }

  fun release() {
    stop()
  }
}

object MediaDeviceEnumerator {
  fun enumerate(
    context: Context,
    selectedAudioInputId: String,
    selectedAudioOutputId: String,
    selectedVideoInputId: String,
  ): MediaDevicesState {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val inputs = runCatching {
      audioManager?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.map { dev ->
        MediaDeviceItem(
          id = dev.id.toString(),
          name = dev.productName?.toString()?.ifBlank { null } ?: deviceTypeArabic(dev.type, isInput = true),
          kindLabel = deviceTypeArabic(dev.type, isInput = true),
        )
      }.orEmpty()
    }.getOrDefault(emptyList()).ifEmpty {
      listOf(MediaDeviceItem("default_mic", "ميكروفون الجهاز الافتراضي", "مدمج"))
    }

    val outputs = runCatching {
      audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.map { dev ->
        MediaDeviceItem(
          id = dev.id.toString(),
          name = dev.productName?.toString()?.ifBlank { null } ?: deviceTypeArabic(dev.type, isInput = false),
          kindLabel = deviceTypeArabic(dev.type, isInput = false),
        )
      }.orEmpty()
    }.getOrDefault(emptyList()).ifEmpty {
      listOf(
        MediaDeviceItem("speaker", "مكبر الصوت الخارجي", "مكبر صوت"),
        MediaDeviceItem("earpiece", "سماعة الأذن", "سماعة"),
      )
    }

    val videos = runCatching {
      val enumerator = Camera2Enumerator(context)
      enumerator.deviceNames.map { devName ->
        val label = when {
          enumerator.isFrontFacing(devName) -> "الكاميرا الأمامية ($devName)"
          enumerator.isBackFacing(devName) -> "الكاميرا الخلفية ($devName)"
          else -> "كاميرا ($devName)"
        }
        MediaDeviceItem(id = devName, name = label, kindLabel = "فيديو")
      }
    }.getOrDefault(emptyList())

    return MediaDevicesState(
      audioInputs = inputs,
      audioOutputs = outputs,
      videoInputs = videos,
      selectedAudioInputId = selectedAudioInputId.ifBlank { inputs.firstOrNull()?.id.orEmpty() },
      selectedAudioOutputId = selectedAudioOutputId.ifBlank { outputs.firstOrNull()?.id.orEmpty() },
      selectedVideoInputId = selectedVideoInputId.ifBlank { videos.firstOrNull()?.id.orEmpty() },
    )
  }

  private fun deviceTypeArabic(type: Int, isInput: Boolean): String = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "ميكروفون الجهاز المدمج"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "مكبر الصوت"
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "سماعة المكالمات"
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "سماعة بلوتوث"
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "سماعة سلكية"
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "جهاز USB صوتي"
    else -> if (isInput) "مدخل صوت" else "مخرج صوت"
  }
}

object QrMatrixHelper {
  fun encodeMatrix(content: String, size: Int = 48): Array<BooleanArray>? {
    return runCatching {
      val hints = mapOf(EncodeHintType.MARGIN to 1)
      val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
      Array(bitMatrix.height) { y ->
        BooleanArray(bitMatrix.width) { x -> bitMatrix.get(x, y) }
      }
    }.getOrNull()
  }
}

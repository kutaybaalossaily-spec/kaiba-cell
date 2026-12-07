package com.example.notifications

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.example.model.AppLanguage
import com.example.service.KaibaCellEngine

/**
 * Displays a WhatsApp-style floating incoming call banner over the Home Screen and other apps
 * when the app is in background and SYSTEM_ALERT_WINDOW ("Display over other apps") is granted.
 */
object IncomingCallFloatingOverlay {
  private val mainHandler = Handler(Looper.getMainLooper())
  private var overlayView: View? = null

  fun show(
    context: Context,
    callerName: String,
    groupTitle: String,
    isVideoCall: Boolean,
    language: AppLanguage,
    fullScreenIntent: Intent,
    acceptIntent: Intent,
  ) {
    val appCtx = context.applicationContext
    if (!Settings.canDrawOverlays(appCtx)) return

    mainHandler.post {
      dismissInternal(appCtx)
      val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
      val isEn = language == AppLanguage.ENGLISH
      val density = appCtx.resources.displayMetrics.density
      fun dp(v: Int): Int = (v * density + 0.5f).toInt()

      val notoTypeface = runCatching {
        androidx.core.content.res.ResourcesCompat.getFont(appCtx, com.example.R.font.noto_sans_arabic)
      }.getOrNull() ?: Typeface.DEFAULT

      val rootWrapper = FrameLayout(appCtx).apply {
        layoutDirection = if (isEn) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
        setPadding(dp(12), dp(14), dp(12), dp(8))
      }

      val card = LinearLayout(appCtx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        elevation = dp(10).toFloat()
        background = GradientDrawable().apply {
          setColor(Color.parseColor("#151D29"))
          cornerRadius = dp(20).toFloat()
          setStroke(dp(1), Color.parseColor("#19B8FF"))
        }
        setOnClickListener {
          dismissInternal(appCtx)
          runCatching { appCtx.startActivity(fullScreenIntent) }
        }
      }

      val initial = callerName.trim().take(1).ifBlank { "K" }.uppercase()
      val avatar = TextView(appCtx).apply {
        text = initial
        setTextColor(Color.parseColor("#19B8FF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTypeface(notoTypeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
          shape = GradientDrawable.OVAL
          setColor(Color.parseColor("#0B1018"))
          setStroke(dp(2), Color.parseColor("#19B8FF"))
        }
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
          marginEnd = dp(12)
        }
      }
      card.addView(avatar)

      val textCol = LinearLayout(appCtx).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
          marginEnd = dp(8)
        }
      }

      val titleText = if (groupTitle.isNotBlank()) "$groupTitle • $callerName" else callerName
      val nameTv = TextView(appCtx).apply {
        text = titleText.ifBlank { if (isEn) "Incoming Call" else "مكالمة واردة" }
        setTextColor(Color.parseColor("#FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTypeface(notoTypeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }
      val subtitleTv = TextView(appCtx).apply {
        text = when {
          isVideoCall && isEn -> "Kaiba Cell • Incoming video call"
          !isVideoCall && isEn -> "Kaiba Cell • Incoming voice call"
          isVideoCall -> "Kaiba Cell • مكالمة فيديو واردة"
          else -> "Kaiba Cell • مكالمة صوتية واردة"
        }
        setTextColor(Color.parseColor("#AAB5C5"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = notoTypeface
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }
      textCol.addView(nameTv)
      textCol.addView(subtitleTv)
      card.addView(textCol)

      val declineBtn = TextView(appCtx).apply {
        text = if (isEn) "Decline" else "رفض"
        setTextColor(Color.parseColor("#FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTypeface(notoTypeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        minWidth = dp(58)
        minHeight = dp(40)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        background = GradientDrawable().apply {
          setColor(Color.parseColor("#F04452"))
          cornerRadius = dp(20).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
          LinearLayout.LayoutParams.WRAP_CONTENT,
          LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
          marginEnd = dp(8)
        }
        setOnClickListener {
          dismissInternal(appCtx)
          DeviceNotificationAdapter(appCtx).stopIncomingCallAlert()
          KaibaCellEngine.getInstance(appCtx).declineIncomingCall()
        }
      }
      card.addView(declineBtn)

      val acceptBtn = TextView(appCtx).apply {
        text = if (isEn) "Answer" else "قبول"
        setTextColor(Color.parseColor("#FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTypeface(notoTypeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        minWidth = dp(62)
        minHeight = dp(40)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GradientDrawable().apply {
          setColor(Color.parseColor("#20C997"))
          cornerRadius = dp(20).toFloat()
        }
        setOnClickListener {
          dismissInternal(appCtx)
          runCatching { appCtx.startActivity(acceptIntent) }
        }
      }
      card.addView(acceptBtn)

      rootWrapper.addView(
        card,
        FrameLayout.LayoutParams(
          FrameLayout.LayoutParams.MATCH_PARENT,
          FrameLayout.LayoutParams.WRAP_CONTENT,
        ),
      )

      val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
      } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
      }

      val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        layoutType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
          WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
      }

      runCatching {
        wm.addView(rootWrapper, params)
        overlayView = rootWrapper
      }
    }
  }

  fun dismiss(context: Context) {
    val appCtx = context.applicationContext
    mainHandler.removeCallbacksAndMessages(null)
    mainHandler.post { dismissInternal(appCtx) }
  }

  private fun dismissInternal(context: Context) {
    val current = overlayView ?: return
    overlayView = null
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
    runCatching { wm.removeViewImmediate(current) }
  }
}

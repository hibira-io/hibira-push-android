package io.hibira.push.engage

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL

/** How in-app messages look; every color is an ARGB int. */
class InAppStyle @JvmOverloads constructor(
  /** Primary button color. */
  val accentColor: Int = 0xFF2563EB.toInt(),
  /** Text color on the primary button. */
  val accentTextColor: Int = Color.WHITE,
  /** null follows the system's dark mode. */
  val dark: Boolean? = null,
)

/**
 * Renders one in-app message natively in a Dialog: modal (dimmed, centered),
 * full screen, or a banner at the top or bottom that leaves the app usable.
 * Text only; the image (https) loads off the main thread.
 */
internal class InAppView(
  private val activity: Activity,
  private val message: InAppMessage,
  private val style: InAppStyle,
  private val onButton: (InAppButton) -> Unit,
  private val onDismiss: () -> Unit,
) {
  private var dialog: Dialog? = null
  private var closedByButton = false

  private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics).toInt()

  private val dark: Boolean
    get() = style.dark ?: ((activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)

  fun show() {
    val layout = message.layout
    val fullscreen = layout == "fullscreen"
    val banner = layout == "banner_top" || layout == "banner_bottom"
    val bg = if (dark) 0xFF1F2329.toInt() else Color.WHITE
    val fg = if (dark) 0xFFE6EDF3.toInt() else 0xFF1F2328.toInt()
    val muted = if (dark) 0xFF9DA7B3.toInt() else 0xFF57606A.toInt()
    val line = if (dark) 0x24E6EDF3 else 0x1F1F2328

    val d = if (fullscreen) Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar) else Dialog(activity)
    d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)

    val card = LinearLayout(activity).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(20), dp(20), dp(20), dp(20))
      background = GradientDrawable().apply {
        setColor(bg)
        cornerRadius = if (fullscreen) 0f else dp(if (banner) 12 else 16).toFloat()
      }
      if (fullscreen) gravity = Gravity.CENTER
      if (Build.VERSION.SDK_INT >= 21) elevation = dp(8).toFloat()
    }

    if (message.imageUrl != null && !banner) {
      val img = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = View.GONE
      }
      card.addView(img, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (fullscreen) 260 else 160)).apply { bottomMargin = dp(12) })
      loadImage(message.imageUrl, img)
    }
    message.title?.let {
      card.addView(TextView(activity).apply {
        text = it
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (banner) 15f else 18f)
        setTypeface(typeface, Typeface.BOLD)
        if (fullscreen) gravity = Gravity.CENTER
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        setPadding(0, 0, dp(28), 0)
      })
    }
    message.body?.let {
      card.addView(TextView(activity).apply {
        text = it
        setTextColor(muted)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        if (fullscreen) gravity = Gravity.CENTER
        setPadding(0, dp(6), if (message.title == null) dp(28) else 0, 0)
      })
    }
    if (message.buttons.isNotEmpty()) {
      val row = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = if (fullscreen) Gravity.CENTER else Gravity.START
        setPadding(0, dp(14), 0, 0)
      }
      message.buttons.forEachIndexed { i, b ->
        val primary = i == 0
        row.addView(TextView(activity).apply {
          text = b.label
          gravity = Gravity.CENTER
          setTypeface(typeface, Typeface.BOLD)
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
          setTextColor(if (primary) style.accentTextColor else fg)
          minHeight = dp(44)
          setPadding(dp(16), dp(10), dp(16), dp(10))
          background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            if (primary) setColor(style.accentColor) else { setColor(Color.TRANSPARENT); setStroke(dp(1), line) }
          }
          isClickable = true
          isFocusable = true
          contentDescription = b.label
          setOnClickListener { closedByButton = true; dialog?.dismiss(); onButton(b) }
        }, LinearLayout.LayoutParams(if (banner) ViewGroup.LayoutParams.WRAP_CONTENT else 0, ViewGroup.LayoutParams.WRAP_CONTENT, if (banner) 0f else 1f).apply {
          if (i > 0) marginStart = dp(8)
        })
      }
      card.addView(row)
    }

    val closeLabel = closeLabel()
    val close = TextView(activity).apply {
      text = "✕"
      setTextColor(muted)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
      gravity = Gravity.CENTER
      contentDescription = closeLabel
      if (Build.VERSION.SDK_INT >= 26) tooltipText = closeLabel
      isClickable = true
      isFocusable = true
      setOnClickListener { dialog?.dismiss() }
    }
    val frame = FrameLayout(activity)
    frame.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (fullscreen) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT))
    frame.addView(close, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(4), 0) })

    d.setContentView(frame)
    d.setCancelable(true)
    d.setCanceledOnTouchOutside(layout == "modal")
    d.setOnDismissListener { if (!closedByButton) onDismiss() }
    d.window?.let { w ->
      w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
      val width = if (fullscreen) ViewGroup.LayoutParams.MATCH_PARENT else minOf(activity.resources.displayMetrics.widthPixels - dp(if (banner) 16 else 32), dp(if (banner) 640 else 420))
      w.setLayout(width, if (fullscreen) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT)
      if (banner) {
        w.setGravity(if (layout == "banner_top") Gravity.TOP else Gravity.BOTTOM)
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        w.attributes = w.attributes.apply { y = dp(8) }
      } else if (!fullscreen) {
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setDimAmount(0.45f)
      }
    }
    dialog = d
    d.show()
  }

  fun dismissSilently() {
    closedByButton = true
    dialog?.dismiss()
  }

  private fun closeLabel(): String {
    val tag = java.util.Locale.getDefault().toLanguageTag()
    return when {
      tag.startsWith("zh-TW") || tag.startsWith("zh-Hant") || tag.startsWith("zh-HK") -> "關閉"
      tag.startsWith("zh") -> "关闭"
      tag.startsWith("ja") -> "閉じる"
      tag.startsWith("ko") -> "닫기"
      tag.startsWith("th") -> "ปิด"
      tag.startsWith("vi") -> "Đóng"
      else -> "Close"
    }
  }

  private fun loadImage(url: String, into: ImageView) {
    Http.executor.execute {
      val bmp = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.inputStream.use { BitmapFactory.decodeStream(it) }.also { conn.disconnect() }
      } catch (_: Exception) {
        null
      }
      if (bmp != null) Handler(Looper.getMainLooper()).post {
        into.setImageBitmap(bmp)
        into.visibility = View.VISIBLE
      }
    }
  }
}

package com.example

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View

/**
 * Marker 1 (Target Sensor): A draggable red ring/crosshair with a completely
 * transparent center aperture so ImageReader always reads the underlying app's
 * true pixel color rather than the marker itself. Turns emerald-accented when
 * auto-locked onto the 12 o'clock green+yellow zone.
 */
class SensorMarkerView(context: Context) : View(context) {

  var isArmed: Boolean = false
    set(value) {
      if (field != value) {
        field = value
        invalidate()
      }
    }

  var isAutoLocked: Boolean = false
    set(value) {
      if (field != value) {
        field = value
        invalidate()
      }
    }

  private val dp = { value: Float ->
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)
  }

  private val outerHaloPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#660E1116")
      strokeWidth = dp(5f)
    }

  private val ringPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#FFFF4D4F")
      strokeWidth = dp(2.8f)
    }

  private val tickPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#FFFF4D4F")
      strokeWidth = dp(2.0f)
      strokeCap = Paint.Cap.ROUND
    }

  private val badgeFillPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#FFFF4D4F")
    }

  private val badgeTextPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      textSize = dp(9.5f)
      textAlign = Paint.Align.CENTER
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val size = dp(MARKER_SIZE_DP).toInt()
    setMeasuredDimension(size, size)
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val cx = width / 2f
    val cy = height / 2f
    val ringRadius = dp(16f)

    val primaryColor =
      if (isAutoLocked) Color.parseColor("#FF2ECC71") else Color.parseColor("#FFFF4D4F")

    val alphaInt = if (isArmed) 175 else 255
    ringPaint.color = primaryColor
    ringPaint.alpha = alphaInt
    tickPaint.color = primaryColor
    tickPaint.alpha = alphaInt
    badgeFillPaint.color = primaryColor
    badgeFillPaint.alpha = alphaInt
    outerHaloPaint.alpha = if (isArmed) 85 else 140

    // Outer dark halo for legibility on both light (white clock face) & dark screens
    canvas.drawCircle(cx, cy, ringRadius, outerHaloPaint)
    // Primary ring (inner radius stays 100% transparent for exact pixel sampling!)
    canvas.drawCircle(cx, cy, ringRadius, ringPaint)

    // Four cardinal crosshair ticks strictly OUTSIDE the inner sampling zone
    val tickInner = dp(11.5f)
    val tickOuter = dp(21.5f)
    canvas.drawLine(cx, cy - tickOuter, cx, cy - tickInner, tickPaint)
    canvas.drawLine(cx, cy + tickInner, cx, cy + tickOuter, tickPaint)
    canvas.drawLine(cx - tickOuter, cy, cx - tickInner, cy, tickPaint)
    canvas.drawLine(cx + tickInner, cy, cx + tickOuter, cy, tickPaint)

    // Badge "A" when auto-locked onto 12 zone, or "1" in manual mode
    val badgeRadius = dp(7.5f)
    val bx = cx + dp(16f)
    val by = cy - dp(16f)
    canvas.drawCircle(bx, by, badgeRadius, badgeFillPaint)
    val textY = by - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
    canvas.drawText(if (isAutoLocked) "A" else "1", bx, textY, badgeTextPaint)
  }

  companion object {
    const val MARKER_SIZE_DP = 56f
  }
}

/**
 * Marker 2 (Tap Point): A draggable blue circle/crosshair marking where
 * AutoClickAccessibilityService will dispatch its 20ms click. Flashes briefly
 * whenever a tap is triggered.
 */
class TapMarkerView(context: Context) : View(context) {

  var isArmed: Boolean = false
    set(value) {
      if (field != value) {
        field = value
        invalidate()
      }
    }

  private var pulseActive: Boolean = false

  private val dp = { value: Float ->
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)
  }

  private val fillPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#552F81F7")
    }

  private val strokePaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#FF2F81F7")
      strokeWidth = dp(2.8f)
    }

  private val outerHaloPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#660E1116")
      strokeWidth = dp(5f)
    }

  private val dotPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#FFFFFFFF")
    }

  private val pulsePaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#FF2ECC71")
      strokeWidth = dp(3.5f)
    }

  private val badgeFillPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#FF2F81F7")
    }

  private val badgeTextPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      textSize = dp(9.5f)
      textAlign = Paint.Align.CENTER
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

  private val clearPulseRunnable = Runnable {
    pulseActive = false
    invalidate()
  }

  fun triggerTapPulse() {
    pulseActive = true
    invalidate()
    removeCallbacks(clearPulseRunnable)
    postDelayed(clearPulseRunnable, 140L)
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val size = dp(MARKER_SIZE_DP).toInt()
    setMeasuredDimension(size, size)
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val cx = width / 2f
    val cy = height / 2f
    val radius = dp(18f)

    val alphaFactor = if (isArmed && !pulseActive) 0.58f else 1f
    fillPaint.alpha = (88 * alphaFactor).toInt()
    strokePaint.alpha = (255 * alphaFactor).toInt()
    badgeFillPaint.alpha = (255 * alphaFactor).toInt()
    dotPaint.alpha = (255 * alphaFactor).toInt()
    outerHaloPaint.alpha = (130 * alphaFactor).toInt()

    if (pulseActive) {
      canvas.drawCircle(cx, cy, radius + dp(5f), pulsePaint)
    }

    canvas.drawCircle(cx, cy, radius, outerHaloPaint)
    canvas.drawCircle(cx, cy, radius, fillPaint)
    canvas.drawCircle(cx, cy, radius, strokePaint)
    canvas.drawCircle(cx, cy, dp(3.5f), dotPaint)

    // Number badge "2"
    val badgeRadius = dp(7.5f)
    val bx = cx + dp(16f)
    val by = cy - dp(16f)
    canvas.drawCircle(bx, by, badgeRadius, badgeFillPaint)
    val textY = by - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
    canvas.drawText("2", bx, textY, badgeTextPaint)
  }

  companion object {
    const val MARKER_SIZE_DP = 56f
  }
}

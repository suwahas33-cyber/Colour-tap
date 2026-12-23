package com.example

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Interactive transparent floating circular reticle for high-precision rotating
 * clock hand detection.
 *
 * Features:
 * - Single-finger drag to center over the game's clock face.
 * - Two-finger pinch-to-zoom (ScaleGestureDetector) to match exact clock diameter.
 * - Crisp semi-transparent vertical centerline connecting 12 o'clock (0°) to 6 o'clock (180°)
 *   passing directly through the center (low alpha so it stays invisible to >=52 contrast scanning).
 * - Bright highlighted 0° target zone (-3° to +3°) on the perimeter.
 * - Subtle 60%–75% sampling band ring preview while positioning (hidden when armed).
 * - Live tracking dot & signed angle pill (-180°..+180°) drawn strictly outside the ring.
 */
class ResizableClockOverlayView(context: Context) : View(context) {

  private val dp = { value: Float ->
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)
  }

  private val extraPaddingPx: Float = dp(34f)
  private val arcBounds = RectF()
  private val bandBounds = RectF()

  var circleRadiusPx: Float = 181f
    private set

  var isArmed: Boolean = false
    set(value) {
      field = value
      invalidate()
    }

  private var handSignedAngleDeg: Float? = null
  private var direction: RotationDirection = RotationDirection.UNKNOWN
  private var pulseActive: Boolean = false

  private val clearPulseRunnable = Runnable {
    pulseActive = false
    invalidate()
  }

  var onCircleChanged: ((radiusPx: Float, dragDeltaX: Float, dragDeltaY: Float, finished: Boolean) -> Unit)? = null

  private val perimeterPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#B82ECC71")
      strokeWidth = dp(2.0f)
    }

  private val scanBandPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#3D2F81F7")
      strokeWidth = dp(1.2f)
      pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(5f)), 0f)
    }

  // Semi-transparent centerline: sharp visually while luminance delta stays < 35 over white or black faces.
  private val centerlinePaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#542ECC71")
      strokeWidth = dp(1.25f)
    }

  private val centerPinPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#70FFFFFF")
      strokeWidth = dp(1.3f)
    }

  private val targetGlowPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#662ECC71")
      strokeWidth = dp(11.0f)
      strokeCap = Paint.Cap.ROUND
    }

  private val targetArcPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#FF2ECC71")
      strokeWidth = dp(4.0f)
      strokeCap = Paint.Cap.ROUND
    }

  private val targetTickPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.parseColor("#FF2ECC71")
      strokeWidth = dp(2.4f)
      strokeCap = Paint.Cap.ROUND
    }

  private val zeroLabelPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#FF2ECC71")
      textSize = dp(10.5f)
      textAlign = Paint.Align.CENTER
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

  private val handDotFillPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#FF2F81F7")
    }

  private val handDotStrokePaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      color = Color.WHITE
      strokeWidth = dp(1.5f)
    }

  private val pillBgPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#CC0E1116")
    }

  private val pillTextPaint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.parseColor("#FFF0F4F8")
      textSize = dp(10.0f)
      textAlign = Paint.Align.CENTER
      typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }

  private var isScaling = false
  private var lastTouchRawX = 0f
  private var lastTouchRawY = 0f

  private val scaleDetector =
    ScaleGestureDetector(
      context,
      object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
          isScaling = true
          return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
          if (isArmed) return false
          val newRadius =
            (circleRadiusPx * detector.scaleFactor).coerceIn(
              ClickEngineState.MIN_CIRCLE_RADIUS_PX,
              ClickEngineState.MAX_CIRCLE_RADIUS_PX,
            )
          if (abs(newRadius - circleRadiusPx) >= 0.5f) {
            circleRadiusPx = newRadius
            onCircleChanged?.invoke(circleRadiusPx, 0f, 0f, false)
            requestLayout()
            invalidate()
          }
          return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
          isScaling = false
          onCircleChanged?.invoke(circleRadiusPx, 0f, 0f, true)
        }
      },
    )

  fun setRadiusPx(radiusPx: Float) {
    val clamped =
      radiusPx.coerceIn(
        ClickEngineState.MIN_CIRCLE_RADIUS_PX,
        ClickEngineState.MAX_CIRCLE_RADIUS_PX,
      )
    circleRadiusPx = clamped
    requestLayout()
    invalidate()
  }

  fun requiredWindowSizePx(): Int = ((circleRadiusPx + extraPaddingPx) * 2f).roundToInt()

  fun updateHandTelemetry(signedAngleDeg: Float?, dir: RotationDirection) {
    handSignedAngleDeg = signedAngleDeg
    direction = dir
    invalidate()
  }

  fun triggerHitPulse() {
    pulseActive = true
    invalidate()
    removeCallbacks(clearPulseRunnable)
    postDelayed(clearPulseRunnable, 180L)
  }

  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    val size = requiredWindowSizePx()
    setMeasuredDimension(size, size)
  }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (isArmed) return false
    scaleDetector.onTouchEvent(event)

    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        lastTouchRawX = event.rawX
        lastTouchRawY = event.rawY
        return true
      }
      MotionEvent.ACTION_MOVE -> {
        if (!isScaling && event.pointerCount == 1) {
          val dx = event.rawX - lastTouchRawX
          val dy = event.rawY - lastTouchRawY
          lastTouchRawX = event.rawX
          lastTouchRawY = event.rawY
          if (abs(dx) > 0.25f || abs(dy) > 0.25f) {
            onCircleChanged?.invoke(circleRadiusPx, dx, dy, false)
          }
        }
        return true
      }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
        if (!isScaling) {
          onCircleChanged?.invoke(circleRadiusPx, 0f, 0f, true)
        }
        isScaling = false
        return true
      }
    }
    return true
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    val cx = width / 2f
    val cy = height / 2f
    val r = circleRadiusPx

    // Outer perimeter circle
    perimeterPaint.color =
      when {
        pulseActive -> Color.parseColor("#FFFF4D4F")
        isArmed -> Color.parseColor("#D82ECC71")
        else -> Color.parseColor("#A82ECC71")
      }
    perimeterPaint.strokeWidth = dp(if (pulseActive) 3.2f else 2.0f)
    canvas.drawCircle(cx, cy, r, perimeterPaint)

    // Subtle 60%–75% sampling band guide (shown while dragging/resizing, hidden during armed capture).
    if (!isArmed) {
      val innerR = r * 0.60f
      val outerR = r * 0.75f
      canvas.drawCircle(cx, cy, innerR, scanBandPaint)
      canvas.drawCircle(cx, cy, outerR, scanBandPaint)
    }

    // Crisp vertical centerline connecting 12 o'clock (0°) to 6 o'clock (180°) through (cx, cy).
    canvas.drawLine(cx, cy - r, cx, cy + r, centerlinePaint)

    // Subtle center crosshair pin marker
    val pinHalf = dp(6f)
    canvas.drawLine(cx - pinHalf, cy, cx + pinHalf, cy, centerPinPaint)
    canvas.drawLine(cx, cy - pinHalf, cx, cy + pinHalf, centerPinPaint)

    // Bright highlighted top 0° target zone (-3° to +3°) on the perimeter.
    arcBounds.set(cx - r, cy - r, cx + r, cy + r)
    targetGlowPaint.color =
      if (pulseActive) Color.parseColor("#AAFF4D4F") else Color.parseColor("#662ECC71")
    targetArcPaint.color =
      if (pulseActive) Color.parseColor("#FFFF4D4F") else Color.parseColor("#FF2ECC71")
    canvas.drawArc(arcBounds, -93f, 6f, false, targetGlowPaint)
    canvas.drawArc(arcBounds, -93f, 6f, false, targetArcPaint)

    // Crisp -3°, 0°, and +3° ticks
    for (deg in listOf(-3.0, 0.0, 3.0)) {
      val rad = Math.toRadians(deg)
      val sinA = sin(rad).toFloat()
      val cosA = cos(rad).toFloat()
      val tInner = if (deg == 0.0) r - dp(5f) else r - dp(2f)
      val tOuter = if (deg == 0.0) r + dp(8f) else r + dp(5f)
      canvas.drawLine(cx + sinA * tInner, cy - cosA * tInner, cx + sinA * tOuter, cy - cosA * tOuter, targetTickPaint)
    }

    // "0°" label above the top notch
    canvas.drawText("0°", cx, cy - r - dp(12f), zeroLabelPaint)

    // Live hand tracking dot outside the perimeter ring so sampling stays 100% pure.
    val angle = handSignedAngleDeg
    if (angle != null) {
      val rad = Math.toRadians(angle.toDouble())
      val dotR = r + dp(9f)
      val hx = cx + (sin(rad) * dotR).toFloat()
      val hy = cy - (cos(rad) * dotR).toFloat()
      handDotFillPaint.color =
        if (abs(angle) <= 3.0f) Color.parseColor("#FF2ECC71") else Color.parseColor("#FF2F81F7")
      canvas.drawCircle(hx, hy, dp(5.5f), handDotFillPaint)
      canvas.drawCircle(hx, hy, dp(5.5f), handDotStrokePaint)
    }

    // Bottom readout pill strictly outside the circle
    val pillText =
      if (isArmed && angle != null) {
        val dirStr =
          when (direction) {
            RotationDirection.CLOCKWISE -> "CW ↻"
            RotationDirection.COUNTER_CLOCKWISE -> "CCW ↺"
            RotationDirection.UNKNOWN -> "TRACK"
          }
        val sign = if (angle > 0.05f) "+" else ""
        "$dirStr · $sign${"%.1f".format(angle)}°"
      } else {
        "Ø ${(r * 2f).roundToInt()} px · pinch"
      }

    val pillY = cy + r + dp(18f)
    val textW = pillTextPaint.measureText(pillText)
    val padX = dp(8f)
    val halfH = dp(10f)
    bandBounds.set(cx - textW / 2f - padX, pillY - halfH, cx + textW / 2f + padX, pillY + halfH)
    canvas.drawRoundRect(bandBounds, dp(10f), dp(10f), pillBgPaint)
    val textBaseY = pillY - (pillTextPaint.descent() + pillTextPaint.ascent()) / 2f
    pillTextPaint.color =
      if (isArmed && angle != null && abs(angle) <= 3.0f) Color.parseColor("#FF2ECC71")
      else Color.parseColor("#FFF0F4F8")
    canvas.drawText(pillText, cx, textBaseY, pillTextPaint)
  }
}

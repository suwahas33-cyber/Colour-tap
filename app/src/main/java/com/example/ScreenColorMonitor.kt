package com.example

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager

/**
 * Manages a real-time MediaProjection + VirtualDisplay + ImageReader pipeline
 * supporting two modes:
 * 1) AUTO_CLOCK_ZONE: Auto-detects the green+yellow 12 o'clock target zone,
 *    tracks the rotating black hand's angle & velocity, and predicts tap timing
 *    with lead-time latency compensation so the hand stops dead-center.
 * 2) MANUAL_PIXEL: Watches exact RGB values under draggable Marker 1.
 */
class ScreenColorMonitor(
  private val context: Context,
  private val onColorSampled: (r: Int, g: Int, b: Int, isDark: Boolean) -> Unit,
  private val onClockZoneLocked: (geometry: ClockGeometry?) -> Unit,
  private val onHandTelemetry: (angleDeg: Float?, speedDegPerSec: Float, direction: RotationDirection) -> Unit,
  private val onTriggerTap: (timestampMs: Long) -> Unit,
  private val onProjectionStopped: () -> Unit,
) {
  private var mediaProjection: MediaProjection? = null
  private var virtualDisplay: VirtualDisplay? = null
  private var imageReader: ImageReader? = null
  private var handlerThread: HandlerThread? = null
  private var backgroundHandler: Handler? = null

  @Volatile private var isSampling: Boolean = false
  @Volatile private var detectionMode: DetectionMode = DetectionMode.AUTO_CLOCK_ZONE
  @Volatile private var handMode: HandMode = HandMode.DARK_HAND
  @Volatile private var targetProfile: TargetZoneProfile? = null
  @Volatile private var targetX: Int = 0
  @Volatile private var targetY: Int = 0
  @Volatile private var circleCenterX: Int = 540
  @Volatile private var circleCenterY: Int = 1147
  @Volatile private var circleRadiusPx: Float = 181f
  @Volatile private var angleOffsetDeg: Float = 0f
  @Volatile private var darkThreshold: Int = ClickEngineState.DEFAULT_DARK_THRESHOLD
  @Volatile private var cooldownMs: Long = ClickEngineState.DEFAULT_COOLDOWN_MS
  @Volatile private var leadTimeMs: Long = ClickEngineState.DEFAULT_LEAD_TIME_MS

  private var lockedGeometry: ClockGeometry? = null
  private val velocityTracker = AngularVelocityTracker()
  private var lastZoneScanMs: Long = 0L
  private var consecutiveMissedHandFrames: Int = 0

  private var lastTapTimestampMs: Long = 0L
  private var wasDarkPreviousFrame: Boolean = false
  private var hasSeenTargetBaseline: Boolean = false
  private var lastUiUpdateMs: Long = 0L
  private var screenWidth: Int = 1080
  private var screenHeight: Int = 2400
  private var screenDensityDpi: Int = DisplayMetrics.DENSITY_DEFAULT

  private val projectionCallback =
    object : MediaProjection.Callback() {
      override fun onStop() {
        Log.i(TAG, "MediaProjection session stopped by system or user")
        release()
        onProjectionStopped()
      }
    }

  val isSessionActive: Boolean
    get() = mediaProjection != null && virtualDisplay != null

  /**
   * Ensures the MediaProjection session, VirtualDisplay, and ImageReader are ready.
   * Must be called AFTER the host service has called startForeground() with
   * ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION on Android 10+/14+.
   */
  fun startSession(resultCode: Int, resultData: Intent): Boolean {
    if (isSessionActive) return true

    refreshDisplayMetrics()

    return try {
      val manager =
        context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
      val projection = manager.getMediaProjection(resultCode, Intent(resultData)) ?: return false
      mediaProjection = projection

      val thread = HandlerThread("ColorMonitorThread").apply { start() }
      handlerThread = thread
      val handler = Handler(thread.looper)
      backgroundHandler = handler

      // Android 14+ requires registering a MediaProjection.Callback BEFORE createVirtualDisplay().
      projection.registerCallback(projectionCallback, handler)

      val reader =
        ImageReader.newInstance(
          screenWidth,
          screenHeight,
          PixelFormat.RGBA_8888,
          3,
        )
      imageReader = reader

      reader.setOnImageAvailableListener(
        { activeReader -> processLatestFrame(activeReader) },
        handler,
      )

      virtualDisplay =
        projection.createVirtualDisplay(
          "ColorTapCapture",
          screenWidth,
          screenHeight,
          screenDensityDpi,
          DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
          reader.surface,
          null,
          handler,
        )

      Log.i(TAG, "ScreenColorMonitor started (${screenWidth}x${screenHeight} @ ${screenDensityDpi}dpi)")
      true
    } catch (e: SecurityException) {
      Log.e(TAG, "SecurityException starting MediaProjection", e)
      release()
      false
    } catch (e: IllegalStateException) {
      Log.e(TAG, "IllegalStateException starting MediaProjection", e)
      release()
      false
    }
  }

  fun updateParameters(
    mode: DetectionMode,
    handMode: HandMode,
    targetProfile: TargetZoneProfile?,
    x: Int,
    y: Int,
    circleCx: Int,
    circleCy: Int,
    circleRadius: Float,
    angleOffsetDeg: Float,
    threshold: Int,
    cooldownMs: Long,
    leadTimeMs: Long,
  ) {
    if (detectionMode != mode || this.handMode != handMode || this.targetProfile != targetProfile) {
      detectionMode = mode
      this.handMode = handMode
      this.targetProfile = targetProfile
      lockedGeometry = null
      velocityTracker.reset()
      consecutiveMissedHandFrames = 0
      lastZoneScanMs = 0L
      wasDarkPreviousFrame = false
      hasSeenTargetBaseline = false
    }
    targetX = x
    targetY = y
    circleCenterX = circleCx
    circleCenterY = circleCy
    circleRadiusPx = circleRadius.coerceIn(ClickEngineState.MIN_CIRCLE_RADIUS_PX, ClickEngineState.MAX_CIRCLE_RADIUS_PX)
    this.angleOffsetDeg = angleOffsetDeg.coerceIn(-5f, 5f)
    darkThreshold = threshold.coerceIn(15, 240)
    this.cooldownMs = cooldownMs.coerceIn(100L, 2500L)
    this.leadTimeMs = leadTimeMs.coerceIn(0L, 150L)
  }

  fun requestZoneRescan() {
    lockedGeometry = null
    velocityTracker.reset()
    lastZoneScanMs = 0L
    consecutiveMissedHandFrames = 0
    wasDarkPreviousFrame = false
    hasSeenTargetBaseline = false
  }

  fun setSampling(enabled: Boolean) {
    isSampling = enabled
    if (enabled) {
      wasDarkPreviousFrame = false
      hasSeenTargetBaseline = false
      lockedGeometry = null
      velocityTracker.reset()
      lastZoneScanMs = 0L
      consecutiveMissedHandFrames = 0
    }
  }

  private fun processLatestFrame(reader: ImageReader) {
    val image =
      try {
        reader.acquireLatestImage()
      } catch (e: IllegalStateException) {
        return
      } ?: return

    try {
      if (!isSampling) return

      val plane = image.planes.firstOrNull() ?: return
      val buffer = plane.buffer
      val pixelStride = plane.pixelStride
      val rowStride = plane.rowStride
      val now = SystemClock.elapsedRealtime()

      if (detectionMode == DetectionMode.AUTO_CLOCK_ZONE) {
        processAutoClockFrame(
          buffer = buffer,
          width = image.width,
          height = image.height,
          pixelStride = pixelStride,
          rowStride = rowStride,
          now = now,
        )
      } else {
        processManualPixelFrame(
          buffer = buffer,
          width = image.width,
          height = image.height,
          pixelStride = pixelStride,
          rowStride = rowStride,
          now = now,
        )
      }
    } finally {
      image.close()
    }
  }

  private fun processAutoClockFrame(
    buffer: java.nio.ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
    now: Long,
  ) {
    val cx = circleCenterX.coerceIn(0, width - 1)
    val cy = circleCenterY.coerceIn(0, height - 1)
    val radius = circleRadiusPx.coerceIn(ClickEngineState.MIN_CIRCLE_RADIUS_PX, ClickEngineState.MAX_CIRCLE_RADIUS_PX)

    // HIGH-PRECISION 60fps+ ANGLE SCAN: 60%–75% concentric ring inside user circle (cx, cy, R).
    val signedAngle =
      ClockTargetDetector.detectHandSignedAngleDeg(
        buffer = buffer,
        width = width,
        height = height,
        pixelStride = pixelStride,
        rowStride = rowStride,
        cx = cx,
        cy = cy,
        radiusPx = radius,
      )

    if (signedAngle == null) {
      consecutiveMissedHandFrames++
      if (now - lastUiUpdateMs >= UI_THROTTLE_MS) {
        lastUiUpdateMs = now
        onHandTelemetry(null, velocityTracker.currentVelocityDegPerSec, velocityTracker.currentDirection)
      }
      return
    }

    consecutiveMissedHandFrames = 0
    val normalizedAngle = ClockTargetDetector.normalizeAngleDeg(signedAngle)
    velocityTracker.updateAndShouldTrigger(
      timestampMs = now,
      currentAngleDeg = normalizedAngle,
      targetAngleDeg = 0f,
      leadTimeMs = 0L,
    )

    // ULTRA-FAST TRIGGER: Fire tap immediately on capture thread when -2.5° <= adjustedAngle <= +2.5°!
    val inTriggerZone =
      ClockTargetDetector.shouldTriggerAtSignedAngle(
        signedAngleDeg = signedAngle,
        direction = velocityTracker.currentDirection,
        angleOffsetDeg = angleOffsetDeg,
        toleranceDeg = ClickEngineState.TRIGGER_TOLERANCE_DEG,
      )

    val triggered = inTriggerZone && (now - lastTapTimestampMs >= cooldownMs)
    if (triggered) {
      lastTapTimestampMs = now
      onTriggerTap(now)
    }

    // Throttled live color swatch & signed angle telemetry (never blocks the trigger path).
    if (now - lastUiUpdateMs >= UI_THROTTLE_MS || triggered) {
      lastUiUpdateMs = now
      val topY = (cy - radius).toInt().coerceIn(0, height - 1)
      val sampleOffset = topY * rowStride + cx * pixelStride
      if (sampleOffset >= 0 && sampleOffset + 2 < buffer.limit()) {
        val r = buffer.get(sampleOffset).toInt() and 0xFF
        val g = buffer.get(sampleOffset + 1).toInt() and 0xFF
        val b = buffer.get(sampleOffset + 2).toInt() and 0xFF
        onColorSampled(r, g, b, inTriggerZone)
      }
      onHandTelemetry(signedAngle, velocityTracker.currentVelocityDegPerSec, velocityTracker.currentDirection)
    }
  }

  private fun processManualPixelFrame(
    buffer: java.nio.ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
    now: Long,
  ) {
    val clampedX = targetX.coerceIn(0, width - 1)
    val clampedY = targetY.coerceIn(0, height - 1)
    val offset = clampedY * rowStride + clampedX * pixelStride

    if (offset < 0 || offset + 2 >= buffer.limit()) return

    val red = buffer.get(offset).toInt() and 0xFF
    val green = buffer.get(offset + 1).toInt() and 0xFF
    val blue = buffer.get(offset + 2).toInt() and 0xFF

    val isTriggered = ClickEngineState.matchesHandColor(red, green, blue, darkThreshold, handMode)

    if (now - lastUiUpdateMs >= UI_THROTTLE_MS || (isTriggered && !wasDarkPreviousFrame)) {
      lastUiUpdateMs = now
      onColorSampled(red, green, blue, isTriggered)
    }

    if (isTriggered && !wasDarkPreviousFrame && (now - lastTapTimestampMs >= cooldownMs)) {
      lastTapTimestampMs = now
      onTriggerTap(now)
    }

    wasDarkPreviousFrame = isTriggered
  }

  fun release() {
    isSampling = false
    wasDarkPreviousFrame = false
    hasSeenTargetBaseline = false
    lockedGeometry = null
    velocityTracker.reset()

    val display = virtualDisplay
    virtualDisplay = null
    try {
      display?.release()
    } catch (_: Exception) {}

    val reader = imageReader
    imageReader = null
    try {
      reader?.setOnImageAvailableListener(null, null)
      reader?.close()
    } catch (_: Exception) {}

    val projection = mediaProjection
    mediaProjection = null
    try {
      projection?.unregisterCallback(projectionCallback)
      projection?.stop()
    } catch (_: Exception) {}

    val thread = handlerThread
    handlerThread = null
    backgroundHandler = null
    try {
      thread?.quitSafely()
    } catch (_: Exception) {}
  }

  private fun refreshDisplayMetrics() {
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val bounds = wm.maximumWindowMetrics.bounds
      screenWidth = bounds.width().coerceAtLeast(1)
      screenHeight = bounds.height().coerceAtLeast(1)
      screenDensityDpi = context.resources.configuration.densityDpi
    } else {
      val metrics = DisplayMetrics()
      @Suppress("DEPRECATION")
      wm.defaultDisplay.getRealMetrics(metrics)
      screenWidth = metrics.widthPixels.coerceAtLeast(1)
      screenHeight = metrics.heightPixels.coerceAtLeast(1)
      screenDensityDpi = metrics.densityDpi
    }
  }

  companion object {
    private const val TAG = "ScreenColorMonitor"
    private const val UI_THROTTLE_MS = 66L
    private const val ZONE_RESCAN_INTERVAL_MS = 900L
  }
}

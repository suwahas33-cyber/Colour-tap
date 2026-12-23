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
 * on a dedicated HandlerThread to inspect exact RGB pixel values under Marker 1.
 */
class ScreenColorMonitor(
  private val context: Context,
  private val onColorSampled: (r: Int, g: Int, b: Int, isDark: Boolean) -> Unit,
  private val onDarkTriggered: (timestampMs: Long) -> Unit,
  private val onProjectionStopped: () -> Unit,
) {
  private var mediaProjection: MediaProjection? = null
  private var virtualDisplay: VirtualDisplay? = null
  private var imageReader: ImageReader? = null
  private var handlerThread: HandlerThread? = null
  private var backgroundHandler: Handler? = null

  @Volatile private var isSampling: Boolean = false
  @Volatile private var targetX: Int = 0
  @Volatile private var targetY: Int = 0
  @Volatile private var darkThreshold: Int = ClickEngineState.DEFAULT_DARK_THRESHOLD
  @Volatile private var cooldownMs: Long = ClickEngineState.DEFAULT_COOLDOWN_MS

  private var lastTapTimestampMs: Long = 0L
  private var wasDarkPreviousFrame: Boolean = false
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
          2,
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

  fun updateParameters(x: Int, y: Int, threshold: Int, cooldownMs: Long) {
    targetX = x
    targetY = y
    darkThreshold = threshold.coerceIn(15, 150)
    this.cooldownMs = cooldownMs.coerceIn(100L, 2000L)
  }

  fun setSampling(enabled: Boolean) {
    isSampling = enabled
    if (enabled) {
      wasDarkPreviousFrame = false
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

      val clampedX = targetX.coerceIn(0, image.width - 1)
      val clampedY = targetY.coerceIn(0, image.height - 1)
      val offset = clampedY * rowStride + clampedX * pixelStride

      if (offset < 0 || offset + 2 >= buffer.limit()) return

      val red = buffer.get(offset).toInt() and 0xFF
      val green = buffer.get(offset + 1).toInt() and 0xFF
      val blue = buffer.get(offset + 2).toInt() and 0xFF

      val threshold = darkThreshold
      val isDark = red < threshold && green < threshold && blue < threshold
      val now = SystemClock.elapsedRealtime()

      // Throttle UI telemetry callbacks to ~15 fps to avoid main-thread churn
      if (now - lastUiUpdateMs >= UI_THROTTLE_MS || (isDark && !wasDarkPreviousFrame)) {
        lastUiUpdateMs = now
        onColorSampled(red, green, blue, isDark)
      }

      // Edge-trigger when entering dark + enforce cooldown to prevent double-taps
      if (isDark && !wasDarkPreviousFrame && (now - lastTapTimestampMs >= cooldownMs)) {
        lastTapTimestampMs = now
        onDarkTriggered(now)
      }

      wasDarkPreviousFrame = isDark
    } finally {
      image.close()
    }
  }

  fun release() {
    isSampling = false
    wasDarkPreviousFrame = false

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
  }
}

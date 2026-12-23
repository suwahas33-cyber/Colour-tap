package com.example

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Immutable snapshot of the color-detection auto-clicker runtime state.
 */
data class ClickEngineState(
  val hasOverlayPermission: Boolean = false,
  val hasAccessibilityPermission: Boolean = false,
  val hasProjectionPermission: Boolean = false,
  val isOverlayActive: Boolean = false,
  val isMonitoring: Boolean = false,
  val marker1X: Int = 540,
  val marker1Y: Int = 880,
  val marker2X: Int = 540,
  val marker2Y: Int = 2050,
  val darkThreshold: Int = DEFAULT_DARK_THRESHOLD,
  val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
  val tapDurationMs: Long = DEFAULT_TAP_DURATION_MS,
  val lastRed: Int? = null,
  val lastGreen: Int? = null,
  val lastBlue: Int? = null,
  val tapCount: Int = 0,
  val lastTriggerTimestampMs: Long = 0L,
  val statusMessage: String? = null,
) {
  val allPermissionsGranted: Boolean
    get() = hasOverlayPermission && hasAccessibilityPermission && hasProjectionPermission

  val hasSampledColor: Boolean
    get() = lastRed != null && lastGreen != null && lastBlue != null

  val isSampleDark: Boolean
    get() {
      val r = lastRed ?: return false
      val g = lastGreen ?: return false
      val b = lastBlue ?: return false
      return r < darkThreshold && g < darkThreshold && b < darkThreshold
    }

  companion object {
    const val DEFAULT_DARK_THRESHOLD = 60
    const val DEFAULT_COOLDOWN_MS = 500L
    const val DEFAULT_TAP_DURATION_MS = 20L
  }
}

/**
 * In-memory shared state bridge between MainActivity, FloatingWidgetService,
 * and AutoClickAccessibilityService. MediaProjection consent tokens are kept
 * strictly in memory and never persisted to disk.
 */
object AutoClickState {
  private const val PREFS_NAME = "colortap_prefs"
  private const val KEY_MARKER_1_X = "marker_1_x"
  private const val KEY_MARKER_1_Y = "marker_1_y"
  private const val KEY_MARKER_2_X = "marker_2_x"
  private const val KEY_MARKER_2_Y = "marker_2_y"
  private const val KEY_THRESHOLD = "dark_threshold"
  private const val KEY_COOLDOWN = "cooldown_ms"
  private const val KEY_TAP_DURATION = "tap_duration_ms"

  private val _state = MutableStateFlow(ClickEngineState())
  val state: StateFlow<ClickEngineState> = _state.asStateFlow()

  @Volatile var projectionResultCode: Int? = null
    private set

  @Volatile var projectionResultData: Intent? = null
    private set

  private var initializedPrefs = false

  fun loadPreferences(context: Context, screenWidth: Int, screenHeight: Int) {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val defaultM1X = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    // Placed near the 12 o'clock zone of the centered analog clock layout
    val defaultM1Y = (screenHeight * 0.42f).toInt().coerceAtLeast(200)
    val defaultM2X = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    // Placed near the bottom Start/Stop pill button
    val defaultM2Y = (screenHeight * 0.84f).toInt().coerceAtLeast(400)

    if (!initializedPrefs) {
      initializedPrefs = true
      _state.update { current ->
        current.copy(
          marker1X = prefs.getInt(KEY_MARKER_1_X, defaultM1X),
          marker1Y = prefs.getInt(KEY_MARKER_1_Y, defaultM1Y),
          marker2X = prefs.getInt(KEY_MARKER_2_X, defaultM2X),
          marker2Y = prefs.getInt(KEY_MARKER_2_Y, defaultM2Y),
          darkThreshold =
            prefs
              .getInt(KEY_THRESHOLD, ClickEngineState.DEFAULT_DARK_THRESHOLD)
              .coerceIn(15, 150),
          cooldownMs =
            prefs
              .getLong(KEY_COOLDOWN, ClickEngineState.DEFAULT_COOLDOWN_MS)
              .coerceIn(100L, 2000L),
          tapDurationMs =
            prefs
              .getLong(KEY_TAP_DURATION, ClickEngineState.DEFAULT_TAP_DURATION_MS)
              .coerceIn(10L, 120L),
        )
      }
    }
  }

  fun setProjectionToken(resultCode: Int, data: Intent) {
    projectionResultCode = resultCode
    projectionResultData = Intent(data)
    _state.update { it.copy(hasProjectionPermission = true, statusMessage = null) }
  }

  fun clearProjectionToken(message: String? = null) {
    projectionResultCode = null
    projectionResultData = null
    _state.update {
      it.copy(
        hasProjectionPermission = false,
        isMonitoring = false,
        statusMessage = message,
      )
    }
  }

  fun updatePermissions(overlayGranted: Boolean, accessibilityGranted: Boolean) {
    _state.update {
      it.copy(
        hasOverlayPermission = overlayGranted,
        hasAccessibilityPermission = accessibilityGranted,
      )
    }
  }

  fun setOverlayActive(active: Boolean) {
    _state.update {
      it.copy(
        isOverlayActive = active,
        isMonitoring = if (!active) false else it.isMonitoring,
        lastRed = if (!active) null else it.lastRed,
        lastGreen = if (!active) null else it.lastGreen,
        lastBlue = if (!active) null else it.lastBlue,
      )
    }
  }

  fun setMonitoring(monitoring: Boolean) {
    _state.update {
      it.copy(
        isMonitoring = monitoring,
        statusMessage = if (monitoring) null else it.statusMessage,
      )
    }
  }

  fun updateMarker1(context: Context, x: Int, y: Int, persist: Boolean = true) {
    _state.update { it.copy(marker1X = x, marker1Y = y) }
    if (persist) {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putInt(KEY_MARKER_1_X, x)
        .putInt(KEY_MARKER_1_Y, y)
        .apply()
    }
  }

  fun updateMarker2(context: Context, x: Int, y: Int, persist: Boolean = true) {
    _state.update { it.copy(marker2X = x, marker2Y = y) }
    if (persist) {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putInt(KEY_MARKER_2_X, x)
        .putInt(KEY_MARKER_2_Y, y)
        .apply()
    }
  }

  fun resetMarkers(context: Context, screenWidth: Int, screenHeight: Int) {
    val m1x = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    val m1y = (screenHeight * 0.42f).toInt().coerceAtLeast(200)
    val m2x = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    val m2y = (screenHeight * 0.84f).toInt().coerceAtLeast(400)
    updateMarker1(context, m1x, m1y, persist = true)
    updateMarker2(context, m2x, m2y, persist = true)
  }

  fun updateThreshold(context: Context, threshold: Int) {
    val clamped = threshold.coerceIn(15, 150)
    _state.update { it.copy(darkThreshold = clamped) }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putInt(KEY_THRESHOLD, clamped)
      .apply()
  }

  fun updateCooldownMs(context: Context, cooldownMs: Long) {
    val clamped = cooldownMs.coerceIn(100L, 2000L)
    _state.update { it.copy(cooldownMs = clamped) }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putLong(KEY_COOLDOWN, clamped)
      .apply()
  }

  fun updateTapDurationMs(context: Context, durationMs: Long) {
    val clamped = durationMs.coerceIn(10L, 120L)
    _state.update { it.copy(tapDurationMs = clamped) }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putLong(KEY_TAP_DURATION, clamped)
      .apply()
  }

  fun updateSampledColor(r: Int, g: Int, b: Int) {
    _state.update { it.copy(lastRed = r, lastGreen = g, lastBlue = b) }
  }

  fun recordTap(timestampMs: Long) {
    _state.update {
      it.copy(tapCount = it.tapCount + 1, lastTriggerTimestampMs = timestampMs)
    }
  }

  fun resetTapCount() {
    _state.update { it.copy(tapCount = 0) }
  }

  fun setStatusMessage(message: String?) {
    _state.update { it.copy(statusMessage = message) }
  }
}

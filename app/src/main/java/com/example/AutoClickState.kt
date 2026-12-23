package com.example

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class DetectionMode {
  /** Automatically finds the 12 o'clock colored target zone and predicts the hand crossing. */
  AUTO_CLOCK_ZONE,

  /** Classic mode watching the exact RGB pixel under draggable Marker 1. */
  MANUAL_PIXEL,
}

enum class HandMode {
  /** Triggers when clock hand pixels are darker than threshold (R, G, B < threshold). */
  DARK_HAND,

  /** Triggers when clock hand pixels are brighter than threshold (R, G, B > threshold). */
  LIGHT_HAND,
}

enum class BackgroundType {
  LIGHT,
  DARK,
}

enum class RotationDirection {
  UNKNOWN,
  CLOCKWISE,
  COUNTER_CLOCKWISE,
}

/**
 * Calibrated target-zone color range captured from a user screenshot so the
 * Auto 12° Zone detector recognizes Green, Yellow, Orange, or Red targets.
 */
data class TargetZoneProfile(
  val colorName: String,
  val colorArgb: Int,
  val minR: Int,
  val maxR: Int,
  val minG: Int,
  val maxG: Int,
  val minB: Int,
  val maxB: Int,
) {
  fun matchesRgb(r: Int, g: Int, b: Int): Boolean =
    r in minR..maxR && g in minG..maxG && b in minB..maxB

  fun rangeLabel(): String = "R:$minR–$maxR G:$minG–$maxG B:$minB–$maxB"
}

/**
 * Summary shown to the user immediately after Smart Auto-Calibration finishes.
 */
data class CalibrationSummary(
  val backgroundType: BackgroundType,
  val averageBackgroundRgb: Int,
  val handMode: HandMode,
  val targetColorName: String,
  val targetColorArgb: Int,
  val appliedThreshold: Int,
  val targetRangeText: String?,
)

/**
 * Immutable snapshot of the color-detection auto-clicker runtime state.
 */
data class ClickEngineState(
  val detectionMode: DetectionMode = DetectionMode.AUTO_CLOCK_ZONE,
  val handMode: HandMode = HandMode.DARK_HAND,
  val hasOverlayPermission: Boolean = false,
  val hasAccessibilityPermission: Boolean = false,
  val hasProjectionPermission: Boolean = false,
  val isOverlayActive: Boolean = false,
  val isMonitoring: Boolean = false,
  val isZoneLocked: Boolean = false,
  val isCalibrating: Boolean = false,
  val marker1X: Int = 540,
  val marker1Y: Int = 966,
  val marker2X: Int = 540,
  val marker2Y: Int = 1966,
  val circleCenterX: Int = 540,
  val circleCenterY: Int = 1147,
  val circleRadiusPx: Float = 181f,
  val angleOffsetDeg: Float = DEFAULT_ANGLE_OFFSET_DEG,
  val darkThreshold: Int = DEFAULT_DARK_THRESHOLD,
  val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
  val tapDurationMs: Long = DEFAULT_TAP_DURATION_MS,
  val leadTimeMs: Long = DEFAULT_LEAD_TIME_MS,
  val targetZoneProfile: TargetZoneProfile? = null,
  val lastCalibration: CalibrationSummary? = null,
  val lastRed: Int? = null,
  val lastGreen: Int? = null,
  val lastBlue: Int? = null,
  val currentHandAngleDeg: Float? = null,
  val angularSpeedDegPerSec: Float = 0f,
  val rotationDirection: RotationDirection = RotationDirection.UNKNOWN,
  val detectedZoneWidthPx: Int = 0,
  val detectedPivotX: Int = 0,
  val detectedPivotY: Int = 0,
  val detectedClockRadius: Float = 0f,
  val detectedBackgroundType: BackgroundType? = null,
  val tapCount: Int = 0,
  val lastTriggerTimestampMs: Long = 0L,
  val statusMessage: String? = null,
) {
  val allPermissionsGranted: Boolean
    get() = hasOverlayPermission && hasAccessibilityPermission && hasProjectionPermission

  val hasSampledColor: Boolean
    get() = lastRed != null && lastGreen != null && lastBlue != null

  val isSampleTriggered: Boolean
    get() {
      val r = lastRed ?: return false
      val g = lastGreen ?: return false
      val b = lastBlue ?: return false
      return matchesHandColor(r, g, b, darkThreshold, handMode)
    }

  // Keep alias for any existing callers
  val isSampleDark: Boolean
    get() = isSampleTriggered

  companion object {
    const val DEFAULT_DARK_THRESHOLD = 80
    const val DEFAULT_LIGHT_THRESHOLD = 180
    const val DEFAULT_COOLDOWN_MS = 1000L
    const val DEFAULT_TAP_DURATION_MS = 20L
    const val DEFAULT_LEAD_TIME_MS = 48L
    const val DEFAULT_ANGLE_OFFSET_DEG = 0f
    const val TRIGGER_TOLERANCE_DEG = 2.5f
    const val MIN_CIRCLE_RADIUS_PX = 60f
    const val MAX_CIRCLE_RADIUS_PX = 520f

    fun matchesHandColor(
      r: Int,
      g: Int,
      b: Int,
      threshold: Int,
      handMode: HandMode,
    ): Boolean =
      when (handMode) {
        HandMode.DARK_HAND -> r < threshold && g < threshold && b < threshold
        HandMode.LIGHT_HAND -> r > threshold && g > threshold && b > threshold
      }
  }
}

/**
 * In-memory shared state bridge between MainActivity, FloatingWidgetService,
 * and AutoClickAccessibilityService. MediaProjection consent tokens are kept
 * strictly in memory and never persisted to disk.
 */
object AutoClickState {
  private const val PREFS_NAME = "colortap_prefs"
  private const val KEY_MODE = "detection_mode"
  private const val KEY_HAND_MODE = "hand_mode"
  private const val KEY_MARKER_1_X = "marker_1_x"
  private const val KEY_MARKER_1_Y = "marker_1_y"
  private const val KEY_MARKER_2_X = "marker_2_x"
  private const val KEY_MARKER_2_Y = "marker_2_y"
  private const val KEY_THRESHOLD = "dark_threshold"
  private const val KEY_COOLDOWN = "cooldown_ms"
  private const val KEY_TAP_DURATION = "tap_duration_ms"
  private const val KEY_LEAD_TIME = "lead_time_ms"
  private const val KEY_CIRCLE_CX = "circle_cx"
  private const val KEY_CIRCLE_CY = "circle_cy"
  private const val KEY_CIRCLE_RADIUS = "circle_radius_px"
  private const val KEY_ANGLE_OFFSET = "angle_offset_deg"

  private const val KEY_CAL_HAS_PROFILE = "cal_has_profile"
  private const val KEY_CAL_COLOR_NAME = "cal_color_name"
  private const val KEY_CAL_COLOR_ARGB = "cal_color_argb"
  private const val KEY_CAL_MIN_R = "cal_min_r"
  private const val KEY_CAL_MAX_R = "cal_max_r"
  private const val KEY_CAL_MIN_G = "cal_min_g"
  private const val KEY_CAL_MAX_G = "cal_max_g"
  private const val KEY_CAL_MIN_B = "cal_min_b"
  private const val KEY_CAL_MAX_B = "cal_max_b"
  private const val KEY_CAL_BG_TYPE = "cal_bg_type"
  private const val KEY_CAL_BG_AVG = "cal_bg_avg"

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
    val defaultM1Y = (screenHeight * 0.413f).toInt().coerceAtLeast(200)
    val defaultM2X = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    val defaultM2Y = (screenHeight * 0.84f).toInt().coerceAtLeast(400)
    val defaultCircleX = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    val defaultCircleY = (screenHeight * 0.49f).toInt().coerceAtLeast(200)
    val defaultCircleRadius = (screenWidth * 0.168f).coerceIn(ClickEngineState.MIN_CIRCLE_RADIUS_PX, ClickEngineState.MAX_CIRCLE_RADIUS_PX)

    if (!initializedPrefs) {
      initializedPrefs = true
      val savedModeName = prefs.getString(KEY_MODE, DetectionMode.AUTO_CLOCK_ZONE.name)
      val savedMode =
        runCatching { DetectionMode.valueOf(savedModeName ?: "") }
          .getOrDefault(DetectionMode.AUTO_CLOCK_ZONE)

      val savedHandName = prefs.getString(KEY_HAND_MODE, HandMode.DARK_HAND.name)
      val savedHandMode =
        runCatching { HandMode.valueOf(savedHandName ?: "") }
          .getOrDefault(HandMode.DARK_HAND)

      val savedProfile =
        if (prefs.getBoolean(KEY_CAL_HAS_PROFILE, false)) {
          TargetZoneProfile(
            colorName = prefs.getString(KEY_CAL_COLOR_NAME, "Green + Yellow") ?: "Green + Yellow",
            colorArgb = prefs.getInt(KEY_CAL_COLOR_ARGB, 0xFF5AB945.toInt()),
            minR = prefs.getInt(KEY_CAL_MIN_R, 0),
            maxR = prefs.getInt(KEY_CAL_MAX_R, 255),
            minG = prefs.getInt(KEY_CAL_MIN_G, 0),
            maxG = prefs.getInt(KEY_CAL_MAX_G, 255),
            minB = prefs.getInt(KEY_CAL_MIN_B, 0),
            maxB = prefs.getInt(KEY_CAL_MAX_B, 255),
          )
        } else {
          null
        }

      val threshold =
        prefs
          .getInt(KEY_THRESHOLD, ClickEngineState.DEFAULT_DARK_THRESHOLD)
          .coerceIn(15, 240)

      val savedSummary =
        if (prefs.contains(KEY_CAL_BG_TYPE)) {
          val bgType =
            runCatching {
              BackgroundType.valueOf(prefs.getString(KEY_CAL_BG_TYPE, BackgroundType.LIGHT.name) ?: "")
            }.getOrDefault(BackgroundType.LIGHT)
          CalibrationSummary(
            backgroundType = bgType,
            averageBackgroundRgb = prefs.getInt(KEY_CAL_BG_AVG, 240),
            handMode = savedHandMode,
            targetColorName = savedProfile?.colorName ?: "Default Green / Yellow",
            targetColorArgb = savedProfile?.colorArgb ?: 0xFF5AB945.toInt(),
            appliedThreshold = threshold,
            targetRangeText = savedProfile?.rangeLabel(),
          )
        } else {
          null
        }

      _state.update { current ->
        current.copy(
          detectionMode = savedMode,
          handMode = savedHandMode,
          marker1X = prefs.getInt(KEY_MARKER_1_X, defaultM1X),
          marker1Y = prefs.getInt(KEY_MARKER_1_Y, defaultM1Y),
          marker2X = prefs.getInt(KEY_MARKER_2_X, defaultM2X),
          marker2Y = prefs.getInt(KEY_MARKER_2_Y, defaultM2Y),
          circleCenterX = prefs.getInt(KEY_CIRCLE_CX, defaultCircleX),
          circleCenterY = prefs.getInt(KEY_CIRCLE_CY, defaultCircleY),
          circleRadiusPx =
            prefs
              .getFloat(KEY_CIRCLE_RADIUS, defaultCircleRadius)
              .coerceIn(ClickEngineState.MIN_CIRCLE_RADIUS_PX, (screenWidth * 0.48f).coerceAtLeast(120f)),
          angleOffsetDeg =
            prefs
              .getFloat(KEY_ANGLE_OFFSET, ClickEngineState.DEFAULT_ANGLE_OFFSET_DEG)
              .coerceIn(-5f, 5f),
          darkThreshold = threshold,
          cooldownMs =
            prefs
              .getLong(KEY_COOLDOWN, ClickEngineState.DEFAULT_COOLDOWN_MS)
              .coerceIn(100L, 2500L),
          tapDurationMs =
            prefs
              .getLong(KEY_TAP_DURATION, ClickEngineState.DEFAULT_TAP_DURATION_MS)
              .coerceIn(10L, 120L),
          leadTimeMs =
            prefs
              .getLong(KEY_LEAD_TIME, ClickEngineState.DEFAULT_LEAD_TIME_MS)
              .coerceIn(0L, 150L),
          targetZoneProfile = savedProfile,
          lastCalibration = savedSummary,
        )
      }
    }
  }

  fun applyCalibration(context: Context, result: CalibrationResult) {
    val summary =
      CalibrationSummary(
        backgroundType = result.backgroundType,
        averageBackgroundRgb = result.averageBackgroundRgb,
        handMode = result.handMode,
        targetColorName = result.targetColorName,
        targetColorArgb = result.targetColorArgb,
        appliedThreshold = result.recommendedThreshold,
        targetRangeText = result.targetProfile?.rangeLabel(),
      )

    _state.update { current ->
      current.copy(
        detectionMode = DetectionMode.AUTO_CLOCK_ZONE,
        handMode = result.handMode,
        darkThreshold = result.recommendedThreshold.coerceIn(15, 240),
        targetZoneProfile = result.targetProfile,
        lastCalibration = summary,
        isZoneLocked = false,
        statusMessage = null,
      )
    }

    val editor =
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_MODE, DetectionMode.AUTO_CLOCK_ZONE.name)
        .putString(KEY_HAND_MODE, result.handMode.name)
        .putInt(KEY_THRESHOLD, result.recommendedThreshold.coerceIn(15, 240))
        .putString(KEY_CAL_BG_TYPE, result.backgroundType.name)
        .putInt(KEY_CAL_BG_AVG, result.averageBackgroundRgb)

    val profile = result.targetProfile
    if (profile != null) {
      editor
        .putBoolean(KEY_CAL_HAS_PROFILE, true)
        .putString(KEY_CAL_COLOR_NAME, profile.colorName)
        .putInt(KEY_CAL_COLOR_ARGB, profile.colorArgb)
        .putInt(KEY_CAL_MIN_R, profile.minR)
        .putInt(KEY_CAL_MAX_R, profile.maxR)
        .putInt(KEY_CAL_MIN_G, profile.minG)
        .putInt(KEY_CAL_MAX_G, profile.maxG)
        .putInt(KEY_CAL_MIN_B, profile.minB)
        .putInt(KEY_CAL_MAX_B, profile.maxB)
    } else {
      editor.putBoolean(KEY_CAL_HAS_PROFILE, false)
    }
    editor.apply()
  }

  fun setCalibrating(calibrating: Boolean) {
    _state.update { it.copy(isCalibrating = calibrating) }
  }

  fun clearCalibrationSummary() {
    _state.update { it.copy(lastCalibration = null) }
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
        isZoneLocked = false,
        currentHandAngleDeg = null,
        angularSpeedDegPerSec = 0f,
        rotationDirection = RotationDirection.UNKNOWN,
        detectedClockRadius = 0f,
        statusMessage = message,
      )
    }
  }

  fun updateDetectionMode(context: Context, mode: DetectionMode) {
    _state.update {
      it.copy(
        detectionMode = mode,
        isZoneLocked = if (mode == DetectionMode.MANUAL_PIXEL) false else it.isZoneLocked,
        currentHandAngleDeg = if (mode == DetectionMode.MANUAL_PIXEL) null else it.currentHandAngleDeg,
        angularSpeedDegPerSec = if (mode == DetectionMode.MANUAL_PIXEL) 0f else it.angularSpeedDegPerSec,
        rotationDirection = if (mode == DetectionMode.MANUAL_PIXEL) RotationDirection.UNKNOWN else it.rotationDirection,
      )
    }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(KEY_MODE, mode.name)
      .apply()
  }

  fun updateHandMode(context: Context, mode: HandMode, autoAdjustThreshold: Boolean = false) {
    val currentThreshold = _state.value.darkThreshold
    val newThreshold =
      if (autoAdjustThreshold) {
        when (mode) {
          HandMode.DARK_HAND ->
            if (currentThreshold > 130) ClickEngineState.DEFAULT_DARK_THRESHOLD else currentThreshold
          HandMode.LIGHT_HAND ->
            if (currentThreshold < 130) ClickEngineState.DEFAULT_LIGHT_THRESHOLD else currentThreshold
        }
      } else {
        currentThreshold
      }

    _state.update { it.copy(handMode = mode, darkThreshold = newThreshold) }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(KEY_HAND_MODE, mode.name)
      .putInt(KEY_THRESHOLD, newThreshold)
      .apply()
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
        isZoneLocked = if (!active) false else it.isZoneLocked,
        lastRed = if (!active) null else it.lastRed,
        lastGreen = if (!active) null else it.lastGreen,
        lastBlue = if (!active) null else it.lastBlue,
        currentHandAngleDeg = if (!active) null else it.currentHandAngleDeg,
        angularSpeedDegPerSec = if (!active) 0f else it.angularSpeedDegPerSec,
        rotationDirection = if (!active) RotationDirection.UNKNOWN else it.rotationDirection,
        detectedClockRadius = if (!active) 0f else it.detectedClockRadius,
      )
    }
  }

  fun setMonitoring(monitoring: Boolean) {
    _state.update {
      it.copy(
        isMonitoring = monitoring,
        isZoneLocked = if (!monitoring) false else it.isZoneLocked,
        currentHandAngleDeg = if (!monitoring) null else it.currentHandAngleDeg,
        angularSpeedDegPerSec = if (!monitoring) 0f else it.angularSpeedDegPerSec,
        rotationDirection = if (!monitoring) RotationDirection.UNKNOWN else it.rotationDirection,
        detectedClockRadius = if (!monitoring) 0f else it.detectedClockRadius,
        statusMessage = if (monitoring) null else it.statusMessage,
      )
    }
  }

  fun updateClockLock(geometry: ClockGeometry?) {
    _state.update { current ->
      if (geometry == null) {
        current.copy(isZoneLocked = false, detectedClockRadius = 0f, detectedBackgroundType = null)
      } else {
        val autoThreshold =
          ClockTargetDetector.effectiveTriggerThreshold(geometry.detectedHandMode, current.darkThreshold)
        current.copy(
          isZoneLocked = true,
          handMode = geometry.detectedHandMode,
          darkThreshold = autoThreshold,
          marker1X = geometry.zoneCenterX,
          marker1Y = geometry.zoneCenterY,
          detectedZoneWidthPx = geometry.zoneWidthPx,
          detectedPivotX = geometry.pivotX,
          detectedPivotY = geometry.pivotY,
          detectedClockRadius = geometry.clockRadius,
          detectedBackgroundType = geometry.detectedBackgroundType,
        )
      }
    }
  }

  fun updateHandTelemetry(
    angleDeg: Float?,
    speedDegPerSec: Float,
    direction: RotationDirection = RotationDirection.UNKNOWN,
  ) {
    _state.update {
      it.copy(
        currentHandAngleDeg = angleDeg,
        angularSpeedDegPerSec = speedDegPerSec,
        rotationDirection = direction,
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

  fun updateCircleOverlay(
    context: Context,
    centerX: Int,
    centerY: Int,
    radiusPx: Float,
    persist: Boolean = true,
  ) {
    val safeRadius = radiusPx.coerceIn(ClickEngineState.MIN_CIRCLE_RADIUS_PX, ClickEngineState.MAX_CIRCLE_RADIUS_PX)
    _state.update {
      it.copy(
        circleCenterX = centerX,
        circleCenterY = centerY,
        circleRadiusPx = safeRadius,
        detectedPivotX = centerX,
        detectedPivotY = centerY,
        detectedClockRadius = safeRadius,
      )
    }
    if (persist) {
      context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putInt(KEY_CIRCLE_CX, centerX)
        .putInt(KEY_CIRCLE_CY, centerY)
        .putFloat(KEY_CIRCLE_RADIUS, safeRadius)
        .apply()
    }
  }

  fun updateAngleOffsetDeg(context: Context, offsetDeg: Float) {
    val clamped = offsetDeg.coerceIn(-5f, 5f)
    _state.update { it.copy(angleOffsetDeg = clamped) }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putFloat(KEY_ANGLE_OFFSET, clamped)
      .apply()
  }

  fun resetMarkers(context: Context, screenWidth: Int, screenHeight: Int) {
    val m1x = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    val m1y = (screenHeight * 0.413f).toInt().coerceAtLeast(200)
    val m2x = (screenWidth * 0.50f).toInt().coerceAtLeast(100)
    val m2y = (screenHeight * 0.84f).toInt().coerceAtLeast(400)
    val circleY = (screenHeight * 0.49f).toInt().coerceAtLeast(200)
    val circleR = (screenWidth * 0.168f).coerceIn(ClickEngineState.MIN_CIRCLE_RADIUS_PX, ClickEngineState.MAX_CIRCLE_RADIUS_PX)
    updateMarker1(context, m1x, m1y, persist = true)
    updateMarker2(context, m2x, m2y, persist = true)
    updateCircleOverlay(context, m1x, circleY, circleR, persist = true)
  }

  fun updateThreshold(context: Context, threshold: Int) {
    val clamped = threshold.coerceIn(15, 240)
    _state.update { it.copy(darkThreshold = clamped) }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putInt(KEY_THRESHOLD, clamped)
      .apply()
  }

  fun updateCooldownMs(context: Context, cooldownMs: Long) {
    val clamped = cooldownMs.coerceIn(100L, 2500L)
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

  fun updateLeadTimeMs(context: Context, leadTimeMs: Long) {
    val clamped = leadTimeMs.coerceIn(0L, 150L)
    _state.update { it.copy(leadTimeMs = clamped) }
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putLong(KEY_LEAD_TIME, clamped)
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

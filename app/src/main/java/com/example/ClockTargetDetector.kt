package com.example

import android.graphics.Color
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Detected geometry of the rotating clock game's 12 o'clock colored target
 * zone and circular pivot center.
 */
data class ClockGeometry(
  val zoneCenterX: Int,
  val zoneCenterY: Int,
  val zoneLeftX: Int,
  val zoneRightX: Int,
  val greenPixelCount: Int,
  val yellowPixelCount: Int,
  val pivotX: Int,
  val pivotY: Int,
  val clockRadius: Float,
  val sampleRadius: Float,
  val targetAngleDeg: Float,
  val suggestedButtonX: Int? = null,
  val suggestedButtonY: Int? = null,
) {
  val zoneWidthPx: Int
    get() = (zoneRightX - zoneLeftX).coerceAtLeast(1)
}

/**
 * Stateless image-analysis helper calibrated to locate:
 * 1) The 12 o'clock colored target zone (Green, Yellow, Orange, or Red, honoring calibrated RGB ranges).
 * 2) The clock pivot dot below the "12" label (supports both dark pivots on light clocks and light pivots on dark clocks).
 * 3) The rotating clock hand's instantaneous angle in degrees [0, 360).
 */
object ClockTargetDetector {

  /**
   * Scans the RGBA_8888 ImageReader buffer to automatically find the colored
   * 12 o'clock target zone, clock pivot dot, and optional bottom Start/Stop button.
   */
  fun detectClockTarget(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
    darkThreshold: Int = ClickEngineState.DEFAULT_DARK_THRESHOLD,
    handMode: HandMode = HandMode.DARK_HAND,
    targetProfile: TargetZoneProfile? = null,
  ): ClockGeometry? {
    if (width < 100 || height < 200 || pixelStride < 3) return null

    val step = if (width >= 1000) 2 else 1
    val scanLeft = (width * 0.16f).toInt()
    val scanRight = (width * 0.84f).toInt()
    val scanTop = (height * 0.20f).toInt()
    val scanBottom = (height * 0.62f).toInt()

    var greenCount = 0
    var greenSumX = 0L
    var greenSumY = 0L
    var greenMaxY = Int.MIN_VALUE

    var accentCount = 0
    var accentSumX = 0L
    var accentSumY = 0L
    var accentMinX = Int.MAX_VALUE
    var accentMaxX = Int.MIN_VALUE
    var accentMaxY = Int.MIN_VALUE

    val hsv = FloatArray(3)

    var y = scanTop
    while (y < scanBottom) {
      val rowOffset = y * rowStride
      var x = scanLeft
      while (x < scanRight) {
        val offset = rowOffset + x * pixelStride
        if (offset + 2 < buffer.limit()) {
          val r = buffer.get(offset).toInt() and 0xFF
          val g = buffer.get(offset + 1).toInt() and 0xFF
          val b = buffer.get(offset + 2).toInt() and 0xFF

          if (isLikelyGreen(r, g, b)) {
            Color.RGBToHSV(r, g, b, hsv)
            val matchesProfile = targetProfile == null || targetProfile.matchesRgb(r, g, b)
            if (matchesProfile && hsv[0] in 82f..168f && hsv[1] >= 0.34f && hsv[2] >= 0.30f) {
              greenCount++
              greenSumX += x
              greenSumY += y
              if (y > greenMaxY) greenMaxY = y
            }
          } else if (isLikelyAccentTarget(r, g, b, hsv, targetProfile)) {
            accentCount++
            accentSumX += x
            accentSumY += y
            if (x < accentMinX) accentMinX = x
            if (x > accentMaxX) accentMaxX = x
            if (y > accentMaxY) accentMaxY = y
          }
        }
        x += step
      }
      y += step
    }

    val hasAccent = accentCount >= 14
    val hasGreen = greenCount >= 6
    if (!hasAccent && !hasGreen) return null

    val zoneCenterX: Int
    val zoneCenterY: Int
    val zoneLeftX: Int
    val zoneRightX: Int
    val zoneBottomY: Int

    if (hasGreen && hasAccent) {
      val gcx = (greenSumX / greenCount).toInt()
      val gcy = (greenSumY / greenCount).toInt()
      val acx = (accentSumX / accentCount).toInt()
      val acy = (accentSumY / accentCount).toInt()
      val clustered =
        abs(gcx - acx) <= (width * 0.14f).toInt() &&
          abs(gcy - acy) <= (height * 0.05f).toInt()

      if (clustered) {
        zoneCenterX = (gcx + (accentMinX + accentMaxX) / 2) / 2
        zoneCenterY = gcy
        zoneLeftX = accentMinX
        zoneRightX = accentMaxX
        zoneBottomY = maxOf(greenMaxY, accentMaxY)
      } else {
        zoneCenterX = acx
        zoneCenterY = acy
        zoneLeftX = accentMinX
        zoneRightX = accentMaxX
        zoneBottomY = accentMaxY
      }
    } else if (hasAccent) {
      zoneCenterX = (accentMinX + accentMaxX) / 2
      zoneCenterY = (accentSumY / accentCount).toInt()
      zoneLeftX = accentMinX
      zoneRightX = accentMaxX
      zoneBottomY = accentMaxY
    } else {
      zoneCenterX = (greenSumX / greenCount).toInt()
      zoneCenterY = (greenSumY / greenCount).toInt()
      zoneLeftX = (zoneCenterX - 20).coerceAtLeast(0)
      zoneRightX = (zoneCenterX + 20).coerceAtMost(width - 1)
      zoneBottomY = greenMaxY
    }

    val pivot =
      findClockPivot(
        buffer = buffer,
        width = width,
        height = height,
        pixelStride = pixelStride,
        rowStride = rowStride,
        zoneCenterX = zoneCenterX,
        zoneBottomY = zoneBottomY,
        threshold = darkThreshold,
        handMode = handMode,
      ) ?: return null

    val dx = (zoneCenterX - pivot.first).toFloat()
    val dy = (zoneCenterY - pivot.second).toFloat()
    val clockRadius = sqrt(dx * dx + dy * dy)
    if (clockRadius < width * 0.06f || clockRadius > width * 0.48f) return null

    // Sample cleanly inside the clock face (0.45 * R stays clear of the "12", "9", "3" digits).
    val sampleRadius = (clockRadius * 0.45f).coerceAtLeast(18f)
    val targetAngleDeg = normalizeAngleDeg((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat())

    val buttonCenter = findBottomActionButton(buffer, width, height, pixelStride, rowStride)

    return ClockGeometry(
      zoneCenterX = zoneCenterX,
      zoneCenterY = zoneCenterY,
      zoneLeftX = zoneLeftX.coerceIn(0, width - 1),
      zoneRightX = zoneRightX.coerceIn(0, width - 1),
      greenPixelCount = greenCount,
      yellowPixelCount = accentCount,
      pivotX = pivot.first,
      pivotY = pivot.second,
      clockRadius = clockRadius,
      sampleRadius = sampleRadius,
      targetAngleDeg = targetAngleDeg,
      suggestedButtonX = buttonCenter?.first,
      suggestedButtonY = buttonCenter?.second,
    )
  }

  /**
   * Scans downward from the 12 o'clock zone, skips the "12" label, and locates
   * the center of the pivot dot (dark on light clocks, bright on dark clocks).
   */
  private fun findClockPivot(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
    zoneCenterX: Int,
    zoneBottomY: Int,
    threshold: Int,
    handMode: HandMode,
  ): Pair<Int, Int>? {
    val minY = (zoneBottomY + (height * 0.040f).toInt()).coerceIn(0, height - 1)
    val maxY = (zoneBottomY + (height * 0.145f).toInt()).coerceIn(minY, height - 1)
    val halfBandX = (width * 0.032f).toInt().coerceAtLeast(12)
    val xStart = (zoneCenterX - halfBandX).coerceAtLeast(0)
    val xEnd = (zoneCenterX + halfBandX).coerceAtMost(width - 1)

    var bestRunStart = -1
    var bestRunEnd = -1
    var inRun = false
    var currentStart = -1

    for (y in minY..maxY) {
      val rowOffset = y * rowStride
      var matchingPixelsInRow = 0
      for (x in xStart..xEnd) {
        val offset = rowOffset + x * pixelStride
        if (offset + 2 < buffer.limit()) {
          val r = buffer.get(offset).toInt() and 0xFF
          val g = buffer.get(offset + 1).toInt() and 0xFF
          val b = buffer.get(offset + 2).toInt() and 0xFF
          if (ClickEngineState.matchesHandColor(r, g, b, threshold, handMode)) {
            matchingPixelsInRow++
          }
        }
      }

      if (matchingPixelsInRow >= 4) {
        if (!inRun) {
          inRun = true
          currentStart = y
        }
      } else if (inRun) {
        inRun = false
        val runEnd = y - 1
        val runHeight = runEnd - currentStart + 1
        if (runHeight >= 6) {
          bestRunStart = currentStart
          bestRunEnd = runEnd
          break
        }
      }
    }

    if (inRun && bestRunStart == -1) {
      val runHeight = maxY - currentStart + 1
      if (runHeight >= 6) {
        bestRunStart = currentStart
        bestRunEnd = maxY
      }
    }

    if (bestRunStart == -1) {
      val fallbackOffsetY = (height * 0.075f).toInt()
      return zoneCenterX to (zoneBottomY + fallbackOffsetY).coerceAtMost(height - 1)
    }

    val pivotTopY = bestRunStart
    val maxPivotHeight = (width * 0.032f).toInt().coerceAtLeast(18)
    val pivotBottomY = minOf(bestRunEnd, pivotTopY + maxPivotHeight)

    var sumX = 0L
    var sumY = 0L
    var count = 0
    for (y in pivotTopY..pivotBottomY) {
      val rowOffset = y * rowStride
      for (x in xStart..xEnd) {
        val offset = rowOffset + x * pixelStride
        if (offset + 2 < buffer.limit()) {
          val r = buffer.get(offset).toInt() and 0xFF
          val g = buffer.get(offset + 1).toInt() and 0xFF
          val b = buffer.get(offset + 2).toInt() and 0xFF
          if (ClickEngineState.matchesHandColor(r, g, b, threshold, handMode)) {
            sumX += x
            sumY += y
            count++
          }
        }
      }
    }

    return if (count > 0) {
      (sumX / count).toInt() to (sumY / count).toInt()
    } else {
      zoneCenterX to (pivotTopY + pivotBottomY) / 2
    }
  }

  private fun findBottomActionButton(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
  ): Pair<Int, Int>? {
    val scanTop = (height * 0.74f).toInt()
    val scanBottom = (height * 0.91f).toInt()
    val scanLeft = (width * 0.15f).toInt()
    val scanRight = (width * 0.85f).toInt()

    var sumX = 0L
    var sumY = 0L
    var count = 0
    val hsv = FloatArray(3)

    var y = scanTop
    while (y < scanBottom) {
      val rowOffset = y * rowStride
      var x = scanLeft
      while (x < scanRight) {
        val offset = rowOffset + x * pixelStride
        if (offset + 2 < buffer.limit()) {
          val r = buffer.get(offset).toInt() and 0xFF
          val g = buffer.get(offset + 1).toInt() and 0xFF
          val b = buffer.get(offset + 2).toInt() and 0xFF
          if (b > r + 20 && b > 150) {
            Color.RGBToHSV(r, g, b, hsv)
            if (hsv[0] in 190f..235f && hsv[1] >= 0.22f && hsv[2] >= 0.60f) {
              sumX += x
              sumY += y
              count++
            }
          }
        }
        x += 8
      }
      y += 6
    }

    return if (count >= 40) {
      (sumX / count).toInt() to (sumY / count).toInt()
    } else {
      null
    }
  }

  /**
   * Samples 180 points around the clean inner clock ring (every 2 degrees) to
   * detect the instantaneous angle of the rotating clock hand (dark or light).
   * Returns an angle in [0, 360) where 270° is straight up (12 o'clock).
   */
  fun detectHandAngleDeg(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
    geometry: ClockGeometry,
    threshold: Int,
    handMode: HandMode = HandMode.DARK_HAND,
  ): Float? {
    val samples = 180
    val stepDeg = 2f
    val isHand = BooleanArray(samples)

    for (i in 0 until samples) {
      val rad = (i * stepDeg) * (PI / 180.0)
      val sx = (geometry.pivotX + cos(rad) * geometry.sampleRadius).toInt().coerceIn(0, width - 1)
      val sy = (geometry.pivotY + sin(rad) * geometry.sampleRadius).toInt().coerceIn(0, height - 1)
      val offset = sy * rowStride + sx * pixelStride
      if (offset + 2 < buffer.limit()) {
        val r = buffer.get(offset).toInt() and 0xFF
        val g = buffer.get(offset + 1).toInt() and 0xFF
        val b = buffer.get(offset + 2).toInt() and 0xFF
        isHand[i] = ClickEngineState.matchesHandColor(r, g, b, threshold, handMode)
      }
    }

    var sumSin = 0.0
    var sumCos = 0.0
    var hitCount = 0
    for (i in 0 until samples) {
      if (isHand[i]) {
        val rad = (i * stepDeg) * (PI / 180.0)
        sumSin += sin(rad)
        sumCos += cos(rad)
        hitCount++
      }
    }

    if (hitCount == 0 || hitCount > 24) return null

    val resultant = sqrt(sumSin * sumSin + sumCos * sumCos) / hitCount
    if (resultant < 0.72) return null

    val angleDeg = (atan2(sumSin, sumCos) * 180.0 / PI).toFloat()
    return normalizeAngleDeg(angleDeg)
  }

  fun shortestAngleDiffDeg(fromDeg: Float, toDeg: Float): Float {
    var diff = (toDeg - fromDeg) % 360f
    if (diff > 180f) diff -= 360f
    if (diff <= -180f) diff += 360f
    return diff
  }

  fun normalizeAngleDeg(angleDeg: Float): Float {
    var normalized = angleDeg % 360f
    if (normalized < 0f) normalized += 360f
    return normalized
  }

  private fun isLikelyGreen(r: Int, g: Int, b: Int): Boolean =
    g > r + 24 && g > b + 20 && g > 95 && r < 165

  private fun isLikelyAccentTarget(
    r: Int,
    g: Int,
    b: Int,
    hsv: FloatArray,
    targetProfile: TargetZoneProfile?,
  ): Boolean {
    if (targetProfile != null) {
      if (!targetProfile.matchesRgb(r, g, b)) return false
      Color.RGBToHSV(r, g, b, hsv)
      return hsv[1] >= 0.30f && hsv[2] >= 0.28f &&
        (hsv[0] <= 68f || hsv[0] >= 342f || hsv[0] in 82f..168f)
    }

    // Default: yellow, orange, or red target accents
    val looksWarm = r > 155 && r >= g - 15 && r > b + 40
    if (!looksWarm) return false
    Color.RGBToHSV(r, g, b, hsv)
    return (hsv[0] in 15f..64f || hsv[0] <= 14f || hsv[0] >= 342f) &&
      hsv[1] >= 0.42f &&
      hsv[2] >= 0.45f
  }
}

/**
 * Tracks signed angular velocity (degrees/sec) of the rotating clock hand and
 * predicts the exact moment to fire a tap so it lands dead-center on the target
 * angle after compensating for capture + gesture latency.
 */
class AngularVelocityTracker {
  private var previousTimestampMs: Long = -1L
  private var previousAngleDeg: Float = Float.NaN
  private var previousPredictedOffsetDeg: Float = Float.NaN
  private var smoothedVelocityDegPerSec: Float = 0f

  val currentVelocityDegPerSec: Float
    get() = smoothedVelocityDegPerSec

  fun reset() {
    previousTimestampMs = -1L
    previousAngleDeg = Float.NaN
    previousPredictedOffsetDeg = Float.NaN
    smoothedVelocityDegPerSec = 0f
  }

  fun updateAndShouldTrigger(
    timestampMs: Long,
    currentAngleDeg: Float,
    targetAngleDeg: Float,
    leadTimeMs: Long,
  ): Boolean {
    if (previousTimestampMs < 0L || previousAngleDeg.isNaN()) {
      previousTimestampMs = timestampMs
      previousAngleDeg = currentAngleDeg
      previousPredictedOffsetDeg = ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, currentAngleDeg)
      return false
    }

    val dtMs = timestampMs - previousTimestampMs
    if (dtMs <= 2L) return false
    if (dtMs > 300L) {
      previousTimestampMs = timestampMs
      previousAngleDeg = currentAngleDeg
      smoothedVelocityDegPerSec = 0f
      previousPredictedOffsetDeg = ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, currentAngleDeg)
      return false
    }

    val deltaAngle = ClockTargetDetector.shortestAngleDiffDeg(previousAngleDeg, currentAngleDeg)
    val instantVelocity = (deltaAngle / dtMs.toFloat()) * 1000f

    if (abs(instantVelocity) <= 1200f) {
      smoothedVelocityDegPerSec =
        if (abs(smoothedVelocityDegPerSec) < 5f) {
          instantVelocity
        } else {
          smoothedVelocityDegPerSec * 0.45f + instantVelocity * 0.55f
        }
    }

    previousTimestampMs = timestampMs
    previousAngleDeg = currentAngleDeg

    val speed = abs(smoothedVelocityDegPerSec)
    if (speed < MIN_MOVING_SPEED_DEG_PER_SEC) {
      previousPredictedOffsetDeg = ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, currentAngleDeg)
      return false
    }

    val leadAngleDeg = smoothedVelocityDegPerSec * (leadTimeMs.coerceIn(0L, 180L) / 1000f)
    val predictedAngleDeg = ClockTargetDetector.normalizeAngleDeg(currentAngleDeg + leadAngleDeg)
    val predictedOffsetDeg = ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, predictedAngleDeg)

    val crossedTarget =
      if (!previousPredictedOffsetDeg.isNaN()) {
        val nearTarget = abs(predictedOffsetDeg) < 60f && abs(previousPredictedOffsetDeg) < 60f
        if (nearTarget) {
          if (smoothedVelocityDegPerSec > 0f) {
            previousPredictedOffsetDeg <= 0f && predictedOffsetDeg >= 0f
          } else {
            previousPredictedOffsetDeg >= 0f && predictedOffsetDeg <= 0f
          }
        } else {
          false
        }
      } else {
        false
      }

    val tightHit =
      abs(predictedOffsetDeg) <= 4.5f &&
        (smoothedVelocityDegPerSec > 0f && predictedOffsetDeg >= -2f ||
          smoothedVelocityDegPerSec < 0f && predictedOffsetDeg <= 2f)

    previousPredictedOffsetDeg = predictedOffsetDeg
    return crossedTarget || tightHit
  }

  companion object {
    const val MIN_MOVING_SPEED_DEG_PER_SEC = 28f
  }
}

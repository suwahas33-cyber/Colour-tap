package com.example

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Detected geometry of the rotating clock face and its 0° (12 o'clock) target.
 * All angles use Clock Degrees: 0° = 12 o'clock straight up, 90° = 3, 180° = 6, 270° = 9.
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
  val targetAngleDeg: Float = 0f,
  val faceBackgroundLum: Int = 250,
  val detectedBackgroundType: BackgroundType = BackgroundType.LIGHT,
  val detectedHandMode: HandMode = HandMode.DARK_HAND,
  val suggestedButtonX: Int? = null,
  val suggestedButtonY: Int? = null,
) {
  val zoneWidthPx: Int
    get() = (zoneRightX - zoneLeftX).coerceAtLeast(1)
}

/**
 * Resilient multi-stage clock detector that works on BOTH light and dark clock
 * themes, ANY hand color, and ANY screen resolution without failing due to
 * narrow RGB calibration boxes.
 */
object ClockTargetDetector {

  /**
   * Pure Kotlin pixel reader interface so the exact same detection algorithm runs
   * on Android ImageReader buffers AND JVM unit tests.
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
    val limit = buffer.limit()
    return detectClockTargetFromPixels(
      width = width,
      height = height,
      darkThreshold = darkThreshold,
      handMode = handMode,
      targetProfile = targetProfile,
    ) { x, y ->
      val offset = y * rowStride + x * pixelStride
      if (offset >= 0 && offset + 2 < limit) {
        val r = buffer.get(offset).toInt() and 0xFF
        val g = buffer.get(offset + 1).toInt() and 0xFF
        val b = buffer.get(offset + 2).toInt() and 0xFF
        (r shl 16) or (g shl 8) or b
      } else {
        0
      }
    }
  }

  /**
   * Detects the clock face and 0° (12 o'clock) target center using two stages:
   * 1) Colored 12 o'clock target zone (Green/Yellow/Orange/Red) + contrast pivot.
   * 2) Color-independent circular clock face + pivot symmetry fallback.
   */
  internal fun detectClockTargetFromPixels(
    width: Int,
    height: Int,
    darkThreshold: Int = ClickEngineState.DEFAULT_DARK_THRESHOLD,
    handMode: HandMode = HandMode.DARK_HAND,
    targetProfile: TargetZoneProfile? = null,
    pixelAt: (x: Int, y: Int) -> Int,
  ): ClockGeometry? {
    if (width < 80 || height < 140) return null

    // Stage 1: Look for a colored 12 o'clock target zone (green, yellow, orange, red).
    val coloredResult =
      detectViaTopColorArc(width, height, targetProfile, pixelAt)

    // Stage 2: Always fall back to color-independent geometric clock face finder.
    val geometry = coloredResult ?: detectViaClockCircle(width, height, pixelAt) ?: return null

    val buttonCenter = findBottomActionButton(width, height, pixelAt)
    return if (buttonCenter != null) {
      geometry.copy(
        suggestedButtonX = buttonCenter.first,
        suggestedButtonY = buttonCenter.second,
      )
    } else {
      geometry
    }
  }

  private fun detectViaTopColorArc(
    width: Int,
    height: Int,
    targetProfile: TargetZoneProfile?,
    pixelAt: (x: Int, y: Int) -> Int,
  ): ClockGeometry? {
    val step = if (width >= 900) 2 else 1
    val scanLeft = (width * 0.16f).toInt().coerceIn(0, width - 1)
    val scanRight = (width * 0.84f).toInt().coerceIn(scanLeft + 1, width)
    val scanTop = (height * 0.18f).toInt().coerceIn(0, height - 1)
    val scanBottom = (height * 0.62f).toInt().coerceIn(scanTop + 1, height)

    val hsv = FloatArray(3)
    var greenCount = 0
    var greenSumX = 0L
    var greenSumY = 0L
    var greenMinX = Int.MAX_VALUE
    var greenMaxX = Int.MIN_VALUE
    var greenMaxY = Int.MIN_VALUE

    var accentCount = 0
    var accentSumX = 0L
    var accentSumY = 0L
    var accentMinX = Int.MAX_VALUE
    var accentMaxX = Int.MIN_VALUE
    var accentMaxY = Int.MIN_VALUE

    var y = scanTop
    while (y < scanBottom) {
      var x = scanLeft
      while (x < scanRight) {
        val rgb = pixelAt(x, y)
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val chroma = maxC - minC

        // Fast skip for neutral white/gray/black clock face pixels.
        if (chroma >= 35) {
          ScreenshotCalibrator.rgbToHsvSimple(r, g, b, hsv)
          val hue = hsv[0]
          val sat = hsv[1]
          val value = hsv[2]

          val isGreen = hue in 82f..168f && sat >= 0.30f && value >= 0.25f
          val isWarmTarget =
            (hue in 14f..68f || hue <= 13f || hue >= 342f) && sat >= 0.38f && value >= 0.35f
          val matchesProfile = targetProfile != null && targetProfile.matchesRgb(r, g, b) && sat >= 0.25f

          if (isGreen) {
            greenCount++
            greenSumX += x
            greenSumY += y
            if (x < greenMinX) greenMinX = x
            if (x > greenMaxX) greenMaxX = x
            if (y > greenMaxY) greenMaxY = y
          } else if (isWarmTarget || matchesProfile) {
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

    val hasGreen = greenCount >= 6
    val hasAccent = accentCount >= 12
    if (!hasGreen && !hasAccent) return null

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
        // Exact center of the green Bullseye segment inside the Orange-Green-Orange arc.
        zoneCenterX = gcx
        zoneCenterY = gcy
        zoneLeftX = minOf(greenMinX, accentMinX)
        zoneRightX = maxOf(greenMaxX, accentMaxX)
        zoneBottomY = maxOf(greenMaxY, accentMaxY)
      } else {
        zoneCenterX = gcx
        zoneCenterY = gcy
        zoneLeftX = greenMinX
        zoneRightX = greenMaxX
        zoneBottomY = greenMaxY
      }
    } else if (hasGreen) {
      zoneCenterX = (greenSumX / greenCount).toInt()
      zoneCenterY = (greenSumY / greenCount).toInt()
      zoneLeftX = greenMinX
      zoneRightX = greenMaxX
      zoneBottomY = greenMaxY
    } else {
      zoneCenterX = (accentMinX + accentMaxX) / 2
      zoneCenterY = (accentSumY / accentCount).toInt()
      zoneLeftX = accentMinX
      zoneRightX = accentMaxX
      zoneBottomY = accentMaxY
    }

    val pivot =
      findContrastPivotBelow(width, height, zoneCenterX, zoneBottomY, pixelAt) ?: return null

    val dx = (zoneCenterX - pivot.first).toFloat()
    val dy = (zoneCenterY - pivot.second).toFloat()
    val clockRadius = sqrt(dx * dx + dy * dy)
    if (clockRadius < width * 0.06f || clockRadius > width * 0.48f) return null

    // Sample background brightness right below the targetPoint (avoiding digits/hand via median).
    val faceBgLum = sampleThemeLuminanceBelowTarget(zoneCenterX, zoneBottomY, width, height, pixelAt)
    val bgType = if (faceBgLum > THEME_LUMINANCE_SPLIT) BackgroundType.LIGHT else BackgroundType.DARK
    val handMode = if (bgType == BackgroundType.LIGHT) HandMode.DARK_HAND else HandMode.LIGHT_HAND
    val sampleRadius = (clockRadius * 0.44f).coerceAtLeast(16f)

    // Keep targetPoint locked exactly on the green Bullseye center for zero-latency pixel triggering.
    return ClockGeometry(
      zoneCenterX = zoneCenterX.coerceIn(0, width - 1),
      zoneCenterY = zoneCenterY.coerceIn(0, height - 1),
      zoneLeftX = zoneLeftX.coerceIn(0, width - 1),
      zoneRightX = zoneRightX.coerceIn(0, width - 1),
      greenPixelCount = greenCount,
      yellowPixelCount = accentCount,
      pivotX = pivot.first,
      pivotY = pivot.second,
      clockRadius = clockRadius,
      sampleRadius = sampleRadius,
      targetAngleDeg = 0f,
      faceBackgroundLum = faceBgLum,
      detectedBackgroundType = bgType,
      detectedHandMode = handMode,
    )
  }

  /**
   * Finds the circular pivot dot straight below the 12 o'clock target using
   * contrast relative to the clock face's own brightness (works for dark AND light clocks).
   */
  private fun findContrastPivotBelow(
    width: Int,
    height: Int,
    zoneCenterX: Int,
    zoneBottomY: Int,
    pixelAt: (x: Int, y: Int) -> Int,
  ): Pair<Int, Int>? {
    // Sample the clock face background brightness right below the "12" label gap
    val bgSamples = mutableListOf<Int>()
    val bgYStart = (zoneBottomY + (height * 0.032f).toInt()).coerceIn(0, height - 1)
    val bgYEnd = (zoneBottomY + (height * 0.12f).toInt()).coerceIn(bgYStart, height - 1)
    val offsetX = (width * 0.055f).toInt().coerceAtLeast(16)
    var sy = bgYStart
    while (sy <= bgYEnd) {
      val lx = (zoneCenterX - offsetX).coerceIn(0, width - 1)
      val rx = (zoneCenterX + offsetX).coerceIn(0, width - 1)
      bgSamples.add(luminance(pixelAt(lx, sy)))
      bgSamples.add(luminance(pixelAt(rx, sy)))
      sy += 4
    }
    bgSamples.sort()
    val faceBgLum = if (bgSamples.isNotEmpty()) bgSamples[bgSamples.size / 2] else 245

    val minY = (zoneBottomY + (height * 0.038f).toInt()).coerceIn(0, height - 1)
    val maxY = (zoneBottomY + (height * 0.155f).toInt()).coerceIn(minY, height - 1)
    val halfBandX = (width * 0.035f).toInt().coerceAtLeast(10)
    val xStart = (zoneCenterX - halfBandX).coerceAtLeast(0)
    val xEnd = (zoneCenterX + halfBandX).coerceAtMost(width - 1)

    val minContrast = 55
    var bestRunStart = -1
    var bestRunEnd = -1
    var inRun = false
    var currentStart = -1

    for (y in minY..maxY) {
      var contrastingCount = 0
      for (x in xStart..xEnd) {
        val lum = luminance(pixelAt(x, y))
        if (abs(lum - faceBgLum) >= minContrast) {
          contrastingCount++
        }
      }

      if (contrastingCount >= 4) {
        if (!inRun) {
          inRun = true
          currentStart = y
        }
      } else if (inRun) {
        inRun = false
        val runEnd = y - 1
        if (runEnd - currentStart + 1 >= 5) {
          bestRunStart = currentStart
          bestRunEnd = runEnd
          break
        }
      }
    }

    if (inRun && bestRunStart == -1 && (maxY - currentStart + 1 >= 5)) {
      bestRunStart = currentStart
      bestRunEnd = maxY
    }

    if (bestRunStart == -1) {
      // Fallback: proportional standard clock center below 12 o'clock target
      val fallbackOffset = (height * 0.077f).toInt()
      return zoneCenterX to (zoneBottomY + fallbackOffset).coerceAtMost(height - 1)
    }

    val pivotTopY: Int
    val pivotBottomY: Int
    val maxPivotHeight = (width * 0.032f).toInt().coerceAtLeast(14)

    if (bestRunStart <= minY + 2 && bestRunEnd - bestRunStart > maxPivotHeight) {
      // Hand is likely pointing straight up (0°), merging with the pivot dot from above.
      // Find the widest contrasting row (the circular pivot bulb is ~2x wider than the hand shaft).
      var widestRow = bestRunStart
      var maxRowWidth = -1
      val searchEnd = minOf(bestRunEnd, (zoneBottomY + (height * 0.11f).toInt()).coerceAtMost(height - 1))
      for (y in bestRunStart..searchEnd) {
        var rowWidth = 0
        for (x in xStart..xEnd) {
          if (abs(luminance(pixelAt(x, y)) - faceBgLum) >= minContrast) {
            rowWidth++
          }
        }
        if (rowWidth > maxRowWidth) {
          maxRowWidth = rowWidth
          widestRow = y
        }
      }
      val halfBulb = maxPivotHeight / 2
      pivotTopY = (widestRow - halfBulb).coerceAtLeast(bestRunStart)
      pivotBottomY = (widestRow + halfBulb).coerceAtMost(bestRunEnd)
    } else {
      pivotTopY = bestRunStart
      pivotBottomY = minOf(bestRunEnd, pivotTopY + maxPivotHeight)
    }

    var sumX = 0L
    var sumY = 0L
    var count = 0
    for (y in pivotTopY..pivotBottomY) {
      for (x in xStart..xEnd) {
        if (abs(luminance(pixelAt(x, y)) - faceBgLum) >= minContrast) {
          sumX += x
          sumY += y
          count++
        }
      }
    }

    return if (count > 0) {
      (sumX / count).toInt() to (sumY / count).toInt()
    } else {
      zoneCenterX to (pivotTopY + pivotBottomY) / 2
    }
  }

  /**
   * Color-independent fallback detector: locates an analog clock face directly
   * by scanning the central screen band for a high-contrast pivot dot surrounded
   * by a smooth uniform circular face.
   */
  private fun detectViaClockCircle(
    width: Int,
    height: Int,
    pixelAt: (x: Int, y: Int) -> Int,
  ): ClockGeometry? {
    val cxStart = (width * 0.42f).toInt()
    val cxEnd = (width * 0.58f).toInt()
    val cyStart = (height * 0.30f).toInt()
    val cyEnd = (height * 0.64f).toInt()
    val step = if (width >= 900) 8 else 4

    val candidateRadii =
      listOf(
        width * 0.14f,
        width * 0.17f,
        width * 0.21f,
        width * 0.25f,
        width * 0.30f,
      )

    var bestScore = 0f
    var bestCx = width / 2
    var bestCy = (height * 0.48f).toInt()
    var bestRadius = width * 0.18f
    var bestFaceLum = 250

    var cy = cyStart
    while (cy <= cyEnd) {
      var cx = cxStart
      while (cx <= cxEnd) {
        val centerLum = luminance(pixelAt(cx, cy))
        for (radius in candidateRadii) {
          val sampleR = radius * 0.44f
          var bgMatches = 0
          var lumSum = 0
          val probes = 12
          for (i in 0 until probes) {
            val rad = (i * 30.0) * (PI / 180.0)
            val px = (cx + sin(rad) * sampleR).toInt().coerceIn(0, width - 1)
            val py = (cy - cos(rad) * sampleR).toInt().coerceIn(0, height - 1)
            val lum = luminance(pixelAt(px, py))
            lumSum += lum
            if (abs(lum - centerLum) >= 70) {
              bgMatches++
            }
          }
          val avgFaceLum = lumSum / probes
          val centerContrast = abs(centerLum - avgFaceLum)
          if (bgMatches >= 9 && centerContrast >= 75) {
            // Confirm circular symmetry: outer rim has contrast ticks/border relative to smooth inner face.
            var rimContrastSum = 0f
            val rimR = radius * 0.96f
            for (i in 0 until 16) {
              val rad = (i * 22.5) * (PI / 180.0)
              val rx = (cx + sin(rad) * rimR).toInt().coerceIn(0, width - 1)
              val ry = (cy - cos(rad) * rimR).toInt().coerceIn(0, height - 1)
              rimContrastSum += abs(luminance(pixelAt(rx, ry)) - avgFaceLum)
            }
            val score = centerContrast * 1.4f + bgMatches * 10f + (rimContrastSum / 16f) * 0.6f
            if (score > bestScore) {
              bestScore = score
              bestCx = cx
              bestCy = cy
              bestRadius = radius
              bestFaceLum = avgFaceLum
            }
          }
        }
        cx += step
      }
      cy += step
    }

    if (bestScore < 180f) return null

    // Refine pivot center cleanly inside a small local patch around (bestCx, bestCy).
    val patch = (width * 0.025f).toInt().coerceAtLeast(8)
    var sumX = 0L
    var sumY = 0L
    var count = 0
    for (y in (bestCy - patch).coerceAtLeast(0)..(bestCy + patch).coerceAtMost(height - 1)) {
      for (x in (bestCx - patch).coerceAtLeast(0)..(bestCx + patch).coerceAtMost(width - 1)) {
        if (abs(luminance(pixelAt(x, y)) - bestFaceLum) >= 65) {
          sumX += x
          sumY += y
          count++
        }
      }
    }
    val pivotX = if (count >= 4) (sumX / count).toInt() else bestCx
    val pivotY = if (count >= 4) (sumY / count).toInt() else bestCy

    val bgType = if (bestFaceLum > THEME_LUMINANCE_SPLIT) BackgroundType.LIGHT else BackgroundType.DARK
    val handMode = if (bgType == BackgroundType.LIGHT) HandMode.DARK_HAND else HandMode.LIGHT_HAND

    return ClockGeometry(
      zoneCenterX = pivotX,
      zoneCenterY = (pivotY - bestRadius).toInt().coerceIn(0, height - 1),
      zoneLeftX = (pivotX - (bestRadius * 0.16f).toInt()).coerceAtLeast(0),
      zoneRightX = (pivotX + (bestRadius * 0.16f).toInt()).coerceAtMost(width - 1),
      greenPixelCount = 0,
      yellowPixelCount = 0,
      pivotX = pivotX,
      pivotY = pivotY,
      clockRadius = bestRadius,
      sampleRadius = (bestRadius * 0.44f).coerceAtLeast(16f),
      targetAngleDeg = 0f,
      faceBackgroundLum = bestFaceLum,
      detectedBackgroundType = bgType,
      detectedHandMode = handMode,
    )
  }

  /**
   * Scans the lower screen band (Y between 75% and 90%) for:
   * 1) The wide green 'Stop' button (highest priority during active rounds).
   * 2) The wide light-blue 'Start' button (before a round begins).
   * Returns the exact center of the detected button.
   */
  internal fun findBottomActionButton(
    width: Int,
    height: Int,
    pixelAt: (x: Int, y: Int) -> Int,
  ): Pair<Int, Int>? {
    val scanTop = (height * 0.75f).toInt().coerceIn(0, height - 1)
    val scanBottom = (height * 0.90f).toInt().coerceIn(scanTop + 1, height)
    val scanLeft = (width * 0.10f).toInt().coerceIn(0, width - 1)
    val scanRight = (width * 0.90f).toInt().coerceIn(scanLeft + 1, width)
    val stepX = if (width >= 900) 8 else 4
    val stepY = if (height >= 1600) 6 else 3

    var greenSumX = 0L
    var greenSumY = 0L
    var greenCount = 0
    var greenMinX = Int.MAX_VALUE
    var greenMaxX = Int.MIN_VALUE

    var blueSumX = 0L
    var blueSumY = 0L
    var blueCount = 0
    var blueMinX = Int.MAX_VALUE
    var blueMaxX = Int.MIN_VALUE

    val hsv = FloatArray(3)
    var y = scanTop
    while (y < scanBottom) {
      var x = scanLeft
      while (x < scanRight) {
        val rgb = pixelAt(x, y)
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        if (maxC - minC >= 30) {
          ScreenshotCalibrator.rgbToHsvSimple(r, g, b, hsv)
          val hue = hsv[0]
          val sat = hsv[1]
          val value = hsv[2]

          // Priority 1: wide green 'Stop' button
          if (hue in 88f..162f && sat >= 0.30f && value >= 0.28f && g > r + 15) {
            greenSumX += x
            greenSumY += y
            greenCount++
            if (x < greenMinX) greenMinX = x
            if (x > greenMaxX) greenMaxX = x
          } else if (b > r + 20 && b > 140 && hue in 185f..240f && sat >= 0.22f && value >= 0.50f) {
            // Priority 2: wide light-blue 'Start' button
            blueSumX += x
            blueSumY += y
            blueCount++
            if (x < blueMinX) blueMinX = x
            if (x > blueMaxX) blueMaxX = x
          }
        }
        x += stepX
      }
      y += stepY
    }

    val minWideSpan = (width * 0.28f).toInt()
    val greenSpan = if (greenCount > 0) greenMaxX - greenMinX else 0
    if (greenCount >= 35 && greenSpan >= minWideSpan) {
      return (greenSumX / greenCount).toInt() to (greenSumY / greenCount).toInt()
    }

    val blueSpan = if (blueCount > 0) blueMaxX - blueMinX else 0
    if (blueCount >= 35 && blueSpan >= minWideSpan) {
      return (blueSumX / blueCount).toInt() to (blueSumY / blueCount).toInt()
    }

    return null
  }

  /**
   * Detects the rotating clock hand's angle using 3-radius contrast ray scanning.
   * Returns **Clock Degrees** in [0, 360) where **0° = straight up (12 o'clock)**,
   * 90° = 3 o'clock, 180° = 6 o'clock, 270° = 9 o'clock.
   *
   * Works automatically on ANY clock background (light/dark/colored) and ANY
   * contrasting hand color (black/white/red/yellow), completely ignoring small
   * static digits like "12", "9", or "3" because a true hand spans all 3 radii.
   */
  fun detectHandAngleDeg(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
    geometry: ClockGeometry,
    threshold: Int = ClickEngineState.DEFAULT_DARK_THRESHOLD,
    handMode: HandMode = HandMode.DARK_HAND,
  ): Float? {
    val limit = buffer.limit()
    return detectHandAngleFromPixels(
      width = width,
      height = height,
      geometry = geometry,
    ) { x, y ->
      val offset = y * rowStride + x * pixelStride
      if (offset >= 0 && offset + 2 < limit) {
        val r = buffer.get(offset).toInt() and 0xFF
        val g = buffer.get(offset + 1).toInt() and 0xFF
        val b = buffer.get(offset + 2).toInt() and 0xFF
        (r shl 16) or (g shl 8) or b
      } else {
        0
      }
    }
  }

  internal fun detectHandAngleFromPixels(
    width: Int,
    height: Int,
    geometry: ClockGeometry,
    pixelAt: (x: Int, y: Int) -> Int,
  ): Float? {
    val samples = 180
    val stepDeg = 2f
    val r1 = (geometry.clockRadius * 0.30f).coerceAtLeast(10f)
    val r2 = (geometry.clockRadius * 0.43f).coerceAtLeast(16f)
    val r3 = (geometry.clockRadius * 0.56f).coerceAtLeast(22f)

    val lum1 = IntArray(samples)
    val lum2 = IntArray(samples)
    val lum3 = IntArray(samples)
    val sortedMid = IntArray(samples)

    for (i in 0 until samples) {
      val rad = (i * stepDeg) * (PI / 180.0)
      val sinA = sin(rad)
      val cosA = cos(rad)

      val x1 = (geometry.pivotX + sinA * r1).toInt().coerceIn(0, width - 1)
      val y1 = (geometry.pivotY - cosA * r1).toInt().coerceIn(0, height - 1)
      val x2 = (geometry.pivotX + sinA * r2).toInt().coerceIn(0, width - 1)
      val y2 = (geometry.pivotY - cosA * r2).toInt().coerceIn(0, height - 1)
      val x3 = (geometry.pivotX + sinA * r3).toInt().coerceIn(0, width - 1)
      val y3 = (geometry.pivotY - cosA * r3).toInt().coerceIn(0, height - 1)

      lum1[i] = luminance(pixelAt(x1, y1))
      lum2[i] = luminance(pixelAt(x2, y2))
      lum3[i] = luminance(pixelAt(x3, y3))
      sortedMid[i] = lum2[i]
    }

    // Median luminance of the middle ring is ALWAYS the clock face background color!
    sortedMid.sort()
    val faceBgLum = sortedMid[samples / 2]

    // Require minimum contrast across ALL THREE radii so small digits/dots are ignored.
    val rayScores = IntArray(samples)
    var maxScore = 0
    for (i in 0 until samples) {
      val c1 = abs(lum1[i] - faceBgLum)
      val c2 = abs(lum2[i] - faceBgLum)
      val c3 = abs(lum3[i] - faceBgLum)
      val minC = minOf(c1, c2, c3)
      rayScores[i] = minC
      if (minC > maxScore) maxScore = minC
    }

    if (maxScore < 42) return null

    // Keep rays that are at least 48% as strong as the strongest hand ray (min 40 contrast).
    val cutoff = maxOf(40, (maxScore * 0.48f).toInt())

    // Pick the strongest contiguous angular cluster (handles 358° -> 0° wrap-around cleanly!).
    val isHit = BooleanArray(samples) { rayScores[it] >= cutoff }
    val hitCountTotal = isHit.count { it }
    if (hitCountTotal == 0 || hitCountTotal > 32) return null

    var sumSin = 0.0
    var sumCos = 0.0
    var totalWeight = 0.0
    for (i in 0 until samples) {
      if (isHit[i]) {
        val rad = (i * stepDeg) * (PI / 180.0)
        val w = rayScores[i].toDouble()
        sumSin += sin(rad) * w
        sumCos += cos(rad) * w
        totalWeight += w
      }
    }

    if (totalWeight <= 0.0) return null

    // Reject scattered noise across opposite sides of the clock face.
    val concentration = sqrt(sumSin * sumSin + sumCos * sumCos) / totalWeight
    if (concentration < 0.72) return null

    // Clock Degrees: 0° = 12 o'clock straight up, 90° = 3, 180° = 6, 270° = 9.
    val clockDeg = (atan2(sumSin, sumCos) * 180.0 / PI).toFloat()
    return normalizeAngleDeg(clockDeg)
  }

  const val THEME_LUMINANCE_SPLIT = 128

  /**
   * Samples background luminance right below the targetPoint (straddling the center
   * so static "12" digits or the moving hand never skew the Light/Dark theme verdict).
   */
  internal fun sampleThemeLuminanceBelowTarget(
    targetX: Int,
    zoneBottomY: Int,
    width: Int,
    height: Int,
    pixelAt: (x: Int, y: Int) -> Int,
  ): Int {
    val samples = mutableListOf<Int>()
    val yStart = (zoneBottomY + (height * 0.025f).toInt()).coerceIn(0, height - 1)
    val yEnd = (zoneBottomY + (height * 0.085f).toInt()).coerceIn(yStart, height - 1)
    val sideOffset = (width * 0.045f).toInt().coerceAtLeast(12)
    val stepY = ((yEnd - yStart) / 6).coerceAtLeast(2)

    var y = yStart
    while (y <= yEnd) {
      val lx = (targetX - sideOffset).coerceIn(0, width - 1)
      val rx = (targetX + sideOffset).coerceIn(0, width - 1)
      val mx = targetX.coerceIn(0, width - 1)
      samples.add(luminance(pixelAt(lx, y)))
      samples.add(luminance(pixelAt(mx, y)))
      samples.add(luminance(pixelAt(rx, y)))
      y += stepY
    }

    if (samples.isEmpty()) return 255
    samples.sort()
    return samples[samples.size / 2]
  }

  /**
   * Returns a safe trigger threshold matching the auto-detected theme/hand polarity:
   * - Light Mode (DARK_HAND): clamps high manual thresholds down to default 80.
   * - Dark Mode (LIGHT_HAND): clamps low manual thresholds up to default 180.
   */
  fun effectiveTriggerThreshold(detectedHandMode: HandMode, configuredThreshold: Int): Int =
    when (detectedHandMode) {
      HandMode.DARK_HAND ->
        if (configuredThreshold > 128) ClickEngineState.DEFAULT_DARK_THRESHOLD
        else configuredThreshold.coerceIn(20, 120)
      HandMode.LIGHT_HAND ->
        if (configuredThreshold < 128) ClickEngineState.DEFAULT_LIGHT_THRESHOLD
        else configuredThreshold.coerceIn(145, 240)
    }

  /**
   * Zero-latency check determining whether the green targetPoint pixel is currently
   * covered by the rotating clock hand.
   * - Light Mode (DARK_HAND): black/dark hand pixel (R, G, B < threshold).
   * - Dark Mode (LIGHT_HAND): white/bright hand pixel (R, G, B > threshold).
   */
  fun isTargetCoveredByHand(
    r: Int,
    g: Int,
    b: Int,
    handMode: HandMode,
    threshold: Int,
  ): Boolean {
    val safeThreshold = effectiveTriggerThreshold(handMode, threshold)
    return ClickEngineState.matchesHandColor(r, g, b, safeThreshold, handMode)
  }

  fun luminance(rgb: Int): Int {
    val r = (rgb shr 16) and 0xFF
    val g = (rgb shr 8) and 0xFF
    val b = rgb and 0xFF
    return (r * 299 + g * 587 + b * 114) / 1000
  }

  /**
   * Computes shortest signed angle difference (toDeg - fromDeg) in (-180, +180].
   */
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

  /**
   * Reusable 1°-resolution trig tables and buffers for zero-allocation 60fps+ scanning.
   */
  private const val FINE_SAMPLES = 360
  private val sinLut = DoubleArray(FINE_SAMPLES) { sin(it * PI / 180.0) }
  private val cosLut = DoubleArray(FINE_SAMPLES) { cos(it * PI / 180.0) }
  private val lumRing1 = IntArray(FINE_SAMPLES)
  private val lumRing2 = IntArray(FINE_SAMPLES)
  private val lumRing3 = IntArray(FINE_SAMPLES)
  private val sortedRingMid = IntArray(FINE_SAMPLES)
  private val fineRayScores = IntArray(FINE_SAMPLES)

  /**
   * High-precision concentric ring hand detector operating inside the user-positioned
   * overlay circle (`cx`, `cy`, `radiusPx`). Scans 360 rays (1° resolution) across
   * 60%–75% of radius R (`0.60R`, `0.675R`, `0.75R`), auto-supporting both Light Mode
   * (dark hand on white face) and Dark Mode (light hand on black face).
   *
   * Returns exact signed angle θ in [-180, +180]:
   *   `Math.toDegrees(Math.atan2(x - cx, cy - y))`
   * where 12 o'clock = 0°, clockwise = +1°..+180°, counter-clockwise = -1°..-180°.
   */
  fun detectHandSignedAngleDeg(
    buffer: ByteBuffer,
    width: Int,
    height: Int,
    pixelStride: Int,
    rowStride: Int,
    cx: Int,
    cy: Int,
    radiusPx: Float,
  ): Float? {
    val limit = buffer.limit()
    return detectHandSignedAngleFromPixels(
      width = width,
      height = height,
      cx = cx,
      cy = cy,
      radiusPx = radiusPx,
    ) { x, y ->
      val offset = y * rowStride + x * pixelStride
      if (offset >= 0 && offset + 2 < limit) {
        val r = buffer.get(offset).toInt() and 0xFF
        val g = buffer.get(offset + 1).toInt() and 0xFF
        val b = buffer.get(offset + 2).toInt() and 0xFF
        (r shl 16) or (g shl 8) or b
      } else {
        0
      }
    }
  }

  internal fun detectHandSignedAngleFromPixels(
    width: Int,
    height: Int,
    cx: Int,
    cy: Int,
    radiusPx: Float,
    pixelAt: (x: Int, y: Int) -> Int,
  ): Float? {
    if (radiusPx < 24f || width < 40 || height < 40) return null

    val r1 = radiusPx * 0.60f
    val r2 = radiusPx * 0.675f
    val r3 = radiusPx * 0.75f

    for (i in 0 until FINE_SAMPLES) {
      val s = sinLut[i]
      val c = cosLut[i]
      val x1 = (cx + s * r1).toInt().coerceIn(0, width - 1)
      val y1 = (cy - c * r1).toInt().coerceIn(0, height - 1)
      val x2 = (cx + s * r2).toInt().coerceIn(0, width - 1)
      val y2 = (cy - c * r2).toInt().coerceIn(0, height - 1)
      val x3 = (cx + s * r3).toInt().coerceIn(0, width - 1)
      val y3 = (cy - c * r3).toInt().coerceIn(0, height - 1)

      lumRing1[i] = luminance(pixelAt(x1, y1))
      lumRing2[i] = luminance(pixelAt(x2, y2))
      lumRing3[i] = luminance(pixelAt(x3, y3))
      sortedRingMid[i] = lumRing2[i]
    }

    // Median luminance of the mid ring = true clock face background brightness (works in Light & Dark Mode).
    sortedRingMid.sort()
    val faceBgLum = sortedRingMid[FINE_SAMPLES / 2]

    // Require contrast across ALL 3 radii (60%, 67.5%, 75%) to reject small digits & faint overlay lines.
    var maxScore = 0
    var peakIdx = -1
    for (i in 0 until FINE_SAMPLES) {
      val c1 = abs(lumRing1[i] - faceBgLum)
      val c2 = abs(lumRing2[i] - faceBgLum)
      val c3 = abs(lumRing3[i] - faceBgLum)
      val score = minOf(c1, c2, c3)
      fineRayScores[i] = score
      if (score > maxScore) {
        maxScore = score
        peakIdx = i
      }
    }

    // Threshold >= 52 reliably ignores semi-transparent overlay centerlines (~35 delta) while catching real hands.
    if (peakIdx < 0 || maxScore < 52) return null

    val cutoff = maxOf(48, (maxScore * 0.50f).toInt())

    // Expand contiguously around the strongest peak (handles 359° -> 0° wrap-around cleanly).
    var sumX = 0.0
    var sumY = 0.0
    var totalWeight = 0.0
    var clusterWidth = 0

    // Include peak first
    val peakW = fineRayScores[peakIdx].toDouble()
    sumX += (cx + sinLut[peakIdx] * r2) * peakW
    sumY += (cy - cosLut[peakIdx] * r2) * peakW
    totalWeight += peakW
    clusterWidth++

    // Expand clockwise (+1°)
    var offset = 1
    while (offset <= 22) {
      val idx = (peakIdx + offset) % FINE_SAMPLES
      val s = fineRayScores[idx]
      if (s < cutoff) break
      val w = s.toDouble()
      sumX += (cx + sinLut[idx] * r2) * w
      sumY += (cy - cosLut[idx] * r2) * w
      totalWeight += w
      clusterWidth++
      offset++
    }

    // Expand counter-clockwise (-1°)
    offset = 1
    while (offset <= 22) {
      val idx = (peakIdx - offset + FINE_SAMPLES) % FINE_SAMPLES
      val s = fineRayScores[idx]
      if (s < cutoff) break
      val w = s.toDouble()
      sumX += (cx + sinLut[idx] * r2) * w
      sumY += (cy - cosLut[idx] * r2) * w
      totalWeight += w
      clusterWidth++
      offset++
    }

    if (totalWeight <= 0.0 || clusterWidth > 36) return null

    val clusterX = sumX / totalWeight
    val clusterY = sumY / totalWeight

    // Exact specified formula: 0° = 12 o'clock, +1°..+180° = CW, -1°..-180° = CCW.
    return Math.toDegrees(atan2(clusterX - cx, cy - clusterY)).toFloat()
  }

  /**
   * Evaluates whether the detected signed angle (adjusted by the user's -5°..+5°
   * predictive offset along the rotation direction) sits inside the trigger window
   * (`-2.5° <= adjustedAngle <= +2.5°`, strictly within ±3° of 0°).
   */
  fun shouldTriggerAtSignedAngle(
    signedAngleDeg: Float,
    direction: RotationDirection,
    angleOffsetDeg: Float,
    toleranceDeg: Float = ClickEngineState.TRIGGER_TOLERANCE_DEG,
  ): Boolean {
    val safeOffset = angleOffsetDeg.coerceIn(-5f, 5f)
    val shifted =
      when (direction) {
        RotationDirection.COUNTER_CLOCKWISE -> signedAngleDeg - safeOffset
        RotationDirection.CLOCKWISE, RotationDirection.UNKNOWN -> signedAngleDeg + safeOffset
      }
    val wrapped = shortestAngleDiffDeg(0f, shifted)
    return wrapped in -toleranceDeg..toleranceDeg
  }
}

/**
 * Tracks the rotating clock hand's signed angular velocity (`+ω` = Clockwise,
 * `-ω` = Counter-Clockwise) in Clock Degrees (0° = 12 o'clock straight up)
 * and predicts the exact instant to tap Marker 2 so the hand stops right at 0°.
 */
class AngularVelocityTracker {
  private var previousTimestampMs: Long = -1L
  private var previousAngleDeg: Float = Float.NaN
  private var previousPredictedOffsetDeg: Float = Float.NaN
  private var smoothedVelocityDegPerSec: Float = 0f

  val currentVelocityDegPerSec: Float
    get() = smoothedVelocityDegPerSec

  val currentDirection: RotationDirection
    get() =
      when {
        smoothedVelocityDegPerSec >= MIN_MOVING_SPEED_DEG_PER_SEC -> RotationDirection.CLOCKWISE
        smoothedVelocityDegPerSec <= -MIN_MOVING_SPEED_DEG_PER_SEC -> RotationDirection.COUNTER_CLOCKWISE
        else -> RotationDirection.UNKNOWN
      }

  fun reset() {
    previousTimestampMs = -1L
    previousAngleDeg = Float.NaN
    previousPredictedOffsetDeg = Float.NaN
    smoothedVelocityDegPerSec = 0f
  }

  fun updateAndShouldTrigger(
    timestampMs: Long,
    currentAngleDeg: Float,
    targetAngleDeg: Float = 0f,
    leadTimeMs: Long,
  ): Boolean {
    if (previousTimestampMs < 0L || previousAngleDeg.isNaN()) {
      previousTimestampMs = timestampMs
      previousAngleDeg = currentAngleDeg
      previousPredictedOffsetDeg =
        ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, currentAngleDeg)
      return false
    }

    val dtMs = timestampMs - previousTimestampMs
    if (dtMs <= 2L) return false
    if (dtMs > 300L) {
      previousTimestampMs = timestampMs
      previousAngleDeg = currentAngleDeg
      smoothedVelocityDegPerSec = 0f
      previousPredictedOffsetDeg =
        ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, currentAngleDeg)
      return false
    }

    val deltaAngle = ClockTargetDetector.shortestAngleDiffDeg(previousAngleDeg, currentAngleDeg)
    val instantVelocity = (deltaAngle / dtMs.toFloat()) * 1000f

    if (abs(instantVelocity) <= 1200f) {
      smoothedVelocityDegPerSec =
        if (abs(smoothedVelocityDegPerSec) < 5f) {
          instantVelocity
        } else {
          smoothedVelocityDegPerSec * 0.42f + instantVelocity * 0.58f
        }
    }

    previousTimestampMs = timestampMs
    previousAngleDeg = currentAngleDeg

    val speed = abs(smoothedVelocityDegPerSec)
    if (speed < MIN_MOVING_SPEED_DEG_PER_SEC) {
      previousPredictedOffsetDeg =
        ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, currentAngleDeg)
      return false
    }

    val leadAngleDeg = smoothedVelocityDegPerSec * (leadTimeMs.coerceIn(0L, 180L) / 1000f)
    val predictedAngleDeg = ClockTargetDetector.normalizeAngleDeg(currentAngleDeg + leadAngleDeg)
    val predictedOffsetDeg =
      ClockTargetDetector.shortestAngleDiffDeg(targetAngleDeg, predictedAngleDeg)

    val crossedTarget =
      if (!previousPredictedOffsetDeg.isNaN()) {
        // Guard against wrap-around discontinuity at opposite side of clock (180°).
        val nearTarget = abs(predictedOffsetDeg) < 65f && abs(previousPredictedOffsetDeg) < 65f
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

    // Dynamic window catch if a frame skips right past 0° (12 o'clock).
    val tightHit =
      abs(predictedOffsetDeg) <= 5.0f &&
        (smoothedVelocityDegPerSec > 0f && predictedOffsetDeg >= -2.5f ||
          smoothedVelocityDegPerSec < 0f && predictedOffsetDeg <= 2.5f)

    previousPredictedOffsetDeg = predictedOffsetDeg
    return crossedTarget || tightHit
  }

  companion object {
    const val MIN_MOVING_SPEED_DEG_PER_SEC = 24f
  }
}

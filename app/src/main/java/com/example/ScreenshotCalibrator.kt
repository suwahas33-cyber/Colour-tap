package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import kotlin.math.abs

/**
 * Result returned by analyzing a game screenshot with [ScreenshotCalibrator].
 */
data class CalibrationResult(
  val backgroundType: BackgroundType,
  val averageBackgroundRgb: Int,
  val handMode: HandMode,
  val recommendedThreshold: Int,
  val targetColorName: String,
  val targetColorArgb: Int,
  val targetProfile: TargetZoneProfile?,
  val detectedCenterX: Int? = null,
  val detectedCenterY: Int? = null,
)

/**
 * Analyzes a user-selected screenshot via Android Bitmap pixel sampling to:
 * 1) Measure average neutral background luminance around the clock face.
 * 2) Choose Light Hand Mode (RGB > 180) on dark backgrounds (< 100) or
 *    Dark Hand Mode (RGB < 80) on light backgrounds (>= 100).
 * 3) Scan the 12 o'clock top-center arc for green, yellow, orange, or red
 *    target zones and save their exact RGB range for Auto 12° Zone detection.
 */
object ScreenshotCalibrator {

  fun analyzeFromUri(context: Context, uri: Uri): CalibrationResult? {
    val resolver = context.contentResolver
    // First pass: inspect dimensions to safely downsample huge screenshots.
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { stream ->
      BitmapFactory.decodeStream(stream, null, boundsOpts)
    } ?: return null

    if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

    var sampleSize = 1
    while (boundsOpts.outWidth / sampleSize > 1280) {
      sampleSize *= 2
    }

    val decodeOpts =
      BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
      }

    val bitmap =
      resolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
      } ?: return null

    return try {
      analyzeBitmap(bitmap)
    } finally {
      bitmap.recycle()
    }
  }

  fun analyzeBitmap(bitmap: Bitmap): CalibrationResult {
    val width = bitmap.width
    val height = bitmap.height
    return analyzePixels(width = width, height = height) { x, y ->
      bitmap.getPixel(x, y)
    }
  }

  /**
   * Pure pixel-sampling implementation decoupled from Bitmap allocation so it
   * can be unit-tested directly on the JVM.
   */
  fun analyzePixels(
    width: Int,
    height: Int,
    pixelAt: (x: Int, y: Int) -> Int,
  ): CalibrationResult {
    val bgStep = if (width >= 600) 4 else 2
    val bgLeft = (width * 0.16f).toInt().coerceIn(0, width - 1)
    val bgRight = (width * 0.84f).toInt().coerceIn(bgLeft + 1, width)
    val bgTop = (height * 0.24f).toInt().coerceIn(0, height - 1)
    val bgBottom = (height * 0.62f).toInt().coerceIn(bgTop + 1, height)

    var bgSumRgb = 0L
    var bgCount = 0
    val hsv = FloatArray(3)

    // Sample neutral (low-saturation) pixels around the clock face to measure true background luminance.
    var y = bgTop
    while (y < bgBottom) {
      var x = bgLeft
      while (x < bgRight) {
        val color = pixelAt(x, y)
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        val chroma = maxC - minC

        // Skip strongly colored target/UI accents so they don't skew background luminance.
        if (chroma <= 45) {
          bgSumRgb += (r + g + b) / 3
          bgCount++
        }
        x += bgStep
      }
      y += bgStep
    }

    val avgBgRgb =
      if (bgCount > 0) {
        (bgSumRgb / bgCount).toInt().coerceIn(0, 255)
      } else {
        // Fallback: sample center pixel if entire image is saturated.
        val c = pixelAt(width / 2, height / 2)
        (((c shr 16) and 0xFF) + ((c shr 8) and 0xFF) + (c and 0xFF)) / 3
      }

    val isDarkBg = avgBgRgb < 100
    val backgroundType = if (isDarkBg) BackgroundType.DARK else BackgroundType.LIGHT
    val handMode = if (isDarkBg) HandMode.LIGHT_HAND else HandMode.DARK_HAND
    val recommendedThreshold =
      if (isDarkBg) {
        // Light hand on dark background: ~RGB > 180
        if (avgBgRgb < 60) 180 else (avgBgRgb + 115).coerceIn(180, 220)
      } else {
        // Dark hand on light background: ~RGB < 80
        if (avgBgRgb > 170) 80 else (avgBgRgb - 45).coerceIn(50, 80)
      }

    // Scan 12 o'clock top-center arc for colored target zones (Green, Yellow, Orange, Red).
    val targetStep = if (width >= 700) 2 else 1
    val tLeft = (width * 0.24f).toInt().coerceIn(0, width - 1)
    val tRight = (width * 0.76f).toInt().coerceIn(tLeft + 1, width)
    val tTop = (height * 0.20f).toInt().coerceIn(0, height - 1)
    val tBottom = (height * 0.56f).toInt().coerceIn(tTop + 1, height)

    val greenBucket = ColorBucket("Green", 0xFF39C852.toInt())
    val yellowBucket = ColorBucket("Yellow", 0xFFFFD52E.toInt())
    val orangeBucket = ColorBucket("Orange", 0xFFFC9B19.toInt())
    val redBucket = ColorBucket("Red", 0xFFFF4747.toInt())

    y = tTop
    while (y < tBottom) {
      var x = tLeft
      while (x < tRight) {
        val color = pixelAt(x, y)
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        rgbToHsvSimple(r, g, b, hsv)

        val hue = hsv[0]
        val sat = hsv[1]
        val value = hsv[2]

        if (sat >= 0.32f && value >= 0.28f) {
          when {
            hue in 82f..168f -> greenBucket.add(x, y, r, g, b)
            hue in 44f..68f -> yellowBucket.add(x, y, r, g, b)
            hue in 15f..43f -> orangeBucket.add(x, y, r, g, b)
            hue <= 14f || hue >= 342f -> redBucket.add(x, y, r, g, b)
          }
        }
        x += targetStep
      }
      y += targetStep
    }

    val buckets = listOf(greenBucket, yellowBucket, orangeBucket, redBucket)
      .filter { it.count >= 6 }
      .sortedByDescending { it.count }

    if (buckets.isEmpty()) {
      return CalibrationResult(
        backgroundType = backgroundType,
        averageBackgroundRgb = avgBgRgb,
        handMode = handMode,
        recommendedThreshold = recommendedThreshold,
        targetColorName = "None detected",
        targetColorArgb = if (isDarkBg) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
        targetProfile = null,
      )
    }

    // Check if top two buckets sit tightly clustered together (e.g., Green + Orange or Green + Yellow at 12 o'clock).
    val primary = buckets.first()
    val secondary =
      buckets.drop(1).firstOrNull { candidate ->
        abs(candidate.centerX - primary.centerX) <= (width * 0.14f).toInt() &&
          abs(candidate.centerY - primary.centerY) <= (height * 0.05f).toInt() &&
          candidate.count >= 8
      }

    // Prefer green as the primary core label when paired with yellow/orange wings.
    val (displayName, profileBucket, centerX, centerY) =
      if (secondary != null) {
        val pairNames =
          listOf(primary, secondary)
            .sortedBy {
              when (it.name) {
                "Green" -> 0
                "Yellow" -> 1
                "Orange" -> 2
                else -> 3
              }
            }
        val combinedName = "${pairNames[0].name} + ${pairNames[1].name}"
        val core = pairNames[0]
        val cx = (core.centerX + (pairNames[1].minX + pairNames[1].maxX) / 2) / 2
        val cy = (core.centerY + pairNames[1].centerY) / 2
        Quad(combinedName, core, cx, cy)
      } else {
        Quad(primary.name, primary, primary.centerX, primary.centerY)
      }

    val pad = 28
    val avgColor =
      (0xFF shl 24) or
        ((profileBucket.avgR and 0xFF) shl 16) or
        ((profileBucket.avgG and 0xFF) shl 8) or
        (profileBucket.avgB and 0xFF)

    val minR = if (secondary != null) minOf(profileBucket.minR, secondary.minR) else profileBucket.minR
    val maxR = if (secondary != null) maxOf(profileBucket.maxR, secondary.maxR) else profileBucket.maxR
    val minG = if (secondary != null) minOf(profileBucket.minG, secondary.minG) else profileBucket.minG
    val maxG = if (secondary != null) maxOf(profileBucket.maxG, secondary.maxG) else profileBucket.maxG
    val minB = if (secondary != null) minOf(profileBucket.minB, secondary.minB) else profileBucket.minB
    val maxB = if (secondary != null) maxOf(profileBucket.maxB, secondary.maxB) else profileBucket.maxB

    val targetProfile =
      TargetZoneProfile(
        colorName = displayName,
        colorArgb = avgColor,
        minR = (minR - pad).coerceIn(0, 255),
        maxR = (maxR + pad).coerceIn(0, 255),
        minG = (minG - pad).coerceIn(0, 255),
        maxG = (maxG + pad).coerceIn(0, 255),
        minB = (minB - pad).coerceIn(0, 255),
        maxB = (maxB + pad).coerceIn(0, 255),
      )

    return CalibrationResult(
      backgroundType = backgroundType,
      averageBackgroundRgb = avgBgRgb,
      handMode = handMode,
      recommendedThreshold = recommendedThreshold,
      targetColorName = displayName,
      targetColorArgb = avgColor,
      targetProfile = targetProfile,
      detectedCenterX = centerX,
      detectedCenterY = centerY,
    )
  }

  /**
   * Pure Kotlin RGB->HSV conversion (hue 0..360, sat 0..1, val 0..1) so unit tests
   * run accurately on the JVM without Robolectric shadows.
   */
  internal fun rgbToHsvSimple(r: Int, g: Int, b: Int, out: FloatArray) {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val max = maxOf(rf, gf, bf)
    val min = minOf(rf, gf, bf)
    val delta = max - min

    val hue =
      when {
        delta <= 0.0001f -> 0f
        max == rf -> 60f * (((gf - bf) / delta) % 6f)
        max == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
      }

    out[0] = if (hue < 0f) hue + 360f else hue
    out[1] = if (max <= 0.0001f) 0f else delta / max
    out[2] = max
  }

  private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

  private class ColorBucket(val name: String, val fallbackArgb: Int) {
    var count: Int = 0
    private var sumX: Long = 0L
    private var sumY: Long = 0L
    private var sumR: Long = 0L
    private var sumG: Long = 0L
    private var sumB: Long = 0L

    var minX: Int = Int.MAX_VALUE
    var maxX: Int = Int.MIN_VALUE
    var minR: Int = 255
    var maxR: Int = 0
    var minG: Int = 255
    var maxG: Int = 0
    var minB: Int = 255
    var maxB: Int = 0

    val centerX: Int
      get() = if (count > 0) (sumX / count).toInt() else 0

    val centerY: Int
      get() = if (count > 0) (sumY / count).toInt() else 0

    val avgR: Int
      get() = if (count > 0) (sumR / count).toInt() else ((fallbackArgb shr 16) and 0xFF)

    val avgG: Int
      get() = if (count > 0) (sumG / count).toInt() else ((fallbackArgb shr 8) and 0xFF)

    val avgB: Int
      get() = if (count > 0) (sumB / count).toInt() else (fallbackArgb and 0xFF)

    fun add(x: Int, y: Int, r: Int, g: Int, b: Int) {
      count++
      sumX += x
      sumY += y
      sumR += r
      sumG += g
      sumB += b
      if (x < minX) minX = x
      if (x > maxX) maxX = x
      if (r < minR) minR = r
      if (r > maxR) maxR = r
      if (g < minG) minG = g
      if (g > maxG) maxG = g
      if (b < minB) minB = b
      if (b > maxB) maxB = b
    }
  }
}

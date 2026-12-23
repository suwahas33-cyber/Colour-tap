package com.example

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockTargetDetectorTest {

  private fun rgb(r: Int, g: Int, b: Int): Int =
    ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

  private fun renderSyntheticClock(
    width: Int,
    height: Int,
    pivotX: Int,
    pivotY: Int,
    radius: Float,
    handAngleClockDeg: Float,
    darkTheme: Boolean,
    includeGreenYellowTarget: Boolean,
  ): (Int, Int) -> Int {
    val bg = if (darkTheme) rgb(18, 22, 28) else rgb(252, 253, 255)
    val hand = if (darkTheme) rgb(248, 248, 248) else rgb(8, 10, 14)
    val rim = if (darkTheme) rgb(90, 100, 118) else rgb(160, 165, 172)
    val green = rgb(90, 185, 69)
    val yellow = rgb(252, 160, 25)
    val rad = handAngleClockDeg * (PI / 180.0)
    val dirX = sin(rad)
    val dirY = -cos(rad)

    return { x, y ->
      val dx = (x - pivotX).toFloat()
      val dy = (y - pivotY).toFloat()
      val dist = kotlin.math.sqrt(dx * dx + dy * dy)
      val proj = dx * dirX + dy * dirY
      val perp = kotlin.math.abs(dx * (-dirY) + dy * dirX)

      when {
        // Optional green+yellow target at 12 o'clock
        includeGreenYellowTarget && kotlin.math.abs(dx) <= 4f && y in (pivotY - radius.toInt() - 10)..(pivotY - radius.toInt() + 14) -> green
        includeGreenYellowTarget && kotlin.math.abs(dx) <= 18f && y in (pivotY - radius.toInt() - 10)..(pivotY - radius.toInt() + 14) -> yellow
        // Pivot dot
        dist <= 9f -> hand
        // Rotating clock hand from center out to 0.85R
        proj in 0f..(radius * 0.85f) && perp <= 3.5f -> hand
        // Clock outer rim
        kotlin.math.abs(dist - radius) <= 2f -> rim
        else -> bg
      }
    }
  }

  @Test
  fun shortestAngleDiff_handlesWrapAround() {
    assertEquals(10f, ClockTargetDetector.shortestAngleDiffDeg(355f, 5f), 0.001f)
    assertEquals(-10f, ClockTargetDetector.shortestAngleDiffDeg(5f, 355f), 0.001f)
    assertEquals(0f, ClockTargetDetector.shortestAngleDiffDeg(0f, 0f), 0.001f)
  }

  @Test
  fun detectClockFace_andHandAngle_lightClockWithGreenYellowTarget() {
    val w = 360
    val h = 780
    val pixels = renderSyntheticClock(w, h, 180, 382, 62f, handAngleClockDeg = 180f, darkTheme = false, includeGreenYellowTarget = true)

    val geo = ClockTargetDetector.detectClockTargetFromPixels(w, h, pixelAt = pixels)
    assertNotNull("Expected clock face to be detected", geo)
    assertEquals(180f, geo!!.pivotX.toFloat(), 8f)
    assertEquals(382f, geo.pivotY.toFloat(), 14f)
    assertEquals(0f, geo.targetAngleDeg, 0.01f)

    // Verify 3-radius hand angle detector at 0°, 90°, 180°, 270°
    for (expected in listOf(0f, 90f, 180f, 270f)) {
      val testPixels = renderSyntheticClock(w, h, 180, 382, 62f, handAngleClockDeg = expected, darkTheme = false, includeGreenYellowTarget = true)
      val detected = ClockTargetDetector.detectHandAngleFromPixels(w, h, geo, testPixels)
      assertNotNull("Expected hand angle $expected to be detected", detected)
      val err = kotlin.math.abs(ClockTargetDetector.shortestAngleDiffDeg(expected, detected!!))
      assertTrue("Angle error too large for $expected: got $detected (err=$err)", err <= 6f)
    }
  }

  @Test
  fun detectClockFace_andHandAngle_darkClockWithoutColoredTarget() {
    val w = 360
    val h = 780
    val pixels = renderSyntheticClock(w, h, 180, 382, 64f, handAngleClockDeg = 45f, darkTheme = true, includeGreenYellowTarget = false)

    val geo = ClockTargetDetector.detectClockTargetFromPixels(w, h, pixelAt = pixels)
    assertNotNull("Expected monochrome dark clock face fallback to lock", geo)
    val detected = ClockTargetDetector.detectHandAngleFromPixels(w, h, geo!!, pixels)
    assertNotNull("Expected white hand on dark clock to be detected", detected)
    val err = kotlin.math.abs(ClockTargetDetector.shortestAngleDiffDeg(45f, detected!!))
    assertTrue("Expected ~45° for dark clock hand, got $detected", err <= 8f)
  }

  @Test
  fun angularTracker_triggersAtZeroDegrees_clockwiseAndCounterClockwise() {
    // Clockwise: 318 -> 324 -> 330 -> 336 -> 342 (+50ms lead @ 360°/s = +18° -> 360° = 0°!)
    val cw = AngularVelocityTracker()
    assertFalse(cw.updateAndShouldTrigger(0L, 318f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(cw.updateAndShouldTrigger(16L, 324f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(cw.updateAndShouldTrigger(32L, 330f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(cw.updateAndShouldTrigger(48L, 336f, targetAngleDeg = 0f, leadTimeMs = 50L))
    val cwHit = cw.updateAndShouldTrigger(64L, 342f, targetAngleDeg = 0f, leadTimeMs = 50L)
    assertTrue("Expected CW predictive stop at 0°", cwHit)
    assertEquals(RotationDirection.CLOCKWISE, cw.currentDirection)

    // Counter-Clockwise: 42 -> 36 -> 30 -> 24 -> 18 (-50ms lead @ -360°/s = -18° -> 0°!)
    val ccw = AngularVelocityTracker()
    assertFalse(ccw.updateAndShouldTrigger(0L, 42f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(ccw.updateAndShouldTrigger(16L, 36f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(ccw.updateAndShouldTrigger(32L, 30f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(ccw.updateAndShouldTrigger(48L, 24f, targetAngleDeg = 0f, leadTimeMs = 50L))
    val ccwHit = ccw.updateAndShouldTrigger(64L, 18f, targetAngleDeg = 0f, leadTimeMs = 50L)
    assertTrue("Expected CCW predictive stop at 0°", ccwHit)
    assertEquals(RotationDirection.COUNTER_CLOCKWISE, ccw.currentDirection)
  }

  @Test
  fun angularTracker_doesNotTriggerWhenStationary() {
    val tracker = AngularVelocityTracker()
    assertFalse(tracker.updateAndShouldTrigger(0L, 359f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(20L, 359.2f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(40L, 359.3f, targetAngleDeg = 0f, leadTimeMs = 50L))
    assertEquals(RotationDirection.UNKNOWN, tracker.currentDirection)
  }

  @Test
  fun detectClockTarget_autoDetectsLightAndDarkThemes_andExactGreenBullseye() {
    val w = 360
    val h = 780
    val greenCenterX = 186 // Intentionally offset from pivot 180 to verify exact green center is used
    val greenCenterY = 320
    val orange = rgb(252, 160, 25)
    val green = rgb(90, 185, 69)

    fun makeFrame(darkTheme: Boolean): (Int, Int) -> Int {
      val bg = if (darkTheme) rgb(18, 22, 28) else rgb(250, 252, 255)
      val hand = if (darkTheme) rgb(248, 248, 248) else rgb(10, 12, 16)
      return { x, y ->
        val dx = x - 180
        val dy = y - 382
        val dist = kotlin.math.sqrt((dx * dx + dy * dy).toFloat())
        when {
          // Asymmetric Orange-Green-Orange arc: green is centered at x=186, y=320
          x in (greenCenterX - 4)..(greenCenterX + 4) && y in (greenCenterY - 6)..(greenCenterY + 6) -> green
          x in 164..198 && y in (greenCenterY - 6)..(greenCenterY + 6) -> orange
          dist <= 8f -> hand
          else -> bg
        }
      }
    }

    val lightGeo = ClockTargetDetector.detectClockTargetFromPixels(w, h, pixelAt = makeFrame(darkTheme = false))
    assertNotNull(lightGeo)
    assertEquals(BackgroundType.LIGHT, lightGeo!!.detectedBackgroundType)
    assertEquals(HandMode.DARK_HAND, lightGeo.detectedHandMode)
    assertTrue("Expected luminance > 128 for Light Mode", lightGeo.faceBackgroundLum > 128)
    assertEquals(greenCenterX.toFloat(), lightGeo.zoneCenterX.toFloat(), 2f)
    assertEquals(greenCenterY.toFloat(), lightGeo.zoneCenterY.toFloat(), 2f)

    val darkGeo = ClockTargetDetector.detectClockTargetFromPixels(w, h, pixelAt = makeFrame(darkTheme = true))
    assertNotNull(darkGeo)
    assertEquals(BackgroundType.DARK, darkGeo!!.detectedBackgroundType)
    assertEquals(HandMode.LIGHT_HAND, darkGeo.detectedHandMode)
    assertTrue("Expected luminance <= 128 for Dark Mode", darkGeo.faceBackgroundLum <= 128)
    assertEquals(greenCenterX.toFloat(), darkGeo.zoneCenterX.toFloat(), 2f)
    assertEquals(greenCenterY.toFloat(), darkGeo.zoneCenterY.toFloat(), 2f)
  }

  @Test
  fun findBottomActionButton_prefersGreenStop_thenFallsBackToLightBlueStart() {
    val w = 360
    val h = 780
    val white = rgb(255, 255, 255)
    val greenStop = rgb(46, 204, 113)
    val blueStart = rgb(135, 196, 250)

    // Wide green Stop button at Y = 82%..87% (center ~658)
    val greenFrame: (Int, Int) -> Int = { x, y ->
      if (x in 54..306 && y in 638..678) greenStop else white
    }
    val stopBtn = ClockTargetDetector.findBottomActionButton(w, h, greenFrame)
    assertNotNull("Expected wide green Stop button to be found", stopBtn)
    assertEquals(180f, stopBtn!!.first.toFloat(), 8f)
    assertEquals(658f, stopBtn.second.toFloat(), 8f)

    // Wide light-blue Start button when no green Stop button exists
    val blueFrame: (Int, Int) -> Int = { x, y ->
      if (x in 54..306 && y in 638..678) blueStart else white
    }
    val startBtn = ClockTargetDetector.findBottomActionButton(w, h, blueFrame)
    assertNotNull("Expected wide light-blue Start button fallback", startBtn)
    assertEquals(180f, startBtn!!.first.toFloat(), 8f)
    assertEquals(658f, startBtn.second.toFloat(), 8f)
  }

  @Test
  fun isTargetCoveredByHand_separatesGreenBullseyeFromBlackAndWhiteHands() {
    // Green Bullseye (90, 185, 69) must NOT trigger in either theme
    assertFalse(ClockTargetDetector.isTargetCoveredByHand(90, 185, 69, HandMode.DARK_HAND, 80))
    assertFalse(ClockTargetDetector.isTargetCoveredByHand(90, 185, 69, HandMode.LIGHT_HAND, 180))

    // Black hand triggers ONLY in Light Mode (DARK_HAND), even if configured threshold was high (180)
    assertTrue(ClockTargetDetector.isTargetCoveredByHand(12, 12, 14, HandMode.DARK_HAND, 180))
    assertFalse(ClockTargetDetector.isTargetCoveredByHand(12, 12, 14, HandMode.LIGHT_HAND, 180))

    // White hand triggers ONLY in Dark Mode (LIGHT_HAND), even if configured threshold was low (80)
    assertTrue(ClockTargetDetector.isTargetCoveredByHand(245, 245, 248, HandMode.LIGHT_HAND, 80))
    assertFalse(ClockTargetDetector.isTargetCoveredByHand(245, 245, 248, HandMode.DARK_HAND, 80))
  }

  @Test
  fun detectHandSignedAngle_returnsExactAtan2SignedDegrees_lightAndDarkModes() {
    val w = 360
    val h = 780
    val cx = 180
    val cy = 382
    val r = 100f

    val testAngles = listOf(0f, 2f, -2f, 45f, 90f, -90f, 135f, -135f)
    for (darkTheme in listOf(false, true)) {
      for (expected in testAngles) {
        val pixels =
          renderSyntheticClock(
            width = w,
            height = h,
            pivotX = cx,
            pivotY = cy,
            radius = r,
            handAngleClockDeg = expected,
            darkTheme = darkTheme,
            includeGreenYellowTarget = true,
          )
        val detected =
          ClockTargetDetector.detectHandSignedAngleFromPixels(w, h, cx, cy, r, pixels)
        assertNotNull("Expected angle $expected (dark=$darkTheme) to be detected", detected)
        val err = kotlin.math.abs(ClockTargetDetector.shortestAngleDiffDeg(expected, detected!!))
        assertTrue(
          "Signed angle error too large for $expected (dark=$darkTheme): got $detected (err=$err)",
          err <= 2.5f,
        )
      }
    }
  }

  @Test
  fun detectHandSignedAngle_ignoresSemiTransparentCenterline() {
    val w = 360
    val h = 780
    val cx = 180
    val cy = 382
    val r = 100f

    // White face with a faint translucent green centerline (blended RGB delta ~34 < 52) and NO real hand.
    val white = rgb(252, 252, 252)
    val faintCenterline = rgb(195, 232, 208)
    val pixels: (Int, Int) -> Int = { x, y ->
      if (kotlin.math.abs(x - cx) <= 1 && y in (cy - r.toInt())..(cy + r.toInt())) faintCenterline
      else white
    }

    val detected = ClockTargetDetector.detectHandSignedAngleFromPixels(w, h, cx, cy, r, pixels)
    assertEquals("Faint centerline alone must not trigger a hand detection", null, detected)
  }

  @Test
  fun shouldTriggerAtSignedAngle_respectsToleranceAndOffset() {
    // Default ±2.5° tolerance at 0° offset
    assertTrue(ClockTargetDetector.shouldTriggerAtSignedAngle(0f, RotationDirection.CLOCKWISE, 0f))
    assertTrue(ClockTargetDetector.shouldTriggerAtSignedAngle(2.4f, RotationDirection.CLOCKWISE, 0f))
    assertTrue(ClockTargetDetector.shouldTriggerAtSignedAngle(-2.4f, RotationDirection.COUNTER_CLOCKWISE, 0f))
    assertFalse(ClockTargetDetector.shouldTriggerAtSignedAngle(3.2f, RotationDirection.CLOCKWISE, 0f))
    assertFalse(ClockTargetDetector.shouldTriggerAtSignedAngle(-3.2f, RotationDirection.COUNTER_CLOCKWISE, 0f))

    // +3° offset fires earlier (CW approaching from -3° -> shifted to 0°; CCW approaching from +3° -> shifted to 0°)
    assertTrue(ClockTargetDetector.shouldTriggerAtSignedAngle(-3.0f, RotationDirection.CLOCKWISE, 3.0f))
    assertTrue(ClockTargetDetector.shouldTriggerAtSignedAngle(3.0f, RotationDirection.COUNTER_CLOCKWISE, 3.0f))
  }
}

package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotCalibratorTest {

  private fun rgb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

  @Test
  fun analyzePixels_lightBackgroundWithGreenOrangeTarget_selectsDarkHandMode() {
    val w = 200
    val h = 400
    val bgColor = rgb(245, 247, 250)
    val green = rgb(90, 185, 69)
    val orange = rgb(252, 160, 25)

    val result =
      ScreenshotCalibrator.analyzePixels(w, h) { x, y ->
        when {
          x in 94..106 && y in 150..170 -> green
          x in 82..118 && y in 150..170 -> orange
          else -> bgColor
        }
      }

    assertEquals(BackgroundType.LIGHT, result.backgroundType)
    assertEquals(HandMode.DARK_HAND, result.handMode)
    assertEquals(80, result.recommendedThreshold)
    assertTrue("Expected green+orange target, got ${result.targetColorName}", result.targetColorName.contains("Green"))
    assertNotNull(result.targetProfile)
    assertTrue(result.targetProfile!!.matchesRgb(90, 185, 69))
  }

  @Test
  fun analyzePixels_darkBackgroundWithRedTarget_selectsLightHandMode() {
    val w = 200
    val h = 400
    val bgColor = rgb(18, 22, 28)
    val red = rgb(235, 50, 50)

    val result =
      ScreenshotCalibrator.analyzePixels(w, h) { x, y ->
        if (x in 86..114 && y in 148..172) red else bgColor
      }

    assertEquals(BackgroundType.DARK, result.backgroundType)
    assertEquals(HandMode.LIGHT_HAND, result.handMode)
    assertEquals(180, result.recommendedThreshold)
    assertEquals("Red", result.targetColorName)
    assertNotNull(result.targetProfile)
    assertTrue(result.targetProfile!!.matchesRgb(235, 50, 50))
  }

  @Test
  fun matchesHandColor_respectsDarkAndLightPolarity() {
    assertTrue(ClickEngineState.matchesHandColor(15, 20, 18, 80, HandMode.DARK_HAND))
    assertFalse(ClickEngineState.matchesHandColor(240, 240, 240, 80, HandMode.DARK_HAND))

    assertTrue(ClickEngineState.matchesHandColor(230, 240, 235, 180, HandMode.LIGHT_HAND))
    assertFalse(ClickEngineState.matchesHandColor(20, 25, 30, 180, HandMode.LIGHT_HAND))
  }
}

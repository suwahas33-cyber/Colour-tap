package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockTargetDetectorTest {

  @Test
  fun shortestAngleDiff_handlesWrapAround() {
    assertEquals(10f, ClockTargetDetector.shortestAngleDiffDeg(355f, 5f), 0.001f)
    assertEquals(-10f, ClockTargetDetector.shortestAngleDiffDeg(5f, 355f), 0.001f)
    assertEquals(0f, ClockTargetDetector.shortestAngleDiffDeg(270f, 270f), 0.001f)
  }

  @Test
  fun angularTracker_triggersBeforeTargetWithLeadTime_clockwise() {
    val tracker = AngularVelocityTracker()
    val target12 = 270f
    // Spinning clockwise at 360 deg/s (6 deg per 16.6ms frame)
    assertFalse(tracker.updateAndShouldTrigger(0L, 228f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(16L, 234f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(32L, 240f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(48L, 246f, target12, leadTimeMs = 50L))
    // At 252° with +50ms lead @ 360°/s -> predicted = 252 + 18 = 270° (dead center!)
    val triggered = tracker.updateAndShouldTrigger(64L, 252f, target12, leadTimeMs = 50L)
    assertTrue("Expected predictive tap trigger right before 12 o'clock", triggered)
  }

  @Test
  fun angularTracker_triggersBeforeTargetWithLeadTime_counterClockwise() {
    val tracker = AngularVelocityTracker()
    val target12 = 270f
    // Spinning counter-clockwise at -360 deg/s
    assertFalse(tracker.updateAndShouldTrigger(0L, 312f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(16L, 306f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(32L, 300f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(48L, 294f, target12, leadTimeMs = 50L))
    // At 288° with 50ms lead @ -360°/s -> predicted = 270°
    val triggered = tracker.updateAndShouldTrigger(64L, 288f, target12, leadTimeMs = 50L)
    assertTrue("Expected predictive tap trigger for counter-clockwise hand", triggered)
  }

  @Test
  fun angularTracker_doesNotTriggerWhenStationary() {
    val tracker = AngularVelocityTracker()
    val target12 = 270f
    assertFalse(tracker.updateAndShouldTrigger(0L, 269f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(20L, 269.1f, target12, leadTimeMs = 50L))
    assertFalse(tracker.updateAndShouldTrigger(40L, 269.2f, target12, leadTimeMs = 50L))
  }
}

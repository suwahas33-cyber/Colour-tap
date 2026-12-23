package com.example

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * AccessibilityService dedicated exclusively to dispatching fast, single-point
 * tap gestures at Marker 2's exact screen coordinates.
 */
class AutoClickAccessibilityService : AccessibilityService() {

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    AutoClickState.updatePermissions(
      overlayGranted = Settings.canDrawOverlays(this),
      accessibilityGranted = true,
    )
    Log.i(TAG, "AutoClickAccessibilityService connected")
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    // No window content or event inspection required; MediaProjection handles pixel sensing.
  }

  override fun onInterrupt() {
    Log.w(TAG, "AutoClickAccessibilityService interrupted")
  }

  override fun onUnbind(intent: android.content.Intent?): Boolean {
    instance = null
    AutoClickState.updatePermissions(
      overlayGranted = Settings.canDrawOverlays(this),
      accessibilityGranted = false,
    )
    Log.i(TAG, "AutoClickAccessibilityService unbound")
    return super.onUnbind(intent)
  }

  override fun onDestroy() {
    instance = null
    AutoClickState.updatePermissions(
      overlayGranted = Settings.canDrawOverlays(this),
      accessibilityGranted = false,
    )
    super.onDestroy()
  }

  /**
   * Dispatches a fast single tap (default 20ms) at exact screen coordinates ([x], [y]).
   */
  fun performTap(
    x: Float,
    y: Float,
    durationMs: Long = ClickEngineState.DEFAULT_TAP_DURATION_MS,
    onCompleted: ((Boolean) -> Unit)? = null,
  ): Boolean {
    if (x < 0f || y < 0f) {
      onCompleted?.invoke(false)
      return false
    }

    val safeDuration = durationMs.coerceIn(10L, 120L)
    val tapPath =
      Path().apply {
        moveTo(x, y)
      }

    val stroke = GestureDescription.StrokeDescription(tapPath, 0L, safeDuration)
    val gesture = GestureDescription.Builder().addStroke(stroke).build()

    val callback =
      object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
          onCompleted?.invoke(true)
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
          onCompleted?.invoke(false)
        }
      }

    return dispatchGesture(gesture, callback, null)
  }

  companion object {
    private const val TAG = "AutoClickA11yService"

    @Volatile var instance: AutoClickAccessibilityService? = null
      private set

    /**
     * Checks both live service binding and Settings.Secure enabled list so the
     * permission badge remains accurate across process restarts.
     */
    fun isEnabled(context: Context): Boolean {
      if (instance != null) return true
      val expectedComponent =
        "${context.packageName}/${AutoClickAccessibilityService::class.java.name}"
      val enabledServices =
        Settings.Secure.getString(
          context.contentResolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false

      val splitter = TextUtils.SimpleStringSplitter(':')
      splitter.setString(enabledServices)
      while (splitter.hasNext()) {
        val component = splitter.next()
        if (component.equals(expectedComponent, ignoreCase = true)) {
          return true
        }
      }
      return false
    }
  }
}

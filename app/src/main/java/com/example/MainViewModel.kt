package com.example

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel exposing live auto-clicker state, screenshot calibration, and safe
 * actions to the Compose UI.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

  val uiState: StateFlow<ClickEngineState> = AutoClickState.state

  init {
    val (w, h) = readScreenDimensions()
    AutoClickState.loadPreferences(application, w, h)
    refreshPermissions()
  }

  fun refreshPermissions() {
    val app = getApplication<Application>()
    val overlayGranted = Settings.canDrawOverlays(app)
    val accessibilityGranted = AutoClickAccessibilityService.isEnabled(app)
    AutoClickState.updatePermissions(
      overlayGranted = overlayGranted,
      accessibilityGranted = accessibilityGranted,
    )
  }

  fun onProjectionGranted(resultCode: Int, data: Intent) {
    AutoClickState.setProjectionToken(resultCode, data)
  }

  fun onProjectionDenied() {
    val app = getApplication<Application>()
    AutoClickState.clearProjectionToken(app.getString(R.string.msg_projection_denied))
  }

  fun calibrateFromScreenshot(uri: Uri) {
    val app = getApplication<Application>()
    AutoClickState.setCalibrating(true)

    viewModelScope.launch {
      val result =
        withContext(Dispatchers.IO) {
          runCatching { ScreenshotCalibrator.analyzeFromUri(app, uri) }.getOrNull()
        }

      AutoClickState.setCalibrating(false)

      if (result == null) {
        AutoClickState.setStatusMessage(app.getString(R.string.msg_calibration_failed))
      } else {
        AutoClickState.applyCalibration(app, result)
        syncRunningServiceParams()
        if (uiState.value.isOverlayActive) {
          FloatingWidgetService.applyResetMarkers(app)
        }
      }
    }
  }

  fun dismissCalibrationSummary() {
    AutoClickState.clearCalibrationSummary()
  }

  fun setDetectionMode(mode: DetectionMode) {
    val app = getApplication<Application>()
    AutoClickState.updateDetectionMode(app, mode)
    syncRunningServiceParams()
  }

  fun setHandMode(mode: HandMode) {
    val app = getApplication<Application>()
    AutoClickState.updateHandMode(app, mode, autoAdjustThreshold = true)
    syncRunningServiceParams()
  }

  fun setLeadTimeMs(leadTimeMs: Long) {
    val app = getApplication<Application>()
    AutoClickState.updateLeadTimeMs(app, leadTimeMs)
    syncRunningServiceParams()
  }

  fun setAngleOffsetDeg(offsetDeg: Float) {
    val app = getApplication<Application>()
    AutoClickState.updateAngleOffsetDeg(app, offsetDeg)
    syncRunningServiceParams()
  }

  fun setThreshold(threshold: Int) {
    val app = getApplication<Application>()
    AutoClickState.updateThreshold(app, threshold)
    syncRunningServiceParams()
  }

  fun setCooldownMs(cooldownMs: Long) {
    val app = getApplication<Application>()
    AutoClickState.updateCooldownMs(app, cooldownMs)
    syncRunningServiceParams()
  }

  fun setTapDurationMs(durationMs: Long) {
    val app = getApplication<Application>()
    AutoClickState.updateTapDurationMs(app, durationMs)
    syncRunningServiceParams()
  }

  fun resetMarkers() {
    val app = getApplication<Application>()
    val (w, h) = readScreenDimensions()
    AutoClickState.resetMarkers(app, w, h)
    if (uiState.value.isOverlayActive) {
      FloatingWidgetService.applyResetMarkers(app)
    }
    AutoClickState.setStatusMessage(app.getString(R.string.msg_markers_reset))
  }

  fun resetTapCount() {
    AutoClickState.resetTapCount()
  }

  fun showMessage(message: String) {
    AutoClickState.setStatusMessage(message)
  }

  fun clearMessage() {
    AutoClickState.setStatusMessage(null)
  }

  private fun syncRunningServiceParams() {
    val app = getApplication<Application>()
    if (uiState.value.isOverlayActive) {
      FloatingWidgetService.syncParams(app)
    }
  }

  private fun readScreenDimensions(): Pair<Int, Int> {
    val app = getApplication<Application>()
    val wm = app.getSystemService(WindowManager::class.java)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val bounds = wm.maximumWindowMetrics.bounds
      bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
    } else {
      val metrics = DisplayMetrics()
      @Suppress("DEPRECATION")
      wm.defaultDisplay.getRealMetrics(metrics)
      metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
    }
  }
}

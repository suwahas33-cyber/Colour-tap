package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainScreen
import com.example.ui.theme.ColorTapTheme

class MainActivity : ComponentActivity() {

  private val viewModel: MainViewModel by viewModels()

  private val overlaySettingsLauncher =
    registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
      viewModel.refreshPermissions()
    }

  private val accessibilitySettingsLauncher =
    registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
      viewModel.refreshPermissions()
    }

  private val projectionLauncher =
    registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      val data = result.data
      if (result.resultCode == Activity.RESULT_OK && data != null) {
        viewModel.onProjectionGranted(result.resultCode, data)
      } else {
        viewModel.onProjectionDenied()
      }
    }

  private val notificationPermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) {
      launchSystemProjectionPrompt()
    }

  // Zero-permission Android Photo Picker for Smart Auto-Calibrate from Screenshot
  private val screenshotPickerLauncher =
    registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.calibrateFromScreenshot(uri)
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
    )

    setContent {
      ColorTapTheme {
        val state by viewModel.uiState.collectAsStateWithLifecycle()

        MainScreen(
          state = state,
          onRequestOverlay = ::openOverlaySettings,
          onRequestAccessibility = ::openAccessibilitySettings,
          onOpenAppInfo = ::openAppInfo,
          onRequestProjection = ::requestMediaProjection,
          onLaunchFloatingControl = ::launchFloatingControl,
          onStopFloatingControl = { FloatingWidgetService.stopOverlay(this) },
          onAutoCalibrateScreenshot = ::pickScreenshotForCalibration,
          onDismissCalibration = viewModel::dismissCalibrationSummary,
          onDetectionModeChange = viewModel::setDetectionMode,
          onHandModeChange = viewModel::setHandMode,
          onLeadTimeChange = viewModel::setLeadTimeMs,
          onAngleOffsetChange = viewModel::setAngleOffsetDeg,
          onThresholdChange = viewModel::setThreshold,
          onCooldownChange = viewModel::setCooldownMs,
          onTapDurationChange = viewModel::setTapDurationMs,
          onResetMarkers = viewModel::resetMarkers,
          onResetTapCount = viewModel::resetTapCount,
          onDismissMessage = viewModel::clearMessage,
        )
      }
    }
  }

  override fun onResume() {
    super.onResume()
    viewModel.refreshPermissions()
  }

  private fun pickScreenshotForCalibration() {
    screenshotPickerLauncher.launch(
      PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
    )
  }

  private fun openOverlaySettings() {
    if (Settings.canDrawOverlays(this)) {
      viewModel.refreshPermissions()
      return
    }
    val intent =
      Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:$packageName"),
      )
    overlaySettingsLauncher.launch(intent)
  }

  private fun openAccessibilitySettings() {
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    accessibilitySettingsLauncher.launch(intent)
  }

  private fun openAppInfo() {
    val intent =
      Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:$packageName"),
      )
    accessibilitySettingsLauncher.launch(intent)
  }

  private fun requestMediaProjection() {
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      launchSystemProjectionPrompt()
    }
  }

  private fun launchSystemProjectionPrompt() {
    val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    projectionLauncher.launch(manager.createScreenCaptureIntent())
  }

  private fun launchFloatingControl() {
    viewModel.refreshPermissions()
    val current = viewModel.uiState.value

    when {
      !current.hasOverlayPermission -> {
        viewModel.showMessage(getString(R.string.msg_overlay_required))
      }
      !current.hasAccessibilityPermission -> {
        viewModel.showMessage(getString(R.string.msg_accessibility_required))
      }
      !current.hasProjectionPermission || AutoClickState.projectionResultData == null -> {
        viewModel.showMessage(getString(R.string.msg_projection_required))
      }
      else -> {
        FloatingWidgetService.startOverlay(this)
        moveTaskToBack(true)
      }
    }
  }
}

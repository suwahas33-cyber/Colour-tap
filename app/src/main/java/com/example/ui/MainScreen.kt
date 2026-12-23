package com.example.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.ClickEngineState
import com.example.DetectionMode
import com.example.HandMode
import com.example.R
import com.example.ui.theme.ArmedEmerald
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SensorRed
import com.example.ui.theme.TapBlue
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer
import kotlin.math.roundToInt

@Composable
fun MainScreen(
  state: ClickEngineState,
  onRequestOverlay: () -> Unit,
  onRequestAccessibility: () -> Unit,
  onOpenAppInfo: () -> Unit,
  onRequestProjection: () -> Unit,
  onLaunchFloatingControl: () -> Unit,
  onStopFloatingControl: () -> Unit,
  onAutoCalibrateScreenshot: () -> Unit,
  onDismissCalibration: () -> Unit,
  onDetectionModeChange: (DetectionMode) -> Unit,
  onHandModeChange: (HandMode) -> Unit,
  onLeadTimeChange: (Long) -> Unit,
  onAngleOffsetChange: (Float) -> Unit,
  onThresholdChange: (Int) -> Unit,
  onCooldownChange: (Long) -> Unit,
  onTapDurationChange: (Long) -> Unit,
  onResetMarkers: () -> Unit,
  onResetTapCount: () -> Unit,
  onDismissMessage: () -> Unit,
) {
  val bgColor = MaterialTheme.colorScheme.background

  Scaffold(
    containerColor = bgColor,
    contentWindowInsets = WindowInsets.safeDrawing,
  ) { innerPadding ->
    Box(
      modifier =
        Modifier.fillMaxSize()
          .background(bgColor)
          .drawBehind {
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors = listOf(TapBlue.copy(alpha = 0.14f), Color.Transparent),
                  center = Offset(size.width * 0.18f, 0f),
                  radius = size.maxDimension * 0.45f,
                ),
              center = Offset(size.width * 0.18f, 0f),
              radius = size.maxDimension * 0.45f,
            )
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors = listOf(SensorRed.copy(alpha = 0.10f), Color.Transparent),
                  center = Offset(size.width * 0.90f, size.height * 0.08f),
                  radius = size.maxDimension * 0.38f,
                ),
              center = Offset(size.width * 0.90f, size.height * 0.08f),
              radius = size.maxDimension * 0.38f,
            )
          }
          .padding(innerPadding),
    ) {
      BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
      ) {
        val isWideScreen = maxWidth >= 760.dp

        if (isWideScreen) {
          Row(
            modifier =
              Modifier.fillMaxSize()
                .widthIn(max = 1120.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .navigationBarsPadding(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.Top,
          ) {
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
              HeaderSection(state)
              StatusBanner(state.statusMessage, onDismissMessage)
              PermissionsCard(
                state = state,
                onRequestOverlay = onRequestOverlay,
                onRequestAccessibility = onRequestAccessibility,
                onOpenAppInfo = onOpenAppInfo,
                onRequestProjection = onRequestProjection,
              )
              LaunchControlButton(
                isOverlayActive = state.isOverlayActive,
                allPermissionsGranted = state.allPermissionsGranted,
                onLaunch = onLaunchFloatingControl,
                onStop = onStopFloatingControl,
              )
            }
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
              TelemetryReadoutCard(
                state = state,
                onResetTapCount = onResetTapCount,
              )
              TuningCard(
                state = state,
                onAutoCalibrateScreenshot = onAutoCalibrateScreenshot,
                onDismissCalibration = onDismissCalibration,
                onDetectionModeChange = onDetectionModeChange,
                onHandModeChange = onHandModeChange,
                onLeadTimeChange = onLeadTimeChange,
                onAngleOffsetChange = onAngleOffsetChange,
                onThresholdChange = onThresholdChange,
                onCooldownChange = onCooldownChange,
                onTapDurationChange = onTapDurationChange,
                onResetMarkers = onResetMarkers,
              )
              AlignmentGuideCard()
            }
          }
        } else {
          Column(
            modifier =
              Modifier.fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
          ) {
            HeaderSection(state)
            StatusBanner(state.statusMessage, onDismissMessage)
            PermissionsCard(
              state = state,
              onRequestOverlay = onRequestOverlay,
              onRequestAccessibility = onRequestAccessibility,
              onOpenAppInfo = onOpenAppInfo,
              onRequestProjection = onRequestProjection,
            )
            LaunchControlButton(
              isOverlayActive = state.isOverlayActive,
              allPermissionsGranted = state.allPermissionsGranted,
              onLaunch = onLaunchFloatingControl,
              onStop = onStopFloatingControl,
            )
            TelemetryReadoutCard(
              state = state,
              onResetTapCount = onResetTapCount,
            )
            TuningCard(
              state = state,
              onAutoCalibrateScreenshot = onAutoCalibrateScreenshot,
              onDismissCalibration = onDismissCalibration,
              onDetectionModeChange = onDetectionModeChange,
              onHandModeChange = onHandModeChange,
              onLeadTimeChange = onLeadTimeChange,
              onAngleOffsetChange = onAngleOffsetChange,
              onThresholdChange = onThresholdChange,
              onCooldownChange = onCooldownChange,
              onTapDurationChange = onTapDurationChange,
              onResetMarkers = onResetMarkers,
            )
            AlignmentGuideCard()
            Spacer(modifier = Modifier.height(12.dp))
          }
        }
      }
    }
  }
}

@Composable
private fun HeaderSection(state: ClickEngineState) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    OpticalEmblem()
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = stringResource(R.string.app_name),
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onBackground,
      )
      Text(
        text = stringResource(R.string.app_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    StatusPill(
      isMonitoring = state.isMonitoring,
      isOverlayActive = state.isOverlayActive,
      allPermissionsGranted = state.allPermissionsGranted,
    )
  }
}

@Composable
private fun StatusBanner(
  message: String?,
  onDismiss: () -> Unit,
) {
  AnimatedVisibility(visible = !message.isNullOrBlank()) {
    Surface(
      shape = MaterialTheme.shapes.medium,
      color = WarningAmberContainer,
      border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.5f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = message.orEmpty(),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Dismiss message",
            tint = WarningAmber,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun PermissionsCard(
  state: ClickEngineState,
  onRequestOverlay: () -> Unit,
  onRequestAccessibility: () -> Unit,
  onOpenAppInfo: () -> Unit,
  onRequestProjection: () -> Unit,
) {
  val grantedCount =
    listOf(
      state.hasOverlayPermission,
      state.hasAccessibilityPermission,
      state.hasProjectionPermission,
    ).count { it }

  SectionCard(
    title = stringResource(R.string.section_permissions),
    trailing = {
      Text(
        text = "$grantedCount / 3",
        style = MaterialTheme.typography.labelMedium,
        color = if (grantedCount == 3) ArmedEmerald else WarningAmber,
      )
    },
  ) {
    PermissionRow(
      icon = Icons.Rounded.Layers,
      title = stringResource(R.string.perm_overlay_title),
      description = stringResource(R.string.perm_overlay_desc),
      isGranted = state.hasOverlayPermission,
      actionLabel = stringResource(R.string.btn_grant),
      grantedActionLabel = null,
      testTag = "grant_overlay_button",
      onClick = onRequestOverlay,
    )
    HorizontalDivider(
      modifier = Modifier.padding(vertical = 12.dp),
      color = HairlineBorder,
    )
    PermissionRow(
      icon = Icons.Rounded.AccessibilityNew,
      title = stringResource(R.string.perm_accessibility_title),
      description = stringResource(R.string.perm_accessibility_desc),
      isGranted = state.hasAccessibilityPermission,
      actionLabel = stringResource(R.string.btn_enable),
      grantedActionLabel = null,
      testTag = "enable_accessibility_button",
      onClick = onRequestAccessibility,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !state.hasAccessibilityPermission) {
      Spacer(modifier = Modifier.height(10.dp))
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = WarningAmberContainer,
        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(12.dp)) {
          Text(
            text = stringResource(R.string.restricted_title),
            style = MaterialTheme.typography.titleSmall,
            color = WarningAmber,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = stringResource(R.string.restricted_steps),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = stringResource(R.string.restricted_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(10.dp))
          OutlinedButton(
            onClick = onOpenAppInfo,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_app_info_button"),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.65f)),
          ) {
            Text(
              text = stringResource(R.string.btn_open_app_info),
              style = MaterialTheme.typography.labelMedium,
              color = WarningAmber,
            )
          }
        }
      }
    }
    HorizontalDivider(
      modifier = Modifier.padding(vertical = 12.dp),
      color = HairlineBorder,
    )
    PermissionRow(
      icon = Icons.Rounded.ScreenshotMonitor,
      title = stringResource(R.string.perm_projection_title),
      description = stringResource(R.string.perm_projection_desc),
      isGranted = state.hasProjectionPermission,
      actionLabel = stringResource(R.string.btn_authorize),
      grantedActionLabel = stringResource(R.string.btn_reauthorize),
      testTag = "request_projection_button",
      onClick = onRequestProjection,
    )
  }
}

@Composable
private fun LaunchControlButton(
  isOverlayActive: Boolean,
  allPermissionsGranted: Boolean,
  onLaunch: () -> Unit,
  onStop: () -> Unit,
) {
  if (isOverlayActive) {
    Button(
      onClick = onStop,
      modifier = Modifier.fillMaxWidth().height(56.dp).testTag("stop_floating_button"),
      shape = RoundedCornerShape(16.dp),
      colors =
        ButtonDefaults.buttonColors(
          containerColor = SensorRed,
          contentColor = Color.White,
        ),
    ) {
      Icon(
        imageVector = Icons.Rounded.Stop,
        contentDescription = null,
        modifier = Modifier.size(22.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = stringResource(R.string.btn_stop_floating),
        style = MaterialTheme.typography.labelLarge,
      )
    }
  } else {
    Button(
      onClick = onLaunch,
      modifier = Modifier.fillMaxWidth().height(56.dp).testTag("launch_floating_button"),
      shape = RoundedCornerShape(16.dp),
      colors =
        ButtonDefaults.buttonColors(
          containerColor = if (allPermissionsGranted) ArmedEmerald else MaterialTheme.colorScheme.surfaceContainerHigh,
          contentColor = if (allPermissionsGranted) Color(0xFF07160D) else MaterialTheme.colorScheme.onSurface,
        ),
    ) {
      Icon(
        imageVector = Icons.Rounded.PlayArrow,
        contentDescription = null,
        modifier = Modifier.size(22.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = stringResource(R.string.btn_launch_floating),
        style = MaterialTheme.typography.labelLarge,
      )
    }
  }
}

@Composable
private fun TuningCard(
  state: ClickEngineState,
  onAutoCalibrateScreenshot: () -> Unit,
  onDismissCalibration: () -> Unit,
  onDetectionModeChange: (DetectionMode) -> Unit,
  onHandModeChange: (HandMode) -> Unit,
  onLeadTimeChange: (Long) -> Unit,
  onAngleOffsetChange: (Float) -> Unit,
  onThresholdChange: (Int) -> Unit,
  onCooldownChange: (Long) -> Unit,
  onTapDurationChange: (Long) -> Unit,
  onResetMarkers: () -> Unit,
) {
  SectionCard(title = stringResource(R.string.section_tuning)) {
    // Smart Auto-Calibrate via Screenshot Button (Zero-permission Photo Picker)
    Button(
      onClick = onAutoCalibrateScreenshot,
      enabled = !state.isCalibrating,
      modifier = Modifier.fillMaxWidth().height(50.dp).testTag("auto_calibrate_button"),
      shape = RoundedCornerShape(14.dp),
      colors =
        ButtonDefaults.buttonColors(
          containerColor = TapBlue,
          contentColor = Color.White,
        ),
    ) {
      if (state.isCalibrating) {
        CircularProgressIndicator(
          modifier = Modifier.size(18.dp),
          strokeWidth = 2.dp,
          color = Color.White,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.btn_calibrating),
          style = MaterialTheme.typography.labelMedium,
        )
      } else {
        Icon(
          imageVector = Icons.Rounded.AutoFixHigh,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = stringResource(R.string.btn_auto_calibrate),
          style = MaterialTheme.typography.labelLarge,
        )
      }
    }

    AnimatedVisibility(visible = state.lastCalibration != null) {
      state.lastCalibration?.let { summary ->
        Column {
          Spacer(modifier = Modifier.height(12.dp))
          CalibrationSummaryBanner(
            summary = summary,
            onDismiss = onDismissCalibration,
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(color = HairlineBorder)
    Spacer(modifier = Modifier.height(14.dp))

    DetectionModeToggle(
      selectedMode = state.detectionMode,
      onModeSelected = onDetectionModeChange,
    )
    Spacer(modifier = Modifier.height(14.dp))

    HandModeToggle(
      selectedHandMode = state.handMode,
      onHandModeSelected = onHandModeChange,
    )
    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(color = HairlineBorder)
    Spacer(modifier = Modifier.height(14.dp))

    if (state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE) {
      val sign = if (state.angleOffsetDeg > 0.05f) "+" else ""
      ParameterSlider(
        label = stringResource(R.string.label_angle_offset),
        valueText = "$sign${"%.1f".format(state.angleOffsetDeg)}°",
        value = state.angleOffsetDeg,
        valueRange = -5f..5f,
        testTag = "angle_offset_slider",
        activeColor = ArmedEmerald,
        onValueChange = { raw ->
          val snapped = ((raw * 2f).roundToInt() / 2f).coerceIn(-5f, 5f)
          onAngleOffsetChange(snapped)
        },
      )
      Text(
        text = stringResource(R.string.label_angle_offset_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(modifier = Modifier.height(14.dp))
    }

    val isLightHand = state.handMode == HandMode.LIGHT_HAND
    ParameterSlider(
      label =
        stringResource(
          if (isLightHand) R.string.label_light_threshold else R.string.label_dark_threshold,
        ),
      valueText = if (isLightHand) "> ${state.darkThreshold}" else "< ${state.darkThreshold}",
      value = state.darkThreshold.toFloat(),
      valueRange = 15f..240f,
      testTag = "threshold_slider",
      activeColor = if (isLightHand) WarningAmber else SensorRed,
      onValueChange = { onThresholdChange(it.roundToInt()) },
    )
    ThresholdSpectrumBar(
      threshold = state.darkThreshold,
      handMode = state.handMode,
    )
    Spacer(modifier = Modifier.height(14.dp))
    ParameterSlider(
      label = stringResource(R.string.label_cooldown),
      valueText = "${state.cooldownMs} ms",
      value = state.cooldownMs.toFloat(),
      valueRange = 100f..2500f,
      testTag = "cooldown_slider",
      activeColor = TapBlue,
      onValueChange = { raw ->
        val snapped = ((raw / 50f).roundToInt() * 50L).coerceIn(100L, 2500L)
        onCooldownChange(snapped)
      },
    )
    Spacer(modifier = Modifier.height(8.dp))
    ParameterSlider(
      label = stringResource(R.string.label_tap_duration),
      valueText = "${state.tapDurationMs} ms",
      value = state.tapDurationMs.toFloat(),
      valueRange = 10f..100f,
      testTag = "tap_duration_slider",
      activeColor = ArmedEmerald,
      onValueChange = { raw ->
        val snapped = ((raw / 5f).roundToInt() * 5L).coerceIn(10L, 100L)
        onTapDurationChange(snapped)
      },
    )
    Spacer(modifier = Modifier.height(10.dp))
    OutlinedButton(
      onClick = onResetMarkers,
      modifier = Modifier.fillMaxWidth().height(48.dp).testTag("reset_markers_button"),
      shape = RoundedCornerShape(12.dp),
      border = BorderStroke(1.dp, HairlineBorder),
    ) {
      Icon(
        imageVector = Icons.Rounded.RestartAlt,
        contentDescription = stringResource(R.string.cd_reset_markers),
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = stringResource(R.string.btn_reset_markers),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
private fun AlignmentGuideCard() {
  SectionCard(title = stringResource(R.string.section_guide)) {
    AlignmentPreviewDiagram()
    Spacer(modifier = Modifier.height(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
      GuideStepRow(
        stepNumber = 1,
        text = stringResource(R.string.guide_step_1),
        accentColor = WarningAmber,
      )
      GuideStepRow(
        stepNumber = 2,
        text = stringResource(R.string.guide_step_2),
        accentColor = SensorRed,
      )
      GuideStepRow(
        stepNumber = 3,
        text = stringResource(R.string.guide_step_3),
        accentColor = TapBlue,
      )
      GuideStepRow(
        stepNumber = 4,
        text = stringResource(R.string.guide_step_4),
        accentColor = ArmedEmerald,
      )
    }
  }
}

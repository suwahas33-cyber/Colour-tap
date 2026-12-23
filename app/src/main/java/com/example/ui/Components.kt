package com.example.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BackgroundType
import com.example.CalibrationSummary
import com.example.ClickEngineState
import com.example.DetectionMode
import com.example.HandMode
import com.example.R
import com.example.RotationDirection
import com.example.ui.theme.ArmedEmerald
import com.example.ui.theme.ArmedEmeraldContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SensorRed
import com.example.ui.theme.TapBlue
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningAmberContainer
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun OpticalEmblem(modifier: Modifier = Modifier) {
  val cd = stringResource(R.string.cd_app_icon)
  Canvas(
    modifier = modifier.size(44.dp).semantics { contentDescription = cd },
  ) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val outerRadius = size.minDimension * 0.36f
    drawCircle(
      color = Color(0xFF1A222D),
      radius = size.minDimension * 0.50f,
    )
    drawCircle(
      color = SensorRed,
      radius = outerRadius,
      style = Stroke(width = size.minDimension * 0.085f),
    )
    val tickInner = size.minDimension * 0.25f
    val tickOuter = size.minDimension * 0.45f
    val strokeW = size.minDimension * 0.065f
    drawLine(SensorRed, Offset(cx, cy - tickOuter), Offset(cx, cy - tickInner), strokeW, StrokeCap.Round)
    drawLine(SensorRed, Offset(cx, cy + tickInner), Offset(cx, cy + tickOuter), strokeW, StrokeCap.Round)
    drawLine(SensorRed, Offset(cx - tickOuter, cy), Offset(cx - tickInner, cy), strokeW, StrokeCap.Round)
    drawLine(SensorRed, Offset(cx + tickInner, cy), Offset(cx + tickOuter, cy), strokeW, StrokeCap.Round)
    drawCircle(
      color = TapBlue,
      radius = size.minDimension * 0.135f,
    )
  }
}

@Composable
fun StatusPill(
  isMonitoring: Boolean,
  isOverlayActive: Boolean,
  allPermissionsGranted: Boolean,
  modifier: Modifier = Modifier,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "pulse")
  val pulseAlpha by
    infiniteTransition.animateFloat(
      initialValue = 0.45f,
      targetValue = 1f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 700),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "pulseAlpha",
    )

  val (label, dotColor, bgColor) =
    when {
      isMonitoring ->
        Triple(
          stringResource(R.string.status_monitoring),
          ArmedEmerald.copy(alpha = pulseAlpha),
          ArmedEmeraldContainer,
        )
      isOverlayActive ->
        Triple(
          stringResource(R.string.status_overlay_active),
          TapBlue,
          MaterialTheme.colorScheme.primaryContainer,
        )
      allPermissionsGranted ->
        Triple(
          stringResource(R.string.status_ready),
          ArmedEmerald,
          ArmedEmeraldContainer,
        )
      else ->
        Triple(
          stringResource(R.string.status_setup_needed),
          WarningAmber,
          WarningAmberContainer,
        )
    }

  val animatedBg by animateColorAsState(bgColor, label = "pillBg")

  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(999.dp),
    color = animatedBg,
    border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f)),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(
        modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor),
      )
      Text(
        text = label.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurface,
        fontWeight = FontWeight.Bold,
      )
    }
  }
}

@Composable
fun SectionCard(
  title: String,
  modifier: Modifier = Modifier,
  trailing: (@Composable () -> Unit)? = null,
  content: @Composable () -> Unit,
) {
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, HairlineBorder),
  ) {
    Column(modifier = Modifier.padding(16.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = title.uppercase(),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailing != null) {
          trailing()
        }
      }
      Spacer(modifier = Modifier.height(14.dp))
      content()
    }
  }
}

@Composable
fun PermissionRow(
  icon: ImageVector,
  title: String,
  description: String,
  isGranted: Boolean,
  actionLabel: String,
  grantedActionLabel: String?,
  testTag: String,
  onClick: () -> Unit,
) {
  val accentColor = if (isGranted) ArmedEmerald else WarningAmber

  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = accentColor.copy(alpha = 0.14f),
      border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = accentColor,
        modifier = Modifier.padding(10.dp).size(22.dp),
      )
    }

    Column(modifier = Modifier.weight(1f)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Icon(
          imageVector = if (isGranted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
          contentDescription = stringResource(R.string.cd_permission_status),
          tint = accentColor,
          modifier = Modifier.size(16.dp),
        )
      }
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    if (isGranted) {
      if (grantedActionLabel != null) {
        OutlinedButton(
          onClick = onClick,
          modifier = Modifier.height(48.dp).testTag(testTag),
          contentPadding = PaddingValues(horizontal = 12.dp),
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, ArmedEmerald.copy(alpha = 0.45f)),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = ArmedEmerald),
        ) {
          Text(
            text = grantedActionLabel,
            style = MaterialTheme.typography.labelMedium,
          )
        }
      } else {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = ArmedEmeraldContainer,
          border = BorderStroke(1.dp, ArmedEmerald.copy(alpha = 0.35f)),
        ) {
          Text(
            text = stringResource(R.string.perm_granted),
            style = MaterialTheme.typography.labelMedium,
            color = ArmedEmerald,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          )
        }
      }
    } else {
      Button(
        onClick = onClick,
        modifier = Modifier.height(48.dp).testTag(testTag),
        contentPadding = PaddingValues(horizontal = 14.dp),
        shape = RoundedCornerShape(12.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = TapBlue,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
      ) {
        Text(
          text = actionLabel,
          style = MaterialTheme.typography.labelMedium,
        )
      }
    }
  }
}

@Composable
fun DetectionModeToggle(
  selectedMode: DetectionMode,
  onModeSelected: (DetectionMode) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(MaterialTheme.colorScheme.surfaceVariant)
          .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
          .padding(4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      ModeChip(
        label = stringResource(R.string.mode_auto_clock),
        selected = selectedMode == DetectionMode.AUTO_CLOCK_ZONE,
        activeColor = ArmedEmerald,
        testTag = "mode_auto_clock_button",
        onClick = { onModeSelected(DetectionMode.AUTO_CLOCK_ZONE) },
        modifier = Modifier.weight(1f),
      )
      ModeChip(
        label = stringResource(R.string.mode_manual_pixel),
        selected = selectedMode == DetectionMode.MANUAL_PIXEL,
        activeColor = TapBlue,
        testTag = "mode_manual_pixel_button",
        onClick = { onModeSelected(DetectionMode.MANUAL_PIXEL) },
        modifier = Modifier.weight(1f),
      )
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text =
        stringResource(
          if (selectedMode == DetectionMode.AUTO_CLOCK_ZONE) R.string.mode_auto_clock_hint
          else R.string.mode_manual_pixel_hint,
        ),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun ModeChip(
  label: String,
  selected: Boolean,
  activeColor: Color,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (selected) {
    Button(
      onClick = onClick,
      modifier = modifier.height(48.dp).testTag(testTag),
      shape = RoundedCornerShape(10.dp),
      contentPadding = PaddingValues(horizontal = 8.dp),
      colors =
        ButtonDefaults.buttonColors(
          containerColor = activeColor.copy(alpha = 0.22f),
          contentColor = activeColor,
        ),
      border = BorderStroke(1.dp, activeColor.copy(alpha = 0.55f)),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
      )
    }
  } else {
    OutlinedButton(
      onClick = onClick,
      modifier = modifier.height(48.dp).testTag(testTag),
      shape = RoundedCornerShape(10.dp),
      contentPadding = PaddingValues(horizontal = 8.dp),
      border = null,
      colors =
        ButtonDefaults.outlinedButtonColors(
          contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun HandModeToggle(
  selectedHandMode: HandMode,
  onHandModeSelected: (HandMode) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxWidth()) {
    Text(
      text = stringResource(R.string.label_hand_mode),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(6.dp))
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(14.dp))
          .background(MaterialTheme.colorScheme.surfaceVariant)
          .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
          .padding(4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      ModeChip(
        label = stringResource(R.string.mode_dark_hand),
        selected = selectedHandMode == HandMode.DARK_HAND,
        activeColor = SensorRed,
        testTag = "mode_dark_hand_button",
        onClick = { onHandModeSelected(HandMode.DARK_HAND) },
        modifier = Modifier.weight(1f),
      )
      ModeChip(
        label = stringResource(R.string.mode_light_hand),
        selected = selectedHandMode == HandMode.LIGHT_HAND,
        activeColor = WarningAmber,
        testTag = "mode_light_hand_button",
        onClick = { onHandModeSelected(HandMode.LIGHT_HAND) },
        modifier = Modifier.weight(1f),
      )
    }
  }
}

@Composable
fun CalibrationSummaryBanner(
  summary: CalibrationSummary,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val bgLabel =
    stringResource(
      if (summary.backgroundType == BackgroundType.DARK) R.string.cal_bg_dark
      else R.string.cal_bg_light,
    )
  val handLabel =
    if (summary.handMode == HandMode.LIGHT_HAND) "Light Hand Mode" else "Dark Hand Mode"
  val thresholdLabel =
    if (summary.handMode == HandMode.LIGHT_HAND) {
      "RGB > ${summary.appliedThreshold}"
    } else {
      "RGB < ${summary.appliedThreshold}"
    }

  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    color = ArmedEmeraldContainer,
    border = BorderStroke(1.dp, ArmedEmerald.copy(alpha = 0.55f)),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.AutoFixHigh,
            contentDescription = null,
            tint = ArmedEmerald,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = stringResource(R.string.cal_summary_title).uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = ArmedEmerald,
          )
        }
        IconButton(onClick = onDismiss) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Dismiss calibration summary",
            tint = ArmedEmerald,
            modifier = Modifier.size(18.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(4.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        SummaryItem(
          label = stringResource(R.string.cal_bg_type),
          value = "$bgLabel (avg ${summary.averageBackgroundRgb})",
          modifier = Modifier.weight(1f),
        )
        SummaryItem(
          label = stringResource(R.string.cal_hand_mode),
          value = handLabel,
          modifier = Modifier.weight(1f),
        )
      }

      Spacer(modifier = Modifier.height(8.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.cal_target_color),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(2.dp))
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Box(
              modifier =
                Modifier.size(11.dp)
                  .clip(CircleShape)
                  .background(Color(summary.targetColorArgb))
                  .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape),
            )
            Text(
              text = summary.targetColorName,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
        SummaryItem(
          label = stringResource(R.string.cal_threshold),
          value = thresholdLabel,
          modifier = Modifier.weight(1f),
        )
      }

      if (!summary.targetRangeText.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
          text = "Saved target range: ${summary.targetRangeText}",
          style = MaterialTheme.typography.labelSmall,
          color = ArmedEmerald.copy(alpha = 0.9f),
        )
      }
    }
  }
}

@Composable
private fun SummaryItem(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
      text = value,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurface,
      fontWeight = FontWeight.SemiBold,
    )
  }
}

@Composable
fun TelemetryReadoutCard(
  state: ClickEngineState,
  onResetTapCount: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val swatchColor =
    if (state.hasSampledColor) {
      Color(state.lastRed ?: 0, state.lastGreen ?: 0, state.lastBlue ?: 0)
    } else {
      MaterialTheme.colorScheme.surfaceVariant
    }

  val rgbLabel =
    if (state.hasSampledColor) {
      "RGB(${state.lastRed}, ${state.lastGreen}, ${state.lastBlue})"
    } else {
      stringResource(R.string.label_awaiting_frame)
    }

  SectionCard(
    title = stringResource(R.string.section_telemetry),
    modifier = modifier,
    trailing = {
      if (state.tapCount > 0) {
        IconButton(
          onClick = onResetTapCount,
          modifier = Modifier.testTag("reset_taps_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = "Reset tap counter",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
          )
        }
      }
    },
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier =
          Modifier.size(44.dp)
            .clip(CircleShape)
            .background(swatchColor)
            .border(
              width = 2.dp,
              color =
                when {
                  !state.hasSampledColor -> HairlineBorder
                  state.isSampleDark -> SensorRed
                  else -> ArmedEmerald
                },
              shape = CircleShape,
            ),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = stringResource(R.string.label_sampled_rgb),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = rgbLabel,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      Column(horizontalAlignment = Alignment.End) {
        Text(
          text = stringResource(R.string.label_taps_fired),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = state.tapCount.toString(),
          style = MaterialTheme.typography.headlineMedium,
          color = if (state.tapCount > 0) ArmedEmerald else MaterialTheme.colorScheme.onSurface,
        )
      }
    }

    if (state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE) {
      Spacer(modifier = Modifier.height(12.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        val diameter = (state.circleRadiusPx * 2f).roundToInt()
        CoordinateBadge(
          label = stringResource(R.string.label_zone_status),
          coords = "${stringResource(R.string.status_zone_locked)} · Ø${diameter}px",
          dotColor = if (state.isMonitoring) ArmedEmerald else WarningAmber,
          dotDescription = "Clock trigger window status",
          modifier = Modifier.weight(1f),
        )
        val angleText =
          state.currentHandAngleDeg?.let { a ->
            val sign = if (a > 0.05f) "+" else ""
            "$sign${"%.1f".format(a)}°"
          } ?: "--.-°"
        val dirText =
          when (state.rotationDirection) {
            RotationDirection.CLOCKWISE -> "CW ↻ ${abs(state.angularSpeedDegPerSec).roundToInt()}°/s"
            RotationDirection.COUNTER_CLOCKWISE -> "CCW ↺ ${abs(state.angularSpeedDegPerSec).roundToInt()}°/s"
            RotationDirection.UNKNOWN -> "IDLE"
          }
        CoordinateBadge(
          label = stringResource(R.string.label_hand_tracking),
          coords = "$angleText · $dirText",
          dotColor = if (state.rotationDirection != RotationDirection.UNKNOWN) ArmedEmerald else TapBlue,
          dotDescription = "Clock hand signed angle and rotation direction",
          modifier = Modifier.weight(1f),
        )
      }
    }

    Spacer(modifier = Modifier.height(12.dp))
    HorizontalDivider(color = HairlineBorder)
    Spacer(modifier = Modifier.height(12.dp))

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      val m1Label =
        if (state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE) {
          "${state.circleCenterX}, ${state.circleCenterY} · Ø${(state.circleRadiusPx * 2f).roundToInt()}"
        } else {
          "${state.marker1X}, ${state.marker1Y}"
        }
      CoordinateBadge(
        label = stringResource(R.string.label_marker_1),
        coords = m1Label,
        dotColor = if (state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE) ArmedEmerald else SensorRed,
        dotDescription = stringResource(R.string.cd_marker_1_badge),
        modifier = Modifier.weight(1f),
      )
      CoordinateBadge(
        label = stringResource(R.string.label_marker_2),
        coords = "${state.marker2X}, ${state.marker2Y}",
        dotColor = TapBlue,
        dotDescription = stringResource(R.string.cd_marker_2_badge),
        modifier = Modifier.weight(1f),
      )
    }
  }
}

@Composable
private fun CoordinateBadge(
  label: String,
  coords: String,
  dotColor: Color,
  dotDescription: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
    border = BorderStroke(1.dp, HairlineBorder),
  ) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Box(
          modifier =
            Modifier.size(9.dp)
              .clip(CircleShape)
              .background(dotColor)
              .semantics { contentDescription = dotDescription },
        )
        Text(
          text = label,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
      }
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = coords,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
fun ParameterSlider(
  label: String,
  valueText: String,
  value: Float,
  valueRange: ClosedFloatingPointRange<Float>,
  testTag: String,
  onValueChange: (Float) -> Unit,
  activeColor: Color = TapBlue,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, HairlineBorder),
      ) {
        Text(
          text = valueText,
          style = MaterialTheme.typography.labelMedium,
          color = activeColor,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
      }
    }
    Slider(
      value = value,
      onValueChange = onValueChange,
      valueRange = valueRange,
      modifier = Modifier.fillMaxWidth().testTag(testTag),
      colors =
        SliderDefaults.colors(
          thumbColor = activeColor,
          activeTrackColor = activeColor,
          inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    )
  }
}

@Composable
fun ThresholdSpectrumBar(
  threshold: Int,
  handMode: HandMode = HandMode.DARK_HAND,
  modifier: Modifier = Modifier,
) {
  val fraction = (threshold / 255f).coerceIn(0f, 1f)
  val isLightHand = handMode == HandMode.LIGHT_HAND
  val accentColor = if (isLightHand) WarningAmber else SensorRed

  Column(modifier = modifier.fillMaxWidth()) {
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .height(10.dp)
          .clip(RoundedCornerShape(999.dp))
          .background(
            Brush.horizontalGradient(
              colors = listOf(Color.Black, Color(0xFF555555), Color.White),
            ),
          )
          .border(1.dp, HairlineBorder, RoundedCornerShape(999.dp)),
    ) {
      Canvas(modifier = Modifier.fillMaxWidth().height(10.dp)) {
        val cutoffX = size.width * fraction
        if (isLightHand) {
          drawRect(
            color = accentColor.copy(alpha = 0.42f),
            topLeft = Offset(cutoffX, 0f),
            size = Size(size.width - cutoffX, size.height),
          )
        } else {
          drawRect(
            color = accentColor.copy(alpha = 0.42f),
            size = Size(cutoffX, size.height),
          )
        }
        drawLine(
          color = accentColor,
          start = Offset(cutoffX, 0f),
          end = Offset(cutoffX, size.height),
          strokeWidth = 3f,
        )
      }
    }
    Spacer(modifier = Modifier.height(4.dp))
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      if (isLightHand) {
        Text(
          text = "Ignores (≤ $threshold)",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "Triggers (> $threshold)",
          style = MaterialTheme.typography.labelSmall,
          color = accentColor,
        )
      } else {
        Text(
          text = "Triggers (< $threshold)",
          style = MaterialTheme.typography.labelSmall,
          color = accentColor,
        )
        Text(
          text = "Ignores (≥ $threshold)",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
fun AlignmentPreviewDiagram(modifier: Modifier = Modifier) {
  Canvas(
    modifier =
      modifier
        .fillMaxWidth()
        .height(148.dp)
        .clip(RoundedCornerShape(14.dp))
        .background(Color(0xFF0C0F14))
        .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp)),
  ) {
    val cx = size.width / 2f
    val clockCy = size.height * 0.40f
    val clockRadius = size.height * 0.30f

    // Miniature clock face
    drawCircle(
      color = Color(0xFFF3F6FA),
      radius = clockRadius,
      center = Offset(cx, clockCy),
    )
    drawCircle(
      color = Color(0xFFD2DAE3),
      radius = clockRadius,
      center = Offset(cx, clockCy),
      style = Stroke(width = 2.dp.toPx()),
    )

    // 12 o'clock green/amber target zone
    drawArc(
      color = Color(0xFFF5A623),
      startAngle = -104f,
      sweepAngle = 28f,
      useCenter = false,
      topLeft = Offset(cx - clockRadius + 4.dp.toPx(), clockCy - clockRadius + 4.dp.toPx()),
      size = Size((clockRadius - 4.dp.toPx()) * 2f, (clockRadius - 4.dp.toPx()) * 2f),
      style = Stroke(width = 8.dp.toPx()),
    )
    drawArc(
      color = Color(0xFF2ECC71),
      startAngle = -96f,
      sweepAngle = 12f,
      useCenter = false,
      topLeft = Offset(cx - clockRadius + 4.dp.toPx(), clockCy - clockRadius + 4.dp.toPx()),
      size = Size((clockRadius - 4.dp.toPx()) * 2f, (clockRadius - 4.dp.toPx()) * 2f),
      style = Stroke(width = 8.dp.toPx()),
    )

    // Rotating black clock hand pointing toward 12 o'clock
    drawCircle(
      color = Color(0xFF0D1117),
      radius = 3.5.dp.toPx(),
      center = Offset(cx, clockCy),
    )
    drawLine(
      color = Color(0xFF0D1117),
      start = Offset(cx, clockCy),
      end = Offset(cx, clockCy - clockRadius + 10.dp.toPx()),
      strokeWidth = 3.dp.toPx(),
      cap = StrokeCap.Round,
    )

    // Marker 1 (Red Ring) placed over the 12 o'clock green target
    val m1Center = Offset(cx, clockCy - clockRadius + 4.dp.toPx())
    drawCircle(
      color = SensorRed,
      radius = 12.dp.toPx(),
      center = m1Center,
      style = Stroke(width = 2.5.dp.toPx()),
    )

    // Dashed trigger link from Marker 1 -> Marker 2
    val stopTop = size.height * 0.77f
    val stopHeight = 24.dp.toPx()
    val stopWidth = size.width * 0.56f
    val m2Center = Offset(cx, stopTop + stopHeight / 2f)

    drawLine(
      color = ArmedEmerald.copy(alpha = 0.55f),
      start = Offset(cx + 18.dp.toPx(), m1Center.y + 4.dp.toPx()),
      end = Offset(cx + 18.dp.toPx(), m2Center.y - 12.dp.toPx()),
      strokeWidth = 1.5.dp.toPx(),
      pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
    )

    // Bottom miniature "Stop" button
    drawRoundRect(
      color = Color(0xFF1F2A3A),
      topLeft = Offset(cx - stopWidth / 2f, stopTop),
      size = Size(stopWidth, stopHeight),
      cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
    )
    drawRoundRect(
      color = TapBlue.copy(alpha = 0.5f),
      topLeft = Offset(cx - stopWidth / 2f, stopTop),
      size = Size(stopWidth, stopHeight),
      cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
      style = Stroke(width = 1.dp.toPx()),
    )

    // Marker 2 (Blue circle) centered over Stop button
    drawCircle(
      color = TapBlue.copy(alpha = 0.35f),
      radius = 12.dp.toPx(),
      center = m2Center,
    )
    drawCircle(
      color = TapBlue,
      radius = 12.dp.toPx(),
      center = m2Center,
      style = Stroke(width = 2.5.dp.toPx()),
    )
    drawCircle(
      color = Color.White,
      radius = 2.5.dp.toPx(),
      center = m2Center,
    )
  }
}

@Composable
fun GuideStepRow(
  stepNumber: Int,
  text: String,
  accentColor: Color,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.Top,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Surface(
      shape = CircleShape,
      color = accentColor.copy(alpha = 0.16f),
      border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
      modifier = Modifier.size(24.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Text(
          text = stepNumber.toString(),
          style = MaterialTheme.typography.labelSmall,
          color = accentColor,
          fontWeight = FontWeight.Bold,
        )
      }
    }
    Text(
      text = text,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.padding(top = 3.dp).weight(1f),
    )
  }
}

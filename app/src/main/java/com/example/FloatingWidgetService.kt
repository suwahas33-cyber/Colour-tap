package com.example

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Foreground service managing the floating control bar, draggable/resizable
 * clock target circle overlay, Marker 2 tap target, and real-time MediaProjection engine.
 */
class FloatingWidgetService : Service() {

  private lateinit var windowManager: WindowManager
  private val mainHandler = Handler(Looper.getMainLooper())

  private var controlBarView: View? = null
  private var controlBarParams: WindowManager.LayoutParams? = null

  private var sensorMarkerView: SensorMarkerView? = null
  private var sensorMarkerParams: WindowManager.LayoutParams? = null

  private var tapMarkerView: TapMarkerView? = null
  private var tapMarkerParams: WindowManager.LayoutParams? = null

  private var clockCircleView: ResizableClockOverlayView? = null
  private var clockCircleParams: WindowManager.LayoutParams? = null

  private var statusTextView: TextView? = null
  private var tapsTextView: TextView? = null
  private var startStopButton: TextView? = null
  private var colorSwatchView: View? = null
  private var circleResizeRow: View? = null
  private var circleSizeSeekBar: SeekBar? = null
  private var circleSizeLabel: TextView? = null
  private var isUpdatingSeekBarProgrammatically: Boolean = false

  private var colorMonitor: ScreenColorMonitor? = null
  private var isMonitoring: Boolean = false
  private var userDraggedMarker2: Boolean = false
  @Volatile private var cachedTapX: Float = 540f
  @Volatile private var cachedTapY: Float = 1966f

  private var screenWidth: Int = 1080
  private var screenHeight: Int = 2400

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    refreshScreenDimensions()
    AutoClickState.loadPreferences(this, screenWidth, screenHeight)
    createNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      shutdownAndStop()
      return START_NOT_STICKY
    }

    if (intent?.action == ACTION_RESET_MARKERS) {
      userDraggedMarker2 = false
      applyMarkerPositionsFromState()
      colorMonitor?.requestZoneRescan()
      return START_STICKY
    }

    if (intent?.action == ACTION_SYNC_PARAMS) {
      syncMonitorParameters()
      updateStatusBadge()
      return START_STICKY
    }

    // MUST call startForeground with mediaProjection type before acquiring MediaProjection.
    startForegroundNotification(isArmed = isMonitoring)

    if (controlBarView == null) {
      setupOverlayViews()
      AutoClickState.setOverlayActive(true)
    }

    if (colorMonitor == null) {
      colorMonitor =
        ScreenColorMonitor(
          context = this,
          onColorSampled = { r, g, b, isDark ->
            AutoClickState.updateSampledColor(r, g, b)
            mainHandler.post { updateLiveColorUi(r, g, b, isDark) }
          },
          onClockZoneLocked = { geometry ->
            AutoClickState.updateClockLock(geometry)
            mainHandler.post { handleClockZoneLocked(geometry) }
          },
          onHandTelemetry = { signedAngleDeg, speedDegPerSec, direction ->
            AutoClickState.updateHandTelemetry(signedAngleDeg, speedDegPerSec, direction)
            mainHandler.post {
              clockCircleView?.updateHandTelemetry(signedAngleDeg, direction)
              updateStatusBadge()
            }
          },
          onTriggerTap = { timestampMs ->
            handleTapTrigger(timestampMs)
          },
          onProjectionStopped = {
            mainHandler.post {
              isMonitoring = false
              AutoClickState.clearProjectionToken(getString(R.string.msg_projection_stopped))
              applyArmedStateToUi(false)
              Toast.makeText(
                this,
                getString(R.string.msg_projection_stopped),
                Toast.LENGTH_SHORT,
              ).show()
            }
          },
        )
    }

    return START_STICKY
  }

  private fun setupOverlayViews() {
    val overlayType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
      } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
      }

    val markerSizePx = dpToPx(SensorMarkerView.MARKER_SIZE_DP)
    val state = AutoClickState.state.value

    // Draggable + Pinch-to-Zoom Circular Target Overlay (0°–180° centerline + ±3° top highlight)
    val circleView = ResizableClockOverlayView(this)
    circleView.setRadiusPx(state.circleRadiusPx)
    val initialWindowSize = circleView.requiredWindowSizePx()
    val circleParams =
      WindowManager.LayoutParams(
        initialWindowSize,
        initialWindowSize,
        overlayType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
          WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = state.circleCenterX - initialWindowSize / 2
        y = state.circleCenterY - initialWindowSize / 2
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
      }
    clockCircleView = circleView
    clockCircleParams = circleParams
    circleView.onCircleChanged = { newRadius, dragDx, dragDy, finished ->
      val currentCenterX = circleParams.x + circleParams.width / 2
      val currentCenterY = circleParams.y + circleParams.height / 2
      val targetCenterX = (currentCenterX + dragDx).roundToInt().coerceIn(40, screenWidth - 40)
      val targetCenterY = (currentCenterY + dragDy).roundToInt().coerceIn(40, screenHeight - 40)
      applyCircleGeometry(targetCenterX, targetCenterY, newRadius, persist = finished, updateSeek = true)
    }
    windowManager.addView(circleView, circleParams)

    // Marker 1 (Target Sensor - Red Ring / Emerald when Auto-Locked)
    val m1View = SensorMarkerView(this)
    val m1Params =
      createMarkerLayoutParams(
        overlayType = overlayType,
        sizePx = markerSizePx,
        x = (state.marker1X - markerSizePx / 2).coerceIn(0, (screenWidth - markerSizePx).coerceAtLeast(0)),
        y = (state.marker1Y - markerSizePx / 2).coerceIn(0, (screenHeight - markerSizePx).coerceAtLeast(0)),
      )
    sensorMarkerView = m1View
    sensorMarkerParams = m1Params
    attachMarkerDragListener(m1View, m1Params) { centerX, centerY ->
      AutoClickState.updateMarker1(this, centerX, centerY, persist = true)
      syncMonitorParameters()
    }
    windowManager.addView(m1View, m1Params)

    // Marker 2 (Tap Point - Blue Circle)
    val m2View = TapMarkerView(this)
    val m2Params =
      createMarkerLayoutParams(
        overlayType = overlayType,
        sizePx = markerSizePx,
        x = (state.marker2X - markerSizePx / 2).coerceIn(0, (screenWidth - markerSizePx).coerceAtLeast(0)),
        y = (state.marker2Y - markerSizePx / 2).coerceIn(0, (screenHeight - markerSizePx).coerceAtLeast(0)),
      )
    tapMarkerView = m2View
    tapMarkerParams = m2Params
    cachedTapX = state.marker2X.toFloat()
    cachedTapY = state.marker2Y.toFloat()
    attachMarkerDragListener(m2View, m2Params) { centerX, centerY ->
      userDraggedMarker2 = true
      cachedTapX = centerX.toFloat()
      cachedTapY = centerY.toFloat()
      AutoClickState.updateMarker2(this, centerX, centerY, persist = true)
    }
    windowManager.addView(m2View, m2Params)

    // Floating Control Bar
    val barView = LayoutInflater.from(this).inflate(R.layout.layout_floating_control, null)
    val barParams =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = dpToPx(16f)
        y = dpToPx(96f)
      }
    controlBarView = barView
    controlBarParams = barParams

    statusTextView = barView.findViewById(R.id.tv_floating_status)
    tapsTextView = barView.findViewById(R.id.tv_floating_taps)
    startStopButton = barView.findViewById(R.id.btn_start_stop)
    colorSwatchView = barView.findViewById(R.id.view_color_swatch)
    circleResizeRow = barView.findViewById(R.id.row_circle_resize)
    circleSizeSeekBar = barView.findViewById(R.id.seek_circle_size)
    circleSizeLabel = barView.findViewById(R.id.tv_circle_size)

    val shrinkBtn = barView.findViewById<View>(R.id.btn_circle_shrink)
    val growBtn = barView.findViewById<View>(R.id.btn_circle_grow)
    val dragHandle = barView.findViewById<View>(R.id.btn_drag_handle)
    attachControlBarDragListener(dragHandle, barView, barParams)

    shrinkBtn.setOnClickListener {
      if (isMonitoring) return@setOnClickListener
      val st = AutoClickState.state.value
      applyCircleGeometry(st.circleCenterX, st.circleCenterY, st.circleRadiusPx - 6f, persist = true, updateSeek = true)
    }
    growBtn.setOnClickListener {
      if (isMonitoring) return@setOnClickListener
      val st = AutoClickState.state.value
      applyCircleGeometry(st.circleCenterX, st.circleCenterY, st.circleRadiusPx + 6f, persist = true, updateSeek = true)
    }

    circleSizeSeekBar?.apply {
      max = (ClickEngineState.MAX_CIRCLE_RADIUS_PX - ClickEngineState.MIN_CIRCLE_RADIUS_PX).toInt()
      progress = (state.circleRadiusPx - ClickEngineState.MIN_CIRCLE_RADIUS_PX).roundToInt().coerceIn(0, max)
      setOnSeekBarChangeListener(
        object : SeekBar.OnSeekBarChangeListener {
          override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            if (!fromUser || isUpdatingSeekBarProgrammatically || isMonitoring) return
            val st = AutoClickState.state.value
            val newRadius = ClickEngineState.MIN_CIRCLE_RADIUS_PX + progress.toFloat()
            applyCircleGeometry(st.circleCenterX, st.circleCenterY, newRadius, persist = false, updateSeek = false)
          }

          override fun onStartTrackingTouch(seekBar: SeekBar?) {}

          override fun onStopTrackingTouch(seekBar: SeekBar?) {
            val st = AutoClickState.state.value
            applyCircleGeometry(st.circleCenterX, st.circleCenterY, st.circleRadiusPx, persist = true, updateSeek = false)
          }
        },
      )
    }
    updateCircleSizeLabel(state.circleRadiusPx)

    startStopButton?.setOnClickListener {
      toggleMonitoring()
    }

    barView.findViewById<View>(R.id.btn_close_overlay).setOnClickListener {
      shutdownAndStop()
    }

    windowManager.addView(barView, barParams)
    updateModeOverlayVisibility()
    applyArmedStateToUi(false)
    updateTapCounterText(AutoClickState.state.value.tapCount)
  }

  private fun applyCircleGeometry(
    centerX: Int,
    centerY: Int,
    radiusPx: Float,
    persist: Boolean,
    updateSeek: Boolean,
  ) {
    val maxR = (screenWidth * 0.48f).coerceAtLeast(120f).coerceAtMost(ClickEngineState.MAX_CIRCLE_RADIUS_PX)
    val safeRadius = radiusPx.coerceIn(ClickEngineState.MIN_CIRCLE_RADIUS_PX, maxR)
    val safeCx = centerX.coerceIn(30, screenWidth - 30)
    val safeCy = centerY.coerceIn(30, screenHeight - 30)

    clockCircleView?.let { v ->
      v.setRadiusPx(safeRadius)
      clockCircleParams?.let { p ->
        val size = v.requiredWindowSizePx()
        p.width = size
        p.height = size
        p.x = safeCx - size / 2
        p.y = safeCy - size / 2
        safeUpdateViewLayout(v, p)
      }
    }

    AutoClickState.updateCircleOverlay(this, safeCx, safeCy, safeRadius, persist = persist)
    updateCircleSizeLabel(safeRadius)
    if (updateSeek) {
      isUpdatingSeekBarProgrammatically = true
      circleSizeSeekBar?.progress =
        (safeRadius - ClickEngineState.MIN_CIRCLE_RADIUS_PX).roundToInt().coerceIn(0, circleSizeSeekBar?.max ?: 460)
      isUpdatingSeekBarProgrammatically = false
    }
    syncMonitorParameters()
  }

  private fun updateCircleSizeLabel(radiusPx: Float) {
    circleSizeLabel?.text = "Ø${(radiusPx * 2f).roundToInt()}"
  }

  private fun updateModeOverlayVisibility() {
    val isAuto = AutoClickState.state.value.detectionMode == DetectionMode.AUTO_CLOCK_ZONE
    clockCircleView?.visibility = if (isAuto) View.VISIBLE else View.GONE
    circleResizeRow?.visibility = if (isAuto) View.VISIBLE else View.GONE
    sensorMarkerView?.visibility = if (isAuto) View.GONE else View.VISIBLE
  }

  private fun createMarkerLayoutParams(
    overlayType: Int,
    sizePx: Int,
    x: Int,
    y: Int,
  ): WindowManager.LayoutParams {
    val flags =
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    return WindowManager.LayoutParams(
      sizePx,
      sizePx,
      overlayType,
      flags,
      PixelFormat.TRANSLUCENT,
    ).apply {
      gravity = Gravity.TOP or Gravity.START
      this.x = x
      this.y = y
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        layoutInDisplayCutoutMode =
          WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
      }
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun attachMarkerDragListener(
    view: View,
    params: WindowManager.LayoutParams,
    onCenterUpdated: (centerX: Int, centerY: Int) -> Unit,
  ) {
    var initialX = 0
    var initialY = 0
    var initialTouchX = 0f
    var initialTouchY = 0f

    view.setOnTouchListener { _, event ->
      if (isMonitoring) return@setOnTouchListener false

      when (event.action) {
        MotionEvent.ACTION_DOWN -> {
          initialX = params.x
          initialY = params.y
          initialTouchX = event.rawX
          initialTouchY = event.rawY
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val newX = (initialX + (event.rawX - initialTouchX)).toInt()
          val newY = (initialY + (event.rawY - initialTouchY)).toInt()
          params.x = newX.coerceIn(-view.width / 4, (screenWidth - view.width * 3 / 4).coerceAtLeast(0))
          params.y = newY.coerceIn(-view.height / 4, (screenHeight - view.height * 3 / 4).coerceAtLeast(0))
          safeUpdateViewLayout(view, params)
          true
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
          val center = getViewScreenCenter(view, params)
          onCenterUpdated(center.first, center.second)
          true
        }
        else -> false
      }
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun attachControlBarDragListener(
    handle: View,
    barView: View,
    params: WindowManager.LayoutParams,
  ) {
    var initialX = 0
    var initialY = 0
    var initialTouchX = 0f
    var initialTouchY = 0f

    handle.setOnTouchListener { _, event ->
      when (event.action) {
        MotionEvent.ACTION_DOWN -> {
          initialX = params.x
          initialY = params.y
          initialTouchX = event.rawX
          initialTouchY = event.rawY
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val dx = event.rawX - initialTouchX
          val dy = event.rawY - initialTouchY
          if (abs(dx) > 1f || abs(dy) > 1f) {
            params.x = (initialX + dx).toInt().coerceIn(0, (screenWidth - barView.width).coerceAtLeast(0))
            params.y = (initialY + dy).toInt().coerceIn(0, (screenHeight - barView.height).coerceAtLeast(0))
            safeUpdateViewLayout(barView, params)
          }
          true
        }
        else -> false
      }
    }
  }

  private fun toggleMonitoring() {
    if (isMonitoring) {
      stopMonitoring()
    } else {
      startMonitoring()
    }
  }

  private fun startMonitoring() {
    if (!AutoClickAccessibilityService.isEnabled(this) || AutoClickAccessibilityService.instance == null) {
      val msg = getString(R.string.msg_accessibility_required)
      AutoClickState.setStatusMessage(msg)
      Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
      return
    }

    val monitor = colorMonitor ?: return
    if (!monitor.isSessionActive) {
      val code = AutoClickState.projectionResultCode
      val data = AutoClickState.projectionResultData
      if (code == null || data == null) {
        val msg = getString(R.string.msg_projection_required)
        AutoClickState.setStatusMessage(msg)
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        return
      }

      startForegroundNotification(isArmed = false)
      val started = monitor.startSession(code, data)
      if (!started) {
        val msg = getString(R.string.msg_projection_required)
        AutoClickState.clearProjectionToken(msg)
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        return
      }
    }

    // Lock in exact current screen coordinates before flipping markers to pass-through mode.
    val m1Center =
      sensorMarkerView?.let { v ->
        sensorMarkerParams?.let { p -> getViewScreenCenter(v, p) }
      }
    val m2Center =
      tapMarkerView?.let { v ->
        tapMarkerParams?.let { p -> getViewScreenCenter(v, p) }
      }

    if (m1Center != null) {
      AutoClickState.updateMarker1(this, m1Center.first, m1Center.second, persist = true)
    }
    if (m2Center != null) {
      cachedTapX = m2Center.first.toFloat()
      cachedTapY = m2Center.second.toFloat()
      AutoClickState.updateMarker2(this, m2Center.first, m2Center.second, persist = true)
    }

    syncMonitorParameters()
    isMonitoring = true
    monitor.setSampling(true)
    AutoClickState.setMonitoring(true)
    applyArmedStateToUi(true)
    startForegroundNotification(isArmed = true)
  }

  private fun stopMonitoring() {
    isMonitoring = false
    colorMonitor?.setSampling(false)
    AutoClickState.setMonitoring(false)
    applyArmedStateToUi(false)
    startForegroundNotification(isArmed = false)
  }

  private fun syncMonitorParameters() {
    val state = AutoClickState.state.value
    colorMonitor?.updateParameters(
      mode = state.detectionMode,
      handMode = state.handMode,
      targetProfile = state.targetZoneProfile,
      x = state.marker1X,
      y = state.marker1Y,
      circleCx = state.circleCenterX,
      circleCy = state.circleCenterY,
      circleRadius = state.circleRadiusPx,
      angleOffsetDeg = state.angleOffsetDeg,
      threshold = state.darkThreshold,
      cooldownMs = state.cooldownMs,
      leadTimeMs = state.leadTimeMs,
    )
    updateModeOverlayVisibility()
    sensorMarkerView?.isAutoLocked =
      state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE && state.isZoneLocked
  }

  private fun handleClockZoneLocked(geometry: ClockGeometry?) {
    if (geometry == null) {
      sensorMarkerView?.isAutoLocked = false
      updateStatusBadge()
      return
    }
    applyCircleGeometry(geometry.pivotX, geometry.pivotY, geometry.clockRadius, persist = true, updateSeek = true)
    updateStatusBadge()
  }

  private fun handleTapTrigger(timestampMs: Long) {
    val state = AutoClickState.state.value
    val service = AutoClickAccessibilityService.instance ?: return

    // ZERO-LATENCY DISPATCH: fire GestureDescription immediately on the calling ImageReader thread.
    val dispatched =
      service.performTap(
        x = cachedTapX,
        y = cachedTapY,
        durationMs = state.tapDurationMs,
      )

    if (dispatched) {
      AutoClickState.recordTap(timestampMs)
      mainHandler.post {
        tapMarkerView?.triggerTapPulse()
        clockCircleView?.triggerHitPulse()
        updateTapCounterText(AutoClickState.state.value.tapCount)
      }
    }
  }

  private fun applyArmedStateToUi(armed: Boolean) {
    // Set FLAG_NOT_TOUCHABLE on markers & circle when armed so dispatchGesture taps
    // pass straight through to the game's Stop button underneath!
    updateMarkerTouchability(sensorMarkerView, sensorMarkerParams, touchable = !armed)
    updateMarkerTouchability(tapMarkerView, tapMarkerParams, touchable = !armed)
    updateMarkerTouchability(clockCircleView, clockCircleParams, touchable = !armed)
    sensorMarkerView?.isArmed = armed
    tapMarkerView?.isArmed = armed
    clockCircleView?.isArmed = armed
    circleSizeSeekBar?.isEnabled = !armed
    if (!armed) {
      sensorMarkerView?.isAutoLocked = false
      clockCircleView?.updateHandTelemetry(null, RotationDirection.UNKNOWN)
    }

    updateStatusBadge()

    startStopButton?.apply {
      text = getString(if (armed) R.string.btn_stop else R.string.btn_start)
      setBackgroundResource(if (armed) R.drawable.bg_btn_stop else R.drawable.bg_btn_start)
      setTextColor(Color.parseColor(if (armed) "#FFFFFFFF" else "#FF08140C"))
    }
  }

  private fun updateStatusBadge() {
    val state = AutoClickState.state.value
    val textView = statusTextView ?: return

    val (text, colorHex) =
      when {
        !isMonitoring && state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE ->
          "Ø${(state.circleRadiusPx * 2f).roundToInt()} · 0°" to "#FFF0F4F8"
        !isMonitoring ->
          getString(R.string.floating_status_idle) to "#FFF0F4F8"
        state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE && state.currentHandAngleDeg != null -> {
          val a = state.currentHandAngleDeg
          val sign = if (a > 0.05f) "+" else ""
          val dir =
            when (state.rotationDirection) {
              RotationDirection.CLOCKWISE -> "CW ↻"
              RotationDirection.COUNTER_CLOCKWISE -> "CCW ↺"
              RotationDirection.UNKNOWN -> "0°"
            }
          "$dir $sign${"%.1f".format(a)}°" to if (abs(a) <= 3.0f) "#FF2ECC71" else "#FF2F81F7"
        }
        state.detectionMode == DetectionMode.AUTO_CLOCK_ZONE ->
          getString(R.string.floating_status_scanning) to "#FFF5A623"
        else ->
          getString(R.string.floating_status_armed) to "#FF2ECC71"
      }

    textView.text = text
    textView.setTextColor(Color.parseColor(colorHex))
  }

  private fun updateMarkerTouchability(
    view: View?,
    params: WindowManager.LayoutParams?,
    touchable: Boolean,
  ) {
    if (view == null || params == null) return
    params.flags =
      if (touchable) {
        params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
      } else {
        params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
      }
    safeUpdateViewLayout(view, params)
  }

  private fun applyMarkerPositionsFromState() {
    val state = AutoClickState.state.value
    val markerSizePx = dpToPx(SensorMarkerView.MARKER_SIZE_DP)

    sensorMarkerView?.let { v ->
      sensorMarkerParams?.let { p ->
        p.x = (state.marker1X - markerSizePx / 2).coerceIn(0, (screenWidth - markerSizePx).coerceAtLeast(0))
        p.y = (state.marker1Y - markerSizePx / 2).coerceIn(0, (screenHeight - markerSizePx).coerceAtLeast(0))
        safeUpdateViewLayout(v, p)
      }
    }
    tapMarkerView?.let { v ->
      tapMarkerParams?.let { p ->
        p.x = (state.marker2X - markerSizePx / 2).coerceIn(0, (screenWidth - markerSizePx).coerceAtLeast(0))
        p.y = (state.marker2Y - markerSizePx / 2).coerceIn(0, (screenHeight - markerSizePx).coerceAtLeast(0))
        safeUpdateViewLayout(v, p)
      }
    }
    cachedTapX = state.marker2X.toFloat()
    cachedTapY = state.marker2Y.toFloat()
    applyCircleGeometry(state.circleCenterX, state.circleCenterY, state.circleRadiusPx, persist = false, updateSeek = true)
  }

  private fun updateLiveColorUi(r: Int, g: Int, b: Int, isDark: Boolean) {
    val swatch = colorSwatchView ?: return
    val drawable =
      GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.rgb(r, g, b))
        setStroke(
          dpToPx(1.5f),
          if (isDark) Color.parseColor("#FFFF4D4F") else Color.parseColor("#FF2ECC71"),
        )
      }
    swatch.background = drawable
  }

  private fun updateTapCounterText(count: Int) {
    tapsTextView?.text = if (count == 1) "1 tap" else "$count taps"
  }

  private fun getViewScreenCenter(view: View, params: WindowManager.LayoutParams): Pair<Int, Int> {
    val location = IntArray(2)
    view.getLocationOnScreen(location)
    val w = if (view.width > 0) view.width else params.width
    val h = if (view.height > 0) view.height else params.height
    return (location[0] + w / 2) to (location[1] + h / 2)
  }

  private fun safeUpdateViewLayout(view: View, params: WindowManager.LayoutParams) {
    try {
      windowManager.updateViewLayout(view, params)
    } catch (_: IllegalArgumentException) {}
  }

  private fun removeOverlayView(view: View?) {
    if (view == null) return
    try {
      windowManager.removeView(view)
    } catch (_: IllegalArgumentException) {}
  }

  private fun startForegroundNotification(isArmed: Boolean) {
    val notification = buildNotification(isArmed)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }

  private fun buildNotification(isArmed: Boolean): Notification {
    val openAppIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

    val stopIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, FloatingWidgetService::class.java).apply { action = ACTION_STOP },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )

    val title =
      getString(if (isArmed) R.string.notification_title_armed else R.string.notification_title_running)
    val text =
      getString(if (isArmed) R.string.notification_text_armed else R.string.notification_text_running)

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(title)
      .setContentText(text)
      .setOngoing(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setContentIntent(openAppIntent)
      .addAction(0, getString(R.string.notification_action_close), stopIntent)
      .build()
  }

  private fun createNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java)
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          getString(R.string.notification_channel_name),
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = getString(R.string.notification_channel_description)
          setShowBadge(false)
        }
      manager.createNotificationChannel(channel)
    }
  }

  private fun shutdownAndStop() {
    isMonitoring = false
    colorMonitor?.release()
    colorMonitor = null

    removeOverlayView(controlBarView)
    removeOverlayView(sensorMarkerView)
    removeOverlayView(tapMarkerView)
    removeOverlayView(clockCircleView)
    controlBarView = null
    sensorMarkerView = null
    tapMarkerView = null
    clockCircleView = null

    AutoClickState.setOverlayActive(false)
    AutoClickState.clearProjectionToken()

    stopForeground(STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  override fun onDestroy() {
    colorMonitor?.release()
    colorMonitor = null
    removeOverlayView(controlBarView)
    removeOverlayView(sensorMarkerView)
    removeOverlayView(tapMarkerView)
    removeOverlayView(clockCircleView)
    controlBarView = null
    sensorMarkerView = null
    tapMarkerView = null
    clockCircleView = null
    AutoClickState.setOverlayActive(false)
    super.onDestroy()
  }

  private fun refreshScreenDimensions() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val bounds = windowManager.maximumWindowMetrics.bounds
      screenWidth = bounds.width().coerceAtLeast(1)
      screenHeight = bounds.height().coerceAtLeast(1)
    } else {
      val metrics = DisplayMetrics()
      @Suppress("DEPRECATION")
      windowManager.defaultDisplay.getRealMetrics(metrics)
      screenWidth = metrics.widthPixels.coerceAtLeast(1)
      screenHeight = metrics.heightPixels.coerceAtLeast(1)
    }
  }

  private fun dpToPx(dp: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics).toInt()

  companion object {
    const val CHANNEL_ID = "colortap_monitor_channel"
    const val NOTIFICATION_ID = 4201
    const val ACTION_START = "com.example.action.START_OVERLAY"
    const val ACTION_STOP = "com.example.action.STOP_OVERLAY"
    const val ACTION_RESET_MARKERS = "com.example.action.RESET_MARKERS"
    const val ACTION_SYNC_PARAMS = "com.example.action.SYNC_PARAMS"

    fun startOverlay(context: Context) {
      val intent = Intent(context, FloatingWidgetService::class.java).apply { action = ACTION_START }
      ContextCompat.startForegroundService(context, intent)
    }

    fun stopOverlay(context: Context) {
      val intent = Intent(context, FloatingWidgetService::class.java).apply { action = ACTION_STOP }
      context.startService(intent)
    }

    fun applyResetMarkers(context: Context) {
      val intent =
        Intent(context, FloatingWidgetService::class.java).apply { action = ACTION_RESET_MARKERS }
      context.startService(intent)
    }

    fun syncParams(context: Context) {
      val intent =
        Intent(context, FloatingWidgetService::class.java).apply { action = ACTION_SYNC_PARAMS }
      context.startService(intent)
    }
  }
}

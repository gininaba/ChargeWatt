package com.aipos.chargewatt.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.toColorInt
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.aipos.chargewatt.MainActivity
import com.aipos.chargewatt.R
import com.aipos.chargewatt.data.preferences.PreferencesRepository
import com.aipos.chargewatt.data.repository.MeterRepository
import com.aipos.chargewatt.domain.meter.PowerCalculator
import com.aipos.chargewatt.domain.model.ChargingPhase
import com.aipos.chargewatt.domain.model.LiveTelemetrySnapshot
import com.aipos.chargewatt.domain.model.TemperatureUnit
import com.aipos.chargewatt.domain.model.ThermalZone
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt

@AndroidEntryPoint
class FloatingMeterOverlayService : LifecycleService() {

    @Inject
    lateinit var meterRepository: MeterRepository

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    private lateinit var windowManager: WindowManager
    private var rootView: LinearLayout? = null
    private var thermalDot: View? = null
    private var primaryText: TextView? = null
    private var closeButton: TextView? = null
    private var expandedSection: LinearLayout? = null
    private var secondaryText: TextView? = null
    private var phaseText: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null
    private var telemetryJob: Job? = null

    private var isExpanded: Boolean = false
    private var isTouchLocked: Boolean = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> startOverlay()
            ACTION_TOGGLE_LOCK -> toggleTouchLock()
            ACTION_STOP -> shutdownOverlay()
            else -> shutdownOverlay()
        }
        return START_NOT_STICKY
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            shutdownOverlay()
            return
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (rootView == null) {
            attachOverlayView()
        }
        _isRunning.value = true

        if (telemetryJob == null) {
            telemetryJob = lifecycleScope.launch {
                combine(
                    meterRepository.liveTelemetry,
                    preferencesRepository.preferences,
                ) { snapshot, prefs -> snapshot to prefs.temperatureUnit }
                    .collect { (snapshot, tempUnit) ->
                        renderSnapshot(snapshot, tempUnit)
                    }
            }
        }
    }

    private fun toggleTouchLock() {
        val params = layoutParams ?: return
        val view = rootView ?: return
        isTouchLocked = !isTouchLocked
        if (isTouchLocked) {
            isExpanded = false
            expandedSection?.visibility = View.GONE
            closeButton?.visibility = View.GONE
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            view.alpha = LOCKED_OVERLAY_ALPHA
            Toast.makeText(this, R.string.overlay_locked_toast, Toast.LENGTH_SHORT).show()
        } else {
            closeButton?.visibility = View.VISIBLE
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            view.alpha = 1f
        }
        runCatching { windowManager.updateViewLayout(view, params) }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val view = rootView ?: return
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val margin = dp(EDGE_MARGIN_DP)
        val maxY = (metrics.heightPixels - view.height - dp(24f)).coerceAtLeast(dp(32f))
        params.y = params.y.coerceIn(dp(32f), maxY)
        val viewWidth = view.width.coerceAtLeast(dp(120f))
        params.x = if (params.x + viewWidth / 2 < metrics.widthPixels / 2) {
            margin
        } else {
            (metrics.widthPixels - viewWidth - margin).coerceAtLeast(margin)
        }
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun shutdownOverlay() {
        telemetryJob?.cancel()
        telemetryJob = null
        snapAnimator?.cancel()
        snapAnimator = null
        detachOverlayView()
        _isRunning.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        telemetryJob?.cancel()
        telemetryJob = null
        snapAnimator?.cancel()
        snapAnimator = null
        detachOverlayView()
        _isRunning.value = false
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlayView() {
        val monoFont = runCatching {
            ResourcesCompat.getFont(this, R.font.fira_code_semibold)
        }.getOrNull() ?: Typeface.MONOSPACE

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18f).toFloat()
                setColor("#F5161B24".toColorInt())
                setStroke(dp(1f), "#40FFFFFF".toColorInt())
            }
            elevation = dp(8f).toFloat()
            setPadding(dp(12f), dp(7f), dp(10f), dp(7f))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_OPTIMAL)
            }
            layoutParams = LinearLayout.LayoutParams(dp(8f), dp(8f)).apply {
                marginEnd = dp(8f)
            }
        }

        val primary = TextView(this).apply {
            text = getString(R.string.overlay_placeholder_text)
            setTextColor("#F5F7FA".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = monoFont
            maxLines = 1
        }

        val close = TextView(this).apply {
            text = "×"
            setTextColor("#B8C2D1".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.overlay_action_close)
            layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply {
                marginStart = dp(8f)
            }
            setOnClickListener { shutdownOverlay() }
        }

        topRow.addView(dot)
        topRow.addView(primary)
        topRow.addView(close)
        container.addView(topRow)

        // Expanded Mini-HUD details + gaming Lock Touch / Open App actions
        val expanded = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(6f), 0, dp(2f))
        }

        val divider = View(this).apply {
            setBackgroundColor("#26FFFFFF".toColorInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1f),
            ).apply {
                bottomMargin = dp(6f)
            }
        }

        val secondary = TextView(this).apply {
            setTextColor("#C7D2E5".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = monoFont
            maxLines = 1
        }

        val phase = TextView(this).apply {
            setTextColor("#8FA3BF".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(2f)
                bottomMargin = dp(8f)
            }
        }

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }

        val lockBtn = createPillActionChip(getString(R.string.overlay_action_lock)) {
            toggleTouchLock()
        }
        val openBtn = createPillActionChip(getString(R.string.overlay_action_open)) {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            runCatching { startActivity(openIntent) }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = dp(8f)
            }
        }

        buttonRow.addView(lockBtn)
        buttonRow.addView(openBtn)

        expanded.addView(divider)
        expanded.addView(secondary)
        expanded.addView(phase)
        expanded.addView(buttonRow)
        container.addView(expanded)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(EDGE_MARGIN_DP)
            y = dp(INITIAL_Y_DP)
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var isDragging = false

        container.setOnTouchListener { _, event ->
            if (isTouchLocked) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    startX = params.x
                    startY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).roundToInt()
                    val dy = (event.rawY - downRawY).roundToInt()
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val metrics = resources.displayMetrics
                        val maxY = (metrics.heightPixels - container.height - dp(24f)).coerceAtLeast(dp(32f))
                        params.x = startX + dx
                        params.y = (startY + dy).coerceIn(dp(32f), maxY)
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        snapToHorizontalEdge(container, params)
                    } else {
                        isExpanded = !isExpanded
                        expanded.visibility = if (isExpanded) View.VISIBLE else View.GONE
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager.addView(container, params)
            rootView = container
            thermalDot = dot
            primaryText = primary
            closeButton = close
            expandedSection = expanded
            secondaryText = secondary
            phaseText = phase
            layoutParams = params
        }.onFailure {
            shutdownOverlay()
        }
    }

    private fun createPillActionChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor("#E3EDFF".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10f).toFloat()
                setColor("#334F7CFF".toColorInt())
            }
            setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
            setOnClickListener { onClick() }
        }
    }

    private fun snapToHorizontalEdge(view: View, params: WindowManager.LayoutParams) {
        val screenWidth = resources.displayMetrics.widthPixels
        val margin = dp(EDGE_MARGIN_DP)
        val viewWidth = view.width.coerceAtLeast(dp(120f))
        val targetX = if (params.x + viewWidth / 2 < screenWidth / 2) {
            margin
        } else {
            (screenWidth - viewWidth - margin).coerceAtLeast(margin)
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            params.x = targetX
            runCatching { windowManager.updateViewLayout(view, params) }
            return
        }
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            start()
        }
    }

    private fun renderSnapshot(snapshot: LiveTelemetrySnapshot, tempUnit: TemperatureUnit) {
        val primary = primaryText ?: return
        val dot = thermalDot
        val isDischarging = snapshot.chargingPhase == ChargingPhase.DISCHARGING
        val wattSign = if (isDischarging && snapshot.smoothedWatts > 0.05) "-" else ""
        val displayTemp = PowerCalculator.formatTemperature(snapshot.tempCelsius, tempUnit)
        val tempSuffix = if (tempUnit == TemperatureUnit.CELSIUS) "°C" else "°F"

        primary.text = String.format(
            Locale.US,
            "%s%.1f W • %.1f%s • %d%%",
            wattSign,
            snapshot.smoothedWatts,
            displayTemp,
            tempSuffix,
            snapshot.levelPercent,
        )

        val dotColor = when (snapshot.thermalZone) {
            ThermalZone.OPTIMAL -> COLOR_OPTIMAL
            ThermalZone.WARM -> COLOR_WARM
            ThermalZone.HOT -> COLOR_HOT
            ThermalZone.COLD -> COLOR_COLD
        }
        (dot?.background as? GradientDrawable)?.setColor(dotColor)

        val roundedMa = snapshot.currentMa.roundToInt()
        val signedMa = if (roundedMa >= 0) {
            String.format(Locale.US, "+%,d mA", roundedMa)
        } else {
            String.format(Locale.US, "%,d mA", roundedMa)
        }
        secondaryText?.text = String.format(
            Locale.US,
            "%s • %.2f V",
            signedMa,
            snapshot.voltageVolts,
        )
        phaseText?.text = getString(
            when (snapshot.chargingPhase) {
                ChargingPhase.TURBO_FAST -> R.string.phase_turbo_fast
                ChargingPhase.FAST -> R.string.phase_fast
                ChargingPhase.STANDARD -> R.string.phase_standard
                ChargingPhase.WIRELESS -> R.string.phase_wireless
                ChargingPhase.FULL -> R.string.phase_full
                ChargingPhase.PLUGGED_IDLE -> R.string.phase_plugged_idle
                ChargingPhase.DISCHARGING -> R.string.phase_discharging
            }
        )
    }

    private fun detachOverlayView() {
        val view = rootView
        rootView = null
        thermalDot = null
        primaryText = null
        closeButton = null
        expandedSection = null
        secondaryText = null
        phaseText = null
        layoutParams = null
        if (view != null) {
            runCatching { windowManager.removeView(view) }
        }
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.overlay_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.overlay_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val lockToggleIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, FloatingMeterOverlayService::class.java).apply {
                action = ACTION_TOGGLE_LOCK
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, FloatingMeterOverlayService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val lockLabel = getString(
            if (isTouchLocked) R.string.overlay_action_unlock else R.string.overlay_action_lock
        )
        val body = getString(
            if (isTouchLocked) R.string.overlay_notification_locked_body else R.string.overlay_notification_body
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, lockLabel, lockToggleIntent)
            .addAction(R.drawable.ic_close, getString(R.string.overlay_action_close), stopIntent)
            .build()
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).roundToInt()

    companion object {
        private const val CHANNEL_ID = "floating_meter_overlay"
        private const val NOTIFICATION_ID = 4202
        private const val EDGE_MARGIN_DP = 12f
        private const val INITIAL_Y_DP = 120f
        private const val LOCKED_OVERLAY_ALPHA = 0.78f

        private val COLOR_OPTIMAL = "#34D399".toColorInt()
        private val COLOR_WARM = "#FBBF24".toColorInt()
        private val COLOR_HOT = "#F87171".toColorInt()
        private val COLOR_COLD = "#38BDF8".toColorInt()

        const val ACTION_START = "com.aipos.chargewatt.action.START_OVERLAY"
        const val ACTION_TOGGLE_LOCK = "com.aipos.chargewatt.action.TOGGLE_OVERLAY_LOCK"
        const val ACTION_STOP = "com.aipos.chargewatt.action.STOP_OVERLAY"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, FloatingMeterOverlayService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingMeterOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}

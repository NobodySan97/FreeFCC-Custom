package com.freefcc.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

internal enum class FloatingFccVisualState {
    CELLULAR_4G,
    FCC_APPLIED,
    AUTO_ARMED,
    IDLE
}

/** Resolves the floating overlay badge state from actual FCC evidence rather than armed mode alone. */
internal object FloatingButtonStatePolicy {
    fun resolveVisualState(
        cellularActive: Boolean,
        autoMode: AutoFccMode?,
        hasWriteEvidence: Boolean,
        observedCountry: String?
    ): FloatingFccVisualState = when {
        cellularActive -> FloatingFccVisualState.CELLULAR_4G
        hasWriteEvidence || observedCountry == "AU" -> FloatingFccVisualState.FCC_APPLIED
        autoMode != null -> FloatingFccVisualState.AUTO_ARMED
        else -> FloatingFccVisualState.IDLE
    }
}

/**
 * Renders a semi-transparent floating overlay button and a quick mini menu over other applications (e.g. DJI Fly).
 * Features:
 * - Quick Auto FCC Home Point toggle
 * - Live Radio Country Status (AU vs CE)
 * - Dynamic status styling
 */
class FloatingButtonService : Service() {

    companion object {
        const val PREF_FLOATING_BUTTON_ENABLED = "floating_button_enabled"
        private const val PREF_FLOATING_BUTTON_X = "floating_button_x"
        private const val PREF_FLOATING_BUTTON_Y = "floating_button_y"

        fun isEnabled(context: Context): Boolean {
            return context.getSharedPreferences("freefcc", Context.MODE_PRIVATE)
                .getBoolean(PREF_FLOATING_BUTTON_ENABLED, false)
        }

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences("freefcc", Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_FLOATING_BUTTON_ENABLED, enabled)
                .apply()
            if (enabled) {
                start(context)
            } else {
                stop(context)
            }
        }

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) {
                return
            }
            if (!isEnabled(context)) return
            val intent = Intent(context, FloatingButtonService::class.java)
            runCatching { context.startService(intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingButtonService::class.java)
            runCatching { context.stopService(intent) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var floatingView: FrameLayout? = null
    private var floatingTextView: TextView? = null
    private var floatingBgDrawable: GradientDrawable? = null
    private var buttonParams: WindowManager.LayoutParams? = null

    private var miniMenuView: LinearLayout? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var isMenuShowing = false

    private var autoFccStatusTextView: TextView? = null
    private var radioStatusTextView: TextView? = null
    private var toggleAutoButton: Button? = null

    @Volatile
    private var latestRuntimeSnapshot: FccRuntimeSnapshot = FccRuntime.tracker.state.value

    @Volatile
    private var lastObservedCountry: String? = null
    private var hadWriteEvidence = latestRuntimeSnapshot.lastSuccessfulWriteAtMs != null
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        createFloatingView()
        createMiniMenuView()
        registerPreferenceObserver()
        observeRuntimeState()
        updateStatusDisplay()
    }

    private fun registerPreferenceObserver() {
        val prefs = getSharedPreferences("freefcc", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AutoFccSelection.PREF_MODE || key == "cellular_aircraft" || key == null) {
                mainHandler.post { updateStatusDisplay() }
            }
        }
        prefListener = listener
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun observeRuntimeState() {
        scope.launch {
            FccRuntime.tracker.state.collect { snap ->
                withContext(Dispatchers.Main) {
                    val nowHasEvidence = snap.lastSuccessfulWriteAtMs != null
                    if (hadWriteEvidence && !nowHasEvidence) {
                        lastObservedCountry = null
                    }
                    hadWriteEvidence = nowHasEvidence
                    latestRuntimeSnapshot = snap
                    updateStatusDisplay()
                }
            }
        }
    }

    private fun getOverlayType(): Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private fun createFloatingView() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val prefs = getSharedPreferences("freefcc", Context.MODE_PRIVATE)
        val initialX = prefs.getInt(PREF_FLOATING_BUTTON_X, 60)
        val initialY = prefs.getInt(PREF_FLOATING_BUTTON_Y, 180)

        val sizePx = dpToPx(54)

        buttonParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            getOverlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        val frameLayout = object : FrameLayout(this) {
            override fun performClick(): Boolean {
                super.performClick()
                toggleMiniMenu()
                return true
            }
        }
        floatingBgDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#E6151A20"))
            setStroke(dpToPx(2), Color.parseColor("#FFFF9D4D"))
        }
        frameLayout.background = floatingBgDrawable
        frameLayout.elevation = dpToPx(6).toFloat()

        floatingTextView = TextView(this).apply {
            text = "FCC"
            setTextColor(Color.parseColor("#FFFF9D4D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val textParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        frameLayout.addView(floatingTextView, textParams)

        frameLayout.setOnTouchListener(object : View.OnTouchListener {
            private var initialTouchX = 0f
            private var initialTouchY = 0f
            private var initialLayoutX = 0
            private var initialLayoutY = 0
            private var touchDownTime = 0L

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val p = buttonParams ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        initialLayoutX = p.x
                        initialLayoutY = p.y
                        touchDownTime = System.currentTimeMillis()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val deltaX = (event.rawX - initialTouchX).toInt()
                        val deltaY = (event.rawY - initialTouchY).toInt()
                        p.x = initialLayoutX + deltaX
                        p.y = initialLayoutY + deltaY
                        windowManager?.updateViewLayout(frameLayout, p)
                        if (isMenuShowing) {
                            repositionMenu()
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val deltaX = abs(event.rawX - initialTouchX)
                        val deltaY = abs(event.rawY - initialTouchY)
                        val duration = System.currentTimeMillis() - touchDownTime
                        if (deltaX < 15 && deltaY < 15 && duration < 350) {
                            v.performClick()
                        } else {
                            prefs.edit()
                                .putInt(PREF_FLOATING_BUTTON_X, p.x)
                                .putInt(PREF_FLOATING_BUTTON_Y, p.y)
                                .apply()
                        }
                        return true
                    }
                }
                return false
            }
        })

        floatingView = frameLayout
        runCatching {
            windowManager?.addView(floatingView, buttonParams)
        }.onFailure {
            stopSelf()
        }
    }

    private fun createMiniMenuView() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            padding(16, 14, 16, 14)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpToPx(16).toFloat()
                setColor(Color.parseColor("#F510151E"))
                setStroke(dpToPx(1), Color.parseColor("#404F5E"))
            }
            elevation = dpToPx(12).toFloat()
        }

        // Header Layout
        val headerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val titleView = TextView(this).apply {
            text = "⚡ FreeFCC Custom Control"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerLayout.addView(titleView)

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#9EADB8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            padding(8, 0, 4, 0)
            setOnClickListener { hideMiniMenu() }
        }
        headerLayout.addView(closeBtn)

        container.addView(headerLayout)

        // Subtitle / Status Display
        autoFccStatusTextView = TextView(this).apply {
            text = "Auto FCC: OFF"
            setTextColor(Color.parseColor("#9EADB8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dpToPx(6), 0, dpToPx(2))
        }
        container.addView(autoFccStatusTextView)

        radioStatusTextView = TextView(this).apply {
            text = "Radio Status: Checking..."
            setTextColor(Color.parseColor("#7E8E9F"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(0, 0, 0, dpToPx(10))
        }
        container.addView(radioStatusTextView)

        // Toggle Auto FCC Home Point Button
        toggleAutoButton = Button(this).apply {
            text = "⚡ Enable Home Point Auto FCC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            background = createButtonDrawable("#FF4CAF50")
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            setOnClickListener { toggleAutoFccHomePoint() }
        }
        container.addView(toggleAutoButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, dpToPx(8)) })

        // Restore CE Mode Button
        val ceRestoreBtn = Button(this).apply {
            text = "🇪🇺 Restore CE Mode (Standard)"
            setTextColor(Color.parseColor("#FFFF9D4D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            background = createButtonDrawable("#30241A")
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            setOnClickListener { applyRegion("DE") }
        }
        container.addView(ceRestoreBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, dpToPx(8)) })

        // Open Full App Button
        val openAppBtn = Button(this).apply {
            text = "🚀 Open Full App"
            setTextColor(Color.parseColor("#D0DDF0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            background = createButtonDrawable("#25303D")
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            setOnClickListener {
                hideMiniMenu()
                openFullApp()
            }
        }
        container.addView(openAppBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        menuParams = WindowManager.LayoutParams(
            dpToPx(250),
            WindowManager.LayoutParams.WRAP_CONTENT,
            getOverlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        miniMenuView = container
    }

    private fun toggleMiniMenu() {
        if (isMenuShowing) {
            hideMiniMenu()
        } else {
            showMiniMenu()
        }
    }

    private fun showMiniMenu() {
        val menu = miniMenuView ?: return
        repositionMenu()
        updateStatusDisplay()
        queryRadioState()
        if (!isMenuShowing) {
            runCatching {
                windowManager?.addView(menu, menuParams)
                isMenuShowing = true
            }
        }
    }

    private fun hideMiniMenu() {
        val menu = miniMenuView ?: return
        if (isMenuShowing) {
            runCatching {
                windowManager?.removeView(menu)
            }
            isMenuShowing = false
        }
    }

    private fun repositionMenu() {
        val bp = buttonParams ?: return
        val mp = menuParams ?: return
        mp.x = bp.x
        mp.y = bp.y + dpToPx(60)
        if (isMenuShowing) {
            runCatching { windowManager?.updateViewLayout(miniMenuView, mp) }
        }
    }

    private var lastVibratedCountry: String? = null

    private fun applyRegion(country: String) {
        val prefs = getSharedPreferences("freefcc", Context.MODE_PRIVATE)
        if (prefs.contains("cellular_aircraft")) {
            mainHandler.post {
                android.widget.Toast.makeText(
                    this,
                    "4G session active — stop 4G in the app before changing region.",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            return
        }
        if (country == "DE") {
            // Restoring CE must stop Auto FCC first, otherwise the next
            // background tick re-applies FCC right after the restore.
            AutoFccSelection.save(this, null)
            FccKeepaliveService.stop(this)
            FccRuntime.tracker.clearWriteEvidence()
            lastObservedCountry = null
            AppForegroundService.refresh(this)
            mainHandler.post { updateStatusDisplay() }
        }
        scope.launch {
            val transport = DumlTransport()
            val port = FccRuntime.tracker.state.value.controllerPort
                ?: transport.getDetectedPort().takeIf { it > 0 }
                ?: DumlTransport.PORT
            val hardwareLease = HardwareLock.tryBeginWithin(2_500) ?: return@launch
            if (prefs.contains("cellular_aircraft")) {
                hardwareLease.close()
                mainHandler.post {
                    android.widget.Toast.makeText(
                        this@FloatingButtonService,
                        "4G session active — stop 4G in the app before changing region.",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
                return@launch
            }
            val sessionLease = DumlPortSessionLock.tryBegin(port)
            if (sessionLease == null) {
                hardwareLease.close()
                return@launch
            }
            val result = try {
                FccCountryRegion.ensure(transport, port, targetCountry = country)
            } finally {
                sessionLease.close()
                hardwareLease.close()
            }
            withContext(Dispatchers.Main) {
                if (result.observedCountry == "AU" && lastVibratedCountry != "AU") {
                    lastVibratedCountry = "AU"
                    FccHaptics.vibrateSuccess(this@FloatingButtonService)
                } else if (result.observedCountry != "AU") {
                    lastVibratedCountry = result.observedCountry
                }
                queryRadioState()
            }
        }
    }

    private fun queryRadioState() {
        scope.launch {
            val transport = DumlTransport()
            val port = FccRuntime.tracker.state.value.controllerPort
                ?: transport.getDetectedPort().takeIf { it > 0 }
                ?: DumlTransport.PORT
            val hardwareLease = HardwareLock.tryBeginWithin(2_500, silent = true) ?: return@launch
            val sessionLease = DumlPortSessionLock.tryBegin(port)
            if (sessionLease == null) {
                hardwareLease.close()
                return@launch
            }
            val observedCountry = try {
                FccCountryRegion.queryCurrentCountry(transport, port)
            } finally {
                sessionLease.close()
                hardwareLease.close()
            }
            withContext(Dispatchers.Main) {
                lastObservedCountry = observedCountry
                if (observedCountry == "AU") {
                    if (lastVibratedCountry != "AU") {
                        lastVibratedCountry = "AU"
                        FccHaptics.vibrateSuccess(this@FloatingButtonService)
                    }
                    radioStatusTextView?.text = "Radio Status: 🟢 AU (FCC ⚡)"
                    radioStatusTextView?.setTextColor(Color.parseColor("#4CAF50"))
                } else if (observedCountry != null) {
                    lastVibratedCountry = observedCountry
                    radioStatusTextView?.text = "Radio Status: 🟠 $observedCountry (Standard)"
                    radioStatusTextView?.setTextColor(Color.parseColor("#FFFF9D4D"))
                } else {
                    radioStatusTextView?.text = "Radio Status: ⚪ Inactive / Not detected"
                    radioStatusTextView?.setTextColor(Color.parseColor("#7E8E9F"))
                }
                updateStatusDisplay()
                floatingView?.invalidate()
            }
        }
    }

    private fun toggleAutoFccHomePoint() {
        val prefs = getSharedPreferences("freefcc", Context.MODE_PRIVATE)
        if (prefs.contains("cellular_aircraft") || HardwareLock.busy.value) {
            android.widget.Toast.makeText(
                this,
                "4G session or radio operation active — try again after it finishes.",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }
        val currentMode = AutoFccSelection.load(this)
        if (currentMode != null) {
            // Disable whichever Auto FCC mode is active (Home Point or Periodic 10s)
            AutoFccSelection.save(this, null)
            FccKeepaliveService.stop(this)
            AppForegroundService.refresh(this)
        } else {
            // Enable Auto FCC Home Point Mode
            if (FccKeepaliveService.isDjiFlyTextAccessEnabled(this)) {
                val started = runCatching {
                    FccKeepaliveService.start(this, AutoFccMode.HOME_POINT_TEXT)
                }.onFailure { err ->
                    android.widget.Toast.makeText(
                        this,
                        "Could not start Auto FCC: ${err.message ?: "error"}",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }.isSuccess
                if (started) {
                    AutoFccSelection.save(this, AutoFccMode.HOME_POINT_TEXT)
                    AppForegroundService.refresh(this)
                }
            } else {
                // Prompt user to enable Accessibility
                hideMiniMenu()
                val openIntent = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    action = AppForegroundService.ACTION_SELECT_HOME_POINT
                }
                startActivity(openIntent)
                return
            }
        }
        updateStatusDisplay()
    }

    private fun updateStatusDisplay() {
        val prefs = getSharedPreferences("freefcc", Context.MODE_PRIVATE)
        val cellularActive = prefs.contains("cellular_aircraft")
        val currentMode = if (cellularActive) null else AutoFccSelection.load(this)
        val hasWriteEvidence = latestRuntimeSnapshot.lastSuccessfulWriteAtMs != null
        val visualState = FloatingButtonStatePolicy.resolveVisualState(
            cellularActive = cellularActive,
            autoMode = currentMode,
            hasWriteEvidence = hasWriteEvidence,
            observedCountry = lastObservedCountry
        )

        when (visualState) {
            FloatingFccVisualState.CELLULAR_4G -> {
                setFloatingBadgeStyle("4G", "#FFFF9D4D")
                autoFccStatusTextView?.text = "Auto FCC: ⏸ PAUSED (4G active)"
                autoFccStatusTextView?.setTextColor(Color.parseColor("#9EADB8"))
                setAutoToggleButton(active = false)
            }
            FloatingFccVisualState.FCC_APPLIED -> {
                setFloatingBadgeStyle("FCC ⚡", "#4CAF50")
                autoFccStatusTextView?.text = when (currentMode) {
                    AutoFccMode.HOME_POINT_TEXT -> "Auto FCC: 🟢 ON (Home Point)"
                    AutoFccMode.PERIODIC_10S -> "Auto FCC: 🟢 ON (Periodic 10s)"
                    null -> "Auto FCC: ⚪ OFF · FCC active"
                }
                autoFccStatusTextView?.setTextColor(Color.parseColor("#4CAF50"))
                setAutoToggleButton(active = currentMode != null)
            }
            FloatingFccVisualState.AUTO_ARMED -> {
                setFloatingBadgeStyle("FCC", "#FFFF9D4D")
                autoFccStatusTextView?.text = if (currentMode == AutoFccMode.HOME_POINT_TEXT) {
                    "Auto FCC: 🟠 ARMED (Waiting Home Point)"
                } else {
                    "Auto FCC: 🟠 ARMED (Periodic 10s)"
                }
                autoFccStatusTextView?.setTextColor(Color.parseColor("#FFFF9D4D"))
                setAutoToggleButton(active = true)
            }
            FloatingFccVisualState.IDLE -> {
                setFloatingBadgeStyle("FCC", "#FFFF9D4D")
                autoFccStatusTextView?.text = "Auto FCC: 🔴 OFF"
                autoFccStatusTextView?.setTextColor(Color.parseColor("#9EADB8"))
                setAutoToggleButton(active = false)
            }
        }
    }

    private fun setFloatingBadgeStyle(label: String, colorHex: String) {
        val color = Color.parseColor(colorHex)
        floatingTextView?.text = label
        floatingTextView?.setTextColor(color)
        floatingBgDrawable?.setStroke(dpToPx(2), color)
        floatingView?.invalidate()
    }

    private fun setAutoToggleButton(active: Boolean) {
        if (active) {
            toggleAutoButton?.text = "⏹️ Disable Auto FCC"
            toggleAutoButton?.background = createButtonDrawable("#991F26")
        } else {
            toggleAutoButton?.text = "⚡ Enable Home Point Auto FCC"
            toggleAutoButton?.background = createButtonDrawable("#FF4CAF50")
        }
    }

    private fun openFullApp() {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(openIntent)
    }

    private fun createButtonDrawable(colorHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpToPx(10).toFloat()
            setColor(Color.parseColor(colorHex))
        }
    }

    private fun View.padding(left: Int, top: Int, right: Int, bottom: Int) {
        setPadding(dpToPx(left), dpToPx(top), dpToPx(right), dpToPx(bottom))
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    override fun onDestroy() {
        super.onDestroy()
        prefListener?.let { listener ->
            getSharedPreferences("freefcc", Context.MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(listener)
        }
        prefListener = null
        scope.cancel()
        hideMiniMenu()
        floatingView?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        floatingView = null
        miniMenuView = null
    }
}

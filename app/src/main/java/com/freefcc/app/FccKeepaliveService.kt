package com.freefcc.app

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

enum class AutoFccMode(val wireValue: String) {
    HOME_POINT_TEXT("home_point_text"),
    PERIODIC_10S("periodic_5s");

    companion object {
        fun fromWireValue(value: String?): AutoFccMode =
            entries.firstOrNull { it.wireValue == value } ?: HOME_POINT_TEXT

        fun fromPersistedValue(value: String?): AutoFccMode? =
            entries.firstOrNull { it.wireValue == value }
    }
}

internal enum class BootstrapApplyResult {
    SUCCESS,
    PRE_WRITE_CONNECT_FAILED,
    PARTIAL_FAILURE,
    CANCELLED
}

internal data class BootstrapApplyReport(
    val result: BootstrapApplyResult,
    val port: Int,
    val expectedWrites: Int,
    val flushedWrites: Int,
    val matchingAcks: Int
)

internal object BootstrapRetryPolicy {
    fun shouldRetry(result: BootstrapApplyResult): Boolean =
        result == BootstrapApplyResult.PRE_WRITE_CONNECT_FAILED
}

internal object HomePointSignalPolicy {
    fun shouldAccept(
        lastGeneration: Long?,
        lastSignalAtMs: Long,
        generation: Long,
        nowMs: Long,
        debounceMs: Long
    ): Boolean =
        lastGeneration != generation || nowMs - lastSignalAtMs >= debounceMs
}

/**
 * Foreground Auto FCC service. Home Point mode keeps waiting for original DJI
 * Fly accessibility text and applies the complete profile after every new
 * flight-session Home Point event. Periodic mode is send-only: it pushes the
 * 07:30 country write plus the profile (two rounds) every ten seconds with
 * no readback. In both modes a radio-only hold profile (fcc_keepalive.json:
 * service mode, RADIO set FCC, RADIO commit, service mode exit) is re-sent
 * every two seconds. Both modes remain active until the user turns their
 * switch off.
 */
class FccKeepaliveService : Service() {

    companion object {
        const val CHANNEL_ID = AppForegroundService.CHANNEL_ID
        const val NOTIFICATION_ID = AppForegroundService.NOTIFICATION_ID
        const val ACTION_START = "com.freefcc.app.START_KEEPALIVE"
        const val ACTION_STOP = "com.freefcc.app.STOP_KEEPALIVE"
        private const val EXTRA_REQUEST_GENERATION = "request_generation"
        private const val EXTRA_AUTO_MODE = "auto_mode"
        internal const val PERIODIC_INTERVAL_MS = 10_000L
        internal const val RADIO_HOLD_INTERVAL_MS = 2_000L
        internal const val HOME_POINT_DEBOUNCE_MS = 30_000L
        private const val APPLY_CONNECT_RETRY_DELAY_MS = 5_000L
        private const val WAKE_TAG = "FreeFCC:keepalive"
        private const val WAKE_LOCK_TIMEOUT_MS = 60 * 1000L
        private const val PREFS_NAME = "freefcc"
        private const val PREF_KEEPALIVE = "keepalive_running"
        private val requestGate = AutoFccRequestGate()
        private val homePointDetections = Channel<Long>(Channel.CONFLATED)
        private var lastSignaledGeneration: Long? = null
        private var lastHomePointSignalAtMs = 0L
        private var activeMode = AutoFccMode.HOME_POINT_TEXT

        @Synchronized
        fun start(context: Context, mode: AutoFccMode = AutoFccMode.HOME_POINT_TEXT): Boolean {
            val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            check(!preferences.contains("cellular_aircraft")) {
                "4G session active — stop 4G before starting Auto FCC"
            }
            check(mode != AutoFccMode.HOME_POINT_TEXT || isDjiFlyTextAccessEnabled(context)) {
                "Enable FreeFCC Custom Home Point Test in Accessibility settings first"
            }
            val hadPersistentRequest = preferences.getBoolean(PREF_KEEPALIVE, false)
            val request = requestGate.request()
            val intent = Intent(context, FccKeepaliveService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_REQUEST_GENERATION, request.generation)
                putExtra(EXTRA_AUTO_MODE, mode.wireValue)
            }
            if (request.newlyRequested) FccRuntime.tracker.serviceStartRequested()
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                requestGate.rollbackNewRequest(request)
                if (request.newlyRequested) FccRuntime.tracker.serviceFailed(e.message)
                throw e
            }
            // Keep only an in-flight marker after Android accepts the explicit
            // request. The service is non-sticky and this marker never restarts it.
            preferences.edit().putBoolean(PREF_KEEPALIVE, true).apply()
            return !hadPersistentRequest
        }

        fun startSelectedMode(context: Context): Boolean =
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (prefs.contains("cellular_aircraft")) {
                    FccViewModel.logServiceEvent(
                        "AUTO FCC STARTUP: skipped while 4G cellular session is active"
                    )
                    false
                } else {
                    val mode = AutoFccSelection.load(context)
                    if (mode == null) {
                        false
                    } else if (
                        mode == AutoFccMode.HOME_POINT_TEXT &&
                        !isDjiFlyTextAccessEnabled(context)
                    ) {
                        FccViewModel.logServiceEvent(
                            "AUTO FCC STARTUP: Home Point mode selected, but Accessibility is disabled"
                        )
                        false
                    } else {
                        start(context, mode)
                        true
                    }
                }
            } catch (e: Exception) {
                FccViewModel.logServiceEvent(
                    "AUTO FCC STARTUP: ${e.javaClass.simpleName}: ${e.message}"
                )
                false
            }

        internal fun isDjiFlyTextAccessEnabled(context: Context): Boolean {
            val expected = ComponentName(context, DjiFlyAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return enabled.split(':')
                .mapNotNull(ComponentName::unflattenFromString)
                .any { it == expected }
        }

        @Synchronized
        internal fun notifyHomePointDetected(): Boolean {
            if (activeMode != AutoFccMode.HOME_POINT_TEXT) return false
            val generation = requestGate.currentDeliveredGeneration() ?: return false
            val now = System.currentTimeMillis()
            if (!HomePointSignalPolicy.shouldAccept(
                    lastGeneration = lastSignaledGeneration,
                    lastSignalAtMs = lastHomePointSignalAtMs,
                    generation = generation,
                    nowMs = now,
                    debounceMs = HOME_POINT_DEBOUNCE_MS
                )
            ) {
                return false
            }
            if (!homePointDetections.trySend(generation).isSuccess) return false
            lastSignaledGeneration = generation
            lastHomePointSignalAtMs = now
            return true
        }

        @Synchronized
        fun stop(context: Context, clearSelection: Boolean = true) {
            // Cancel before posting asynchronous ACTION_STOP so no queued
            // Home Point/periodic request can start after the user selects Off.
            requestGate.cancel()
            lastSignaledGeneration = null
            lastHomePointSignalAtMs = 0L
            FccRuntime.tracker.serviceStopped()
            if (clearSelection) AutoFccSelection.save(context, null)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_KEEPALIVE, false).apply()
            // stopService, not startForegroundService(ACTION_STOP): the latter
            // obliges the service to call startForeground() within seconds,
            // which the stop path never does, and Android 8+ then kills the
            // app with ForegroundServiceDidNotStartInTimeException. onDestroy
            // cancels the worker, clears the gate and releases the wake lock.
            runCatching { context.stopService(Intent(context, FccKeepaliveService::class.java)) }
        }

        /** Clears an obsolete in-flight marker without starting the service. */
        @Synchronized
        fun clearStaleRequest(context: Context) {
            requestGate.cancel()
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_KEEPALIVE, false).apply()
            FccRuntime.tracker.serviceStopped()
        }

        /** Returns whether an explicit Auto FCC request is currently marked active. */
        fun isRunningFlagSet(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_KEEPALIVE, false)

        internal fun requiresImmediateForeground(action: String?): Boolean =
            action == ACTION_START

        internal fun deliveredStartGeneration(action: String?, encodedGeneration: Long): Long? =
            encodedGeneration.takeIf { action == ACTION_START && it > 0L }

        internal fun deliveredAutoMode(action: String?, encodedMode: String?): AutoFccMode? =
            AutoFccMode.fromWireValue(encodedMode).takeIf { action == ACTION_START }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var keepaliveJob: Job? = null
    private var radioHoldJob: Job? = null
    @Volatile private var latestStartId: Int = 0
    @Volatile private var destroyed = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val transport = DumlTransport()

    /** Loaded once for fail-fast validation; apply builds a fresh profile after detection. */
    private var cachedBootstrapProfile: Profiles.Profile? = null
    private var cachedHoldProfile: Profiles.Profile? = null

    override fun onCreate() {
        super.onCreate()
        AppForegroundNotification.createChannel(this)
        runCatching {
            cachedBootstrapProfile = Profiles.load(this, "fcc.json")
        }
        runCatching {
            cachedHoldProfile = Profiles.load(this, "fcc_keepalive.json")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Only an explicit ACTION_START has a foreground-service start contract.
        // Null-intent restarts fail closed below and never resurrect Auto FCC.
        if (requiresImmediateForeground(intent?.action)) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    AppForegroundNotification.create(this)
                )
            } catch (e: Exception) {
                // startForegroundService() that stops without ever calling
                // startForeground() crashes the app on Android 8+; clear the
                // request cleanly instead of leaving a stale foreground obligation.
                synchronized(Companion) {
                    requestGate.cancel()
                    cancelWorkers()
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(PREF_KEEPALIVE, false).apply()
                    FccRuntime.tracker.serviceFailed(e.message ?: "foreground promotion failed")
                    releaseWakeLock()
                    stopSelfResult(startId)
                }
                return START_NOT_STICKY
            }
        }
        return synchronized(Companion) {
            latestStartId = maxOf(latestStartId, startId)
            onStartCommandLocked(intent, startId)
        }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java) ?: return
            val lock = wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                WAKE_TAG
            ).apply { setReferenceCounted(false) }.also { wakeLock = it }
            // Renew the timeout on every call so a live service does not
            // silently lose the lock after the first minute.
            lock.acquire(WAKE_LOCK_TIMEOUT_MS)
        } catch (_: Exception) {
            // Missing permission or vendor PowerManager restrictions must not
            // take down the keepalive loop.
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun cancelWorkers() {
        keepaliveJob?.cancel()
        radioHoldJob?.cancel()
    }

    /** Runs under the same companion lock as start()/stop(). */
    private fun onStartCommandLocked(intent: Intent?, startId: Int): Int {
        if (intent == null) {
            requestGate.cancel()
            cancelWorkers()
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_KEEPALIVE, false).apply()
            FccRuntime.tracker.serviceStopped()
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                // A newer start() may already have superseded this queued
                // stop intent. The process-wide desired state is updated
                // synchronously before either intent is posted.
                if (requestGate.currentGeneration() != null) {
                    // The replacement request cannot run until its own
                    // ACTION_START is delivered. Cancel the superseded workers
                    // now and let their completion wait for that delivery.
                    cancelWorkers()
                    return START_NOT_STICKY
                }
                cancelWorkers()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_DETACH)
                FccRuntime.tracker.serviceStopped()
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            else -> {
                if (intent?.action == ACTION_START) {
                    // Ignore an ACTION_START that was queued before a newer
                    // stop(). It must not resurrect the service or pref.
                    val intentGeneration = deliveredStartGeneration(
                        intent.action,
                        intent.getLongExtra(EXTRA_REQUEST_GENERATION, -1L)
                    )
                    val intentMode = deliveredAutoMode(
                        intent.action,
                        intent.getStringExtra(EXTRA_AUTO_MODE)
                    )
                    if (intentGeneration == null || !requestGate.markDelivered(intentGeneration)) {
                        if (requestGate.currentGeneration() != null) {
                            // A newer request exists, but only its own exact
                            // ACTION_START may deliver and launch it.
                            return START_NOT_STICKY
                        }
                        cancelWorkers()
                        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit().putBoolean(PREF_KEEPALIVE, false).apply()
                        releaseWakeLock()
                        stopForeground(STOP_FOREGROUND_DETACH)
                        FccRuntime.tracker.serviceStopped()
                        stopSelfResult(startId)
                        return START_NOT_STICKY
                    }
                    activeMode = intentMode ?: AutoFccMode.HOME_POINT_TEXT
                } else {
                    requestGate.cancel()
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(PREF_KEEPALIVE, false).apply()
                    FccRuntime.tracker.serviceStopped()
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                if (requestGate.currentGeneration() == null) {
                    FccRuntime.tracker.serviceStopped()
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                // If the profile failed to load, don't become a silent
                // foreground no-op — stop immediately.
                if (cachedBootstrapProfile == null) {
                    requestGate.cancel()
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(PREF_KEEPALIVE, false).apply()
                    FccRuntime.tracker.serviceFailed("FCC profile unavailable")
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                if (cachedHoldProfile == null) {
                    requestGate.cancel()
                    getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putBoolean(PREF_KEEPALIVE, false).apply()
                    FccRuntime.tracker.serviceFailed("FCC keepalive profile unavailable")
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelfResult(startId)
                    return START_NOT_STICKY
                }
                acquireWakeLock()
                cancelWorkers()
                startKeepaliveLoop(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun startKeepaliveLoop(startId: Int): Unit = synchronized(Companion) {
        latestStartId = maxOf(latestStartId, startId)
        val generation = requestGate.currentDeliveredGeneration() ?: return@synchronized
        val mode = activeMode
        if (keepaliveJob?.isActive == true) return@synchronized

        val worker = scope.launch(start = CoroutineStart.LAZY) {
            if (cachedBootstrapProfile == null) return@launch
            try {
                FccRuntime.tracker.serviceRunning()
                val bootstrapProfile = try {
                    Profiles.load(this@FccKeepaliveService, "fcc.json")
                } catch (e: Exception) {
                    finishAutoRun(generation, false, "FCC profile unavailable: ${e.message}")
                    return@launch
                }

                if (mode == AutoFccMode.HOME_POINT_TEXT) {
                    FccViewModel.logServiceEvent(
                        "DJI FLY TEXT FCC: armed continuously; waiting for Home Point events"
                    )
                    while (requestGate.isCurrent(generation)) {
                        var homePointObservedAtMs: Long? = null
                        while (requestGate.isCurrent(generation) && homePointObservedAtMs == null) {
                            val detectedGeneration = homePointDetections.receive()
                            if (detectedGeneration == generation) {
                                homePointObservedAtMs = System.currentTimeMillis()
                            }
                        }
                        if (!requestGate.isCurrent(generation)) return@launch

                        val pinnedPort = awaitControllerPort(generation) ?: return@launch
                        acquireWakeLock()
                        FccViewModel.logServiceEvent(
                            "DJI FLY TEXT FCC: Home Point detected; applying full profile"
                        )
                        ensureCountryRegion(generation, pinnedPort)?.let { result ->
                            logCountryRegionResult("DJI FLY TEXT FCC", result)
                        }
                        val report = applyWithPreWriteRetry(
                            profile = bootstrapProfile,
                            generation = generation,
                            pinnedPort = pinnedPort,
                            label = "DJI FLY TEXT FCC",
                            homePointObservedAtMs = homePointObservedAtMs
                        ) ?: return@launch
                        when (report.result) {
                            BootstrapApplyResult.SUCCESS -> {
                                FccViewModel.logServiceEvent(
                                    "DJI FLY TEXT FCC: frames sent; $FCC_FRAMES_SENT_UNVERIFIED; re-armed for the next flight session"
                                )
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    android.widget.Toast.makeText(
                                        this@FccKeepaliveService,
                                        "FCC frames sent at Home Point - $FCC_FRAMES_SENT_UNVERIFIED",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                            BootstrapApplyResult.CANCELLED -> return@launch
                            else -> FccViewModel.logServiceEvent(
                                "DJI FLY TEXT FCC: apply failed; waiting for the next Home Point event"
                            )
                        }
                    }
                    return@launch
                }

                FccViewModel.logServiceEvent(
                    "PERIODIC FCC: applying the profile (two rounds) every 10s + radio hold every 2s, no readback"
                )
                val pinnedPort = awaitControllerPort(generation) ?: return@launch
                acquireWakeLock()
                // Periodic mode is send-only: the 07:30 country write goes out as
                // its own session, then the clean FCC profile runs two rounds (the
                // same burst Home Point applies to engage 5.8). No country readback.
                val periodicProfile = bootstrapProfile
                sendCountryWrite(generation, pinnedPort)
                val bootstrapReport = applyWithPreWriteRetry(
                    profile = periodicProfile,
                    generation = generation,
                    pinnedPort = pinnedPort,
                    label = "PERIODIC FCC bootstrap",
                    homePointObservedAtMs = null
                ) ?: return@launch
                if (bootstrapReport.result != BootstrapApplyResult.SUCCESS) {
                    finishAutoRun(generation, false, "PERIODIC FCC bootstrap failed")
                    return@launch
                }

                while (requestGate.isCurrent(generation)) {
                    delay(PERIODIC_INTERVAL_MS)
                    if (!requestGate.isCurrent(generation)) return@launch
                    acquireWakeLock()
                    sendCountryWrite(generation, pinnedPort)
                    if (!requestGate.isCurrent(generation)) return@launch
                    val report = applyProfileOnce(
                        profile = periodicProfile,
                        generation = generation,
                        pinnedPort = pinnedPort,
                        label = "PERIODIC FCC re-apply",
                        homePointObservedAtMs = null
                    )
                    if (report.result == BootstrapApplyResult.CANCELLED) return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FccViewModel.logServiceEvent(
                    "AUTO FCC error: ${e.javaClass.simpleName}: ${e.message}"
                )
                finishAutoRun(generation, false, e.message ?: "Auto FCC failed")
            }
        }
        keepaliveJob = worker
        worker.invokeOnCompletion {
            scope.launch {
                synchronized(Companion) {
                    if (keepaliveJob === worker) {
                        keepaliveJob = null
                    }
                    if (!destroyed && requestGate.currentDeliveredGeneration() != null) {
                        startKeepaliveLoop(latestStartId)
                    }
                }
            }
        }
        worker.start()
        startRadioHoldLoop(generation)
    }

    /**
     * Runs under the companion lock. Re-sends the four-frame radio hold
     * profile every two seconds while this request generation is active.
     * Lease and port-session contention skip the tick instead of disturbing a
     * user action; the worker is cancelled together with the mode worker.
     */
    private fun startRadioHoldLoop(generation: Long) {
        if (radioHoldJob?.isActive == true) return
        val holdProfile = cachedHoldProfile ?: return
        if (!requestGate.isCurrent(generation)) return

        val worker = scope.launch(start = CoroutineStart.LAZY) {
            while (requestGate.isCurrent(generation)) {
                delay(RADIO_HOLD_INTERVAL_MS)
                if (!requestGate.isCurrent(generation)) return@launch
                if (HardwareLock.busy.value) continue
                acquireWakeLock()
                val preferredPort = FccRuntime.tracker.state.value.controllerPort
                    ?: transport.getDetectedPort().takeIf { it > 0 }
                    ?: DumlTransport.PORT
                if (!transport.isReachable(preferredPort) && !transport.connect()) {
                    continue
                }
                val hardwareLease = HardwareLock.tryBegin(silent = true) ?: continue
                val effectivePort = FccRuntime.tracker.state.value.controllerPort
                    ?: transport.getDetectedPort().takeIf { it > 0 }
                    ?: preferredPort
                val sessionLease = DumlPortSessionLock.tryBegin(effectivePort)
                if (sessionLease == null) {
                    hardwareLease.close()
                    continue
                }
                try {
                    ensureActive()
                    if (!requestGate.isCurrent(generation)) return@launch
                    transport.sendFrames(
                        frames = holdProfile.frames,
                        rounds = holdProfile.rounds,
                        interFrameDelayMs = holdProfile.interFrameDelay,
                        interRoundDelayMs = holdProfile.interRoundDelay,
                        readWindowMs = holdProfile.readWindowMs,
                        port = effectivePort,
                        routeFrames = true
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A failed hold tick is retried on the next 2 s cadence.
                } finally {
                    sessionLease.close()
                    hardwareLease.close()
                }
            }
        }
        radioHoldJob = worker
        worker.invokeOnCompletion {
            scope.launch {
                synchronized(Companion) {
                    if (radioHoldJob === worker) {
                        radioHoldJob = null
                    }
                    if (!destroyed && requestGate.currentDeliveredGeneration() == generation) {
                        startRadioHoldLoop(generation)
                    }
                }
            }
        }
        worker.start()
    }

    private suspend fun awaitControllerPort(generation: Long): Int? {
        FccRuntime.tracker.state.value.controllerPort?.let { return it }
        while (requestGate.isCurrent(generation)) {
            val hardwareLease = HardwareLock.tryBegin(silent = true)
            if (hardwareLease == null) {
                delay(50)
                continue
            }
            val connected = try {
                transport.connect()
            } finally {
                hardwareLease.close()
            }
            if (connected) {
                val port = transport.getDetectedPort().takeIf { it > 0 } ?: DumlTransport.PORT
                FccRuntime.tracker.beginHardwareSession(port)
                FccViewModel.logServiceEvent("AUTO FCC: controller connected on port $port")
                return port
            }
            FccViewModel.logServiceEvent(
                "AUTO FCC: controller unavailable; retrying in ${APPLY_CONNECT_RETRY_DELAY_MS / 1_000}s"
            )
            delay(APPLY_CONNECT_RETRY_DELAY_MS)
        }
        return null
    }

    private suspend fun ensureCountryRegion(
        generation: Long,
        pinnedPort: Int
    ): FccCountryRegionResult? {
        var hardwareLease: HardwareLock.Lease? = null
        var sessionLease: DumlPortSessionLock.Lease? = null
        while (requestGate.isCurrent(generation) && sessionLease == null) {
            hardwareLease = HardwareLock.tryBegin(silent = true)
            if (hardwareLease == null) {
                delay(50)
                continue
            }
            sessionLease = DumlPortSessionLock.tryBegin(pinnedPort)
            if (sessionLease == null) {
                hardwareLease.close()
                hardwareLease = null
                delay(200)
            }
        }
        if (!requestGate.isCurrent(generation) || hardwareLease == null || sessionLease == null) {
            sessionLease?.close()
            hardwareLease?.close()
            return null
        }
        return try {
            FccCountryRegion.ensure(transport, pinnedPort) {
                requestGate.isCurrent(generation)
            }
        } finally {
            sessionLease.close()
            hardwareLease.close()
        }
    }

    private fun logCountryRegionResult(label: String, result: FccCountryRegionResult) {
        FccViewModel.logServiceEvent(
            "$label country: initial=${result.initialCountry ?: "unknown"}, " +
                "writes=${result.writeAttempts}, write_ack=${result.writeAckMatched}, " +
                "read=${result.readCompleted}, read_ack=${result.readAckMatched}, " +
                "observed=${result.observedCountry ?: "unknown"}, verified=${result.verified}"
        )
    }

    private suspend fun applyWithPreWriteRetry(
        profile: Profiles.Profile,
        generation: Long,
        pinnedPort: Int,
        label: String,
        homePointObservedAtMs: Long?
    ): BootstrapApplyReport? {
        while (requestGate.isCurrent(generation)) {
            val report = applyProfileOnce(
                profile,
                generation,
                pinnedPort,
                label,
                homePointObservedAtMs
            )
            if (!BootstrapRetryPolicy.shouldRetry(report.result)) return report
            delay(APPLY_CONNECT_RETRY_DELAY_MS)
        }
        return null
    }

    private suspend fun applyProfileOnce(
        profile: Profiles.Profile,
        generation: Long,
        pinnedPort: Int,
        label: String,
        homePointObservedAtMs: Long?
    ): BootstrapApplyReport {
        var hardwareLease: HardwareLock.Lease? = null
        var sessionLease: DumlPortSessionLock.Lease? = null
        while (requestGate.isCurrent(generation) && sessionLease == null) {
            hardwareLease = HardwareLock.tryBegin(silent = true)
            if (hardwareLease == null) {
                delay(50)
                continue
            }
            sessionLease = DumlPortSessionLock.tryBegin(pinnedPort)
            if (sessionLease == null) {
                hardwareLease.close()
                hardwareLease = null
                delay(200)
            }
        }
        if (!requestGate.isCurrent(generation) || hardwareLease == null || sessionLease == null) {
            sessionLease?.close()
            hardwareLease?.close()
            return BootstrapApplyReport(
                BootstrapApplyResult.CANCELLED,
                pinnedPort,
                profile.frames.size * profile.rounds,
                0,
                0
            )
        }

        val expectedWrites = profile.frames.size * profile.rounds
        val runtimeAttempt = FccRuntime.tracker.beginApply(
            origin = FccApplyOrigin.HOME_POINT_AUTO,
            port = pinnedPort,
            expectedWrites = expectedWrites,
            homePointObservedAtMs = homePointObservedAtMs
        )
        FccViewModel.logServiceEvent(
            "$label: applying $expectedWrites writes on pinned port $pinnedPort"
        )
        val report = try {
            sendBootstrapProfile(profile, generation, pinnedPort)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            FccViewModel.logServiceEvent("$label: apply error: ${e.message}")
            BootstrapApplyReport(
                BootstrapApplyResult.PARTIAL_FAILURE,
                pinnedPort,
                expectedWrites,
                0,
                0
            )
        } finally {
            sessionLease.close()
            hardwareLease.close()
        }
        val outcome = when (report.result) {
            BootstrapApplyResult.SUCCESS -> FccApplyOutcome.ALL_WRITES_FLUSHED
            BootstrapApplyResult.PRE_WRITE_CONNECT_FAILED -> FccApplyOutcome.PRE_WRITE_CONNECT_FAILED
            BootstrapApplyResult.PARTIAL_FAILURE -> FccApplyOutcome.PARTIAL_WRITE_FAILURE
            BootstrapApplyResult.CANCELLED -> FccApplyOutcome.CANCELLED
        }
        FccRuntime.tracker.finishApply(
            startedAtMs = runtimeAttempt.startedAtMs,
            flushedWrites = report.flushedWrites,
            matchingAcks = report.matchingAcks,
            outcome = outcome
        )
        FccViewModel.logServiceEvent(
            "$label: ${report.result} on port ${report.port}; " +
                "writes=${report.flushedWrites}/${report.expectedWrites}, " +
                "matching_acks=${report.matchingAcks}; RF state unknown"
        )
        return report
    }

    /**
     * Sends the 07:30 country write for the selected region once, write-only
     * (no readback). It runs as its own port session so it never lands inside
     * the FCC profile burst — mixing it in stops 5.8 from engaging. The region
     * is read fresh so a change takes effect on the next tick.
     */
    private suspend fun sendCountryWrite(generation: Long, pinnedPort: Int) {
        var hardwareLease: HardwareLock.Lease? = null
        var sessionLease: DumlPortSessionLock.Lease? = null
        while (requestGate.isCurrent(generation) && sessionLease == null) {
            hardwareLease = HardwareLock.tryBegin(silent = true)
            if (hardwareLease == null) {
                delay(50)
                continue
            }
            sessionLease = DumlPortSessionLock.tryBegin(pinnedPort)
            if (sessionLease == null) {
                hardwareLease.close()
                hardwareLease = null
                delay(200)
            }
        }
        if (!requestGate.isCurrent(generation) || hardwareLease == null || sessionLease == null) {
            sessionLease?.close()
            hardwareLease?.close()
            return
        }
        try {
            transport.sendFrame(
                frame = FccCountryRegion.buildWriteFrame(FccCountryRegion.TARGET_COUNTRY),
                readWindowMs = 80,
                port = pinnedPort,
                routeFrames = true
            )
        } finally {
            sessionLease.close()
            hardwareLease.close()
        }
    }

    private fun finishAutoRun(generation: Long, success: Boolean, error: String?) {
        synchronized(Companion) {
            if (!requestGate.complete(generation)) return
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_KEEPALIVE, false).apply()
            radioHoldJob?.cancel()
            stopForeground(STOP_FOREGROUND_DETACH)
            releaseWakeLock()
            if (success) FccRuntime.tracker.serviceStopped()
            else FccRuntime.tracker.serviceFailed(error)
            stopSelfResult(latestStartId)
        }
    }

    /** Retries are allowed only before the first frame; partial profiles are final failures. */
    private suspend fun sendBootstrapProfile(
        profile: Profiles.Profile,
        generation: Long,
        pinnedPort: Int
    ): BootstrapApplyReport {
        val expectedWrites = profile.frames.size * profile.rounds
        if (!requestGate.isCurrent(generation)) {
            return BootstrapApplyReport(
                BootstrapApplyResult.CANCELLED, pinnedPort, expectedWrites, 0, 0
            )
        }
        if (!transport.isReachable(pinnedPort)) {
            return BootstrapApplyReport(
                BootstrapApplyResult.PRE_WRITE_CONNECT_FAILED, pinnedPort, expectedWrites, 0, 0
            )
        }

        var flushedWrites = 0
        var matchingAcks = 0
        for (round in 0 until profile.rounds) {
            for ((frameIndex, frame) in profile.frames.withIndex()) {
                if (!requestGate.isCurrent(generation)) {
                    return BootstrapApplyReport(
                        BootstrapApplyResult.CANCELLED,
                        pinnedPort,
                        expectedWrites,
                        flushedWrites,
                        matchingAcks
                    )
                }
                val exchange = transport.sendAndReceiveRaw(
                    frame = frame,
                    readWindowMs = profile.readWindowMs,
                    port = pinnedPort,
                    autoDetectPort = false,
                    routeFrames = true
                )
                if (exchange.writeCompleted) flushedWrites++
                if (exchange.matchedFrame != null) matchingAcks++
                if (!requestGate.isCurrent(generation)) {
                    return BootstrapApplyReport(
                        BootstrapApplyResult.CANCELLED,
                        pinnedPort,
                        expectedWrites,
                        flushedWrites,
                        matchingAcks
                    )
                }
                if (profile.interFrameDelay > 0 && frameIndex < profile.frames.lastIndex) {
                    delay(profile.interFrameDelay)
                }
            }
            if (profile.interRoundDelay > 0 && round < profile.rounds - 1) {
                delay(profile.interRoundDelay)
            }
        }
        val result = if (flushedWrites == expectedWrites) {
            BootstrapApplyResult.SUCCESS
        } else {
            BootstrapApplyResult.PARTIAL_FAILURE
        }
        return BootstrapApplyReport(result, pinnedPort, expectedWrites, flushedWrites, matchingAcks)
    }

    override fun onDestroy() {
        destroyed = true
        cancelWorkers()
        scope.cancel()
        releaseWakeLock()
        if (FccRuntime.tracker.state.value.keepaliveStatus != KeepaliveRuntimeStatus.FAILED) {
            FccRuntime.tracker.serviceStopped()
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

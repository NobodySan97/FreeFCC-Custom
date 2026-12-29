package com.freefcc.app

import java.lang.ref.WeakReference

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Immutable UI state for the entire app.
 *
 * The ViewModel updates this via copy() and the Compose layer observes it
 * with collectAsStateWithLifecycle(). Every field here represents something
 * the UI needs to render.
 */
data class AppState(
    val status: String = "idle",
    val message: String = "",
    val isConnected: Boolean = false,
    // Process-local proof of a completed FCC profile write, never RF readback.
    val isFccEnabled: Boolean = false,
    val fccLastWriteAtMs: Long? = null,
    val is4gBusy: Boolean = false,
    val cellularSession: Boolean = false,
    val wirelessOnly: Boolean = false,
    val fourGMessage: String = "",
    // Link mode read from the radio's wireless-link service (WlmProbe).
    val fourGLinkMode: String = "",
    val isBusy: Boolean = false,
    val isHardwareBusy: Boolean = false,
    val busyProgress: Float = 0f,
    val aircraftSerial: String = "",
    val manualSerial: String = "",
    val isProbingSerial: Boolean = false,
    val aircraftModelCode: String = "",
    val aircraftModelName: String = "",
    val aircraftModelVerifiedAtMs: Long? = null,
    val controllerModel: String = "",
    val deviceInfo: String = "",
    val isQueryingInfo: Boolean = false,
    val isLedBusy: Boolean = false,
    val ledState: LedState = LedState.UNKNOWN,
    val ledRawValue: Int? = null,
    val ledStatus: String = "",
    val isGpsBusy: Boolean = false,
    val gpsState: GpsState = GpsState.UNKNOWN,
    val gpsRawValue: Int? = null,
    val gpsStatus: String = "",
    val logMessages: List<String> = emptyList(),
    // Apply-verdict evidence: what the app may honestly claim after a switch.
    val fccOutcome: String = "",
    val fccDetail: String = "",
    val regionReadback: String = "",
    val appliedVia: String = "",
    val fccPath: FccPath = FccPath.LEGACY,
    val fccMode: FccMode = FccMode.AUTO,
    val lastAckSummary: String = "",
    // FCC per-frame diagnostic (copyable for bug reports).
    val isRunningDiagnostic: Boolean = false,
    val diagnosticReport: String = "",
    val aircraftFirmware: String = "",
    // Update state
    val updateInfo: UpdateInfo? = null,
    val isCheckingUpdate: Boolean = false,
    val updateError: String = "",
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Float = 0f,
    val isUpdateDownloaded: Boolean = false,
    val updateAvailable: Boolean = false,
    val updateChecked: Boolean = false,
    val updateChannel: String = "stable",
    // Keepalive state
    val isKeepaliveRunning: Boolean = false,
    val selectedAutoMode: AutoFccMode? = null,
    // Opt-in LAN diagnostic bridge state
    val isLanLogStarting: Boolean = false,
    val lanLogUrl: String = "",
    val lanLogMessage: String = "",
    // Floating Overlay Button state
    val isFloatingButtonEnabled: Boolean = false
)

enum class FccPath { LEGACY, COMPACT, ROUTED }

/**
 * Builds the `/api/status` JSON snapshot. Pure so tests can assert that
 * diagnostic evidence is exposed without promoting socket-write evidence to
 * a verified RF state.
 */
internal fun buildLanStatusJson(
    current: AppState,
    runtime: FccRuntimeSnapshot,
    keepaliveRequested: Boolean
): String = LanJson.objectOf(
    "ok" to true,
    "app_version" to FccViewModel.APP_VERSION,
    "controller_model" to current.controllerModel,
    "status" to current.status,
    "message" to current.message,
    "connected" to current.isConnected,
    // The proxy exposes no physical RF-region readback. Keep the old
    // field present but unknown, and publish the actual evidence under
    // an explicit name.
    "fcc_enabled" to null,
    "fcc_sequence_written" to current.isFccEnabled,
    "fcc_write_state" to if (current.isFccEnabled) "written_current_process" else "unknown",
    "fcc_last_write_at_ms" to current.fccLastWriteAtMs,
    "fcc_outcome" to current.fccOutcome,
    "fcc_detail" to current.fccDetail,
    "region_readback" to current.regionReadback,
    "last_ack_summary" to current.lastAckSummary,
    "fcc_path" to current.fccPath.name.lowercase(Locale.US),
    "fcc_mode" to current.fccMode.name.lowercase(Locale.US),
    "applied_via" to current.appliedVia,
    "wireless_only" to current.wirelessOnly,
    "cellular_session" to current.cellularSession,
    "four_g_link_mode" to current.fourGLinkMode,
    "fcc_last_attempt_succeeded" to runtime.lastAttemptSucceeded,
    "controller_duml_port" to runtime.controllerPort,
    "fcc_last_attempt_origin" to runtime.lastApplyAttempt?.origin?.name?.lowercase(Locale.US),
    "fcc_last_attempt_outcome" to runtime.lastApplyAttempt?.outcome?.name?.lowercase(Locale.US),
    "fcc_last_attempt_port" to runtime.lastApplyAttempt?.port,
    "fcc_last_attempt_expected_writes" to runtime.lastApplyAttempt?.expectedWrites,
    "fcc_last_attempt_flushed_writes" to runtime.lastApplyAttempt?.flushedWrites,
    "fcc_last_attempt_matching_acks" to runtime.lastApplyAttempt?.matchingAcks,
    "fcc_last_attempt_started_at_ms" to runtime.lastApplyAttempt?.startedAtMs,
    "fcc_last_attempt_finished_at_ms" to runtime.lastApplyAttempt?.finishedAtMs,
    "fcc_auto_home_point_observed_at_ms" to runtime.lastAutomaticApplyAttempt?.homePointObservedAtMs,
    "fcc_auto_attempt_outcome" to runtime.lastAutomaticApplyAttempt?.outcome?.name?.lowercase(Locale.US),
    "fcc_auto_attempt_port" to runtime.lastAutomaticApplyAttempt?.port,
    "fcc_auto_attempt_flushed_writes" to runtime.lastAutomaticApplyAttempt?.flushedWrites,
    "fcc_auto_attempt_expected_writes" to runtime.lastAutomaticApplyAttempt?.expectedWrites,
    "fcc_auto_attempt_matching_acks" to runtime.lastAutomaticApplyAttempt?.matchingAcks,
    "auto_fcc" to (current.selectedAutoMode != null && !current.cellularSession),
    "selected_auto_mode" to current.selectedAutoMode?.wireValue,
    "keepalive_running" to current.isKeepaliveRunning,
    "keepalive_status" to runtime.keepaliveStatus.name.lowercase(Locale.US),
    "keepalive_requested" to keepaliveRequested,
    "home_point_monitor_running" to current.isKeepaliveRunning,
    "home_point_monitor_requested" to keepaliveRequested,
    "home_point_monitor_status" to runtime.keepaliveStatus.name.lowercase(Locale.US),
    "home_point_monitor_error" to runtime.error,
    "hardware_busy" to current.isHardwareBusy,
    "led_busy" to current.isLedBusy,
    "led_state" to current.ledState.name.lowercase(Locale.US),
    "led_value" to current.ledRawValue,
    "led_status" to current.ledStatus,
    "gps_busy" to current.isGpsBusy,
    "gps_state" to current.gpsState.name.lowercase(Locale.US),
    "gps_value" to current.gpsRawValue,
    "gps_status" to current.gpsStatus,
    "aircraft_serial" to current.aircraftSerial,
    "aircraft_model_code" to current.aircraftModelCode,
    "aircraft_model_name" to current.aircraftModelName,
    "aircraft_model_verified_at_ms" to current.aircraftModelVerifiedAtMs,
    "aircraft_firmware" to current.aircraftFirmware,
    "device_info" to current.deviceInfo,
    "diagnostic_report" to current.diagnosticReport,
    "four_g_message" to current.fourGMessage,
    "update_available" to current.updateAvailable,
    "update_downloading" to current.isDownloadingUpdate,
    "update_progress" to current.updateDownloadProgress
)

internal data class FourGIdentity(
    val payloadSerial: String,
    val modelCode: String?
)

private class LanWriteLease(
    private val hardwareLease: HardwareLock.Lease,
    private val releaseLedGate: () -> Unit
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            hardwareLease.close()
            releaseLedGate()
        }
    }
}

/**
 * Manages all app state and business logic.
 *
 * The UI never touches the transport layer directly. It calls methods on
 * this ViewModel, which runs operations on a background thread (Dispatchers.IO)
 * and updates the observable [state] flow. The UI reacts to state changes
 * automatically via Compose's collectAsStateWithLifecycle().
 *
 * @param app The Application context, used for SharedPreferences and asset loading
 */
class FccViewModel(private val app: Application) : AndroidViewModel(app) {

    companion object {
        val APP_VERSION: String = BuildConfig.VERSION_NAME

        private const val MAX_LOG_ENTRIES = 200
        /** How long the FCC diagnostic waits for each frame's ACK. */
        private const val DIAGNOSTIC_ACK_WINDOW_MS = 400
        private const val PREF_GPS_STATE = "gps_last_verified_state"
        private const val PREF_GPS_RAW = "gps_last_verified_raw"
        private const val PREF_GPS_AT = "gps_last_verified_at"
        private const val PREF_LED_STATE = "led_last_verified_state"
        private const val PREF_LED_RAW = "led_last_verified_raw"
        private const val PREF_LED_AT = "led_last_verified_at"
        internal const val PREF_AIRCRAFT_MODEL_CODE = "aircraft_model_code"
        internal const val PREF_AIRCRAFT_MODEL_NAME = "aircraft_model_name"
        internal const val PREF_AIRCRAFT_MODEL_AT = "aircraft_model_verified_at"
        internal const val PREF_AIRCRAFT_MODEL_SOURCE = "aircraft_model_source"
        internal const val AIRCRAFT_MODEL_SOURCE_UI = "dji_app_screen"
        internal const val AIRCRAFT_MODEL_SOURCE_DUML = "duml_passive"
        internal const val AIRCRAFT_MODEL_FRESH_MS = 5 * 60_000L
        internal const val PREF_UPDATE_CHANNEL = "update_channel"
        private val processLogLock = Any()
        private val processLogs = ArrayDeque<String>()
        private val lanDiagnosticBusy = AtomicBoolean(false)
        private val logcatCaptureBusy = AtomicBoolean(false)
        private val ledOperationBusy = AtomicBoolean(false)
        private val gpsOperationBusy = AtomicBoolean(false)
                @Volatile private var activeLanController: WeakReference<FccViewModel>? = null
        private val networkLogServer = NetworkLogServer(
            logSnapshot = {
                synchronized(processLogLock) { processLogs.toList() }
            },
            apiStatusSnapshot = {
                activeLanController?.get()?.lanStatusJson()
                    ?: LanJson.objectOf("ok" to false, "error" to "app_not_ready")
            },
            apiCommandHandler = { params ->
                activeLanController?.get()?.handleLanCommand(params)
                    ?: NetworkApiResponse(
                        503,
                        LanJson.objectOf("ok" to false, "error" to "app_not_ready")
                    )
            }
        )

        private val LAN_COMMANDS = listOf(
            "ping",
            "connect",
            "fcc_enable",
            "keepalive_start",
            "keepalive_stop",
            "home_point_wait_start",
            "home_point_wait_stop",
            "led_read",
            "led_on",
            "led_off",
            "gps_read",
            "gps_on",
            "gps_off",
            "device_info",
            "serial_probe",
            "four_g_probe",
            "four_g_activate",
            "update_check",
            "update_download",
            "launch_dji_fly",
            "duml_send",
            "duml_request",
            "duml_capture",
            "wire_exchange",
            "local_socket_inventory",
            "logcat_capture"
        )

        private val LOG_TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
        private val DIAGNOSTIC_TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)
        private val PERSISTED_TIME_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
        private val FULL_SERIAL_PATTERN = Regex("^1581[0-9A-Z]{12,18}$")
        private val MODEL_CODE_PATTERN = Regex("^W[AM][0-9]{3}[A-Z]?$")

        /**
         * Normalizes an identity returned by [DumlTransport.probeSerial]. Only
         * a full factory serial is accepted: the 4G request payload carries it
         * in the target-SN field of 51:1A, which the WLM resolves via
         * wlm_peer_dev_list_find — a short WA/WM model code is not a peer SN
         * and the request would be refused.
         */
        internal fun parseFourGIdentity(raw: String): FourGIdentity? {
            val normalized = raw.trim().uppercase(Locale.US)
            if (!FULL_SERIAL_PATTERN.matches(normalized)) return null
            return FourGIdentity(normalized, null)
        }

        private fun processLogSnapshot(): List<String> =
            synchronized(processLogLock) { processLogs.toList() }

        private fun appendProcessLog(entry: String) {
            synchronized(processLogLock) {
                processLogs.addLast(entry)
                while (processLogs.size > MAX_LOG_ENTRIES) processLogs.removeFirst()
            }
        }

        /** Allows the foreground service to publish lifecycle evidence to LAN logs. */
        internal fun logServiceEvent(message: String) {
            val time = LOG_TIME_FORMATTER.format(LocalTime.now())
            appendProcessLog("[$time] $message")
            activeLanController?.get()?.refreshProcessLogs()
        }
    }

    private val _state = MutableStateFlow(
        AppState(logMessages = processLogSnapshot().asReversed())
    )
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val transport = DumlTransport()
    private val prefs = app.getSharedPreferences("freefcc", Context.MODE_PRIVATE)
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            AutoFccSelection.PREF_MODE -> refreshAutoFccSelection()
            PREF_AIRCRAFT_MODEL_CODE,
            PREF_AIRCRAFT_MODEL_NAME,
            PREF_AIRCRAFT_MODEL_AT -> refreshAircraftModelIdentity()
        }
    }
    private var initialized = false
    private var routeLearner: Job? = null
    @Volatile private var aircraftIdentityVerified = false
    @Volatile private var verifiedAircraftIdentity = ""

    /**
     * Keeps one read-only connection to the local proxy while connected and
     * teaches the live route table from every valid frame. Yields when
     * hardware operations or port 40007 LED/GPS/HomePoint sessions are active.
     */
    private fun startRouteLearner() {
        routeLearner?.cancel()
        routeLearner = viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                if (!_state.value.wirelessOnly && !HardwareLock.busy.value &&
                    (transport.getDetectedPort() != DumlTransport.PORT_LED || !Port40007Lock.shouldYieldToLed())
                ) {
                    transport.listenContinuously {
                        isActive && !HardwareLock.busy.value &&
                            (transport.getDetectedPort() != DumlTransport.PORT_LED || !Port40007Lock.shouldYieldToLed())
                    }
                }
                delay(500)
            }
        }
    }

    private fun stopRouteLearner() {
        routeLearner?.cancel()
        routeLearner = null
    }

    /**
     * Runs one route discovery right after connecting, so component addresses
     * are known before the first apply. Discovery only reads and queries the
     * route table.
     */
    private fun primeRoutes() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                transport.discoverFccRouting(
                    _state.value.controllerModel, ::log, _state.value.wirelessOnly
                )
            } catch (_: Exception) {
            }
        }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        val savedChannel = prefs.getString(PREF_UPDATE_CHANNEL, "stable") ?: "stable"
        update { copy(updateChannel = savedChannel) }
        // MainActivity.onCreate() calls init() below on every Activity re-creation
        // (e.g. config change), but this class init{} runs exactly once per
        // ViewModel instance — the collector must live here, not in init().
        viewModelScope.launch {
            HardwareLock.busy.collect { busy -> update { copy(isHardwareBusy = busy) } }
        }
        viewModelScope.launch {
            FccRuntime.tracker.state.collect { runtime ->
                val hasWriteEvidence = runtime.lastSuccessfulWriteAtMs != null
                val keepaliveActive = runtime.keepaliveStatus == KeepaliveRuntimeStatus.STARTING ||
                    runtime.keepaliveStatus == KeepaliveRuntimeStatus.RUNNING
                val connected = runtime.controllerSessionEstablished
                update {
                    val fccActive = !cellularSession && hasWriteEvidence &&
                        fccOutcome != "failed" && fccOutcome != "mismatch"
                    copy(
                        isKeepaliveRunning = keepaliveActive,
                        isConnected = connected,
                        isFccEnabled = fccActive,
                        fccLastWriteAtMs = if (cellularSession) null else runtime.lastSuccessfulWriteAtMs,
                        message = when {
                            runtime.keepaliveStatus == KeepaliveRuntimeStatus.FAILED && runtime.error != null ->
                                runtime.error
                            runtime.keepaliveStatus == KeepaliveRuntimeStatus.STOPPED &&
                                runtime.lastAutomaticApplyAttempt?.outcome == FccApplyOutcome.ALL_WRITES_FLUSHED ->
                                "FCC frames sent after Home Point — $FCC_FRAMES_SENT_UNVERIFIED"
                            else -> message
                        },
                        status = resolveFccRuntimeStatus(
                            currentStatus = status,
                            isConnected = connected,
                            keepaliveStatus = runtime.keepaliveStatus,
                            hasWriteEvidence = fccActive
                        )
                    )
                }
            }
        }
        // Migrate the former single identity field into separate display
        // values. Cached values remain display-only until a fresh probe.
        val manual = prefs.getString("manual_aircraft_sn", "").orEmpty()
        val cachedIdentity = prefs.getString("aircraft_serial", "").orEmpty()
        val cachedModelCode = prefs.getString(PREF_AIRCRAFT_MODEL_CODE, "").orEmpty()
        val cachedModelName = prefs.getString(PREF_AIRCRAFT_MODEL_NAME, "").orEmpty()
        val cachedModelVerifiedAt = prefs.getLong(PREF_AIRCRAFT_MODEL_AT, 0L)
        val normalizedCached = cachedIdentity.trim().uppercase(Locale.US)
        val legacyModelCode = MODEL_CODE_PATTERN.find(normalizedCached)?.value.orEmpty()
        val cachedSerial = normalizedCached.takeUnless { legacyModelCode.isNotEmpty() }.orEmpty()
        if (cachedModelCode.isEmpty() && legacyModelCode.isNotEmpty()) {
            prefs.edit().putString(PREF_AIRCRAFT_MODEL_CODE, legacyModelCode).apply()
        }
        val shownSerial = manual.ifEmpty { cachedSerial }
        if (
            shownSerial.isNotEmpty() ||
            cachedModelCode.isNotEmpty() ||
            cachedModelName.isNotEmpty() ||
            legacyModelCode.isNotEmpty() ||
            manual.isNotEmpty()
        ) {
            update {
                copy(
                    aircraftSerial = shownSerial,
                    manualSerial = manual,
                    aircraftModelCode = cachedModelCode.ifEmpty { legacyModelCode },
                    aircraftModelName = cachedModelName,
                    aircraftModelVerifiedAtMs = cachedModelVerifiedAt.takeIf { it > 0L }
                )
            }
        }
        restorePersistedControlReadbacks()
    }

    /**
     * Stores (or clears) a manually-entered aircraft serial. A manual serial
     * takes priority over auto-detection everywhere — the reliable fallback
     * when the controller never surfaces the serial on its own.
     */
    fun setManualSerial(serial: String) {
        val s = serial.trim().uppercase()
        prefs.edit().putString("manual_aircraft_sn", s).apply()
        if (s.isEmpty()) {
            update { copy(manualSerial = "") }
            log("Manual serial cleared — auto-detection will be used")
        } else {
            update { copy(manualSerial = s, aircraftSerial = s) }
            val masked = DiagnosticReport.maskSerial(s)
            log(if (DumlTransport.isValidSerial(s)) "Manual serial saved ($masked)" else "Manual serial saved ($masked, unusual format)")
        }
    }

    private fun restorePersistedControlReadbacks() {
        val cachedGps = loadPersistedGpsReadback()
        val cachedLed = loadPersistedLedReadback()
        if (cachedGps == null && cachedLed == null) return

        update {
            copy(
                gpsState = cachedGps?.first?.state ?: gpsState,
                gpsRawValue = cachedGps?.first?.rawValue ?: gpsRawValue,
                gpsStatus = cachedGps?.let { persistedStatus("Last verified", gpsLabel(it.first), it.second) }
                    ?: gpsStatus,
                ledState = cachedLed?.first?.state ?: ledState,
                ledRawValue = cachedLed?.first?.rawValue ?: ledRawValue,
                ledStatus = cachedLed?.let { persistedStatus("Last verified", ledLabel(it.first), it.second) }
                    ?: ledStatus
            )
        }
    }

    private fun refreshAircraftModelIdentity() {
        val modelCode = prefs.getString(PREF_AIRCRAFT_MODEL_CODE, "").orEmpty()
        val modelName = prefs.getString(PREF_AIRCRAFT_MODEL_NAME, "").orEmpty()
        val verifiedAt = prefs.getLong(PREF_AIRCRAFT_MODEL_AT, 0L)
        update {
            copy(
                aircraftModelCode = modelCode,
                aircraftModelName = modelName,
                aircraftModelVerifiedAtMs = verifiedAt.takeIf { it > 0L }
            )
        }
    }

    private fun loadPersistedGpsReadback(): Pair<GpsReadback, Long>? {
        if (!prefs.contains(PREF_GPS_STATE) || !prefs.contains(PREF_GPS_RAW)) return null
        val state = runCatching {
            GpsState.valueOf(prefs.getString(PREF_GPS_STATE, null).orEmpty())
        }.getOrNull() ?: return null
        return GpsReadback(state, prefs.getInt(PREF_GPS_RAW, 0)) to prefs.getLong(PREF_GPS_AT, 0L)
    }

    private fun loadPersistedLedReadback(): Pair<LedReadback, Long>? {
        if (!prefs.contains(PREF_LED_STATE) || !prefs.contains(PREF_LED_RAW)) return null
        val state = runCatching {
            LedState.valueOf(prefs.getString(PREF_LED_STATE, null).orEmpty())
        }.getOrNull() ?: return null
        return LedReadback(state, prefs.getInt(PREF_LED_RAW, 0)) to prefs.getLong(PREF_LED_AT, 0L)
    }

    private fun persistGpsReadback(readback: GpsReadback, verifiedAtMs: Long) {
        prefs.edit()
            .putString(PREF_GPS_STATE, readback.state.name)
            .putInt(PREF_GPS_RAW, readback.rawValue)
            .putLong(PREF_GPS_AT, verifiedAtMs)
            .apply()
    }

    private fun persistLedReadback(readback: LedReadback, verifiedAtMs: Long) {
        prefs.edit()
            .putString(PREF_LED_STATE, readback.state.name)
            .putInt(PREF_LED_RAW, readback.rawValue)
            .putLong(PREF_LED_AT, verifiedAtMs)
            .apply()
    }

    private fun persistedStatus(prefix: String, label: String, verifiedAtMs: Long): String {
        val timestamp = if (verifiedAtMs > 0L) {
            PERSISTED_TIME_FORMATTER.format(
                Instant.ofEpochMilli(verifiedAtMs).atZone(ZoneId.systemDefault())
            )
        } else {
            "unknown time"
        }
        return "$prefix $label at $timestamp"
    }

    private fun gpsLabel(readback: GpsReadback): String = when (readback.state) {
        GpsState.ON -> "ON"
        GpsState.OFF -> "OFF"
        GpsState.UNEXPECTED -> "UNEXPECTED (0x%02X)".format(Locale.US, readback.rawValue)
        GpsState.UNKNOWN -> "UNKNOWN"
    }

    private fun ledLabel(readback: LedReadback): String = when (readback.state) {
        LedState.ON -> "ON"
        LedState.OFF -> "OFF"
        LedState.PARTIAL -> "PARTIAL (0x%02X)".format(Locale.US, readback.rawValue)
        LedState.UNKNOWN -> "UNKNOWN"
    }

    /**
     * Claims the shared hardware lock for one user operation. Waits briefly so
     * an in-flight background keepalive tick does not abort an explicit action.
     */
    private fun beginHardwareOp(): HardwareLock.Lease? = HardwareLock.tryBeginWithin(2_500)

    /** Serializes LAN probes and holds hardware gates only through socket flush. */
    private fun beginLanWrite(): LanWriteLease? {
        val hardwareLease = beginHardwareOp() ?: return null
        if (!ledOperationBusy.compareAndSet(false, true)) {
            hardwareLease.close()
            return null
        }
        return LanWriteLease(hardwareLease) { ledOperationBusy.set(false) }
    }

    fun init() {
        activeLanController = WeakReference(this)
        if (initialized) return
        initialized = true
        val model = try { Build.DEVICE } catch (_: Exception) { "unknown" }
        val cellular = prefs.contains("cellular_aircraft")
        val selectedAutoMode = if (cellular) null else AutoFccSelection.load(app)
        prefs.edit().remove("auto_fcc").apply()
        // v1.5.12 and earlier persisted a write as if it were current FCC
        // state. Ignore and remove that stale cross-process evidence.
        prefs.edit().remove("fcc_sequence_written").apply()
        val keepaliveRequested = FccKeepaliveService.isRunningFlagSet(app)
        if (cellular && keepaliveRequested) {
            FccKeepaliveService.stop(app, clearSelection = false)
        }
        val runtime = FccRuntime.tracker.state.value
        val liveMonitor = !cellular && keepaliveRequested &&
            (runtime.keepaliveStatus == KeepaliveRuntimeStatus.STARTING ||
                runtime.keepaliveStatus == KeepaliveRuntimeStatus.RUNNING)
        if (!cellular && keepaliveRequested && !liveMonitor) {
            FccKeepaliveService.clearStaleRequest(app)
            log("Cleared stale Auto FCC marker")
        }
        update {
            val connected = runtime.controllerSessionEstablished
            val restoredStatus = resolveFccRuntimeStatus(
                currentStatus = if (connected) "connected" else "disconnected",
                isConnected = connected,
                keepaliveStatus = runtime.keepaliveStatus,
                hasWriteEvidence = runtime.lastSuccessfulWriteAtMs != null
            )
            copy(
                controllerModel = model,
                status = restoredStatus,
                isConnected = connected,
                isKeepaliveRunning = liveMonitor,
                cellularSession = cellular,
                selectedAutoMode = selectedAutoMode,
                isFloatingButtonEnabled = FloatingButtonService.isEnabled(app),
                isFccEnabled = !cellular && runtime.lastSuccessfulWriteAtMs != null,
                fccLastWriteAtMs = if (cellular) null else runtime.lastSuccessfulWriteAtMs,
                message = when {
                    cellular -> "4G session active — FCC paused until 4G is stopped."
                    liveMonitor -> "Waiting for current Home Point..."
                    runtime.keepaliveStatus == KeepaliveRuntimeStatus.FAILED ->
                        runtime.error ?: "Auto FCC failed. Start the preferred mode again."
                    runtime.lastSuccessfulWriteAtMs != null ->
                        "FCC frames sent — $FCC_FRAMES_SENT_UNVERIFIED"
                    else -> ""
                }
            )
        }
        log("FreeFCC Custom v$APP_VERSION started on $model")

        if (prefs.getBoolean("lan_log_enabled", false)) {
            setLanLoggingEnabled(true)
        }

        if (liveMonitor) {
            log("Existing Auto FCC run retained")
        } else if (selectedAutoMode != null) {
            if (FccKeepaliveService.startSelectedMode(app)) {
                log("Restored selected Auto FCC mode: ${selectedAutoMode.wireValue}")
            } else if (
                selectedAutoMode == AutoFccMode.HOME_POINT_TEXT &&
                !FccKeepaliveService.isDjiFlyTextAccessEnabled(app)
            ) {
                update {
                    copy(
                        message = "Enable FreeFCC Custom Home Point Test in Accessibility settings."
                    )
                }
            }
        }

        checkForUpdates()
    }

    // --- LAN logging ---

    fun setLanLoggingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("lan_log_enabled", enabled).apply()
        if (!enabled) {
            networkLogServer.close()
            update { copy(isLanLogStarting = false, lanLogUrl = "", lanLogMessage = "LAN control bridge stopped") }
            log("LAN control bridge stopped")
            return
        }
        if (_state.value.isLanLogStarting) return

        update { copy(isLanLogStarting = true, lanLogMessage = "Finding the private Wi-Fi address...") }
        runOnIO {
            try {
                val endpoint = networkLogServer.start()
                update {
                    copy(
                        isLanLogStarting = false,
                        lanLogUrl = endpoint.url,
                        lanLogMessage = "Ready on ${endpoint.address}:${endpoint.port}"
                    )
                }
                log("LAN control bridge ready at ${endpoint.address}:${endpoint.port} (password hidden from log)")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                networkLogServer.close()
                val reason = e.message ?: e.javaClass.simpleName
                update { copy(isLanLogStarting = false, lanLogUrl = "", lanLogMessage = "LAN control bridge failed: $reason") }
                log("LAN control bridge failed: $reason")
            }
        }
    }

    /** Rebinds the process-wide bridge when the controller's Wi-Fi address changed. */
    fun refreshLanBridgeBinding() {
        activeLanController = WeakReference(this)
        if (!prefs.getBoolean("lan_log_enabled", false) || _state.value.isLanLogStarting) return
        val current = networkLogServer.currentEndpoint()
        if (current != null) {
            update {
                copy(
                    lanLogUrl = current.url,
                    lanLogMessage = "Ready on ${current.address}:${current.port}"
                )
            }
            return
        }
        setLanLoggingEnabled(true)
    }

    // --- Connection ---

    /**
     * Connects to the DUML proxy, auto-detecting the correct port.
     * Probes for the aircraft serial number after connecting.
     */
    fun connect(autoMode: AutoFccMode? = null): Boolean {
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy — please wait for the current operation to finish.")
            return false
        }
        update { copy(status = "connecting", message = "Connecting to controller...") }
        log("Connecting to controller...")

        runOnIO {
            var connected = false
            var wirelessOnlyConnection = false
            var portLease: Port40007Lock.Lease? = null
            try {
                // A learned route belongs to one link session; start clean.
                DumlTransport.learnedRoutes.clear()
                if (transport.connectRadio(_state.value.controllerModel, ::log)) {
                    connected = true
                    val detectedPort = transport.getDetectedPort()
                    wirelessOnlyConnection = detectedPort < 0
                    FccRuntime.tracker.beginHardwareSession(detectedPort.takeIf { it > 0 })
                    log("Controller connected")
                    log(if (detectedPort > 0) "DUML port detected: $detectedPort" else "Wireless-only connection")
                    if (wirelessOnlyConnection) {
                        stopRouteLearner()
                    } else {
                        startRouteLearner()
                    }
                    var serial = ""
                    if (!wirelessOnlyConnection && transport.isReachable(DumlTransport.PORT_LED)) {
                        portLease = Port40007Lock.acquireForLed()
                        if (portLease != null) {
                            val serialSessionLease = DumlPortSessionLock.tryBegin(DumlTransport.PORT_LED)
                            serial = if (serialSessionLease != null) {
                                try {
                                    transport.probeSerial(timeoutMs = 2_500, port = DumlTransport.PORT_LED)
                                } finally {
                                    serialSessionLease.close()
                                }
                            } else {
                                log("Aircraft S/N probe skipped — port 40007 is busy")
                                ""
                            }
                            if (serial.isNotEmpty()) {
                                aircraftIdentityVerified = true
                                verifiedAircraftIdentity = serial
                                storeAircraftIdentity(serial)
                            } else {
                                aircraftIdentityVerified = false
                                verifiedAircraftIdentity = ""
                            }
                            ledOperationBusy.set(true)
                            update { copy(isLedBusy = true, ledStatus = "Reading LED state after Connect...") }
                            try {
                                applyLedReadback(
                                    readLedState(DumlTransport()),
                                    "LED state unavailable after Connect"
                                )
                            } finally {
                                ledOperationBusy.set(false)
                                update { copy(isLedBusy = false) }
                            }
                        } else {
                            log("Port 40007 busy — skipped initial LED/serial probe")
                        }
                    } else if (!wirelessOnlyConnection && detectedPort > 0) {
                        val fallbackSession = DumlPortSessionLock.tryBegin(detectedPort)
                        if (fallbackSession != null) {
                            serial = try {
                                transport.probeSerial(timeoutMs = 1_500, port = detectedPort)
                            } finally {
                                fallbackSession.close()
                            }
                            if (serial.isNotEmpty()) {
                                aircraftIdentityVerified = true
                                verifiedAircraftIdentity = serial
                                storeAircraftIdentity(serial)
                            } else {
                                aircraftIdentityVerified = false
                                verifiedAircraftIdentity = ""
                            }
                        }
                    }
                    update {
                        copy(
                            status = "connected",
                            message = if (serial.isNotEmpty()) {
                                "Connected — ${DiagnosticReport.maskSerial(serial)}"
                            } else if (wirelessOnlyConnection) {
                                "Connected (wireless-only link)"
                            } else {
                                "Connected"
                            },
                            isConnected = true,
                            wirelessOnly = wirelessOnlyConnection,
                            aircraftSerial = serial.ifEmpty { manualSerial.ifEmpty { aircraftSerial } }
                        )
                    }
                    if (serial.isNotEmpty()) log("Aircraft serial: ${DiagnosticReport.maskSerial(serial)}")
                    if (!wirelessOnlyConnection) primeRoutes()
                } else {
                    stopRouteLearner()
                    FccRuntime.tracker.controllerSessionLost()
                    update {
                        copy(
                            status = "disconnected",
                            message = "Controller not found. Make sure the drone is powered on and linked.",
                            isConnected = false,
                            wirelessOnly = false
                        )
                    }
                    log("Connection failed — is the drone powered on?")
                }
            } finally {
                portLease?.let(Port40007Lock::releaseFromLed)
                hardwareLease.close()
            }
            if (connected && !wirelessOnlyConnection && !_state.value.cellularSession && autoMode != null) {
                if (startKeepalive(autoMode)) {
                    log(
                        if (autoMode == AutoFccMode.HOME_POINT_TEXT) {
                            "Connect completed — waiting for DJI Fly Home Point text"
                        } else {
                            "Connect completed — periodic FCC mode started (10s)"
                        }
                    )
                }
            }
        }
        return true
    }

    // --- FCC ---

    /** Selection is local to this session. Changing it never sends a command. */
    fun selectFccMode(mode: FccMode) {
        update { if (isHardwareBusy || isBusy || isRunningDiagnostic) this else copy(fccMode = mode) }
    }

    private fun fccProfile(mode: FccMode): Profiles.Profile {
        val model = _state.value.controllerModel
        val started = android.os.SystemClock.elapsedRealtime()
        if (_state.value.isBusy) update { copy(message = "Checking firmware routes…") }
        val wirelessOnly = _state.value.wirelessOnly
        var discovered = transport.discoverFccRouting(model, ::log, wirelessOnly)
        // New FW may rely on component addresses advertised in periodic
        // telemetry rather than a discovery reply. Listen once before giving up.
        if (mode == FccMode.NEW_FW && !discovered.routed && !DumlTransport.learnedRoutes.hasLearnedRoutes()) {
            transport.learnPassively(1500)
            if (DumlTransport.learnedRoutes.hasLearnedRoutes()) {
                log("Route table learned from passive telemetry")
                discovered = transport.discoverFccRouting(model, ::log, wirelessOnly)
            }
        }
        check(!wirelessOnly || discovered.wirelessOnly) {
            "Wireless route lost. Check the aircraft link and retry. Nothing sent."
        }
        val routerOk = transport.isRouterReachable()
        val preferred = discovered.forMode(
            mode,
            model,
            wlmAvailable = mode != FccMode.AUTO && (discovered.datagram || routerOk)
        )
        val routing = if (preferred.datagram && !routerOk) preferred.fallbackToTcp() else preferred
        val path = when {
            routing.routed -> FccPath.ROUTED
            routing.compact -> FccPath.COMPACT
            else -> FccPath.LEGACY
        }
        if (path != FccPath.LEGACY && FccKeepaliveService.isRunningFlagSet(app)) stopKeepalive()
        val description = routing.describe()
        update { copy(fccPath = path, appliedVia = description) }
        log("$description · discovery ${android.os.SystemClock.elapsedRealtime() - started} ms")
        // New FW uses the 21-frame profile once component routes are known and
        // falls back to the 5-frame profile when no route was learned.
        val hasRoutes = discovered.routed || DumlTransport.learnedRoutes.hasLearnedRoutes()
        val compact = routing.compact || (mode == FccMode.NEW_FW && !hasRoutes)
        return Profiles.load(app, if (compact) "fcc_compact.json" else "fcc.json", routing)
    }

    /**
     * Switches the radio to FCC mode using discovered firmware routing when
     * available, or the legacy TCP profile (with country read-first check)
     * otherwise.
     */
    fun enableFcc(): Boolean {
        if (_state.value.cellularSession || _state.value.is4gBusy) {
            log("FCC apply skipped — stop the active 4G session first.")
            return false
        }
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy — please wait for the current operation to finish.")
            return false
        }
        val runtime = FccRuntime.tracker.state.value
        val effectivePort = runtime.controllerPort
            ?: transport.getDetectedPort().takeIf { it > 0 }
            ?: DumlTransport.PORT
        val sessionLease = if (_state.value.wirelessOnly) null else DumlPortSessionLock.tryBegin(effectivePort)
        if (!_state.value.wirelessOnly && sessionLease == null) {
            hardwareLease.close()
            update { copy(message = "DUML port $effectivePort busy — wait for the current session to finish.") }
            log("DUML port $effectivePort busy — wait for Auto FCC or diagnostics to finish.")
            return false
        }
        update { copy(status = "applying", isBusy = true, busyProgress = 0f, message = "Sending FCC request...") }
        log("Sending FCC request...")

        runOnIO {
            var autoStartMode: AutoFccMode? = null
            try {
                val profile = fccProfile(_state.value.fccMode)
                val isLegacyPath = _state.value.fccPath == FccPath.LEGACY &&
                    !profile.routing.datagram && !profile.routing.routed && !profile.routing.compact
                val countryResult = if (isLegacyPath) {
                    FccCountryRegion.ensure(transport, effectivePort).also { cr ->
                        log(
                            "FCC country: initial=${cr.initialCountry ?: "unknown"}, " +
                                "writes=${cr.writeAttempts}, " +
                                "write_ack=${cr.writeAckMatched}, " +
                                "read=${cr.readCompleted}, " +
                                "read_ack=${cr.readAckMatched}, " +
                                "observed=${cr.observedCountry ?: "unknown"}, verified=${cr.verified}"
                        )
                    }
                } else {
                    null
                }
                val expectedWrites = profile.frames.size * profile.rounds
                val applyPort = if (profile.routing.datagram) profile.port else effectivePort
                val attempt = FccRuntime.tracker.beginApply(
                    origin = FccApplyOrigin.MANUAL,
                    port = applyPort,
                    expectedWrites = expectedWrites
                )
                val sending = "Sending ${profile.frames.size} frames × ${profile.rounds} rounds"
                log("$sending · frame ${profile.interFrameDelay} ms · round ${profile.interRoundDelay} ms · port $applyPort")
                update { copy(message = sending) }

                val started = android.os.SystemClock.elapsedRealtime()
                val services = ControllerServices(_state.value.controllerModel)
                services.begin()
                val result = try {
                    RegionApplier(transport).apply(
                        profile = profile,
                        requested = Region.FCC,
                        verify = true,
                        port = if (profile.routing.datagram) null else effectivePort,
                        onProgress = { progress ->
                            update {
                                copy(
                                    busyProgress = progress,
                                    message = if (progress == 1f) "Reading radio region…" else sending
                                )
                            }
                        },
                        onWritesDone = { services.end() }
                    )
                } finally {
                    services.end()
                }
                val report = result.report
                val readback = result.readback ?: countryResult?.observedCountry
                val acked = result.acked
                val rejected = result.rejected
                val verdict = if (result.readback == null && isLegacyPath && countryResult?.observedCountry != null) {
                    ApplyPolicy.decide(
                        requested = Region.FCC,
                        writesOk = report.anyWriteOk,
                        acked = acked,
                        rejected = rejected,
                        readback = countryResult.observedCountry
                    )
                } else {
                    result.verdict
                }
                val flushedWrites = expectedWrites - report.count(AckStatus.WRITE_FAILED)
                val allWritesOk = report.allWritesOk
                FccRuntime.tracker.finishApply(
                    startedAtMs = attempt.startedAtMs,
                    flushedWrites = flushedWrites,
                    matchingAcks = acked,
                    outcome = if (allWritesOk) {
                        FccApplyOutcome.ALL_WRITES_FLUSHED
                    } else {
                        FccApplyOutcome.PARTIAL_WRITE_FAILURE
                    }
                )
                val summary = if (profile.routing.datagram) {
                    "Wireless write: ${report.acks.size} attempted, ${report.count(AckStatus.WRITE_FAILED)} failed"
                } else {
                    report.summary()
                }
                update { copy(lastAckSummary = summary) }
                log("$summary · ${android.os.SystemClock.elapsedRealtime() - started} ms — ${verdict.detail}")
                val failures = report.acks.filter {
                    it.status == AckStatus.WRITE_FAILED || it.status == AckStatus.ACK_ERROR
                }
                if (failures.isNotEmpty()) {
                    log(failures.joinToString(limit = 6) {
                        "R${it.round + 1} #${it.index + 1} %02x:%02x→%02x ".format(it.cmdSet, it.cmdId, it.dst) +
                            (it.retCode?.let { code -> "rejected %02x".format(code) } ?: "write failed")
                    })
                }
                log("Region readback: ${readback ?: "no response"}")

                val outcome = verdict.outcome
                if (outcome != ApplyOutcome.FAILED) {
                    FccHaptics.vibrateSuccess(app)
                    val message = when (outcome) {
                        ApplyOutcome.VERIFIED -> "FCC region confirmed - ${verdict.detail}"
                        ApplyOutcome.SENT -> "FCC frames sent - $FCC_FRAMES_SENT_UNVERIFIED (${verdict.detail})"
                        ApplyOutcome.MISMATCH -> "FCC frames sent, but ${verdict.detail} - RF mode not confirmed"
                        ApplyOutcome.FAILED -> "FCC switch failed - ${verdict.detail}"
                    }
                    update {
                        copy(
                            status = when {
                                outcome == ApplyOutcome.VERIFIED -> "fcc_written"
                                outcome == ApplyOutcome.SENT && isLegacyPath -> "fcc_written"
                                else -> "connected"
                            },
                            message = message,
                            isFccEnabled = outcome != ApplyOutcome.MISMATCH,
                            isBusy = false,
                            busyProgress = 1f,
                            isConnected = true,
                            fccOutcome = outcome.name.lowercase(),
                            fccDetail = verdict.detail,
                            regionReadback = readback.orEmpty(),
                            appliedVia = appliedVia.ifEmpty { "DUML proxy" }
                        )
                    }
                    log(message)
                    if (_state.value.fccPath == FccPath.LEGACY && !_state.value.wirelessOnly) {
                        // Legacy switch stays sticky while the region hold is
                        // re-applied: start the selected Auto FCC mode (or the
                        // periodic 10 s mode when none is selected).
                        autoStartMode = AutoFccSelection.load(app) ?: AutoFccMode.PERIODIC_10S
                    }
                } else {
                    update {
                        copy(
                            status = "connected",
                            message = "FCC apply failed — RC link unreachable. Make sure the drone is on and linked.",
                            isFccEnabled = false,
                            isBusy = false,
                            busyProgress = 0f,
                            fccOutcome = ApplyOutcome.FAILED.name.lowercase(),
                            fccDetail = verdict.detail,
                            appliedVia = appliedVia.ifEmpty { "DUML proxy" }
                        )
                    }
                    log("FCC apply failed — writes failed")
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                FccRuntime.tracker.state.value.lastApplyAttempt
                    ?.takeIf { it.origin == FccApplyOrigin.MANUAL && it.finishedAtMs == null }
                    ?.let { attempt ->
                        FccRuntime.tracker.finishApply(
                            startedAtMs = attempt.startedAtMs,
                            flushedWrites = attempt.flushedWrites,
                            matchingAcks = attempt.matchingAcks,
                            outcome = FccApplyOutcome.ERROR
                        )
                    }
                log("FCC apply error: ${e.message}")
                update {
                    copy(
                        status = "connected",
                        message = "FCC apply error: ${e.message}",
                        isFccEnabled = false,
                        isBusy = false,
                        busyProgress = 0f,
                        fccOutcome = "failed"
                    )
                }
            } finally {
                sessionLease?.close()
                hardwareLease.close()
            }
            autoStartMode?.let { mode ->
                if (startKeepalive(mode)) {
                    log("FCC frames sent - started Auto FCC: ${mode.wireValue} ($FCC_FRAMES_SENT_UNVERIFIED)")
                } else {
                    log("FCC frames sent but Auto FCC (${mode.wireValue}) could not start")
                }
            }
        }
        return true
    }

    /**
     * Restores the factory-flashed region with the CE restore profile.
     * Stops Auto FCC first so a background tick cannot re-apply FCC right
     * after the restore.
     */
    fun disableFcc(): Boolean {
        if (_state.value.fccPath == FccPath.ROUTED || _state.value.cellularSession || _state.value.wirelessOnly) {
            return false
        }
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy - please wait for the current operation to finish.")
            return false
        }
        val runtime = FccRuntime.tracker.state.value
        val effectivePort = runtime.controllerPort
            ?: transport.getDetectedPort().takeIf { it > 0 }
            ?: DumlTransport.PORT
        val sessionLease = DumlPortSessionLock.tryBegin(effectivePort)
        if (sessionLease == null) {
            hardwareLease.close()
            update { copy(message = "DUML port $effectivePort busy — wait for the current session to finish.") }
            log("DUML port $effectivePort busy — wait for Auto FCC or diagnostics to finish.")
            return false
        }
        stopKeepalive()
        update { copy(status = "restoring", isBusy = true, busyProgress = 0f, message = "Restoring CE region...") }
        log("Restoring CE region...")

        runOnIO {
            try {
                val profile = Profiles.load(app, "ce_restore.json")
                log("Loaded CE restore profile: ${profile.frames.size} frame(s), ${profile.rounds} round(s), port $effectivePort")
                val services = ControllerServices(_state.value.controllerModel)
                services.begin()
                val result = try {
                    RegionApplier(transport).apply(
                        profile = profile,
                        requested = Region.CE,
                        port = effectivePort,
                        onProgress = { progress -> update { copy(busyProgress = progress) } },
                        onWritesDone = { services.end() }
                    )
                } finally {
                    services.end()
                }
                update { copy(lastAckSummary = result.report.summary()) }
                log("${result.report.summary()} - ${result.verdict.detail}")
                result.readback?.let { log("Region readback: $it") }
                val outcome = result.verdict.outcome
                if (outcome != ApplyOutcome.FAILED) {
                    FccRuntime.tracker.clearWriteEvidence()
                }
                val message = when (outcome) {
                    ApplyOutcome.VERIFIED -> "CE restore active - ${result.verdict.detail}"
                    ApplyOutcome.SENT -> "CE restore frames sent - ${result.verdict.detail}"
                    ApplyOutcome.MISMATCH -> "CE restore frames sent, but ${result.verdict.detail}"
                    ApplyOutcome.FAILED -> "CE restore failed - ${result.verdict.detail}"
                } + if (outcome != ApplyOutcome.FAILED) {
                    ". If DJI Fly still shows FCC, restart the aircraft and the controller."
                } else {
                    ""
                }
                update {
                    copy(
                        status = "connected",
                        message = message,
                        isFccEnabled = false,
                        isBusy = false,
                        busyProgress = if (outcome == ApplyOutcome.FAILED) 0f else 1f,
                        isConnected = true,
                        fccOutcome = outcome.name.lowercase(),
                        fccDetail = result.verdict.detail,
                        regionReadback = result.readback.orEmpty(),
                        appliedVia = "CE restore · TCP"
                    )
                }
                log(message)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                log("CE restore error: ${e.message}")
                update {
                    copy(
                        status = "connected",
                        message = "CE restore error: ${e.message}",
                        isBusy = false,
                        busyProgress = 0f,
                        fccOutcome = "failed",
                        appliedVia = "CE restore · TCP"
                    )
                }
            } finally {
                sessionLease.close()
                hardwareLease.close()
            }
        }
        return true
    }

    /**
     * Runs one round of the selected FCC profile with a long ACK window and
     * records per-frame results and firmware versions.
     */
    fun runFccDiagnostic() {
        if (!isControllerReachable() || _state.value.cellularSession) return
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy - stop the keepalive or wait for the current operation, then retry the diagnostic.")
            return
        }
        val runtime = FccRuntime.tracker.state.value
        val effectivePort = runtime.controllerPort
            ?: transport.getDetectedPort().takeIf { it > 0 }
            ?: DumlTransport.PORT
        val sessionLease = if (_state.value.wirelessOnly) null else DumlPortSessionLock.tryBegin(effectivePort)
        if (!_state.value.wirelessOnly && sessionLease == null) {
            hardwareLease.close()
            log("FCC diagnostic skipped - DUML port $effectivePort is busy")
            return
        }
        update { copy(isRunningDiagnostic = true, diagnosticReport = "") }
        log("Running FCC diagnostic...")

        runOnIO {
            try {
                val profile = fccProfile(_state.value.fccMode)
                val routing = profile.routing
                val builder = DumlBuilder()
                // Read-only version inquiries (GENERAL 0x00/0x01).
                // dst 0 = controller, 3 = aircraft flight controller, 9 = aircraft-side radio.
                val versions = listOf(0 to "Controller", 3 to "Aircraft FC", 9 to "Aircraft radio").map { (dst, label) ->
                    val frame = builder.buildFrame(
                        DumlFrame(sender = 130, cmdType = 32, cmdSet = 0, cmdId = 1, dst = dst, payload = ByteArray(0))
                    )
                    val payload = transport.queryRadio(frame, 500, routing, effectivePort)
                    label to if (payload == null || payload.isEmpty()) {
                        "no response"
                    } else {
                        firmwareVersionFrom(payload)?.let { "Firmware: $it" } ?: "Incomplete version reply"
                    }
                }
                val aircraftFirmwareFromDiagnostic = versions.firstOrNull { it.first == "Aircraft FC" }
                    ?.second
                    ?.substringAfter("Firmware: ", "")
                    ?.trim()
                    .orEmpty()
                if (aircraftFirmwareFromDiagnostic.isNotEmpty()) {
                    update { copy(aircraftFirmware = aircraftFirmwareFromDiagnostic) }
                }
                val regionBefore = transport.readRegion(port = effectivePort, routing = routing)
                val linkMode = ApplyPolicy.describeLinkMode(WlmProbe.read())

                val report = transport.sendFramesDetailed(
                    frames = profile.frames,
                    rounds = 1,
                    interFrameDelayMs = profile.interFrameDelay,
                    readWindowMs = DIAGNOSTIC_ACK_WINDOW_MS,
                    port = if (routing.datagram) profile.port else effectivePort,
                    waitForAck = true,
                    datagram = routing.datagram,
                    routeFrames = true
                )

                val regionAfter = transport.readRegion(port = effectivePort, routing = routing)
                val acked = report.count(AckStatus.ACK_OK)
                val rejected = report.count(AckStatus.ACK_ERROR)
                val verdict = ApplyPolicy.decide(Region.FCC, report.allWritesOk, acked, rejected, regionAfter)
                update {
                    copy(
                        lastAckSummary = report.summary(),
                        fccOutcome = verdict.outcome.name.lowercase(),
                        fccDetail = verdict.detail,
                        regionReadback = regionAfter.orEmpty()
                    )
                }

                val text = DiagnosticReport.format(
                    appVersion = APP_VERSION,
                    controllerModel = _state.value.controllerModel,
                    port = if (routing.datagram) -1 else effectivePort,
                    aircraftSerial = _state.value.aircraftSerial,
                    timestamp = DIAGNOSTIC_TIME_FORMATTER.format(LocalDateTime.now()),
                    versions = versions + listOf(
                        "FCC path" to routing.describe(),
                        "Region readback" to "${regionBefore ?: "no response"} → ${regionAfter ?: "no response"}",
                        "4G link mode" to linkMode
                    ),
                    report = report
                )
                update { copy(isRunningDiagnostic = false, diagnosticReport = text) }
                log("FCC diagnostic done - ${report.summary()}")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                log("FCC diagnostic error: ${e.message}")
                update { copy(isRunningDiagnostic = false, diagnosticReport = "Error: ${e.message}") }
            } finally {
                sessionLease?.close()
                hardwareLease.close()
            }
        }
    }

    // --- Auto FCC foreground modes ---

    /**
     * Starts either the continuous DJI Fly text mode or the periodic country-check mode.
     */
    fun startKeepalive(mode: AutoFccMode = AutoFccMode.HOME_POINT_TEXT): Boolean {
        if (_state.value.fccPath != FccPath.LEGACY || _state.value.cellularSession ||
            _state.value.is4gBusy || _state.value.wirelessOnly) {
            return false
        }
        return try {
            FccKeepaliveService.start(app, mode)
            log(
                if (mode == AutoFccMode.HOME_POINT_TEXT) {
                    "Started Auto FCC — waiting for DJI Fly Home Point text"
                } else {
                    "Started Auto FCC — sending the profile every 10s"
                }
            )
            true
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            log("Could not start Auto FCC: ${e.message}")
            false
        }
    }

    fun setAutoFccMode(mode: AutoFccMode, enabled: Boolean): Boolean {
        if (enabled && (_state.value.cellularSession || _state.value.is4gBusy ||
                _state.value.wirelessOnly || _state.value.fccPath != FccPath.LEGACY)) {
            return false
        }
        val currentMode = AutoFccSelection.load(app)
        val nextMode = AutoFccSelection.updatedMode(currentMode, mode, enabled)
        if (nextMode == currentMode && !enabled) return true
        if (
            nextMode == AutoFccMode.HOME_POINT_TEXT &&
            !FccKeepaliveService.isDjiFlyTextAccessEnabled(app)
        ) {
            return false
        }

        if (nextMode == null) {
            AutoFccSelection.save(app, null)
            update { copy(selectedAutoMode = null) }
            FccKeepaliveService.stop(app)
            AppForegroundService.refresh(app)
            log("Auto FCC selection cleared")
            return true
        }

        if (currentMode != null && currentMode != nextMode) {
            FccKeepaliveService.stop(app, clearSelection = false)
        }
        val started = startKeepalive(nextMode)
        if (started) {
            AutoFccSelection.save(app, nextMode)
            update { copy(selectedAutoMode = nextMode) }
            AppForegroundService.refresh(app)
            log("Selected Auto FCC mode: ${nextMode.wireValue}")
        } else {
            if (currentMode != null && currentMode != nextMode) {
                AutoFccSelection.save(app, null)
                update { copy(selectedAutoMode = null) }
            }
            AppForegroundService.refresh(app)
        }
        return started
    }

    fun refreshAutoFccSelection() {
        val cellular = prefs.contains("cellular_aircraft")
        val selected = if (cellular) null else AutoFccSelection.load(app)
        val floatingEnabled = FloatingButtonService.isEnabled(app)
        if (_state.value.selectedAutoMode != selected ||
            _state.value.isFloatingButtonEnabled != floatingEnabled ||
            _state.value.cellularSession != cellular
        ) {
            update {
                copy(
                    cellularSession = cellular,
                    selectedAutoMode = selected,
                    isFloatingButtonEnabled = floatingEnabled
                )
            }
        }
    }

    fun setFloatingButtonEnabled(enabled: Boolean) {
        FloatingButtonService.setEnabled(app, enabled)
        update { copy(isFloatingButtonEnabled = enabled) }
        log(if (enabled) "Floating button enabled" else "Floating button disabled")
    }

    /** Stops either foreground Auto FCC mode. */
    fun stopKeepalive() {
        AutoFccSelection.save(app, null)
        update { copy(selectedAutoMode = null) }
        FccKeepaliveService.stop(app)
        AppForegroundService.refresh(app)
        log("Auto FCC stopped")
    }

    // --- Launch DJI Fly ---

    /**
     * Launches DJI Fly on consumer controllers, with DJI Go 4 and DJI Pilot 2
     * fallbacks for older/enterprise controllers. Auto FCC can continue in the
     * background while the flight app runs.
     */
    fun launchDjiFly(): Boolean {
        val pm = app.packageManager
        // Try the standard launch intent first
        var intent = pm.getLaunchIntentForPackage("dji.go.v5")
        if (intent != null) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                app.startActivity(intent)
                log("Launched DJI Fly")
                return true
            } catch (_: Exception) {}
        }

        // Fallback 1b: try Vitya modded DJI Fly (dji.go.v6)
        intent = pm.getLaunchIntentForPackage("dji.go.v6")
        if (intent != null) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                app.startActivity(intent)
                log("Launched DJI Fly (Vitya)")
                return true
            } catch (_: Exception) {}
        }

        // Fallback: try explicit component — DJI Fly's main activity
        for (pkg in listOf("dji.go.v5", "dji.go.v6")) {
            for (activityName in listOf(
                "dji.pilot2.lite.LauncherActivity",
                "dji.go.v5.MainActivity",
                "dji.pilot2.lite.LiteLauncherActivity",
                "dji.go.v5.SplashActivity"
            )) {
                val explicitIntent = android.content.Intent().apply {
                    component = android.content.ComponentName(pkg, activityName)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    app.startActivity(explicitIntent)
                    log(if (pkg == "dji.go.v6") "Launched DJI Fly (Vitya)" else "Launched DJI Fly")
                    return true
                } catch (_: Exception) {}
            }
        }

        // Fallback 2: try dji.go.v4
        intent = pm.getLaunchIntentForPackage("dji.go.v4")
        if (intent != null) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                app.startActivity(intent)
                log("Launched DJI Go 4")
                return true
            } catch (_: Exception) {}
        }

        // Fallback 3: DJI Pilot 2 on RC Plus / enterprise controllers.
        intent = pm.getLaunchIntentForPackage("com.dji.industry.pilot")
        if (intent != null) {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                app.startActivity(intent)
                log("Launched DJI Pilot 2")
                return true
            } catch (_: Exception) {}
        }

        log("DJI Fly, Vitya, DJI Go 4, or DJI Pilot 2 is not installed or cannot launch")
        return false
    }

    // --- 4G ---

    /**
     * Sends the targeted 4G activation request: a single 0x51:0x1A
     * wlm_service_mode_switch_req frame (liveview HYBRID + aircraft serial as
     * target SN). The serial is embedded in the payload at runtime.
     * 4G frames are sent via Unix domain socket (/duss/mb/0x205), not TCP.
     *
     * After the write, the response frame is awaited on the same socket and
     * interpreted (see the readback paragraph below) — but a missing response
     * still cannot confirm the aircraft activated 4G. The WLM
     * refuses the switch (resp 3,3,3) until it has seen LTE availability
     * (dongle beacon/pairing), so a dongle-equipped, linked aircraft is a
     * hard precondition. There is no "off" action: no send-only command
     * exists to reliably deactivate it.
     *
     * Guards:
     * 1. Identity must be the full 1581... factory serial: the payload carries
     *    it in the target-SN field of 51:1A, which the WLM resolves via
     *    wlm_peer_dev_list_find. A short WA/WM model code is not a peer SN and
     *    the request would be refused.
     * 2. The controller's 4G endpoint must be present (the abstract socket
     *    must be connectable). This does not identify external vs integrated
     *    cellular hardware; it only proves the DUSS route is exposed.
     *
     * After the write, the response frame is awaited on the same socket and
     * the WLM resp codes are shown to the user ((3,3,3) = LTE link not
     * available yet, (9,9,9) = invalid request). No response within the read
     * window means "status unknown", never a confirmation.
     */
    fun send4gActivationFrames(): Boolean {
        if (_state.value.is4gBusy || _state.value.cellularSession) return false
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy — please wait for the current operation to finish.")
            return false
        }
        update { copy(is4gBusy = true, busyProgress = 0f, fourGMessage = "") }
        log("Sending 4G activation frames...")

        runOnIO {
            try {
                val identity = parseFourGIdentity(getOrProbeSerial())
                if (identity == null) {
                    update {
                        copy(
                            is4gBusy = false,
                            fourGMessage = "No full aircraft serial (1581...). Power on and link the drone, then refresh its S/N. The 4G request needs the exact serial — a model code is refused by the WLM."
                        )
                    }
                    log("4G activation failed — probe did not return a full 1581... serial")
                    return@runOnIO
                }

                log("4G identity accepted for targeted send: full factory S/N")

                // Guard 2: endpoint pre-check — fast-fail if the DUSS route does not exist.
                if (!transport.is4gEndpointReachable()) {
                    update {
                        copy(is4gBusy = false, fourGMessage = "4G DUSS endpoint /duss/mb/0x205 is not reachable for the current link.")
                    }
                    log("4G activation aborted — DUSS endpoint /duss/mb/0x205 is not connectable")
                    return@runOnIO
                }

                val profile = Profiles.load4g(app, identity.payloadSerial)
                log("Loaded 4G profile: ${profile.frames.size} targeted frame(s) (serial: ${DiagnosticReport.maskSerial(identity.payloadSerial)})")

                // 4G uses Unix domain socket, not TCP. After writing we wait
                // for the 51:1A response on the same socket and interpret the
                // WLM resp codes; a timeout means "status unknown", not a
                // rejection.
                val result = transport.sendFramesUnixAwaitResponse(
                    frames = profile.frames,
                    expectedCmdSet = 0x51,
                    expectedCmdId = 0x1A,
                    interFrameDelayMs = profile.interFrameDelay
                ) { progress -> update { copy(busyProgress = progress) } }

                if (!result.allWritten) {
                    update { copy(is4gBusy = false, fourGMessage = "4G apply failed while writing to the DUSS endpoint") }
                    log("4G activation failed — at least one frame write failed on the Unix socket")
                    return@runOnIO
                }

                val resp = result.responsePayload
                val message = interpretFourGResponse(resp)
                update { copy(is4gBusy = false, busyProgress = 0f, fourGMessage = message) }
                log("4G activation: frame written; response=${resp?.joinToString(" ") { "%02X".format(it) } ?: "none (timeout)"} → $message")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                log("4G activation error: ${e.message}")
                update { copy(is4gBusy = false, fourGMessage = "4G error: ${e.message}") }
            } finally {
                hardwareLease.close()
            }
        }
        return true
    }

    /**
     * Maps the 51:1A wlm_service_mode_switch_req response payload to an honest
     * user message. The WLM replies via wlm_mode_switch_resp with three resp
     * bytes + a 4-byte retcode: (0,0,0) = accepted (link-switch FSM started),
     * (3,3,3) = requested mode not eligible right now (LTE link not
     * available — dongle not paired/activated), (9,9,9) = invalid
     * service_type/mode in the payload. Other documented error triplets
     * (5,5,5)/(7,7,7)/(8,8,8) — duplicate request, target not found,
     * link-mode gate — are reported verbatim as hex.
     */
    private fun interpretFourGResponse(resp: ByteArray?): String {
        if (resp == null) {
            return "Frame written, but no response within the read window — 4G status unknown. The DUSS router may not route the reply to this app."
        }
        fun triplet(v: Int) = resp.size >= 3 &&
            resp[0] == v.toByte() && resp[1] == v.toByte() && resp[2] == v.toByte()
        return when {
            triplet(0) -> "4G switch request ACCEPTED by the controller (resp 0,0,0) — the link switch is running; check 4G status on the aircraft."
            triplet(3) -> "4G switch REFUSED by the controller (resp 3,3,3): LTE link is not available yet. Pair and activate the cellular dongle first, then retry."
            triplet(9) -> "4G request rejected as invalid (resp 9,9,9) — please report this response."
            else -> "4G request answered: ${resp.joinToString(" ") { "%02X".format(it) }} — check 4G status on the aircraft."
        }
    }

    /** Checks only whether the controller exposes the local 4G DUSS endpoint. */
    fun probe4gEndpoint() {
        runOnIO {
            val reachable = transport.is4gEndpointReachable()
            val message = if (reachable) {
                "4G endpoint reachable - hardware type and activation compatibility are still unknown"
            } else {
                "4G endpoint not reachable for the current aircraft/controller state"
            }
            update { copy(fourGMessage = message) }
            log("4G endpoint probe: /duss/mb/0x205 ${if (reachable) "reachable" else "not reachable"}")
        }
    }

    /**
     * Reads the radio's actual link mode (SDR / transitioning / HYBRID) from
     * the wireless-link service without writing anything to the aircraft.
     * When [monitor] is true (background UI refresh), skips quietly if hardware
     * is busy and logs only when the mode changes.
     */
    fun check4gLink(monitor: Boolean = false) {
        if (_state.value.is4gBusy) return
        val lease = HardwareLock.tryBegin(silent = monitor) ?: return
        if (!monitor) update { copy(is4gBusy = true, busyProgress = 0f, fourGMessage = "") }
        runOnIO {
            try {
                val dongle = if (monitor) true else transport.is4gEndpointReachable()
                val mode = WlmProbe.read()
                val text = ApplyPolicy.describeLinkMode(mode)
                val changed = _state.value.fourGLinkMode != text
                val message = when {
                    monitor -> if (changed) "" else _state.value.fourGMessage
                    mode == WlmProbe.LinkMode.HYBRID -> "4G link is up - the radio reports HYBRID."
                    !dongle && mode == WlmProbe.LinkMode.UNKNOWN ->
                        "No 4G module endpoint found on this controller, and the radio did not report a link mode."
                    mode == WlmProbe.LinkMode.UNKNOWN -> "The radio did not report its link mode."
                    else -> "$text. Turn on Enhanced Transmission (4G) in DJI Fly."
                }
                update {
                    copy(
                        is4gBusy = if (monitor) is4gBusy else false,
                        fourGLinkMode = text,
                        fourGMessage = message
                    )
                }
                if (!monitor || changed) {
                    log(
                        if (monitor) "4G link: $text"
                        else "4G link check: $text (4G endpoint ${if (dongle) "present" else "not found"})"
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!monitor) {
                    update { copy(is4gBusy = false, fourGMessage = "4G check error: ${e.message}") }
                }
            } finally {
                if (!monitor) update { copy(is4gBusy = false) }
                lease.close()
            }
        }
    }

    /**
     * Experimental WA341 4G session toggle: sets CN region & `dbg.wlm_link_ctrl`
     * on activation, or clears link control and restores CE region on stop.
     */
    fun change4g(serial: String, enable: Boolean) {
        val state = _state.value
        if (state.is4gBusy) return
        val owner = prefs.getString("cellular_aircraft", null)
        val autoFccActive = !state.cellularSession &&
            (AutoFccSelection.load(app) != null || FccKeepaliveService.isRunningFlagSet(app))
        val error = when {
            !state.isConnected -> "Connect first."
            autoFccActive -> "Turn off Auto-FCC first."
            !CellularSession.validSerial(serial) -> "Enter the full 20-character serial."
            owner != null && owner != serial -> "Use the aircraft serial that started this session."
            else -> null
        }
        if (error != null) {
            update { copy(fourGMessage = error) }
            return
        }
        val action = if (enable) "on" else "off"
        update {
            copy(
                is4gBusy = true,
                busyProgress = 0f,
                fourGMessage = "Checking 4G prerequisites…",
                fourGLinkMode = ""
            )
        }
        log("4G $action requested")
        runOnIO {
            val hardwareLease = beginHardwareOp()
            if (hardwareLease == null) {
                update { copy(is4gBusy = false, fourGMessage = "Radio busy. Wait a moment and retry.") }
                return@runOnIO
            }
            try {
                fun setHoldFcc(hold: Boolean) {
                    if (hold && owner == serial) return
                    val edit = prefs.edit()
                    if (hold) edit.putString("cellular_aircraft", serial) else edit.remove("cellular_aircraft")
                    check(edit.commit()) { "Cannot save 4G session state" }
                    if (hold) FccRuntime.tracker.clearWriteEvidence()
                    update {
                        copy(
                            cellularSession = hold,
                            selectedAutoMode = if (hold) null else selectedAutoMode,
                            isFccEnabled = false,
                            fccOutcome = "",
                            fccDetail = "",
                            regionReadback = "",
                            appliedVia = "",
                            lastAckSummary = "",
                            status = "connected",
                            fourGMessage = "Changing 4G link…"
                        )
                    }
                }
                val session = CellularSession(
                    ControllerCellularLink(transport, _state.value.controllerModel),
                    holdFcc = ::setHoldFcc
                )
                val services = ControllerServices(_state.value.controllerModel)
                services.begin()
                val result = try {
                    session.change(serial, enable)
                } finally {
                    services.end()
                }
                val text = ApplyPolicy.describeLinkMode(result.mode)
                var message = result.message
                if (!enable && result.requestSent) {
                    delay(600)
                    val ceServices = ControllerServices(_state.value.controllerModel)
                    ceServices.begin()
                    val restored = try { session.restoreCe() } finally { ceServices.end() }
                    if (restored && result.mode == WlmProbe.LinkMode.UNKNOWN) {
                        setHoldFcc(false)
                    }
                    message = if (restored) "$message CE region restored." else "$message CE restore did not confirm."
                    log(if (restored) "4G off: CE region restored" else "4G off: CE restore did not confirm")
                }
                update { copy(fourGLinkMode = text, fourGMessage = message) }
                log("4G $action: $text · $message")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                update { copy(fourGMessage = "Session storage failed. Check the link and region before flight.") }
                log("4G $action: cannot save session")
            } finally {
                update { copy(is4gBusy = false) }
                hardwareLease.close()
            }
        }
    }

    // --- GPS ---

    /** Reads the aircraft master `gps_enable` parameter without changing it. */
    fun refreshGpsState(): Boolean {
        if (!gpsOperationBusy.compareAndSet(false, true)) {
            log("GPS busy — please wait.")
            return false
        }
        update {
            copy(
                isGpsBusy = true,
                gpsState = GpsState.UNKNOWN,
                gpsRawValue = null,
                gpsStatus = "Reading GPS state..."
            )
        }
        log("Reading GPS state...")

        runOnIO {
            try {
                var readback: GpsReadback? = null
                var attemptedRead = false

                for (attempt in 1..3) {
                    val portLease = Port40007Lock.acquireForLed()
                    if (portLease == null) {
                        log("GPS status attempt $attempt/3 failed to acquire port 40007")
                    } else {
                        try {
                            attemptedRead = true
                            readback = readGpsState(DumlTransport(), attempts = 1)
                        } finally {
                            Port40007Lock.releaseFromLed(portLease)
                        }
                    }

                    if (readback != null) break
                    if (attempt < 3) {
                        log("GPS status attempt $attempt/3 missing; reopening port")
                        delay(150)
                    }
                }

                applyGpsReadback(
                    readback,
                    if (attemptedRead) "GPS state unavailable" else "GPS port busy"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                log("GPS read error: ${e.message}")
                update {
                    copy(
                        gpsState = GpsState.UNKNOWN,
                        gpsRawValue = null,
                        gpsStatus = "State unavailable"
                    )
                }
            } finally {
                gpsOperationBusy.set(false)
                update { copy(isGpsBusy = false) }
            }
        }
        return true
    }

    private suspend fun readGpsState(
        gpsTransport: DumlTransport,
        attempts: Int = if (GpsControlProtocol.address.isConfirmed) 3 else 2
    ): GpsReadback? {
        val windowMs = if (GpsControlProtocol.address.isConfirmed) 1_500 else 800
        repeat(attempts) { attempt ->
            val readback = ParameterAddress.read(
                transport = gpsTransport,
                address = GpsControlProtocol.address,
                readWindowMs = windowMs,
                buildRequest = { hash -> GpsControlProtocol.buildReadRequest(hash) },
                parse = GpsControlProtocol::parse
            )
            if (readback != null) return readback
            if (attempt < attempts - 1) {
                log("GPS readback missing; retrying")
                delay(150)
            }
        }
        return null
    }

    private fun applyGpsReadback(readback: GpsReadback?, unavailableMessage: String) {
        if (readback == null) {
            val cached = loadPersistedGpsReadback()
            update {
                copy(
                    gpsState = cached?.first?.state ?: GpsState.UNKNOWN,
                    gpsRawValue = cached?.first?.rawValue,
                    gpsStatus = cached?.let {
                        persistedStatus("$unavailableMessage; last verified", gpsLabel(it.first), it.second)
                    } ?: unavailableMessage
                )
            }
            log("GPS state readback unavailable")
            return
        }

        val verifiedAtMs = System.currentTimeMillis()
        val label = gpsLabel(readback)
        persistGpsReadback(readback, verifiedAtMs)
        update {
            copy(
                gpsState = readback.state,
                gpsRawValue = readback.rawValue,
                gpsStatus = "Verified $label"
            )
        }
        log("GPS state read back: $label")
    }

    /** Writes an explicit master GPS state five times, then verifies on fresh leases. */
    fun setGps(enabled: Boolean): Boolean {
        if (!gpsOperationBusy.compareAndSet(false, true)) {
            log("GPS busy — please wait.")
            return false
        }
        val requestedLabel = if (enabled) "ON" else "OFF"
        update {
            copy(
                isGpsBusy = true,
                gpsState = GpsState.UNKNOWN,
                gpsRawValue = null,
                gpsStatus = "Turning GPS ${requestedLabel.lowercase(Locale.US)}..."
            )
        }
        log("Turning GPS ${requestedLabel.lowercase(Locale.US)}...")

        runOnIO {
            var portLease: Port40007Lock.Lease? = null
            var followUpRead = false
            try {
                portLease = Port40007Lock.acquireForLed()
                if (portLease == null) {
                    update { copy(gpsStatus = "GPS port busy") }
                    log("GPS command failed to acquire port 40007")
                    return@runOnIO
                }

                // Find out what this aircraft calls the parameter before writing to it.
                if (!GpsControlProtocol.address.isConfirmed) {
                    ParameterAddress.read(
                        transport = DumlTransport(),
                        address = GpsControlProtocol.address,
                        readWindowMs = 2_500,
                        buildRequest = { hash -> GpsControlProtocol.buildReadRequest(hash) },
                        parse = GpsControlProtocol::parse
                    )
                }

                var anyWriteSucceeded = false

                for (attempt in 1..5) {
                    update { copy(gpsStatus = "GPS $requestedLabel attempt $attempt/5...") }
                    log("GPS $requestedLabel attempt $attempt/5")

                    val request = GpsControlProtocol.buildWriteRequest(enabled)
                    val writeSucceeded = DumlTransport().sendFrame(
                        frame = Profiles.wrapFrame(request),
                        readWindowMs = 150,
                        port = DumlTransport.PORT_LED
                    )
                    anyWriteSucceeded = anyWriteSucceeded || writeSucceeded
                    if (attempt < 5) {
                        log("GPS $requestedLabel write sent; repeating bounded command")
                        delay(100)
                    }
                }

                if (!anyWriteSucceeded) {
                    log("GPS $requestedLabel command transport failed")
                    update { copy(gpsStatus = "GPS command transport failed") }
                } else {
                    // Live rc520 evidence: the command can apply physically,
                    // while reads in the same port lease never return. Clear
                    // stale state now and refresh only after releasing 40007.
                    prefs.edit()
                        .remove(PREF_GPS_STATE)
                        .remove(PREF_GPS_RAW)
                        .remove(PREF_GPS_AT)
                        .apply()
                    update {
                        copy(
                            gpsState = GpsState.UNKNOWN,
                            gpsRawValue = null,
                            gpsStatus = "$requestedLabel commands sent; waiting for fresh status..."
                        )
                    }
                    followUpRead = true
                    log("GPS $requestedLabel commands sent; scheduling fresh-port status read")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("GPS error: ${e.message}")
                update {
                    copy(
                        gpsState = GpsState.UNKNOWN,
                        gpsRawValue = null,
                        gpsStatus = "Error: ${e.message}"
                    )
                }
            } finally {
                portLease?.let(Port40007Lock::releaseFromLed)
                if (!followUpRead) {
                    gpsOperationBusy.set(false)
                    update { copy(isGpsBusy = false) }
                }
            }

            if (followUpRead) {
                try {
                    delay(250)
                } finally {
                    gpsOperationBusy.set(false)
                }
                log("Starting GPS status refresh on a fresh port 40007 lease")
                if (!refreshGpsState()) {
                    update { copy(isGpsBusy = false) }
                }
            }
        }
        return true
    }

    // --- LED ---

    /** Reads the current aircraft lamp parameter without changing it. */
    fun refreshLedState(): Boolean = refreshLedState(onWireAttemptFinished = null)

    private fun refreshLedState(
        onWireAttemptFinished: ((Boolean) -> Unit)?
    ): Boolean {
        if (!ledOperationBusy.compareAndSet(false, true)) {
            log("LED busy — please wait.")
            return false
        }
        update {
            copy(
                isLedBusy = true,
                ledState = LedState.UNKNOWN,
                ledRawValue = null,
                ledStatus = "Reading LED state..."
            )
        }
        log("Reading LED state...")

        runOnIO {
            var portLease: Port40007Lock.Lease? = null
            var wireAttempted = false
            try {
                portLease = Port40007Lock.acquireForLed()
                if (portLease == null) {
                    update { copy(ledStatus = "LED port busy") }
                    log("LED read failed to pause the Home Point listener")
                    return@runOnIO
                }
                wireAttempted = true
                applyLedReadback(
                    readLedState(DumlTransport()),
                    "LED state unavailable"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("LED read error: ${e.message}")
                update {
                    copy(
                        ledState = LedState.UNKNOWN,
                        ledRawValue = null,
                        ledStatus = "State unavailable"
                    )
                }
            } finally {
                portLease?.let(Port40007Lock::releaseFromLed)
                ledOperationBusy.set(false)
                update { copy(isLedBusy = false) }
                onWireAttemptFinished?.invoke(wireAttempted)
            }
        }
        return true
    }

    private suspend fun readLedState(
        ledTransport: DumlTransport,
        attempts: Int = if (LedReadbackProtocol.address.isConfirmed) 3 else 2
    ): LedReadback? {
        val windowMs = if (LedReadbackProtocol.address.isConfirmed) 1_500 else 800
        repeat(attempts) { attempt ->
            val readback = ParameterAddress.read(
                transport = ledTransport,
                address = LedReadbackProtocol.address,
                readWindowMs = windowMs,
                buildRequest = { hash -> LedReadbackProtocol.buildRequest(hash) },
                parse = LedReadbackProtocol::parse
            )
            if (readback != null) return readback
            if (attempt < attempts - 1) {
                log("LED readback missing; retrying")
                delay(150)
            }
        }
        return null
    }

    private fun applyLedReadback(readback: LedReadback?, unavailableMessage: String) {
        if (readback == null) {
            val cached = loadPersistedLedReadback()
            update {
                copy(
                    ledState = cached?.first?.state ?: LedState.UNKNOWN,
                    ledRawValue = cached?.first?.rawValue,
                    ledStatus = cached?.let {
                        persistedStatus("$unavailableMessage; last verified", ledLabel(it.first), it.second)
                    } ?: unavailableMessage
                )
            }
            log("LED state readback unavailable")
            return
        }

        val verifiedAtMs = System.currentTimeMillis()
        val label = ledLabel(readback)
        persistLedReadback(readback, verifiedAtMs)
        update {
            copy(
                ledState = readback.state,
                ledRawValue = readback.rawValue,
                ledStatus = "Verified $label"
            )
        }
        log("LED state read back: $label")
    }

    /**
     * Turns the aircraft arm LEDs on or off.
     * Uses port 40007 (different from the standard 40009 DUML port).
     * Requires DJI Fly running with the aircraft connected.
     *
     * Sends the LED command in up to two verified cycles. Each cycle uses
     * 2 bursts of 5 writes (10 total), matching the reference app's pattern.
     *
     * **Does NOT hold HardwareLock.** LED uses a dedicated process-wide port
     * 40007 lease and Auto FCC profile writes use the shared hardware lock.
     *
     * @param on true for LED ON, false for LED OFF
     */
    fun setLed(on: Boolean): Boolean {
        if (!ledOperationBusy.compareAndSet(false, true)) {
            log("LED busy — please wait.")
            return false
        }
        update {
            copy(
                isLedBusy = true,
                ledState = LedState.UNKNOWN,
                ledRawValue = null,
                ledStatus = if (on) "Turning LEDs on..." else "Turning LEDs off..."
            )
        }
        log(if (on) "Turning LEDs on..." else "Turning LEDs off...")

        runOnIO {
            var portLease: Port40007Lock.Lease? = null
            try {
                portLease = Port40007Lock.acquireForLed()
                if (portLease == null) {
                    update { copy(ledStatus = "LED port busy") }
                    log("LED command failed to pause the Home Point listener")
                    return@runOnIO
                }
                val fileName = if (on) "led_on.json" else "led_off.json"
                val loadedProfile = Profiles.load(app, fileName)
                log("Loaded LED profile: ${loadedProfile.frames.size} frames (port ${loadedProfile.port})")

                // Separate transport instance — the LED command on port 40007
                // must not share state with the FCC transport on port 40009.
                val ledTransport = DumlTransport()

                val expectedState = if (on) LedState.ON else LedState.OFF
                val requestedLabel = if (on) "ON" else "OFF"
                var allWritesSucceeded = true
                var readback: LedReadback? = null

                // One manual press may perform two complete reference-pattern
                // command cycles. Live RC Pro 2 testing needed the second manual
                // press, so stop as soon as a matching readback confirms state.
                for (commandAttempt in 1..2) {
                    update { copy(ledStatus = "LED $requestedLabel attempt $commandAttempt/2...") }
                    log("LED $requestedLabel attempt $commandAttempt/2")

                    val profile = LedProfileHash.retargeted(
                        loadedProfile,
                        LedReadbackProtocol.address
                    )

                    // 2 connection bursts × 5 writes each = 10 total sends.
                    for (burst in 0 until 2) {
                        if (burst > 0) delay(100)
                        val success = ledTransport.sendFrames(
                            frames = profile.frames,
                            rounds = 5,
                            interFrameDelayMs = 100,
                            interRoundDelayMs = 0,
                            readWindowMs = 100,
                            port = profile.port
                        )
                        if (!success) allWritesSucceeded = false
                    }

                    delay(200)
                    readback = readLedState(ledTransport, attempts = 1)
                    if (readback?.state == expectedState) {
                        log("LED $requestedLabel verified after attempt $commandAttempt/2")
                        break
                    }
                    if (commandAttempt < 2) {
                        log("LED $requestedLabel not verified; retrying command")
                        delay(250)
                    }
                }

                if (!allWritesSucceeded) {
                    log("LED command transport was incomplete; reading actual state anyway")
                } else {
                    log("LED $requestedLabel command cycle finished")
                }
                applyLedReadback(
                    readback,
                    if (allWritesSucceeded) {
                        if (on) "ON command sent; state unknown" else "OFF command sent; state unknown"
                    } else {
                        "Command transport incomplete; state unknown"
                    }
                )
                val finalReadback = readback
                if (finalReadback != null && finalReadback.state != expectedState) {
                    log("LED verification mismatch after 2 attempts: requested $requestedLabel, read ${finalReadback.state}")
                    update {
                        copy(ledStatus = "Mismatch after 2 attempts: requested $requestedLabel, read ${finalReadback.state.name}")
                    }
                }
            } catch (e: Exception) {
                log("LED error: ${e.message}")
                update {
                    copy(
                        ledState = LedState.UNKNOWN,
                        ledRawValue = null,
                        ledStatus = "Error: ${e.message}"
                    )
                }
            } finally {
                portLease?.let(Port40007Lock::releaseFromLed)
                ledOperationBusy.set(false)
                update { copy(isLedBusy = false) }
            }
        }
        return true
    }

    // --- Device Info ---

    /**
     * Queries the controller for hardware version, bootloader version, and
     * firmware version via the GENERAL VersionInquiry command
     * (cmd_set=0, cmd_id=1). Uses sendAndReceive to capture the response.
     */
    fun queryDeviceInfo(): Boolean {
        if (!isControllerReachable()) return false
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy — please wait for the current operation to finish.")
            return false
        }
        val effectivePort = FccRuntime.tracker.state.value.controllerPort
            ?: transport.getDetectedPort().takeIf { it > 0 }
            ?: DumlTransport.PORT
        val sessionLease = DumlPortSessionLock.tryBegin(effectivePort)
        if (sessionLease == null) {
            hardwareLease.close()
            log("Device info unavailable while DUML port $effectivePort is busy")
            update { copy(deviceInfo = "DUML port busy — try again after Home Point monitoring") }
            return false
        }

        update { copy(isQueryingInfo = true) }
        log("Querying device info...")

        runOnIO {
            try {
                val profile = Profiles.load(app, "device_info.json")
                if (profile.frames.isEmpty()) {
                    update { copy(isQueryingInfo = false, deviceInfo = "device_info.json is empty") }
                    log("Device info: profile has no frames")
                    return@runOnIO
                }
                val frame = profile.frames.first()

                val response = transport.sendAndReceive(frame, profile.readWindowMs, effectivePort)

                if (response == null || response.isEmpty()) {
                    update { copy(isQueryingInfo = false, deviceInfo = "No response from controller") }
                    log("Device info: no response")
                    return@runOnIO
                }

                val info = formatVersionResponse(response)
                val firmware = firmwareVersionFrom(response)
                update {
                    copy(
                        isQueryingInfo = false,
                        deviceInfo = info,
                        aircraftFirmware = firmware ?: aircraftFirmware
                    )
                }
                log("Device info received: ${response.size} bytes")
            } catch (e: Exception) {
                log("Device info error: ${e.message}")
                update { copy(isQueryingInfo = false, deviceInfo = "Error: ${e.message}") }
            } finally {
                sessionLease.close()
                hardwareLease.close()
            }
        }
        return true
    }

    fun probeSerial(): Boolean {
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy — please wait for the current operation to finish.")
            return false
        }
        log("Reading aircraft serial...")
        update { copy(isProbingSerial = true) }
        runOnIO {
            var portLease: Port40007Lock.Lease? = null
            var sessionLease: DumlPortSessionLock.Lease? = null
            try {
                val effectivePort = DumlTransport.PORT_LED
                portLease = Port40007Lock.acquireForLed()
                if (portLease == null) {
                    log("Serial probe could not reserve port 40007")
                    return@runOnIO
                }
                sessionLease = DumlPortSessionLock.tryBegin(effectivePort)
                if (sessionLease == null) {
                    log("Serial probe skipped — DUML port $effectivePort is busy")
                    return@runOnIO
                }
                var serial = transport.probeSerialActive(800, effectivePort)
                if (serial.isEmpty()) {
                    log("No reply to the serial query — listening for telemetry (up to 8s)...")
                    serial = transport.probeSerial(8000, effectivePort)
                }
                if (serial.isNotEmpty()) {
                    aircraftIdentityVerified = true
                    verifiedAircraftIdentity = serial
                    storeAircraftIdentity(serial)
                    log("Aircraft identity: ${DiagnosticReport.maskSerial(serial)} (cached)")
                } else {
                    aircraftIdentityVerified = false
                    verifiedAircraftIdentity = ""
                    log("No serial detected — power on and link the aircraft with the live view up, or enter it manually.")
                }
            } finally {
                update { copy(isProbingSerial = false) }
                sessionLease?.close()
                portLease?.let(Port40007Lock::releaseFromLed)
                hardwareLease.close()
            }
        }
        return true
    }

    /**
     * Identity the accessibility service read off the DJI app screen. The code
     * may be missing: not every controller publishes one, and the name alone
     * is still the answer for the Info tab.
     */
    private fun cachedScreenModel(): AircraftModelIdentity? {
        if (prefs.getString(PREF_AIRCRAFT_MODEL_SOURCE, "") != AIRCRAFT_MODEL_SOURCE_UI) return null
        val readAt = prefs.getLong(PREF_AIRCRAFT_MODEL_AT, 0L)
        if (System.currentTimeMillis() - readAt >= AIRCRAFT_MODEL_FRESH_MS) return null
        val name = prefs.getString(PREF_AIRCRAFT_MODEL_NAME, "").orEmpty()
        if (name.isEmpty()) return null
        return AircraftModelIdentity(prefs.getString(PREF_AIRCRAFT_MODEL_CODE, "").orEmpty(), name)
    }

    fun refreshAircraftIdentity(): Boolean {
        val hardwareLease = beginHardwareOp()
        if (hardwareLease == null) {
            log("Hardware busy — please wait for the current operation to finish.")
            return false
        }
        log("Refreshing aircraft identity...")
        runOnIO {
            try {
                // The DJI app screen is the primary source. A port is opened
                // only when it did not yield the product code.
                val screenModel = cachedScreenModel()
                val model = if (screenModel != null && screenModel.modelCode.isNotEmpty()) {
                    null
                } else {
                    AircraftModelProbe.capture(FccRuntime.tracker.state.value.controllerPort)
                }
                when {
                    model == null && screenModel != null -> log(
                        "Aircraft model from the DJI app screen: ${screenModel.modelName} " +
                            "(${screenModel.modelCode.ifEmpty { "code not published" }})"
                    )

                    model != null -> {
                        // A name printed on screen outranks the one the bus
                        // reports: it is what DJI Fly itself shows the pilot.
                        val name = screenModel?.modelName.orEmpty().ifEmpty { model.modelName }
                        prefs.edit().apply {
                            if (model.modelCode.isNotEmpty()) {
                                putString(PREF_AIRCRAFT_MODEL_CODE, model.modelCode)
                            }
                            if (name.isNotEmpty()) {
                                putString(PREF_AIRCRAFT_MODEL_NAME, name)
                            }
                            putString(PREF_AIRCRAFT_MODEL_SOURCE, AIRCRAFT_MODEL_SOURCE_DUML)
                            putLong(PREF_AIRCRAFT_MODEL_AT, System.currentTimeMillis())
                        }.apply()
                        log(
                            "Aircraft model: " +
                                "${name.ifEmpty { "unknown" }} " +
                                "(${model.modelCode.ifEmpty { "unknown" }})"
                        )
                    }

                    else -> log("Aircraft model not present in the current passive DUML window")
                }

                var portLease: Port40007Lock.Lease? = null
                var sessionLease: DumlPortSessionLock.Lease? = null
                try {
                    portLease = Port40007Lock.acquireForLed()
                    if (portLease != null) {
                        sessionLease = DumlPortSessionLock.tryBegin(DumlTransport.PORT_LED)
                        val serial = if (sessionLease != null) {
                            transport.probeSerial(2_500, DumlTransport.PORT_LED)
                        } else {
                            ""
                        }
                        if (serial.isNotEmpty()) {
                            aircraftIdentityVerified = true
                            verifiedAircraftIdentity = serial
                            storeAircraftIdentity(serial)
                            log("Aircraft identity refreshed and cached")
                        }
                    }
                } finally {
                    sessionLease?.close()
                    portLease?.let(Port40007Lock::releaseFromLed)
                }

                if (
                    (model == null || model.modelName.isEmpty()) &&
                    app.packageManager.getLaunchIntentForPackage("dji.go.v5") != null
                ) {
                    log("Opening DJI Fly so it can publish the aircraft model name")
                    launchDjiFly()
                }
            } finally {
                hardwareLease.close()
            }
        }
        return true
    }

    // --- Updates ---

    fun setUpdateChannel(channel: String) {
        prefs.edit().putString(PREF_UPDATE_CHANNEL, channel).apply()
        downloadedApk = null
        downloadedApkVersion = null
        update {
            copy(
                updateChannel = channel,
                isUpdateDownloaded = false,
                updateAvailable = false,
                updateError = ""
            )
        }
        log("Switched update channel to: ${if (channel == "experimental") "Experimental (Beta)" else "Stable"}")
        checkForUpdates(force = true)
    }

    fun checkForUpdates(force: Boolean = false) {
        if (_state.value.isCheckingUpdate) return
        val channel = prefs.getString(PREF_UPDATE_CHANNEL, "stable") ?: "stable"
        val lastCheck = prefs.getLong("last_update_check", 0)
        val now = System.currentTimeMillis()
        if (!force && (now - lastCheck) in 0L until (60 * 60 * 1000L) && _state.value.updateChecked && _state.value.updateInfo != null) {
            return
        }
        update { copy(isCheckingUpdate = true, updateChannel = channel) }
        log("Checking for updates (${if (channel == "experimental") "Experimental" else "Stable"})...")

        runOnIO {
            val info = UpdateChecker.fetchLatest(includePreRelease = (channel == "experimental"))
            if (info == null) {
                val reason = UpdateChecker.lastError.ifEmpty { "GitHub unreachable" }
                update { copy(isCheckingUpdate = false, updateChecked = true, updateChannel = channel, updateError = reason) }
                log("Update check failed - $reason. Tap Retry to try again.")
                return@runOnIO
            }

            prefs.edit().putLong("last_update_check", System.currentTimeMillis()).apply()

            val isNewer = info.isNewerThan(APP_VERSION, channel)

            update {
                copy(
                    updateChannel = channel,
                    updateInfo = info,
                    isCheckingUpdate = false,
                    updateChecked = true,
                    updateAvailable = isNewer,
                    updateError = ""
                )
            }
            if (isNewer) {
                log("Update available (${if (info.isPreRelease) "Beta" else "Stable"}): v${info.version}")
            } else {
                log("App is up to date (v$APP_VERSION)")
            }
        }
    }

    private var downloadedApk: java.io.File? = null
    private var downloadedApkVersion: String? = null

    /**
     * Checks if the app can install packages. If not, opens the system
     * Settings page for "Install unknown apps" so the user can grant it.
     * Returns true if permission is already granted, false if we opened
     * Settings. The install permission is requested at install time, not
     * before downloading: on controllers that hide the "Install unknown apps"
     * page, gating the download on it meant the update could never even be
     * downloaded.
     */
    fun ensureInstallPermission(): Boolean {
        val pm = app.packageManager
        if (!pm.canRequestPackageInstalls()) {
            log("Install permission needed — opening Settings. Grant 'Install unknown apps' for FreeFCC Custom, then tap Install again.")
            val settingsIntent = android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
            ).apply {
                data = android.net.Uri.parse("package:${app.packageName}")
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            }
            try {
                app.startActivity(settingsIntent)
            } catch (_: Exception) {
                log("Settings page not available — you may need to install updates via SD card + FileManager.")
            }
            return false
        }
        return true
    }

    fun downloadUpdate() {
        val info = _state.value.updateInfo ?: return
        if (_state.value.isDownloadingUpdate) return
        // Permission is requested at install time, not here: the download
        // must remain possible even where the Settings page is hidden.
        update {
            copy(
                isDownloadingUpdate = true,
                updateDownloadProgress = 0f,
                isUpdateDownloaded = false,
                updateError = ""
            )
        }
        log("Downloading update v${info.version}...")

        runOnIO {
            var lastShown = -1
            val file = UpdateChecker.downloadApk(app, info) { progress ->
                // One UI update per percent, not one per 8 KB chunk.
                val pct = (progress * 100).toInt()
                if (pct != lastShown) {
                    lastShown = pct
                    update { copy(updateDownloadProgress = progress) }
                }
            }

            if (file == null) {
                val reason = UpdateChecker.lastError.ifEmpty { "check the controller's Wi-Fi connection" }
                update { copy(isDownloadingUpdate = false, updateDownloadProgress = 0f, updateError = reason) }
                log("Update download failed - $reason. The RC2 needs Wi-Fi to download updates.")
                return@runOnIO
            }

            downloadedApk = file
            downloadedApkVersion = info.version
            update {
                copy(
                    isDownloadingUpdate = false,
                    updateDownloadProgress = 1f,
                    isUpdateDownloaded = true,
                    updateError = ""
                )
            }
            log("Update downloaded — tap Install to apply")
        }
    }

    /** Re-downloads the update after a failed install. Resets the downloaded state first. */
    fun reDownloadUpdate() {
        if (_state.value.isDownloadingUpdate) return
        downloadedApk = null
        downloadedApkVersion = null
        update { copy(isUpdateDownloaded = false, updateError = "") }
        downloadUpdate()
    }

    fun installUpdate() {
        val file = downloadedApk ?: run {
            log("No downloaded APK found — download first")
            return
        }
        val offeredVersion = _state.value.updateInfo?.version
        if (offeredVersion != null && downloadedApkVersion != null && downloadedApkVersion != offeredVersion) {
            // A newer release was found after this APK was downloaded.
            // Installing the old file would silently downgrade the update path.
            log("The offered release changed (v$offeredVersion) — download it again before installing")
            downloadedApk = null
            downloadedApkVersion = null
            update { copy(isUpdateDownloaded = false, message = "Update changed - download again.") }
            return
        }
        if (!file.exists()) {
            log("Downloaded APK file missing — download again")
            downloadedApk = null
            update { copy(isUpdateDownloaded = false) }
            return
        }
        update { copy(isBusy = true, message = "Preparing install...") }
        runOnIO {
            try {
                val pm = app.packageManager

                // Check 1: does this app have permission to install packages?
                // On Android 8+ the user must grant "Install unknown apps"
                // per-app. The RC2 may hide this Settings page — if so, the
                // user needs to install via SD card + FileManager instead.
                if (!pm.canRequestPackageInstalls()) {
                    // On controllers that hide the "Install unknown apps" page
                    // the system installer may still accept the intent, so log
                    // the permission state and try launching it anyway.
                    log("Install unknown apps permission is not reported as granted — trying package installer anyway.")
                }

                // Copy the APK to a location the installer can access.
                // The RC2's package installer may not handle content:// URIs
                // from app-private cacheDir (a known Android issue). Copying
                // to the app-specific external directory is more reliable.
                val extFile = app.getExternalFilesDir(null)?.let { extBase ->
                    val extDir = java.io.File(extBase, "updates").apply { mkdirs() }
                    java.io.File(extDir, "freefcc_update.apk")
                }
                val stagedFile = if (extFile != null) {
                    try {
                        file.copyTo(extFile, overwrite = true)
                        extFile
                    } catch (e: Exception) {
                        log("Could not copy APK to external storage: ${e.message}")
                        null
                    }
                } else {
                    null
                }
                val installFile = stagedFile ?: file

                val uri = androidx.core.content.FileProvider.getUriForFile(
                    app, "${app.packageName}.fileprovider", installFile
                )
                val viewIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                }

                // Check 2: does a package installer actually exist?
                if (viewIntent.resolveActivity(pm) == null) {
                    val msg = "No installer. Sideload 01_PackageInstaller from SD card, reboot, retry."
                    log(msg)
                    update { copy(isBusy = false, message = msg, updateError = msg) }
                    return@runOnIO
                }

                // Grant URI permission to all resolved installer activities —
                // some OEM forks don't honor FLAG_GRANT_READ_URI_PERMISSION
                // alone for the staging step.
                val targets = pm.queryIntentActivities(viewIntent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                for (info in targets) {
                    app.grantUriPermission(
                        info.activityInfo.packageName, uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }

                try {
                    app.startActivity(viewIntent)
                    log("Launching installer...")
                    update { copy(isBusy = false, message = "Installer launched — follow the on-screen prompts.", updateError = "") }
                } catch (e: android.content.ActivityNotFoundException) {
                    val msg = "No installer. Install via SD card + FileManager."
                    log(msg)
                    update { copy(isBusy = false, message = msg, updateError = msg) }
                } catch (e: SecurityException) {
                    log("Install blocked by permission — opening Settings...")
                    ensureInstallPermission()
                    val msg = "Grant install permission in Settings, then tap Install again."
                    update { copy(isBusy = false, message = msg, updateError = msg) }
                } catch (e: Exception) {
                    val msg = "Install failed: ${e.message}"
                    log(msg)
                    update { copy(isBusy = false, message = msg, updateError = msg) }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val msg = "Install error: ${e.message}"
                log(msg)
                update { copy(isBusy = false, message = msg, updateError = msg) }
            }
        }
    }

    // --- LAN control API ---

    private fun lanStatusJson(): String = buildLanStatusJson(
        current = _state.value,
        runtime = FccRuntime.tracker.state.value,
        keepaliveRequested = FccKeepaliveService.isRunningFlagSet(app)
    )

    private fun handleLanCommand(params: Map<String, String>): NetworkApiResponse {
        val command = params["command"]?.trim()?.lowercase(Locale.US)
            ?: return lanError(400, "missing_command")

        if (command == "help") {
            return NetworkApiResponse(
                200,
                LanJson.objectOf(
                    "ok" to true,
                    "commands" to LAN_COMMANDS,
                    "raw_duml_parameters" to listOf(
                        "sender (default 0x2a)",
                        "dst",
                        "cmd_set",
                        "cmd_id",
                        "cmd_type (default 0x40)",
                        "payload (hex)",
                        "port (default 40009)",
                        "timeout_ms (duml_request)",
                        "wrapper=true|false (duml_send only)",
                        "duration_ms=100..10000 (duml_capture)",
                        "max_frames=1..128 (duml_capture)",
                        "wire_hex, duration_ms, max_bytes (wire_exchange)",
                        "duration_ms=1000..120000 (logcat_capture, default 60000)"
                    )
                )
            )
        }

        log("LAN command received: $command")
        return try {
            when (command) {
                "ping" -> NetworkApiResponse(
                    200,
                    LanJson.objectOf("ok" to true, "command" to command, "reply" to "pong")
                )
                "connect" -> acceptedHardware(command) { connect() }
                "fcc_enable" -> acceptedHardware(command, requireConnected = true) { enableFcc() }
                "keepalive_start" -> if (!_state.value.isConnected) {
                    lanError(412, "controller_not_connected")
                } else {
                    acceptedBoolean(command, startKeepalive(), "monitor_start_failed")
                }
                "keepalive_stop" -> accepted(command) { stopKeepalive() }
                "home_point_wait_start" -> if (!_state.value.isConnected) {
                    lanError(412, "controller_not_connected")
                } else {
                    acceptedBoolean(command, startKeepalive(), "monitor_start_failed")
                }
                "home_point_wait_stop" -> accepted(command) { stopKeepalive() }
                "led_read" -> acceptedBoolean(command, refreshLedState(), "led_busy")
                "led_on" -> acceptedBoolean(command, setLed(true), "led_busy")
                "led_off" -> acceptedBoolean(command, setLed(false), "led_busy")
                "gps_read" -> acceptedBoolean(command, refreshGpsState(), "gps_busy")
                "gps_on" -> acceptedBoolean(command, setGps(true), "gps_busy")
                "gps_off" -> acceptedBoolean(command, setGps(false), "gps_busy")
                "device_info" -> acceptedHardware(command, requireConnected = true) { queryDeviceInfo() }
                "serial_probe" -> acceptedHardware(command, requireConnected = false) { probeSerial() }
                "four_g_probe" -> accepted(command) { probe4gEndpoint() }
                "four_g_activate" -> acceptedHardware(command, requireConnected = false) { send4gActivationFrames() }
                "update_check" -> accepted(command) { checkForUpdates(force = true) }
                "update_download" -> when {
                    _state.value.isDownloadingUpdate -> lanError(409, "update_download_busy")
                    _state.value.updateInfo == null -> lanError(412, "update_not_checked")
                    else -> accepted(command) { downloadUpdate() }
                }
                "launch_dji_fly" -> accepted(command) { launchDjiFly() }
                "duml_send" -> handleLanDuml(params, expectResponse = false)
                "duml_request" -> handleLanDuml(params, expectResponse = true)
                "duml_capture" -> handleLanDumlCapture(params)
                "wire_exchange" -> handleLanWireExchange(params)
                "local_socket_inventory" -> handleLocalSocketInventory()
                "logcat_capture" -> acceptedBoolean(
                    command,
                    startLogcatCapture(params),
                    "logcat_capture_busy"
                )
                else -> lanError(400, "unknown_command")
            }
        } catch (e: IllegalArgumentException) {
            lanError(400, e.message ?: "invalid_parameters")
        }
    }

    private fun handleLocalSocketInventory(): NetworkApiResponse {
        if (_state.value.isKeepaliveRunning) {
            return lanError(409, "auto_fcc_running")
        }
        val hardwareLease = beginHardwareOp() ?: return lanError(409, "hardware_busy")
        return try {
            val result = LocalSocketInventory.capture()
            log(
                "Local socket inventory: ${result.tcpListenerPorts.size} TCP listeners, " +
                    "${result.unixSocketNames.size} named Unix sockets, " +
                    "complete=${result.complete} in ${result.durationMs}ms"
            )
            NetworkApiResponse(200, LanJson.objectOf(*result.asJsonFields()))
        } finally {
            hardwareLease.close()
        }
    }

    private fun accepted(command: String, action: () -> Unit): NetworkApiResponse {
        action()
        return NetworkApiResponse(
            202,
            LanJson.objectOf("ok" to true, "command" to command, "state" to "accepted")
        )
    }

    private fun acceptedHardware(
        command: String,
        requireConnected: Boolean = false,
        action: () -> Boolean
    ): NetworkApiResponse {
        if (requireConnected && !_state.value.isConnected) {
            return lanError(412, "controller_not_connected")
        }
        return acceptedBoolean(command, action(), "hardware_busy")
    }

    private fun acceptedBoolean(command: String, accepted: Boolean, error: String): NetworkApiResponse =
        if (accepted) {
            NetworkApiResponse(
                202,
                LanJson.objectOf("ok" to true, "command" to command, "state" to "accepted")
            )
        } else {
            lanError(409, error)
        }

    private fun handleLanDuml(
        params: Map<String, String>,
        expectResponse: Boolean
    ): NetworkApiResponse {
        val sender = LanCommandCodec.optionalByte(params, "sender", 0x2A)
        val destination = LanCommandCodec.requiredByte(params, "dst")
        val cmdSet = LanCommandCodec.requiredByte(params, "cmd_set")
        val cmdId = LanCommandCodec.requiredByte(params, "cmd_id")
        val cmdType = LanCommandCodec.optionalByte(params, "cmd_type", 0x40)
        val payload = LanCommandCodec.optionalHex(params)
        val port = LanCommandCodec.optionalPort(params)
        val timeoutMs = LanCommandCodec.optionalTimeout(params)
        val wrapper = LanCommandCodec.optionalBoolean(params, "wrapper")
        require(!expectResponse || !wrapper) { "wrapped_response_not_supported" }

        val request = DumlBuilder().buildFrame(
            DumlFrame(
                sender = sender,
                cmdType = cmdType,
                cmdSet = cmdSet,
                cmdId = cmdId,
                dst = destination,
                payload = payload
            )
        )
        val wireRequest = if (wrapper) Profiles.wrapFrame(request) else request
        val requestHex = LanCommandCodec.bytesToHex(request)
        if (!lanDiagnosticBusy.compareAndSet(false, true)) {
            return lanError(409, "diagnostic_busy")
        }
        val writeLease = beginLanWrite()
        if (writeLease == null) {
            lanDiagnosticBusy.set(false)
            return lanError(409, "hardware_busy")
        }
        val portLease = if (port == DumlTransport.PORT_LED) {
            Port40007Lock.acquireForExternalBlocking()
        } else {
            null
        }
        if (port == DumlTransport.PORT_LED && portLease == null) {
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "port_40007_busy")
        }
        val sessionLease = DumlPortSessionLock.tryBegin(port)
        if (sessionLease == null) {
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "duml_port_busy")
        }

        val commandLabel = "%02x:%02x".format(Locale.US, cmdSet, cmdId)
        log(
            "LAN DUML ${if (expectResponse) "request" else "send"} $commandLabel " +
                "dst=%02x port=$port payload=${LanCommandCodec.bytesToHex(payload)}"
                    .format(Locale.US, destination)
        )

        return try {
            if (!expectResponse) {
                val sent = transport.sendFrame(
                    frame = wireRequest,
                    readWindowMs = timeoutMs,
                    port = port,
                    onWriteFlushed = writeLease::close
                )
                if (sent) {
                    log("LAN DUML send $commandLabel completed")
                    NetworkApiResponse(
                        200,
                        LanJson.objectOf(
                            "ok" to true,
                            "command" to "duml_send",
                            "request_hex" to requestHex,
                            "wire_hex" to LanCommandCodec.bytesToHex(wireRequest),
                            "port" to port
                        )
                    )
                } else {
                    log("LAN DUML send $commandLabel failed")
                    lanError(502, "send_failed", requestHex)
                }
            } else {
                val startedAt = System.currentTimeMillis()
                val exchange = transport.sendAndReceiveRaw(
                    frame = request,
                    readWindowMs = timeoutMs,
                    port = port,
                    autoDetectPort = false,
                    onWriteFlushed = writeLease::close
                )
                val elapsedMs = System.currentTimeMillis() - startedAt
                val responseHex = exchange.responseFrame?.let(LanCommandCodec::bytesToHex)
                val responsePayload = exchange.validatedPayload
                val unmatchedHex = exchange.lastCompleteUnmatchedFrame
                    ?.let(LanCommandCodec::bytesToHex)
                val partialHex = exchange.partialTail?.let(LanCommandCodec::bytesToHex)

                when {
                    !exchange.writeCompleted -> {
                        log("LAN DUML request $commandLabel write failed at ${exchange.failureStage}")
                        NetworkApiResponse(
                            502,
                            LanJson.objectOf(
                                "ok" to false,
                                "command" to "duml_request",
                                "error" to "send_failed",
                                "failure_stage" to exchange.failureStage,
                                "request_hex" to requestHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                    exchange.matchedFrame == null &&
                        exchange.lastCompleteUnmatchedFrame == null &&
                        exchange.partialTail == null -> {
                        log("LAN DUML request $commandLabel timed out after ${elapsedMs}ms")
                        NetworkApiResponse(
                            504,
                            LanJson.objectOf(
                                "ok" to false,
                                "command" to "duml_request",
                                "error" to "no_response",
                                "request_hex" to requestHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                    exchange.matchedFrame == null || responsePayload == null -> {
                        log("LAN DUML request $commandLabel returned evidence but no matching response")
                        NetworkApiResponse(
                            502,
                            LanJson.objectOf(
                                "ok" to false,
                                "command" to "duml_request",
                                "error" to "no_matching_response",
                                "request_hex" to requestHex,
                                "response_hex" to responseHex,
                                "last_unmatched_hex" to unmatchedHex,
                                "partial_tail_hex" to partialHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                    else -> {
                        val payloadHex = LanCommandCodec.bytesToHex(responsePayload)
                        log("LAN DUML response $commandLabel payload=$payloadHex")
                        NetworkApiResponse(
                            200,
                            LanJson.objectOf(
                                "ok" to true,
                                "command" to "duml_request",
                                "request_hex" to requestHex,
                                "response_hex" to responseHex,
                                "payload_hex" to payloadHex,
                                "last_unmatched_hex" to unmatchedHex,
                                "partial_tail_hex" to partialHex,
                                "port" to port,
                                "elapsed_ms" to elapsedMs
                            )
                        )
                    }
                }
            }
        } finally {
            sessionLease.close()
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
        }
    }

    private fun handleLanDumlCapture(params: Map<String, String>): NetworkApiResponse {
        val port = LanCommandCodec.optionalPort(params)
        val durationMs = LanCommandCodec.optionalCaptureDuration(params)
        val maxFrames = LanCommandCodec.optionalCaptureMaxFrames(params)
        if (!lanDiagnosticBusy.compareAndSet(false, true)) {
            return lanError(409, "diagnostic_busy")
        }
        log("LAN DUML capture started: port=$port duration=${durationMs}ms max=$maxFrames")
        val portLease = if (port == DumlTransport.PORT_LED) {
            Port40007Lock.acquireForExternalBlocking()
        } else {
            null
        }
        if (port == DumlTransport.PORT_LED && portLease == null) {
            lanDiagnosticBusy.set(false)
            return lanError(409, "port_40007_busy")
        }
        val sessionLease = DumlPortSessionLock.tryBegin(port)
        if (sessionLease == null) {
            portLease?.let(Port40007Lock::releaseFromLed)
            lanDiagnosticBusy.set(false)
            return lanError(409, "duml_port_busy")
        }

        return try {
            val frames = transport.captureFrames(
                durationMs = durationMs,
                maxFrames = maxFrames,
                port = port
            )
            val decoded = frames.map { frame ->
                val totalLength = frame.size
                linkedMapOf<String, Any?>(
                    "hex" to LanCommandCodec.bytesToHex(frame),
                    "length" to totalLength,
                    "sender" to "0x%02x".format(Locale.US, frame[4].toInt() and 0xFF),
                    "dst" to "0x%02x".format(Locale.US, frame[5].toInt() and 0xFF),
                    "seq" to ((frame[6].toInt() and 0xFF) or ((frame[7].toInt() and 0xFF) shl 8)),
                    "cmd_type" to "0x%02x".format(Locale.US, frame[8].toInt() and 0xFF),
                    "cmd_set" to "0x%02x".format(Locale.US, frame[9].toInt() and 0xFF),
                    "cmd_id" to "0x%02x".format(Locale.US, frame[10].toInt() and 0xFF),
                    "payload_hex" to if (totalLength > 13) {
                        LanCommandCodec.bytesToHex(frame.copyOfRange(11, totalLength - 2))
                    } else {
                        ""
                    }
                )
            }
            log("LAN DUML capture completed: ${frames.size} frame(s)")
            NetworkApiResponse(
                200,
                LanJson.objectOf(
                    "ok" to true,
                    "command" to "duml_capture",
                    "port" to port,
                    "duration_ms" to durationMs,
                    "captured" to frames.size,
                    "frames" to decoded
                )
            )
        } finally {
            sessionLease.close()
            portLease?.let(Port40007Lock::releaseFromLed)
            lanDiagnosticBusy.set(false)
        }
    }

    private fun handleLanWireExchange(params: Map<String, String>): NetworkApiResponse {
        val wire = LanCommandCodec.requiredWireHex(params)
        val port = LanCommandCodec.optionalPort(params)
        val durationMs = LanCommandCodec.optionalCaptureDuration(params)
        val maxBytes = LanCommandCodec.optionalMaxBytes(params)
        if (!lanDiagnosticBusy.compareAndSet(false, true)) {
            return lanError(409, "diagnostic_busy")
        }
        val writeLease = beginLanWrite()
        if (writeLease == null) {
            lanDiagnosticBusy.set(false)
            return lanError(409, "hardware_busy")
        }
        val portLease = if (port == DumlTransport.PORT_LED) {
            Port40007Lock.acquireForExternalBlocking()
        } else {
            null
        }
        if (port == DumlTransport.PORT_LED && portLease == null) {
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "port_40007_busy")
        }
        val sessionLease = DumlPortSessionLock.tryBegin(port)
        if (sessionLease == null) {
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
            return lanError(409, "duml_port_busy")
        }

        log("LAN wire exchange started: port=$port tx=${wire.size}B window=${durationMs}ms max=$maxBytes")
        return try {
            val startedAt = System.currentTimeMillis()
            val exchange = transport.exchangeWire(
                wire = wire,
                durationMs = durationMs,
                maxBytes = maxBytes,
                port = port,
                onWriteFlushed = writeLease::close
            )
            val elapsedMs = System.currentTimeMillis() - startedAt
            if (!exchange.writeCompleted) {
                log("LAN wire exchange write failed at ${exchange.failureStage}")
                NetworkApiResponse(
                    502,
                    LanJson.objectOf(
                        "ok" to false,
                        "command" to "wire_exchange",
                        "error" to "send_failed",
                        "failure_stage" to exchange.failureStage,
                        "port" to port,
                        "request_hex" to LanCommandCodec.bytesToHex(wire),
                        "elapsed_ms" to elapsedMs
                    )
                )
            } else if (exchange.failureStage == "read") {
                log("LAN wire exchange read failed after ${exchange.responseBytes.size}B")
                NetworkApiResponse(
                    502,
                    LanJson.objectOf(
                        "ok" to false,
                        "command" to "wire_exchange",
                        "error" to "read_failed",
                        "failure_stage" to exchange.failureStage,
                        "termination" to exchange.termination?.name?.lowercase(Locale.US),
                        "truncated" to true,
                        "port" to port,
                        "request_hex" to LanCommandCodec.bytesToHex(wire),
                        "response_hex" to LanCommandCodec.bytesToHex(exchange.responseBytes),
                        "response_bytes" to exchange.responseBytes.size,
                        "elapsed_ms" to elapsedMs
                    )
                )
            } else {
                log("LAN wire exchange completed: rx=${exchange.responseBytes.size}B elapsed=${elapsedMs}ms")
                NetworkApiResponse(
                    200,
                    LanJson.objectOf(
                        "ok" to true,
                        "command" to "wire_exchange",
                        "port" to port,
                        "request_hex" to LanCommandCodec.bytesToHex(wire),
                        "response_hex" to LanCommandCodec.bytesToHex(exchange.responseBytes),
                        "response_bytes" to exchange.responseBytes.size,
                        "termination" to exchange.termination?.name?.lowercase(Locale.US),
                        "truncated" to (exchange.termination == WireReadTermination.MAX_BYTES),
                        "elapsed_ms" to elapsedMs
                    )
                )
            }
        } finally {
            sessionLease.close()
            portLease?.let(Port40007Lock::releaseFromLed)
            writeLease.close()
            lanDiagnosticBusy.set(false)
        }
    }

    private fun lanError(code: Int, error: String, requestHex: String? = null): NetworkApiResponse =
        NetworkApiResponse(
            code,
            if (requestHex == null) {
                LanJson.objectOf("ok" to false, "error" to error)
            } else {
                LanJson.objectOf("ok" to false, "error" to error, "request_hex" to requestHex)
            }
        )

    // --- Helpers ---

    /** Returns true if the controller is connected, logs a hint if not. */
    private fun isControllerReachable(): Boolean {
        if (_state.value.isConnected) return true
        log("Connect to the controller first")
        return false
    }

    /** Stores model code and factory serial independently for the Info page. */
    private fun storeAircraftIdentity(raw: String) {
        val normalized = raw.trim().uppercase(Locale.US)
        val modelCode = MODEL_CODE_PATTERN.find(normalized)?.value
        if (modelCode != null) {
            val previousModel = _state.value.aircraftModelCode
            if (previousModel.isNotBlank() && previousModel != modelCode) {
                ParameterAddress.forgetAllConfirmed()
            }
            update { copy(aircraftModelCode = modelCode) }
            prefs.edit().putString(PREF_AIRCRAFT_MODEL_CODE, modelCode).apply()
        } else {
            val previousSerial = _state.value.aircraftSerial
            if (previousSerial.isNotBlank() && previousSerial != normalized) {
                ParameterAddress.forgetAllConfirmed()
            }
            update { copy(aircraftSerial = normalized) }
            prefs.edit().putString("aircraft_serial", normalized).apply()
        }
    }

    /**
     * Returns an identity freshly verified in this process, probing when the
     * current value came only from persistent cache. A cached identity may
     * belong to a previously linked aircraft and must not be used blindly in
     * serial-specific 4G frames.
     */
    private suspend fun getOrProbeSerial(): String {
        if (aircraftIdentityVerified && verifiedAircraftIdentity.isNotEmpty()) {
            return verifiedAircraftIdentity
        }

        log("Probing current aircraft identity for 4G...")
        val effectivePort = DumlTransport.PORT_LED
        val portLease = Port40007Lock.acquireForLed()
        if (portLease == null) {
            log("4G identity probe could not reserve port 40007")
            return ""
        }
        val sessionLease = DumlPortSessionLock.tryBegin(effectivePort)
        if (sessionLease == null) {
            log("4G identity probe skipped — DUML port $effectivePort is busy")
            Port40007Lock.releaseFromLed(portLease)
            return ""
        }
        val serial = try {
            val passive = transport.probeSerial(2_000, effectivePort)
            if (passive.isNotEmpty()) {
                passive
            } else {
                transport.probeSerialActive(800, effectivePort)
            }
        } finally {
            sessionLease.close()
            Port40007Lock.releaseFromLed(portLease)
        }
        if (serial.isNotEmpty()) {
            aircraftIdentityVerified = true
            verifiedAircraftIdentity = serial
            storeAircraftIdentity(serial)
            log("Aircraft identity: ${DiagnosticReport.maskSerial(serial)} (verified and cached)")
        } else {
            aircraftIdentityVerified = false
            verifiedAircraftIdentity = ""
        }
        return serial
    }

    /**
     * Parses a DUML VersionInquiry response payload into a human-readable string.
     *
     * Response layout (from dji-firmware-tools DJIPayload_General_VersionInquiryRe):
     *   byte  0-1    unknown
     *   bytes 2-17   hardware version (16-char ASCII string)
     *   bytes 18-21  bootloader version (uint32 LE)
     *   bytes 22-25  firmware version (uint32 LE)
     */
    private fun formatVersionResponse(payload: ByteArray): String {
        val lines = mutableListOf<String>()

        if (payload.size >= 18) {
            val hwVersion = String(payload, 2, 16, Charsets.US_ASCII).trimEnd('\u0000')
            lines.add("Hardware: $hwVersion")
        }

        if (payload.size >= 22) {
            val ldrVersion = readUInt32LE(payload, 18)
            lines.add("Bootloader: ${formatVersion(ldrVersion)}")
        }

        if (payload.size >= 26) {
            val appVersion = readUInt32LE(payload, 22)
            lines.add("Firmware: ${formatVersion(appVersion)}")
        }

        lines.add("")
        lines.add("Raw payload (${payload.size} bytes):")
        lines.add(payload.joinToString(" ") { "%02x".format(it) })

        return lines.joinToString("\n")
    }

    /** Reads a 32-bit little-endian unsigned integer from a byte array. */
    private fun readUInt32LE(data: ByteArray, offset: Int): Long {
        return ((data[offset].toLong() and 0xFF)) or
               ((data[offset + 1].toLong() and 0xFF) shl 8) or
               ((data[offset + 2].toLong() and 0xFF) shl 16) or
               ((data[offset + 3].toLong() and 0xFF) shl 24)
    }

    /** Formats a DJI firmware version uint32 as DJI prints it: AA.BB.CCDD. */
    private fun formatVersion(version: Long): String =
        DiagnosticReport.formatDjiVersion(version)

    /** Extracts the normalized firmware version from a VersionInquiry payload. */
    private fun firmwareVersionFrom(payload: ByteArray): String? =
        if (payload.size >= 26) formatVersion(readUInt32LE(payload, 22)) else null

    /** Atomically updates the state via a copy() block. */
    private fun update(block: AppState.() -> AppState) {
        _state.update(block)
    }

    private fun refreshProcessLogs() {
        update { copy(logMessages = processLogSnapshot().asReversed()) }
    }

    /** Adds a timestamped entry to the activity log (most recent first, max 200). */
    private fun log(message: String) {
        val time = LOG_TIME_FORMATTER.format(LocalTime.now())
        val entry = "[$time] $message"
        appendProcessLog(entry)
        refreshProcessLogs()
    }

    /**
     * Launches a coroutine on Dispatchers.IO for network operations.
     *
     * ATOMIC start: callers often take HardwareLock *before* calling this and
     * release it in the block's finally. With the default start, a coroutine
     * cancelled before it begins (screen closed in that instant) never runs
     * its block, so the lock would stay held and the keepalive could never
     * write again until the process died.
     */
    private fun runOnIO(block: suspend () -> Unit): Job =
        viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) { block() }

    private fun startLogcatCapture(params: Map<String, String>): Boolean {
        val durationMs = LogcatCapture.durationMs(params)
        if (!logcatCaptureBusy.compareAndSet(false, true)) return false
        val readLogsGranted = app.checkSelfPermission(Manifest.permission.READ_LOGS) ==
            PackageManager.PERMISSION_GRANTED
        log(
            "OpenFCC/DJI logcat capture started for ${durationMs}ms; " +
                "READ_LOGS granted=$readLogsGranted"
        )
        runOnIO {
            try {
                val result = LogcatCapture.capture(durationMs) { line ->
                    log("LOGCAT $line")
                }
                val suffix = buildString {
                    append("${result.lineCount} lines")
                    if (result.truncated) append(", truncated")
                    result.error?.let { append(", error=$it") }
                }
                log("OpenFCC/DJI logcat capture finished: $suffix")
            } finally {
                logcatCaptureBusy.set(false)
            }
        }
        return true
    }

    override fun onCleared() {
        stopRouteLearner()
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        if (activeLanController?.get() === this) {
            activeLanController = null
            networkLogServer.close()
        }
        super.onCleared()
    }

}

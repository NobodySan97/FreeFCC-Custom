package com.freefcc.app

import androidx.compose.runtime.Immutable
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Immutable UI state for the entire app.
 *
 * The ViewModel updates this via copy() and the Compose layer observes it
 * with collectAsStateWithLifecycle(). Every field here represents something
 * the UI needs to render.
 */
@Immutable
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

internal class LanWriteLease(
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
